package com.financecontroller.core.domain

import com.financecontroller.core.domain.model.Account
import com.financecontroller.core.domain.model.AccountType
import com.financecontroller.core.domain.model.Bucket
import com.financecontroller.core.domain.model.Category
import com.financecontroller.core.domain.model.Transaction
import com.financecontroller.core.domain.model.TransactionType
import com.financecontroller.core.domain.usecase.FlowReportCalculator
import com.financecontroller.core.domain.usecase.Period
import com.financecontroller.core.domain.usecase.PeriodKind
import com.financecontroller.core.domain.usecase.SliceUnit
import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FlowReportTest {

    private val zone = ZoneOffset.UTC
    private val card = Account("card", "Card", AccountType.CARD, 0)
    private val cash = Account("cash", "Cash", AccountType.CASH, 0)
    private val food = Category("food", "Food", Bucket.VARIABLE, 0xFF00FF00, 0)
    private val salary = Category("salary", "Salary", Bucket.INCOME, 0xFF0000FF, 1)

    private fun tx(id: String, type: TransactionType, amount: Long, account: String, date: LocalDate, category: String? = null, impulse: Boolean = false) =
        Transaction(id, type, amount, account, category, timestamp = date.atStartOfDay(zone).toInstant().toEpochMilli(), isImpulse = impulse)

    @Test
    fun periodsCoverWholeCalendarUnits() {
        val day = LocalDate.of(2026, 11, 28) // Saturday
        assertEquals(Period(PeriodKind.WEEK, LocalDate.of(2026, 11, 23), LocalDate.of(2026, 11, 29)), Period.of(PeriodKind.WEEK, day))
        assertEquals(LocalDate.of(2026, 10, 1), Period.of(PeriodKind.QUARTER, day).start)
        assertEquals(LocalDate.of(2026, 12, 31), Period.of(PeriodKind.QUARTER, day).endInclusive)
        assertEquals(LocalDate.of(2027, 1, 1), Period.of(PeriodKind.QUARTER, day).shift(1).start)
        assertEquals(LocalDate.of(2026, 2, 28), Period.of(PeriodKind.MONTH, LocalDate.of(2026, 3, 31)).shift(-1).endInclusive)
        val custom = Period.custom(LocalDate.of(2026, 11, 10), LocalDate.of(2026, 11, 1))
        assertEquals(10, custom.days)
        assertEquals(LocalDate.of(2026, 11, 11), custom.shift(1).start)
    }

    @Test
    fun accountFilterLimitsEveryView() {
        val period = Period.of(PeriodKind.MONTH, LocalDate.of(2026, 11, 1))
        val records = listOf(
            tx("1", TransactionType.EXPENSE, 300, "card", LocalDate.of(2026, 11, 2), "food"),
            tx("2", TransactionType.EXPENSE, 100, "cash", LocalDate.of(2026, 11, 2), "food"),
            tx("3", TransactionType.EXPENSE, 100, "card", LocalDate.of(2026, 11, 5), impulse = true),
            tx("4", TransactionType.INCOME, 1_000, "card", LocalDate.of(2026, 11, 3), "salary"),
        )
        val all = FlowReportCalculator.calculate(period, records, listOf(card, cash), listOf(food, salary), emptySet(), zone)
        assertEquals(500, all.expenseMinor)
        assertEquals(1_000, all.incomeMinor)
        assertEquals(listOf("Food", "Impulse"), all.expenseRows.map { it.name })
        assertEquals(0.8, all.expenseRows.first().share, 1e-9)
        assertEquals(2, all.accountRows.size)

        val cardOnly = FlowReportCalculator.calculate(period, records, listOf(card, cash), listOf(food, salary), setOf("card"), zone)
        assertEquals(400, cardOnly.expenseMinor)
        assertEquals(listOf("card"), cardOnly.accountRows.map { it.accountId })
        assertTrue(cardOnly.graph.nodes.none { it.id == "acc:cash" })
        assertEquals(listOf("Salary"), cardOnly.incomeRows.map { it.name })

        assertEquals(SliceUnit.DAY, all.sliceUnit)
        assertEquals(30, all.slices.size)
        assertEquals(400, all.slices[1].expenseMinor)
    }

    @Test
    fun longPeriodsAreSlicedByMonth() {
        val year = Period.of(PeriodKind.YEAR, LocalDate.of(2026, 6, 1))
        val report = FlowReportCalculator.calculate(year, emptyList(), emptyList(), emptyList(), emptySet(), zone)
        assertEquals(SliceUnit.MONTH, report.sliceUnit)
        assertEquals(12, report.slices.size)
        val quarter = FlowReportCalculator.calculate(Period.of(PeriodKind.QUARTER, LocalDate.of(2026, 11, 1)), emptyList(), emptyList(), emptyList(), emptySet(), zone)
        assertEquals(SliceUnit.WEEK, quarter.sliceUnit)
        assertEquals(LocalDate.of(2026, 10, 4), quarter.slices.first().endInclusive)
    }
}
