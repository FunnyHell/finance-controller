package com.financecontroller.core.domain.usecase

import com.financecontroller.core.domain.model.Account
import com.financecontroller.core.domain.model.Bucket
import com.financecontroller.core.domain.model.Category
import com.financecontroller.core.domain.model.Debt
import com.financecontroller.core.domain.model.Loan
import com.financecontroller.core.domain.model.Transaction
import com.financecontroller.core.domain.model.TransactionType
import com.financecontroller.core.domain.repository.AccountRepository
import com.financecontroller.core.domain.repository.CategoryRepository
import com.financecontroller.core.domain.repository.DebtRepository
import com.financecontroller.core.domain.repository.LoanRepository
import com.financecontroller.core.domain.repository.TransactionRepository
import com.financecontroller.core.domain.sankey.SankeyGraph
import com.financecontroller.core.domain.sankey.SankeyGraphBuilder
import com.financecontroller.core.domain.util.DomainText
import com.financecontroller.core.domain.util.TimeProvider
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

data class CategoryTotal(val name: String, val bucket: Bucket, val amountMinor: Long, val count: Int, val colorArgb: Long)

/** Spending split used by the allocation widget and the audit view. */
data class Allocation(val fixedMinor: Long, val debtMinor: Long, val livingMinor: Long, val impulseMinor: Long, val savingsMinor: Long) {
    val totalMinor: Long get() = fixedMinor + debtMinor + livingMinor + impulseMinor + savingsMinor

    companion object {
        val EMPTY = Allocation(0, 0, 0, 0, 0)
    }
}

data class MonthlySummary(
    val month: YearMonth,
    val transactions: List<Transaction>,
    val accounts: List<Account>,
    val categories: List<Category>,
    val debts: List<Debt>,
    val incomeMinor: Long,
    val expenseMinor: Long,
    val categoryTotals: List<CategoryTotal>,
    val allocation: Allocation,
    val dailyNet: Map<LocalDate, Long>,
    val graph: SankeyGraph,
    /** Все долги с историей возвратов на момент экспорта. */
    val loans: List<Loan> = emptyList(),
) {
    val deltaMinor: Long get() = incomeMinor - expenseMinor
}

object MonthlySummaryCalculator {

    fun calculate(
        month: YearMonth,
        transactions: List<Transaction>,
        accounts: List<Account>,
        categories: List<Category>,
        debts: List<Debt>,
        time: TimeProvider,
        loans: List<Loan> = emptyList(),
    ): MonthlySummary {
        val categoryById = CreditCards.withRepayment(categories).associateBy { it.id }
        val counted = CreditCards.forStatistics(transactions, accounts)
        val expenses = counted.filter { it.type == TransactionType.EXPENSE }
        val income = counted.filter { it.type == TransactionType.INCOME }.sumOf { it.amountMinor }

        fun bucketOf(tx: Transaction): Bucket = tx.categoryId?.let { categoryById[it]?.bucket } ?: Bucket.VARIABLE

        val totals = expenses
            .groupBy { tx -> if (tx.isImpulse) IMPULSE_KEY else tx.categoryId ?: UNCATEGORIZED_KEY }
            .map { (key, list) ->
                val category = categoryById[key]
                when {
                    key == IMPULSE_KEY -> CategoryTotal(DomainText.impulse, Bucket.VARIABLE, list.sumOf { it.amountMinor }, list.size, SankeyGraphBuilder.COLOR_IMPULSE)
                    category != null -> CategoryTotal(category.name, category.bucket, list.sumOf { it.amountMinor }, list.size, category.colorArgb)
                    else -> CategoryTotal(DomainText.uncategorized, Bucket.VARIABLE, list.sumOf { it.amountMinor }, list.size, SankeyGraphBuilder.COLOR_NEUTRAL)
                }
            }
            .sortedByDescending { it.amountMinor }

        val impulse = expenses.filter { it.isImpulse }.sumOf { it.amountMinor }
        val regular = expenses.filter { !it.isImpulse }
        val allocation = Allocation(
            fixedMinor = regular.filter { bucketOf(it) == Bucket.FIXED }.sumOf { it.amountMinor },
            debtMinor = regular.filter { bucketOf(it) == Bucket.DEBT }.sumOf { it.amountMinor },
            livingMinor = regular.filter { bucketOf(it) == Bucket.VARIABLE }.sumOf { it.amountMinor },
            impulseMinor = impulse,
            savingsMinor = regular.filter { bucketOf(it) == Bucket.SAVINGS }.sumOf { it.amountMinor },
        )

        val dailyNet = HashMap<LocalDate, Long>()
        counted.forEach { tx ->
            val date = Instant.ofEpochMilli(tx.timestamp).atZone(time.zone()).toLocalDate()
            val signed = if (tx.type == TransactionType.INCOME) tx.amountMinor else -tx.amountMinor
            dailyNet[date] = (dailyNet[date] ?: 0) + signed
        }

        return MonthlySummary(
            month = month,
            transactions = transactions.sortedByDescending { it.timestamp },
            accounts = accounts,
            categories = categories,
            debts = debts,
            incomeMinor = income,
            expenseMinor = expenses.sumOf { it.amountMinor },
            categoryTotals = totals,
            allocation = allocation,
            dailyNet = dailyNet,
            graph = SankeyGraphBuilder.build(counted, accounts, CreditCards.withRepayment(categories)),
            loans = loans,
        )
    }

    private const val IMPULSE_KEY = "\u0000impulse"
    private const val UNCATEGORIZED_KEY = "\u0000none"
}

class ObserveMonthlySummaryUseCase @Inject constructor(
    private val transactions: TransactionRepository,
    private val accounts: AccountRepository,
    private val categories: CategoryRepository,
    private val debts: DebtRepository,
    private val loans: LoanRepository,
    private val time: TimeProvider,
) {
    operator fun invoke(month: YearMonth): Flow<MonthlySummary> {
        val from = time.startOfDayMillis(month.atDay(1))
        val to = time.startOfDayMillis(month.plusMonths(1).atDay(1))
        return combine(
            transactions.observeBetween(from, to),
            accounts.observeAll(),
            categories.observeAll(),
            debts.observeAll(),
            loans.observeAll(),
        ) { tx, acc, cat, debt, loanList ->
            MonthlySummaryCalculator.calculate(month, tx, acc, cat, debt, time, loanList)
        }
    }
}
