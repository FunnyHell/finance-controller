package com.financecontroller.core.domain.engine

import com.financecontroller.core.domain.model.IncomeSchedule
import com.financecontroller.core.domain.model.Obligation
import com.financecontroller.core.domain.model.Recurrence
import java.time.LocalDate

object Schedule {

    /** The next due date after [date]; a monthly schedule keeps to [dayOfMonth] (or the day of [date]). */
    fun advance(date: LocalDate, recurrence: Recurrence, dayOfMonth: Int? = null): LocalDate = when (recurrence) {
        Recurrence.NONE -> date
        Recurrence.WEEKLY -> date.plusWeeks(1)
        Recurrence.MONTHLY -> onDay(date.plusMonths(1), dayOfMonth ?: date.dayOfMonth)
    }

    /** [day] of the month of [date], or the last day when the month is shorter. */
    fun onDay(date: LocalDate, day: Int): LocalDate = date.withDayOfMonth(day.coerceIn(1, date.lengthOfMonth()))

    /**
     * Dates within [from, toExclusive) on which a schedule starting at [first] falls due.
     * An overdue first occurrence is clamped to [from]: it still has to be covered.
     */
    fun occurrences(
        first: LocalDate,
        recurrence: Recurrence,
        from: LocalDate,
        toExclusive: LocalDate,
        dayOfMonth: Int? = null,
    ): List<LocalDate> {
        val day = dayOfMonth ?: first.dayOfMonth
        if (!toExclusive.isAfter(from)) return emptyList()
        val result = ArrayList<LocalDate>()
        if (recurrence == Recurrence.NONE) {
            if (first.isBefore(toExclusive)) result.add(if (first.isBefore(from)) from else first)
            return result
        }
        var step = 0L
        var date = first
        while (date.isBefore(toExclusive)) {
            result.add(if (date.isBefore(from)) from else date)
            step++
            date = when (recurrence) {
                Recurrence.WEEKLY -> first.plusWeeks(step)
                else -> onDay(first.plusMonths(step), day)
            }
        }
        return result
    }

    fun obligationOccurrences(obligation: Obligation, from: LocalDate, toExclusive: LocalDate): List<LocalDate> {
        if (obligation.recurrence == Recurrence.NONE && obligation.isPaid) return emptyList()
        return occurrences(LocalDate.ofEpochDay(obligation.dueEpochDay), obligation.recurrence, from, toExclusive, obligation.dayOfMonth)
    }

    /**
     * Expected income dates within [from, toExclusive). Unlike bills, a past date is not carried
     * forward: income that was due earlier has either arrived (and is in the balance) or not,
     * so it must never be projected again.
     */
    fun incomeOccurrences(schedule: IncomeSchedule, from: LocalDate, toExclusive: LocalDate): List<LocalDate> {
        if (!toExclusive.isAfter(from)) return emptyList()
        val first = LocalDate.ofEpochDay(schedule.nextEpochDay)
        if (schedule.recurrence == Recurrence.NONE) {
            return if (!first.isBefore(from) && first.isBefore(toExclusive)) listOf(first) else emptyList()
        }
        val result = ArrayList<LocalDate>()
        var step = 0L
        var date = first
        while (date.isBefore(toExclusive)) {
            if (!date.isBefore(from)) result.add(date)
            step++
            date = when (schedule.recurrence) {
                Recurrence.WEEKLY -> first.plusWeeks(step)
                else -> first.plusMonths(step)
            }
        }
        return result
    }

    /** The next expected date of [schedule] on or after [today], or null for a one-off income in the past. */
    fun nextIncomeOccurrence(schedule: IncomeSchedule, today: LocalDate): LocalDate? =
        incomeOccurrences(schedule, today, today.plusYears(2)).firstOrNull()

    /** Earliest expected income strictly after [today], looking [horizonDays] ahead. */
    fun nextIncomeDate(
        today: LocalDate,
        incomes: List<IncomeSchedule>,
        horizonDays: Long = 62,
    ): LocalDate? {
        val from = today.plusDays(1)
        val to = today.plusDays(horizonDays)
        return incomes.flatMap { incomeOccurrences(it, from, to) }.filter { it.isAfter(today) }.minOrNull()
    }
}
