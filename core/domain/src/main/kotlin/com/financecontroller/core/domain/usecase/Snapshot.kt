package com.financecontroller.core.domain.usecase

import com.financecontroller.core.domain.engine.RunwayEngine
import com.financecontroller.core.domain.engine.RunwayProjection
import com.financecontroller.core.domain.engine.SafeToSpendCalculator
import com.financecontroller.core.domain.engine.SafeToSpendResult
import com.financecontroller.core.domain.engine.Schedule
import com.financecontroller.core.domain.model.Account
import com.financecontroller.core.domain.model.AppSettings
import com.financecontroller.core.domain.model.Bucket
import com.financecontroller.core.domain.model.IncomeSchedule
import com.financecontroller.core.domain.model.Obligation
import com.financecontroller.core.domain.model.Transaction
import com.financecontroller.core.domain.model.TransactionType
import com.financecontroller.core.domain.repository.AccountRepository
import com.financecontroller.core.domain.repository.IncomeScheduleRepository
import com.financecontroller.core.domain.repository.LoanRepository
import com.financecontroller.core.domain.repository.ObligationRepository
import com.financecontroller.core.domain.repository.SettingsRepository
import com.financecontroller.core.domain.repository.TransactionRepository
import com.financecontroller.core.domain.util.TimeProvider
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest

data class AgendaItem(
    val obligationId: String,
    val name: String,
    val amountMinor: Long,
    val date: LocalDate,
    val daysLeft: Int,
    val bucket: Bucket,
    val overdue: Boolean,
)

data class FinanceSnapshot(
    val today: LocalDate,
    val accounts: List<Account>,
    val liquidBalanceMinor: Long,
    val safeToSpend: SafeToSpendResult,
    val runway: RunwayProjection,
    val agenda: List<AgendaItem>,
    val settings: AppSettings,
) {
    companion object {
        val EMPTY = FinanceSnapshot(
            today = LocalDate.MIN,
            accounts = emptyList(),
            liquidBalanceMinor = 0,
            safeToSpend = SafeToSpendResult.EMPTY,
            runway = RunwayProjection.EMPTY,
            agenda = emptyList(),
            settings = AppSettings(),
        )
    }
}

object SnapshotCalculator {

    const val AGENDA_DAYS = 30L

    fun calculate(
        today: LocalDate,
        accounts: List<Account>,
        obligations: List<Obligation>,
        incomes: List<IncomeSchedule>,
        todayTransactions: List<Transaction>,
        settings: AppSettings,
    ): FinanceSnapshot {
        // Own money: cards and cash, plus any overpayment sitting on a credit card.
        val liquid = accounts.filter { it.isLiquid }.sumOf { it.balanceMinor } +
            accounts.filter { it.isCredit }.sumOf { it.balanceMinor.coerceAtLeast(0) }
        // Credit card debt has to be paid back from that money, so it is reserved like a bill.
        val creditDebt = CreditCards.totalDebt(accounts)
        val spendingIds = accounts.filter { it.isLiquid || it.isCredit }.map { it.id }.toSet()
        // A purchase on credit uses up today's allowance as well; transfers and repayments do not.
        val spentToday = todayTransactions
            .filter { it.type == TransactionType.EXPENSE && it.obligationId == null && it.accountId in spendingIds }
            .sumOf { it.amountMinor }
        val nextIncome = Schedule.nextIncomeDate(today, incomes)
        val safe = SafeToSpendCalculator.calculate(today, liquid, obligations, nextIncome, spentToday, creditDebt)
        val runway = RunwayEngine.project(today, liquid - creditDebt, obligations, incomes, settings.safetyBufferMinor)
        val agendaEnd = today.plusDays(AGENDA_DAYS)
        val agenda = obligations.flatMap { obligation ->
            val firstDue = LocalDate.ofEpochDay(obligation.dueEpochDay)
            Schedule.obligationOccurrences(obligation, today, agendaEnd).take(1).map { date ->
                val overdue = firstDue.isBefore(today)
                AgendaItem(
                    obligationId = obligation.id,
                    name = obligation.name,
                    amountMinor = obligation.amountMinor,
                    date = if (overdue) firstDue else date,
                    daysLeft = ChronoUnit.DAYS.between(today, if (overdue) firstDue else date).toInt(),
                    bucket = obligation.bucket,
                    overdue = overdue,
                )
            }
        }.sortedBy { it.date }
        return FinanceSnapshot(today, accounts, liquid, safe, runway, agenda, settings)
    }
}

class ObserveFinanceSnapshotUseCase @Inject constructor(
    private val accounts: AccountRepository,
    private val obligations: ObligationRepository,
    private val loans: LoanRepository,
    private val incomes: IncomeScheduleRepository,
    private val transactions: TransactionRepository,
    private val settings: SettingsRepository,
    private val time: TimeProvider,
) {
    private data class Plan(
        val obligations: List<Obligation>,
        val incomes: List<IncomeSchedule>,
        val settings: AppSettings,
    )

    @OptIn(ExperimentalCoroutinesApi::class)
    operator fun invoke(): Flow<FinanceSnapshot> = time.days().flatMapLatest { today ->
        val dayStart = time.startOfDayMillis(today)
        val dayEnd = time.startOfDayMillis(today.plusDays(1))
        // Loans I have to pay back by a date count like one-off bills.
        val bills = combine(obligations.observeAll(), loans.observeAll()) { o, l -> o + Loans.asObligations(l) }
        val plan = combine(bills, incomes.observeAll(), settings.settings) { o, i, st ->
            Plan(o, i, st)
        }
        combine(accounts.observeAll(), transactions.observeBetween(dayStart, dayEnd), plan) { accountList, todayTx, p ->
            SnapshotCalculator.calculate(today, accountList, p.obligations, p.incomes, todayTx, p.settings)
        }
    }

    suspend fun current(): FinanceSnapshot = invoke().first()
}
