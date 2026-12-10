package com.financecontroller.core.domain

import com.financecontroller.core.domain.export.MarkdownExporter
import com.financecontroller.core.domain.model.Account
import com.financecontroller.core.domain.model.AccountType
import com.financecontroller.core.domain.model.AppSettings
import com.financecontroller.core.domain.model.Loan
import com.financecontroller.core.domain.model.LoanDirection
import com.financecontroller.core.domain.model.LoanRepayment
import com.financecontroller.core.domain.model.LoanStatus
import com.financecontroller.core.domain.model.Transaction
import com.financecontroller.core.domain.model.TransactionType
import com.financecontroller.core.domain.repository.AccountRepository
import com.financecontroller.core.domain.repository.LoanRepository
import com.financecontroller.core.domain.repository.SettingsRepository
import com.financecontroller.core.domain.repository.TransactionRepository
import com.financecontroller.core.domain.usecase.AddTransactionUseCase
import com.financecontroller.core.domain.usecase.CreditCards
import com.financecontroller.core.domain.usecase.DeleteLoanRepaymentUseCase
import com.financecontroller.core.domain.usecase.Loans
import com.financecontroller.core.domain.usecase.MonthlySummaryCalculator
import com.financecontroller.core.domain.usecase.RecordLoanRepaymentUseCase
import com.financecontroller.core.domain.usecase.ResolveDefaultAccountUseCase
import com.financecontroller.core.domain.usecase.SaveLoanUseCase
import com.financecontroller.core.domain.usecase.SnapshotCalculator
import com.financecontroller.core.domain.util.TimeProvider
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZoneOffset
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LoanTest {

    private val today = LocalDate.of(2026, 12, 8)
    private val day = today.toEpochDay()

    private fun repaid(loanId: String, vararg amounts: Long) =
        amounts.mapIndexed { i, amount -> LoanRepayment("$loanId-r$i", loanId, amount, day) }

    // --- Остаток, частичные возвраты и статусы ---

    @Test
    fun remainingFollowsPartialRepayments() {
        val loan = Loan("a", LoanDirection.LENT, "Petya", 10_000, day, repayments = repaid("a", 2_500, 1_500))
        assertEquals(4_000, loan.repaidMinor)
        assertEquals(6_000, loan.remainingMinor)
        assertEquals(0.4f, loan.progress, 0.0001f)
        assertFalse(loan.isSettled)
        assertEquals(LoanStatus.PARTIALLY_REPAID, loan.status(day))
    }

    @Test
    fun fullRepaymentSettlesTheLoanAndOverpaymentNeverGoesNegative() {
        val exact = Loan("a", LoanDirection.BORROWED, "Masha", 5_000, day, repayments = repaid("a", 3_000, 2_000))
        assertTrue(exact.isSettled)
        assertEquals(LoanStatus.CLOSED, exact.status(day))
        val over = exact.copy(repayments = repaid("a", 7_000))
        assertEquals(0, over.remainingMinor)
        assertEquals(1f, over.progress, 0f)
    }

    @Test
    fun statusTracksDeadlinesAndManualClosing() {
        val loan = Loan("a", LoanDirection.BORROWED, "Kolya", 5_000, day - 10, dueEpochDay = day - 1)
        assertEquals(LoanStatus.OVERDUE, loan.status(day))
        assertEquals(LoanStatus.ACTIVE, loan.status(day - 1))
        // Частичный возврат после срока не снимает просрочку.
        assertEquals(LoanStatus.OVERDUE, loan.copy(repayments = repaid("a", 1_000)).status(day))
        assertEquals(LoanStatus.CLOSED, loan.copy(closed = true).status(day))
        assertEquals(-1L, loan.daysUntilDue(day))
        assertNull(loan.copy(dueEpochDay = null).daysUntilDue(day))
    }

    @Test
    fun dueSoonAndRemindersCoverTheLastThreeDays() {
        val loan = Loan("a", LoanDirection.LENT, "Vasya", 5_000, day, dueEpochDay = day + 3, remind = true)
        assertTrue(Loans.isDueSoon(loan, today))
        assertFalse(Loans.isDueSoon(loan.copy(dueEpochDay = day + 4), today))
        assertFalse(Loans.isDueSoon(loan.copy(dueEpochDay = day - 1), today))
        assertEquals(listOf(today, today.plusDays(3)), Loans.reminderDates(loan, today))
        // Первое напоминание уже прошло — остаётся только день срока.
        assertEquals(listOf(today.plusDays(1)), Loans.reminderDates(loan.copy(dueEpochDay = day + 1), today))
        assertTrue(Loans.reminderDates(loan.copy(remind = false), today).isEmpty())
        assertTrue(Loans.reminderDates(loan.copy(closed = true), today).isEmpty())
        assertTrue(Loans.reminderDates(loan.copy(dueEpochDay = null), today).isEmpty())
    }

    @Test
    fun totalsSplitDirectionsAndSkipOtherCurrencies() {
        val loans = listOf(
            Loan("a", LoanDirection.LENT, "A", 10_000, day, repayments = repaid("a", 4_000)),
            Loan("b", LoanDirection.LENT, "B", 9_000, day, currency = "$"),
            Loan("c", LoanDirection.BORROWED, "C", 3_000, day, dueEpochDay = day - 2),
            Loan("d", LoanDirection.BORROWED, "D", 2_000, day, dueEpochDay = day + 2),
            Loan("e", LoanDirection.BORROWED, "E", 8_000, day, closed = true),
        )
        val totals = Loans.totals(loans, "₽", today)
        assertEquals(6_000, totals.owedToMeMinor)
        assertEquals(5_000, totals.iOweMinor)
        assertEquals(1_000, totals.netMinor)
        assertEquals(1, totals.overdueCount)
        assertEquals(1, totals.dueSoonCount)
        assertEquals(listOf("c", "d", "a", "b", "e"), Loans.sorted(loans, today).map { it.id })
    }

    // --- Влияние на Safe-to-Spend ---

    @Test
    fun onlyOpenBorrowedLoansWithADeadlineInTheBaseCurrencyBecomeBills() {
        val loans = listOf(
            Loan("a", LoanDirection.BORROWED, "Petya", 10_000, day, dueEpochDay = day + 5, repayments = repaid("a", 4_000)),
            Loan("b", LoanDirection.BORROWED, "Masha", 5_000, day),
            Loan("c", LoanDirection.LENT, "Kolya", 7_000, day, dueEpochDay = day + 3),
            Loan("d", LoanDirection.BORROWED, "Vasya", 3_000, day, dueEpochDay = day, repayments = repaid("d", 3_000)),
            Loan("e", LoanDirection.BORROWED, "John", 3_000, day, dueEpochDay = day + 1, currency = "$"),
            Loan("f", LoanDirection.BORROWED, "Ivan", 1_000, day, dueEpochDay = day + 1, currency = "₽"),
        )
        val bills = Loans.asObligations(loans, "₽")
        assertEquals(listOf("loan:a", "loan:f"), bills.map { it.id })
        assertEquals(6_000, bills.first().amountMinor)
        assertEquals("a", Loans.loanIdOf(bills.first().id))
    }

    @Test
    fun aDebtDueBeforeTheNextIncomeLowersTheDailyAllowance() {
        val card = Account("card", "Card", AccountType.CARD, 0, balanceMinor = 50_000)
        val records = listOf(
            Transaction("in", TransactionType.LOAN_IN, 10_000, "card", timestamp = 0, loanId = "a"),
            Transaction("out", TransactionType.LOAN_OUT, 2_000, "card", timestamp = 0, loanId = "a"),
        )
        // Деньги по долгам — не доход и не расход.
        assertTrue(CreditCards.forStatistics(records, listOf(card)).isEmpty())

        val without = SnapshotCalculator.calculate(today, listOf(card), emptyList(), emptyList(), emptyList(), AppSettings())
        val loan = Loan("a", LoanDirection.BORROWED, "Petya", 10_000, day, dueEpochDay = day + 2, repayments = repaid("a", 2_000))
        val with = SnapshotCalculator.calculate(today, listOf(card), Loans.asObligations(listOf(loan), "₽"), emptyList(), emptyList(), AppSettings())
        assertEquals(8_000, with.safeToSpend.committedMinor)
        assertEquals("Petya", with.agenda.single().name)
        // 30-дневный горизонт без дохода: (50 000 − 8 000) / 30 против 50 000 / 30.
        assertEquals(50_000L / 30, without.safeToSpend.dailyAllowanceMinor)
        assertEquals(42_000L / 30, with.safeToSpend.dailyAllowanceMinor)

        // Просроченный долг тоже резервируется: его всё равно нужно вернуть.
        val overdue = loan.copy(dueEpochDay = day - 3)
        val late = SnapshotCalculator.calculate(today, listOf(card), Loans.asObligations(listOf(overdue), "₽"), emptyList(), emptyList(), AppSettings())
        assertEquals(8_000, late.safeToSpend.committedMinor)
        assertTrue(late.agenda.single().overdue)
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

    // --- Сценарии с репозиториями: выдача, частичные возвраты, откат ---

    private class Fixture(today: LocalDate) {
        val time = object : TimeProvider {
            override fun nowMillis() = today.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli() + 3_600_000
            override fun zone(): ZoneId = ZoneOffset.UTC
        }
        val transactions = FakeTransactions()
        val loans = FakeLoans()
        private val accounts = object : AccountRepository {
            override fun observeAll(): Flow<List<Account>> = MutableStateFlow(listOf(Account("card", "Card", AccountType.CARD, 0)))
            override suspend fun upsert(account: Account) = Unit
            override suspend fun delete(id: String) = Unit
        }
        private val settings = object : SettingsRepository {
            override val settings: Flow<AppSettings> = MutableStateFlow(AppSettings(defaultAccountId = "card"))
            override suspend fun update(transform: (AppSettings) -> AppSettings) = Unit
        }
        private val add = AddTransactionUseCase(transactions, ResolveDefaultAccountUseCase(accounts, settings), time)
        val save = SaveLoanUseCase(loans, add)
        val repay = RecordLoanRepaymentUseCase(loans, add, time)
        val deleteRepayment = DeleteLoanRepaymentUseCase(loans, transactions)
    }

    @Test
    fun lendingAndPartialRepaymentsMoveRealMoneyAndShrinkTheRest() = runTest {
        val f = Fixture(today)
        f.save(Loan("a", LoanDirection.LENT, "Petya", 10_000, day), isNew = true, accountId = "card")
        assertEquals(listOf(TransactionType.LOAN_OUT to 10_000L), f.transactions.rows.values.map { it.type to it.amountMinor })

        assertTrue(f.repay("a", 3_000, bookToAccount = true, note = "часть"))
        assertTrue(f.repay("a", 2_000, bookToAccount = false))
        val loan = f.loans.get("a")!!
        assertEquals(5_000, loan.remainingMinor)
        assertEquals(2, loan.repayments.size)
        assertEquals(day, loan.repayments.first().epochDay)
        // Проведённый возврат по выданному займу — деньги пришли на счёт.
        val booked = f.transactions.rows.values.single { it.type == TransactionType.LOAN_IN }
        assertEquals(3_000, booked.amountMinor)
        assertEquals("a", booked.loanId)
        assertEquals(booked.id, loan.repayments.single { it.note == "часть" }.transactionId)
        assertNull(loan.repayments.single { it.note.isEmpty() }.transactionId)
    }

    @Test
    fun repaymentIsCappedAtTheRestAndRejectedOnceSettled() = runTest {
        val f = Fixture(today)
        f.save(Loan("a", LoanDirection.BORROWED, "Masha", 4_000, day), isNew = true, accountId = null)
        assertTrue(f.transactions.rows.isEmpty())
        assertFalse(f.repay("a", 0))
        assertTrue(f.repay("a", 9_000))
        val loan = f.loans.get("a")!!
        assertEquals(4_000, loan.repaidMinor)
        assertEquals(LoanStatus.CLOSED, loan.status(day))
        assertEquals(TransactionType.LOAN_OUT, f.transactions.rows.values.single().type)
        assertFalse(f.repay("a", 100))
        assertFalse(f.repay("missing", 100))
    }

    @Test
    fun aForeignCurrencyLoanIsNeverBookedOnAccounts() = runTest {
        val f = Fixture(today)
        f.save(Loan("a", LoanDirection.LENT, "John", 5_000, day, currency = "$"), isNew = true, accountId = "card")
        assertTrue(f.repay("a", 1_000, bookToAccount = true))
        assertTrue(f.transactions.rows.isEmpty())
        assertEquals(4_000, f.loans.get("a")!!.remainingMinor)
    }

    @Test
    fun deletingARepaymentRollsBackItsTransaction() = runTest {
        val f = Fixture(today)
        f.save(Loan("a", LoanDirection.BORROWED, "Kolya", 6_000, day), isNew = false, accountId = null)
        f.repay("a", 2_500)
        val repayment = f.loans.get("a")!!.repayments.single()
        f.deleteRepayment(repayment.id)
        assertEquals(6_000, f.loans.get("a")!!.remainingMinor)
        assertTrue(f.transactions.rows.isEmpty())
    }

    // --- Экспорт в Markdown / Obsidian ---

    @Test
    fun markdownExportListsLoansWithRepaymentHistory() {
        val loans = listOf(
            Loan("a", LoanDirection.LENT, "Petya", 10_000, day - 5, dueEpochDay = day + 10, contact = "+7 900",
                repayments = listOf(LoanRepayment("r1", "a", 2_500, day - 1, note = "наличные", transactionId = "t1"))),
            Loan("b", LoanDirection.BORROWED, "Masha", 3_000, day - 30, dueEpochDay = day - 1),
        )
        val time = object : TimeProvider {
            override fun nowMillis() = 0L
            override fun zone(): ZoneId = ZoneOffset.UTC
        }
        val summary = MonthlySummaryCalculator.calculate(YearMonth.from(today), emptyList(), emptyList(), emptyList(), emptyList(), time, loans)
        val md = MarkdownExporter.export(summary, ZoneOffset.UTC, today.toString(), "₽")
        assertTrue(md.contains("loans_owed_to_me: 75.00"))
        assertTrue(md.contains("loans_i_owe: 30.00"))
        assertTrue(md.contains("loans_overdue: 1"))
        assertTrue(md.contains("## Loans"))
        assertTrue(md.contains("| borrowed | Masha | 30.00 | 0.00 | 30.00 | ₽ | 2026-11-08 | 2026-12-07 | overdue |"))
        assertTrue(md.contains("| lent | Petya · +7 900 | 100.00 | 25.00 | 75.00 | ₽ | 2026-12-03 | 2026-12-18 | partially repaid |"))
        assertTrue(md.contains("### Petya · repayments"))
        assertTrue(md.contains("| 2026-12-07 | 25.00 | x | наличные |"))
    }
}

/** Хранилище операций в памяти. */
private class FakeTransactions : TransactionRepository {
    val state = MutableStateFlow<Map<String, Transaction>>(emptyMap())
    val rows: Map<String, Transaction> get() = state.value
    override fun observeBetween(fromMillis: Long, toMillisExclusive: Long) = state.map { m -> m.values.filter { it.timestamp in fromMillis until toMillisExclusive } }
    override fun observeRecent(limit: Int) = state.map { it.values.take(limit) }
    override suspend fun get(id: String) = rows[id]
    override suspend fun hasForAccount(accountId: String) = rows.values.any { it.accountId == accountId }
    override suspend fun upsert(transaction: Transaction) { state.value = rows + (transaction.id to transaction) }
    override suspend fun delete(id: String) { state.value = rows - id }
}

/** Хранилище долгов в памяти: возвраты хранятся отдельно, как в Room. */
private class FakeLoans : LoanRepository {
    private val loans = MutableStateFlow<Map<String, Loan>>(emptyMap())
    private val repayments = MutableStateFlow<Map<String, LoanRepayment>>(emptyMap())
    override fun observeAll(): Flow<List<Loan>> = loans.map { map ->
        map.values.map { loan -> loan.copy(repayments = repayments.value.values.filter { it.loanId == loan.id }) }
    }
    override suspend fun get(id: String): Loan? = loans.value[id]?.let { loan -> loan.copy(repayments = repayments.value.values.filter { it.loanId == id }) }
    override suspend fun upsert(loan: Loan) { loans.value = loans.value + (loan.id to loan.copy(repayments = emptyList())) }
    override suspend fun delete(id: String) {
        loans.value = loans.value - id
        repayments.value = repayments.value.filterValues { it.loanId != id }
    }
    override suspend fun getRepayment(id: String) = repayments.value[id]
    override suspend fun upsertRepayment(repayment: LoanRepayment) { repayments.value = repayments.value + (repayment.id to repayment) }
    override suspend fun deleteRepayment(id: String) { repayments.value = repayments.value - id }
}
