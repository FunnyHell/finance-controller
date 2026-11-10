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
import com.financecontroller.core.domain.model.Student
import com.financecontroller.core.domain.model.Transaction
import com.financecontroller.core.domain.model.TransactionType
import com.financecontroller.core.domain.repository.AccountRepository
import com.financecontroller.core.domain.repository.IncomeScheduleRepository
import com.financecontroller.core.domain.repository.ObligationRepository
import com.financecontroller.core.domain.repository.SettingsRepository
import com.financecontroller.core.domain.repository.StudentRepository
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
        students: List<Student>,
        todayTransactions: List<Transaction>,
        settings: AppSettings,
    ): FinanceSnapshot {
        val liquidIds = accounts.filter { it.isLiquid }.map { it.id }.toSet()
        val liquid = accounts.filter { it.isLiquid }.sumOf { it.balanceMinor }
        val spentToday = todayTransactions
            .filter { it.type == TransactionType.EXPENSE && it.obligationId == null && it.accountId in liquidIds }
            .sumOf { it.amountMinor }
        val nextIncome = Schedule.nextIncomeDate(today, incomes, students)
        val safe = SafeToSpendCalculator.calculate(today, liquid, obligations, nextIncome, spentToday)
        val runway = RunwayEngine.project(today, liquid, obligations, incomes, students, settings.safetyBufferMinor)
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
    private val incomes: IncomeScheduleRepository,
    private val students: StudentRepository,
    private val transactions: TransactionRepository,
    private val settings: SettingsRepository,
    private val time: TimeProvider,
) {
    private data class Plan(
        val obligations: List<Obligation>,
        val incomes: List<IncomeSchedule>,
        val students: List<Student>,
        val settings: AppSettings,
    )

    @OptIn(ExperimentalCoroutinesApi::class)
    operator fun invoke(): Flow<FinanceSnapshot> = time.days().flatMapLatest { today ->
        val dayStart = time.startOfDayMillis(today)
        val dayEnd = time.startOfDayMillis(today.plusDays(1))
        val plan = combine(obligations.observeAll(), incomes.observeAll(), students.observeAll(), settings.settings) { o, i, s, st ->
            Plan(o, i, s, st)
        }
        combine(accounts.observeAll(), transactions.observeBetween(dayStart, dayEnd), plan) { accountList, todayTx, p ->
            SnapshotCalculator.calculate(today, accountList, p.obligations, p.incomes, p.students, todayTx, p.settings)
        }
    }

    suspend fun current(): FinanceSnapshot = invoke().first()
}
