package com.financecontroller.core.domain

import com.financecontroller.core.domain.model.Account
import com.financecontroller.core.domain.model.AccountType
import com.financecontroller.core.domain.model.AppSettings
import com.financecontroller.core.domain.model.Loan
import com.financecontroller.core.domain.model.LoanDirection
import com.financecontroller.core.domain.model.Transaction
import com.financecontroller.core.domain.model.TransactionType
import com.financecontroller.core.domain.usecase.CreditCards
import com.financecontroller.core.domain.usecase.Loans
import com.financecontroller.core.domain.usecase.SnapshotCalculator
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LoanTest {

    private val today = LocalDate.of(2026, 12, 8)

    @Test
    fun onlyOpenBorrowedLoansWithADeadlineBecomeBills() {
        val loans = listOf(
            Loan("a", LoanDirection.BORROWED, "Petya", 10_000, today.toEpochDay(), dueEpochDay = today.plusDays(5).toEpochDay(), repaidMinor = 4_000),
            Loan("b", LoanDirection.BORROWED, "Masha", 5_000, today.toEpochDay()),
            Loan("c", LoanDirection.LENT, "Kolya", 7_000, today.toEpochDay(), dueEpochDay = today.plusDays(3).toEpochDay()),
            Loan("d", LoanDirection.BORROWED, "Vasya", 3_000, today.toEpochDay(), dueEpochDay = today.toEpochDay(), repaidMinor = 3_000),
        )
        val bills = Loans.asObligations(loans)
        assertEquals(listOf("loan:a"), bills.map { it.id })
        assertEquals(6_000, bills.single().amountMinor)
        assertEquals("a", Loans.loanIdOf(bills.single().id))
    }

    @Test
    fun loanMoneyIsNeitherIncomeNorSpendingButADeadlineIsReserved() {
        val card = Account("card", "Card", AccountType.CARD, 0, balanceMinor = 50_000)
        val records = listOf(
            Transaction("in", TransactionType.LOAN_IN, 10_000, "card", timestamp = 0, loanId = "a"),
            Transaction("out", TransactionType.LOAN_OUT, 2_000, "card", timestamp = 0, loanId = "a"),
        )
        assertTrue(CreditCards.forStatistics(records, listOf(card)).isEmpty())

        val loan = Loan("a", LoanDirection.BORROWED, "Petya", 10_000, today.toEpochDay(), dueEpochDay = today.plusDays(2).toEpochDay(), repaidMinor = 2_000)
        val snapshot = SnapshotCalculator.calculate(today, listOf(card), Loans.asObligations(listOf(loan)), emptyList(), emptyList(), AppSettings())
        assertEquals(8_000, snapshot.safeToSpend.committedMinor)
        assertEquals("Petya", snapshot.agenda.single().name)
    }

    @Test
    fun creditCardDebtJoinsThePlanner() {
        val card = Account("cc", "Credit", AccountType.CREDIT, 0, balanceMinor = -40_000_00, creditLimitMinor = 100_000_00, creditAprBps = 2_990)
        val debt = CreditCards.asDebts(listOf(card)).single()
        assertEquals("credit:cc", debt.id)
        assertEquals(40_000_00, debt.balanceMinor)
        assertEquals(2_990, debt.aprBps)
        assertEquals(2_000_00, debt.minPaymentMinor)
        assertTrue(CreditCards.asDebts(listOf(card.copy(balanceMinor = 0))).isEmpty())
    }
}
