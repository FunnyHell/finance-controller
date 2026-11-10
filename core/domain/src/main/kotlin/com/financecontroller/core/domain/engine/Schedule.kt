package com.financecontroller.core.domain.engine

import com.financecontroller.core.domain.model.IncomeSchedule
import com.financecontroller.core.domain.model.Obligation
import com.financecontroller.core.domain.model.Recurrence
import com.financecontroller.core.domain.model.Student
import java.time.LocalDate
import kotlin.math.ceil

object Schedule {

    fun advance(date: LocalDate, recurrence: Recurrence): LocalDate = when (recurrence) {
        Recurrence.NONE -> date
        Recurrence.WEEKLY -> date.plusWeeks(1)
        Recurrence.MONTHLY -> date.plusMonths(1)
    }

    /**
     * Dates within [from, toExclusive) on which a schedule starting at [first] falls due.
     * An overdue first occurrence is clamped to [from]: it still has to be covered.
     */
    fun occurrences(first: LocalDate, recurrence: Recurrence, from: LocalDate, toExclusive: LocalDate): List<LocalDate> {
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
                else -> first.plusMonths(step)
            }
        }
        return result
    }

    fun obligationOccurrences(obligation: Obligation, from: LocalDate, toExclusive: LocalDate): List<LocalDate> {
        if (obligation.recurrence == Recurrence.NONE && obligation.isPaid) return emptyList()
        return occurrences(LocalDate.ofEpochDay(obligation.dueEpochDay), obligation.recurrence, from, toExclusive)
    }

    fun incomeOccurrences(schedule: IncomeSchedule, from: LocalDate, toExclusive: LocalDate): List<LocalDate> =
        occurrences(LocalDate.ofEpochDay(schedule.nextEpochDay), schedule.recurrence, from, toExclusive)

    /**
     * Expected renewal deposit date for a student whose package is about to run out
     * (one lesson left or none). Null while the package still has lessons to spare.
     */
    fun anticipatedRenewal(student: Student, today: LocalDate): LocalDate? {
        if (student.lessonsRemaining > 1 || student.packagePriceMinor <= 0) return null
        val perWeek = student.lessonsPerWeek.coerceAtLeast(1)
        val daysUntilExhausted = ceil(student.lessonsRemaining.coerceAtLeast(0) * 7.0 / perWeek).toLong()
        return today.plusDays(daysUntilExhausted)
    }

    /** Earliest expected income strictly after [today], looking [horizonDays] ahead. */
    fun nextIncomeDate(
        today: LocalDate,
        incomes: List<IncomeSchedule>,
        students: List<Student>,
        horizonDays: Long = 62,
    ): LocalDate? {
        val from = today.plusDays(1)
        val to = today.plusDays(horizonDays)
        val scheduled = incomes.flatMap { incomeOccurrences(it, from, to) }.filter { it.isAfter(today) }
        val renewals = students.mapNotNull { anticipatedRenewal(it, today) }.filter { it.isAfter(today) && it.isBefore(to) }
        return (scheduled + renewals).minOrNull()
    }
}
