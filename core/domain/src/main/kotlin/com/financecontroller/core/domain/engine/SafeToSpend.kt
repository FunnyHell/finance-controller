package com.financecontroller.core.domain.engine

import com.financecontroller.core.domain.model.Obligation
import java.time.LocalDate
import java.time.temporal.ChronoUnit

data class SafeToSpendResult(
    val liquidBalanceMinor: Long,
    val committedMinor: Long,
    val nextIncomeDate: LocalDate,
    val daysUntilIncome: Int,
    /** Allowance the day started with: what could be spent today without touching future days. */
    val dailyAllowanceMinor: Long,
    val spentTodayMinor: Long,
    /** What is left of today's allowance; negative once today is overspent. */
    val remainingTodayMinor: Long,
    /** Allowance for each remaining day if nothing else is spent today. */
    val nextDaysAllowanceMinor: Long,
) {
    companion object {
        val EMPTY = SafeToSpendResult(0, 0, LocalDate.MIN, 1, 0, 0, 0, 0)
    }
}

/**
 * SafeDaily = (liquid balance − fixed obligations committed until the next income) / days until the next income.
 *
 * The allowance is always derived from the live balance, which gives the rollover for free:
 * money not spent today stays in the balance and lifts the following days, while overspending
 * lowers them at once and never eats into the amount reserved for scheduled bills.
 */
object SafeToSpendCalculator {

    const val DEFAULT_HORIZON_DAYS = 30L

    fun calculate(
        today: LocalDate,
        liquidBalanceMinor: Long,
        obligations: List<Obligation>,
        nextIncomeDate: LocalDate?,
        discretionarySpentTodayMinor: Long,
        /** Reserved on top of the bills, such as credit card debt. */
        extraCommittedMinor: Long = 0,
    ): SafeToSpendResult {
        val incomeDate = nextIncomeDate?.takeIf { it.isAfter(today) } ?: today.plusDays(DEFAULT_HORIZON_DAYS)
        val days = ChronoUnit.DAYS.between(today, incomeDate).toInt().coerceAtLeast(1)
        val committed = obligations.sumOf { obligation ->
            Schedule.obligationOccurrences(obligation, today, incomeDate).size * obligation.amountMinor
        } + extraCommittedMinor.coerceAtLeast(0)
        val freeNow = liquidBalanceMinor - committed
        val startOfDayAllowance = Math.floorDiv(freeNow + discretionarySpentTodayMinor, days.toLong())
        val remainingToday = startOfDayAllowance - discretionarySpentTodayMinor
        val nextDays = if (days > 1) Math.floorDiv(freeNow, (days - 1).toLong()) else freeNow
        return SafeToSpendResult(
            liquidBalanceMinor = liquidBalanceMinor,
            committedMinor = committed,
            nextIncomeDate = incomeDate,
            daysUntilIncome = days,
            dailyAllowanceMinor = startOfDayAllowance,
            spentTodayMinor = discretionarySpentTodayMinor,
            remainingTodayMinor = remainingToday,
            nextDaysAllowanceMinor = nextDays,
        )
    }
}
