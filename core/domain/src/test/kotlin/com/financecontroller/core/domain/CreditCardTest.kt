package com.financecontroller.core.domain

import com.financecontroller.core.domain.model.Account
import com.financecontroller.core.domain.model.AccountType
import com.financecontroller.core.domain.model.AppSettings
import com.financecontroller.core.domain.model.Bucket
import com.financecontroller.core.domain.model.Category
import com.financecontroller.core.domain.model.Transaction
import com.financecontroller.core.domain.model.TransactionType
import com.financecontroller.core.domain.usecase.CreditCards
import com.financecontroller.core.domain.usecase.FlowReportCalculator
import com.financecontroller.core.domain.usecase.Period
import com.financecontroller.core.domain.usecase.PeriodKind
import com.financecontroller.core.domain.usecase.SnapshotCalculator
import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Test

class CreditCardTest {

    private val zone = ZoneOffset.UTC
    private val today = LocalDate.of(2026, 12, 8)
    private val food = Category("food", "Food", Bucket.VARIABLE, 0xFF00FF00, 0)

    private fun tx(id: String, type: TransactionType, amount: Long, account: String, to: String? = null, category: String? = null) =
        Transaction(id, type, amount, account, category, timestamp = today.atStartOfDay(zone).toInstant().toEpochMilli(), transferAccountId = to)

    @Test
    fun creditCardShowsAvailableAndDebt() {
        val card = Account("cc", "Credit", AccountType.CREDIT, 0, balanceMinor = -30_000, creditLimitMinor = 100_000)
        assertEquals(70_000, card.availableMinor)
        assertEquals(30_000, card.debtMinor)
        assertEquals(0, card.copy(balanceMinor = 5_000).debtMinor)
    }

    @Test
    fun purchaseOnCreditIsBorrowingAndRepaymentIsSpending() {
        val debit = Account("debit", "Debit", AccountType.CARD, 0)
        val cash = Account("cash", "Cash", AccountType.CASH, 0)
        val credit = Account("cc", "Credit", AccountType.CREDIT, 0, creditLimitMinor = 100_000)
        val accounts = listOf(debit, cash, credit)
        val records = listOf(
            tx("buy", TransactionType.EXPENSE, 30_000, "cc", category = "food"),
            tx("pay", TransactionType.TRANSFER, 20_000, "debit", to = "cc"),
            tx("move", TransactionType.TRANSFER, 5_000, "debit", to = "cash"),
            tx("lunch", TransactionType.EXPENSE, 1_000, "debit", category = "food"),
        )
        val counted = CreditCards.forStatistics(records, accounts)
        assertEquals(listOf("pay", "lunch"), counted.map { it.id })
        assertEquals(CreditCards.REPAYMENT_CATEGORY_ID, counted.first().categoryId)

        val report = FlowReportCalculator.calculate(Period.of(PeriodKind.MONTH, today), records, accounts, listOf(food), emptySet(), zone)
        assertEquals(21_000, report.expenseMinor)
        assertEquals(setOf("Food", "Credit card repayment"), report.expenseRows.map { it.name }.toSet())
    }

    @Test
    fun creditDebtIsReservedFromTheAllowance() {
        val debit = Account("debit", "Debit", AccountType.CARD, 0, balanceMinor = 100_000)
        val credit = Account("cc", "Credit", AccountType.CREDIT, 0, balanceMinor = -30_000, creditLimitMinor = 100_000)
        val purchase = tx("buy", TransactionType.EXPENSE, 30_000, "cc", category = "food")
        val snapshot = SnapshotCalculator.calculate(today, listOf(debit, credit), emptyList(), emptyList(), listOf(purchase), AppSettings())
        assertEquals(100_000, snapshot.liquidBalanceMinor)
        assertEquals(30_000, snapshot.safeToSpend.committedMinor)
        // The purchase was made today, so today's allowance is what dropped.
        assertEquals(30_000, snapshot.safeToSpend.spentTodayMinor)
        assertEquals(70_000, snapshot.runway.days.first().balanceMinor)
    }
}
