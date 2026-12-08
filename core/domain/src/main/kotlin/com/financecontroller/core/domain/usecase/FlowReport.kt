package com.financecontroller.core.domain.usecase

import com.financecontroller.core.domain.model.Account
import com.financecontroller.core.domain.model.Bucket
import com.financecontroller.core.domain.model.Category
import com.financecontroller.core.domain.model.Transaction
import com.financecontroller.core.domain.model.TransactionType
import com.financecontroller.core.domain.repository.AccountRepository
import com.financecontroller.core.domain.repository.CategoryRepository
import com.financecontroller.core.domain.repository.TransactionRepository
import com.financecontroller.core.domain.sankey.SankeyGraph
import com.financecontroller.core.domain.sankey.SankeyGraphBuilder
import com.financecontroller.core.domain.util.DomainText
import com.financecontroller.core.domain.util.TimeProvider
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.time.temporal.IsoFields
import java.time.temporal.TemporalAdjusters
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

enum class PeriodKind { WEEK, MONTH, QUARTER, YEAR, CUSTOM }

/** A calendar range of whole days, both ends included. */
data class Period(val kind: PeriodKind, val start: LocalDate, val endInclusive: LocalDate) {
    val endExclusive: LocalDate get() = endInclusive.plusDays(1)
    val days: Long get() = ChronoUnit.DAYS.between(start, endExclusive)

    /** The neighbouring range of the same kind; a custom range moves by its own length. */
    fun shift(delta: Int): Period = when (kind) {
        PeriodKind.WEEK -> of(kind, start.plusWeeks(delta.toLong()))
        PeriodKind.MONTH -> of(kind, start.plusMonths(delta.toLong()))
        PeriodKind.QUARTER -> of(kind, start.plusMonths(3L * delta))
        PeriodKind.YEAR -> of(kind, start.plusYears(delta.toLong()))
        PeriodKind.CUSTOM -> Period(kind, start.plusDays(days * delta), endInclusive.plusDays(days * delta))
    }

    /** Same kind, now containing [date]. */
    fun around(date: LocalDate): Period = if (kind == PeriodKind.CUSTOM) this else of(kind, date)

    companion object {
        /** The range of [kind] that contains [anchor]. Weeks start on Monday. */
        fun of(kind: PeriodKind, anchor: LocalDate): Period = when (kind) {
            PeriodKind.WEEK -> {
                val monday = anchor.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
                Period(kind, monday, monday.plusDays(6))
            }
            PeriodKind.MONTH -> Period(kind, anchor.withDayOfMonth(1), anchor.with(TemporalAdjusters.lastDayOfMonth()))
            PeriodKind.QUARTER -> {
                val first = anchor.with(IsoFields.DAY_OF_QUARTER, 1)
                Period(kind, first, first.plusMonths(3).minusDays(1))
            }
            PeriodKind.YEAR -> Period(kind, anchor.withDayOfYear(1), anchor.with(TemporalAdjusters.lastDayOfYear()))
            PeriodKind.CUSTOM -> Period(kind, anchor, anchor)
        }

        fun custom(start: LocalDate, endInclusive: LocalDate): Period =
            if (endInclusive.isBefore(start)) Period(PeriodKind.CUSTOM, endInclusive, start) else Period(PeriodKind.CUSTOM, start, endInclusive)
    }
}

/** One line of a breakdown: a category, an income source or a group such as impulse spending. */
data class FlowRow(
    val key: String,
    val name: String,
    val bucket: Bucket?,
    val colorArgb: Long,
    val amountMinor: Long,
    val count: Int,
    /** Share of the section total, 0..1. */
    val share: Double,
)

data class AccountFlow(val accountId: String, val name: String, val incomeMinor: Long, val expenseMinor: Long) {
    val netMinor: Long get() = incomeMinor - expenseMinor
}

/** Income and spending of one slice of the period: a day, a week or a month depending on its length. */
data class FlowSlice(val start: LocalDate, val endInclusive: LocalDate, val incomeMinor: Long, val expenseMinor: Long)

enum class SliceUnit { DAY, WEEK, MONTH }

data class FlowReport(
    val period: Period,
    val transactions: List<Transaction>,
    val incomeMinor: Long,
    val expenseMinor: Long,
    val expenseRows: List<FlowRow>,
    val incomeRows: List<FlowRow>,
    val accountRows: List<AccountFlow>,
    val sliceUnit: SliceUnit,
    val slices: List<FlowSlice>,
    val graph: SankeyGraph,
) {
    val netMinor: Long get() = incomeMinor - expenseMinor
    val isEmpty: Boolean get() = transactions.isEmpty()
}

object FlowReportCalculator {

    /**
     * Builds every view of the money flow from the same records. [accountIds] limits the report to
     * those accounts; empty means all of them.
     */
    fun calculate(
        period: Period,
        transactions: List<Transaction>,
        accounts: List<Account>,
        categories: List<Category>,
        accountIds: Set<String>,
        zone: ZoneId,
    ): FlowReport {
        val allCategories = CreditCards.withRepayment(categories)
        val categoryById = allCategories.associateBy { it.id }
        val visible = CreditCards.forStatistics(transactions, accounts)
            .filter { accountIds.isEmpty() || it.accountId in accountIds }
            .sortedByDescending { it.timestamp }
        val expenses = visible.filter { it.type == TransactionType.EXPENSE }
        val incomes = visible.filter { it.type == TransactionType.INCOME }
        val expenseTotal = expenses.sumOf { it.amountMinor }
        val incomeTotal = incomes.sumOf { it.amountMinor }

        val expenseRows = expenses
            .groupBy { tx -> if (tx.isImpulse) IMPULSE_KEY else tx.categoryId?.takeIf { it in categoryById } ?: UNCATEGORIZED_KEY }
            .map { (key, list) ->
                val category = categoryById[key]
                val amount = list.sumOf { it.amountMinor }
                when {
                    key == IMPULSE_KEY -> FlowRow(key, DomainText.impulse, Bucket.VARIABLE, SankeyGraphBuilder.COLOR_IMPULSE, amount, list.size, share(amount, expenseTotal))
                    category != null -> FlowRow(key, category.name, category.bucket, category.colorArgb, amount, list.size, share(amount, expenseTotal))
                    else -> FlowRow(key, DomainText.uncategorized, null, SankeyGraphBuilder.COLOR_NEUTRAL, amount, list.size, share(amount, expenseTotal))
                }
            }
            .sortedByDescending { it.amountMinor }

        val incomeRows = incomes
            .groupBy { tx -> incomeName(tx, categoryById) }
            .map { (name, list) ->
                val amount = list.sumOf { it.amountMinor }
                val color = list.firstNotNullOfOrNull { tx -> tx.categoryId?.let { categoryById[it]?.colorArgb } } ?: SankeyGraphBuilder.COLOR_INCOME
                FlowRow("in:$name", name, Bucket.INCOME, color, amount, list.size, share(amount, incomeTotal))
            }
            .sortedByDescending { it.amountMinor }

        val accountRows = accounts
            .filter { accountIds.isEmpty() || it.id in accountIds }
            .map { account ->
                val own = visible.filter { it.accountId == account.id }
                AccountFlow(
                    accountId = account.id,
                    name = account.name,
                    incomeMinor = own.filter { it.type == TransactionType.INCOME }.sumOf { it.amountMinor },
                    expenseMinor = own.filter { it.type == TransactionType.EXPENSE }.sumOf { it.amountMinor },
                )
            }
            .filter { it.incomeMinor > 0 || it.expenseMinor > 0 }
            .sortedByDescending { it.incomeMinor + it.expenseMinor }

        val unit = when {
            period.days <= 31 -> SliceUnit.DAY
            period.days <= 120 -> SliceUnit.WEEK
            else -> SliceUnit.MONTH
        }
        val slices = slicesOf(period, unit).map { (start, end) ->
            val inSlice = visible.filter { tx ->
                val date = Instant.ofEpochMilli(tx.timestamp).atZone(zone).toLocalDate()
                !date.isBefore(start) && !date.isAfter(end)
            }
            FlowSlice(
                start = start,
                endInclusive = end,
                incomeMinor = inSlice.filter { it.type == TransactionType.INCOME }.sumOf { it.amountMinor },
                expenseMinor = inSlice.filter { it.type == TransactionType.EXPENSE }.sumOf { it.amountMinor },
            )
        }

        return FlowReport(
            period = period,
            transactions = visible,
            incomeMinor = incomeTotal,
            expenseMinor = expenseTotal,
            expenseRows = expenseRows,
            incomeRows = incomeRows,
            accountRows = accountRows,
            sliceUnit = unit,
            slices = slices,
            graph = SankeyGraphBuilder.build(visible, accounts, allCategories),
        )
    }

    /** The label an income record is grouped under, the same one the flow diagram uses. */
    fun incomeName(tx: Transaction, categoryById: Map<String, Category>): String =
        tx.incomeSource?.takeIf { it.isNotBlank() } ?: tx.categoryId?.let { categoryById[it]?.name } ?: DomainText.otherIncome

    private fun slicesOf(period: Period, unit: SliceUnit): List<Pair<LocalDate, LocalDate>> {
        val result = ArrayList<Pair<LocalDate, LocalDate>>()
        var start = period.start
        while (!start.isAfter(period.endInclusive)) {
            val natural = when (unit) {
                SliceUnit.DAY -> start
                SliceUnit.WEEK -> start.with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY))
                SliceUnit.MONTH -> start.with(TemporalAdjusters.lastDayOfMonth())
            }
            val end = if (natural.isAfter(period.endInclusive)) period.endInclusive else natural
            result.add(start to end)
            start = end.plusDays(1)
        }
        return result
    }

    private fun share(part: Long, total: Long): Double = if (total > 0) part.toDouble() / total else 0.0

    private const val IMPULSE_KEY = "\u0000impulse"
    private const val UNCATEGORIZED_KEY = "\u0000none"
}

class ObserveFlowReportUseCase @Inject constructor(
    private val transactions: TransactionRepository,
    private val accounts: AccountRepository,
    private val categories: CategoryRepository,
    private val time: TimeProvider,
) {
    operator fun invoke(period: Period, accountIds: Set<String>): Flow<FlowReport> {
        val from = time.startOfDayMillis(period.start)
        val to = time.startOfDayMillis(period.endExclusive)
        return combine(transactions.observeBetween(from, to), accounts.observeAll(), categories.observeAll()) { tx, acc, cat ->
            FlowReportCalculator.calculate(period, tx, acc, cat, accountIds, time.zone())
        }
    }
}
