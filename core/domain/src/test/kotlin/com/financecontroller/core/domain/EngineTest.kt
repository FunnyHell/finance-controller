package com.financecontroller.core.domain

import com.financecontroller.core.domain.engine.DebtSimulator
import com.financecontroller.core.domain.engine.DebtStrategy
import com.financecontroller.core.domain.engine.RunwayEngine
import com.financecontroller.core.domain.engine.RunwayEventKind
import com.financecontroller.core.domain.engine.SafeToSpendCalculator
import com.financecontroller.core.domain.engine.Schedule
import com.financecontroller.core.domain.model.Bucket
import com.financecontroller.core.domain.model.Debt
import com.financecontroller.core.domain.model.IncomeSchedule
import com.financecontroller.core.domain.model.Obligation
import com.financecontroller.core.domain.model.Recurrence
import com.financecontroller.core.domain.util.ExpressionEvaluator
import com.financecontroller.core.domain.util.Money
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EngineTest {

    private val today: LocalDate = LocalDate.of(2026, 11, 10)

    private fun bill(name: String, amount: Long, inDays: Long, recurrence: Recurrence = Recurrence.NONE) = Obligation(
        id = name,
        name = name,
        amountMinor = amount,
        bucket = Bucket.FIXED,
        dueEpochDay = today.plusDays(inDays).toEpochDay(),
        recurrence = recurrence,
    )

    @Test
    fun safeToSpendReservesBillsDueBeforeIncome() {
        val result = SafeToSpendCalculator.calculate(
            today = today,
            liquidBalanceMinor = 100_000,
            obligations = listOf(bill("rent", 40_000, 3), bill("later", 30_000, 20)),
            nextIncomeDate = today.plusDays(10),
            discretionarySpentTodayMinor = 0,
        )
        assertEquals(40_000, result.committedMinor)
        assertEquals(10, result.daysUntilIncome)
        assertEquals(6_000, result.dailyAllowanceMinor)
        assertEquals(6_000, result.remainingTodayMinor)
    }

    @Test
    fun overspendingLowersFollowingDays() {
        // Start of day: balance 100 000, nothing committed, 10 days → 10 000 a day. 25 000 already spent.
        val result = SafeToSpendCalculator.calculate(today, 75_000, emptyList(), today.plusDays(10), 25_000)
        assertEquals(10_000, result.dailyAllowanceMinor)
        assertEquals(-15_000, result.remainingTodayMinor)
        assertEquals(75_000 / 9, result.nextDaysAllowanceMinor)
    }

    @Test
    fun underspendingRollsOver() {
        val dayOne = SafeToSpendCalculator.calculate(today, 100_000, emptyList(), today.plusDays(10), 0)
        // Only 4 000 of 10 000 was spent, so the next day starts from a higher balance.
        val dayTwo = SafeToSpendCalculator.calculate(today.plusDays(1), 96_000, emptyList(), today.plusDays(10), 0)
        assertTrue(dayTwo.dailyAllowanceMinor > dayOne.dailyAllowanceMinor)
    }

    @Test
    fun recurringOccurrencesAreExpanded() {
        val weekly = Schedule.occurrences(today, Recurrence.WEEKLY, today, today.plusDays(22))
        assertEquals(4, weekly.size)
        val overdue = Schedule.occurrences(today.minusDays(3), Recurrence.NONE, today, today.plusDays(5))
        assertEquals(listOf(today), overdue)
    }

    @Test
    fun runwayFlagsCashGapAndRecovers() {
        val projection = RunwayEngine.project(
            today = today,
            startBalanceMinor = 500_000,
            obligations = listOf(bill("rent", 900_000, 3)),
            incomes = listOf(IncomeSchedule("i1", "Salary", 1_000_000, null, today.plusDays(15).toEpochDay(), Recurrence.MONTHLY)),
            safetyBufferMinor = 100_000,
        )
        assertEquals(30, projection.days.size)
        assertEquals(today.plusDays(3), projection.firstGapDate)
        val payday = projection.days.first { day -> day.events.any { it.kind == RunwayEventKind.INCOME } }
        assertEquals(today.plusDays(15), payday.date)
        assertEquals(500_000 - 900_000 + 1_000_000, payday.balanceMinor)
        assertFalse(projection.days.last().isGap)
    }

    @Test
    fun pastIncomeDateRollsForwardWithoutPhantomDeposits() {
        val salary = IncomeSchedule("i1", "Salary", 1_000_000, null, today.minusMonths(2).plusDays(3).toEpochDay(), Recurrence.MONTHLY)
        val expected = today.minusMonths(2).plusDays(3).plusMonths(2)
        assertEquals(expected, Schedule.nextIncomeDate(today, listOf(salary)))
        assertEquals(expected, Schedule.nextIncomeOccurrence(salary, today))
        val projection = RunwayEngine.project(today, 500_000, emptyList(), listOf(salary), 0)
        assertEquals(1, projection.days.sumOf { day -> day.events.count { it.kind == RunwayEventKind.INCOME } })
        assertEquals(500_000L, projection.days.first().balanceMinor)

        val oneOff = salary.copy(recurrence = Recurrence.NONE)
        assertNull(Schedule.nextIncomeOccurrence(oneOff, today))
    }

    @Test
    fun monthlyBillReturnsToItsDayAfterShortMonths() {
        val jan31 = LocalDate.of(2027, 1, 31)
        val feb = Schedule.advance(jan31, Recurrence.MONTHLY, 31)
        assertEquals(LocalDate.of(2027, 2, 28), feb)
        assertEquals(LocalDate.of(2027, 3, 31), Schedule.advance(feb, Recurrence.MONTHLY, 31))
        assertEquals(LocalDate.of(2027, 4, 30), Schedule.advance(LocalDate.of(2027, 3, 31), Recurrence.MONTHLY, 31))
        assertEquals(LocalDate.of(2028, 2, 29), Schedule.advance(LocalDate.of(2028, 1, 30), Recurrence.MONTHLY, 30))

        // Paid in February, the bill is due on the 28th; the forecast still lands on the 31st afterwards.
        val bill = bill("rent", 100_000, 0, Recurrence.MONTHLY).copy(dueEpochDay = feb.toEpochDay(), dayOfMonth = 31)
        val dates = Schedule.obligationOccurrences(bill, feb, LocalDate.of(2027, 6, 1))
        assertEquals(
            listOf(LocalDate.of(2027, 2, 28), LocalDate.of(2027, 3, 31), LocalDate.of(2027, 4, 30), LocalDate.of(2027, 5, 31)),
            dates,
        )
        // Without a stored day the date of the bill is used, as before.
        assertEquals(LocalDate.of(2027, 3, 28), Schedule.advance(feb, Recurrence.MONTHLY))
    }

    @Test
    fun extraPaymentShortensPayoff() {
        val debts = listOf(
            Debt("a", "Card", 20_000_000, 2_400, 600_000),
            Debt("b", "Loan", 50_000_000, 1_200, 1_200_000),
        )
        val result = DebtSimulator.whatIf(debts, DebtStrategy.AVALANCHE, 1_000_000)
        assertTrue(result.baseline.feasible)
        assertTrue(result.withExtra.months < result.baseline.months)
        assertTrue(result.interestSavedMinor > 0)
        assertEquals("a", result.withExtra.payoffOrder.first())
        val snowball = DebtSimulator.simulate(debts, DebtStrategy.SNOWBALL, 1_000_000)
        assertTrue(snowball.totalInterestMinor >= result.withExtra.totalInterestMinor)
    }

    @Test
    fun paymentsBelowInterestAreInfeasible() {
        val result = DebtSimulator.simulate(listOf(Debt("a", "Card", 10_000_000, 6_000, 1_000)), DebtStrategy.AVALANCHE, 0)
        assertFalse(result.feasible)
        assertTrue(result.months <= DebtSimulator.MAX_MONTHS)
    }

    @Test
    fun expressionsFollowPrecedence() {
        assertEquals(19_100L, ExpressionEvaluator.evaluateToMinor("120+35.5*2"))
        assertEquals(4_550L, ExpressionEvaluator.evaluateToMinor("50-4,5"))
        assertNull(ExpressionEvaluator.evaluateToMinor("12+"))
        assertNull(ExpressionEvaluator.evaluateToMinor(""))
    }

    @Test
    fun moneyFormatting() {
        assertEquals("12 345.60 ₽", Money.format(1_234_560, "₽"))
        assertEquals("−5", Money.format(-500))
        assertEquals("-12.05", Money.plain(-1_205))
    }
}
