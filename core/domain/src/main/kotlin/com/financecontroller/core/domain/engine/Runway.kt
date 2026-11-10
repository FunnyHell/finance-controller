package com.financecontroller.core.domain.engine

import com.financecontroller.core.domain.model.IncomeSchedule
import com.financecontroller.core.domain.model.Obligation
import com.financecontroller.core.domain.model.Student
import java.time.LocalDate

enum class RunwayEventKind { INCOME, OBLIGATION, ANTICIPATED_RENEWAL }

data class RunwayEvent(val label: String, val amountMinor: Long, val kind: RunwayEventKind, val refId: String)

data class RunwayDay(
    val date: LocalDate,
    val incomeMinor: Long,
    val committedMinor: Long,
    val balanceMinor: Long,
    val isGap: Boolean,
    val events: List<RunwayEvent>,
)

data class RunwayProjection(
    val days: List<RunwayDay>,
    val firstGapDate: LocalDate?,
    val minBalanceMinor: Long,
    val safetyBufferMinor: Long,
) {
    val hasGap: Boolean get() = firstGapDate != null

    companion object {
        val EMPTY = RunwayProjection(emptyList(), null, 0, 0)
    }
}

/**
 * Daily liquidity simulation: B(d) = B(d−1) + Income(d) − Committed(d).
 * A day is a cash gap when the projected balance drops under the safety buffer.
 */
object RunwayEngine {

    const val DEFAULT_HORIZON_DAYS = 30

    fun project(
        today: LocalDate,
        startBalanceMinor: Long,
        obligations: List<Obligation>,
        incomes: List<IncomeSchedule>,
        students: List<Student>,
        safetyBufferMinor: Long,
        horizonDays: Int = DEFAULT_HORIZON_DAYS,
    ): RunwayProjection {
        val end = today.plusDays(horizonDays.toLong())
        val events = HashMap<LocalDate, MutableList<RunwayEvent>>()
        fun add(date: LocalDate, event: RunwayEvent) {
            events.getOrPut(date) { ArrayList() }.add(event)
        }
        obligations.forEach { obligation ->
            Schedule.obligationOccurrences(obligation, today, end).forEach { date ->
                add(date, RunwayEvent(obligation.name, -obligation.amountMinor, RunwayEventKind.OBLIGATION, obligation.id))
            }
        }
        incomes.forEach { income ->
            Schedule.incomeOccurrences(income, today, end).forEach { date ->
                add(date, RunwayEvent(income.name, income.amountMinor, RunwayEventKind.INCOME, income.id))
            }
        }
        students.forEach { student ->
            val renewal = Schedule.anticipatedRenewal(student, today)
            if (renewal != null && renewal.isBefore(end)) {
                add(
                    renewal,
                    RunwayEvent("${student.name}: package renewal", student.packagePriceMinor, RunwayEventKind.ANTICIPATED_RENEWAL, student.id),
                )
            }
        }

        val days = ArrayList<RunwayDay>(horizonDays)
        var balance = startBalanceMinor
        var firstGap: LocalDate? = null
        var minBalance = Long.MAX_VALUE
        for (offset in 0 until horizonDays) {
            val date = today.plusDays(offset.toLong())
            val dayEvents = events[date].orEmpty()
            val income = dayEvents.filter { it.amountMinor > 0 }.sumOf { it.amountMinor }
            val committed = dayEvents.filter { it.amountMinor < 0 }.sumOf { -it.amountMinor }
            balance = balance + income - committed
            val gap = balance < safetyBufferMinor
            if (gap && firstGap == null) firstGap = date
            if (balance < minBalance) minBalance = balance
            days.add(RunwayDay(date, income, committed, balance, gap, dayEvents))
        }
        return RunwayProjection(days, firstGap, if (days.isEmpty()) startBalanceMinor else minBalance, safetyBufferMinor)
    }
}
