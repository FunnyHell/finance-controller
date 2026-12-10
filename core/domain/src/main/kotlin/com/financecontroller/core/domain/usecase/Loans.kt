package com.financecontroller.core.domain.usecase

import com.financecontroller.core.domain.model.Bucket
import com.financecontroller.core.domain.model.Loan
import com.financecontroller.core.domain.model.LoanDirection
import com.financecontroller.core.domain.model.LoanRepayment
import com.financecontroller.core.domain.model.LoanStatus
import com.financecontroller.core.domain.model.Obligation
import com.financecontroller.core.domain.model.Recurrence
import com.financecontroller.core.domain.model.TransactionType
import com.financecontroller.core.domain.repository.LoanRepository
import com.financecontroller.core.domain.repository.TransactionRepository
import com.financecontroller.core.domain.util.TimeProvider
import java.time.LocalDate
import java.util.UUID
import javax.inject.Inject

/** Итоги по долгам в основной валюте для шапки раздела «Долги и займы». */
data class LoanTotals(
    /** Сколько ещё должны мне. */
    val owedToMeMinor: Long,
    /** Сколько ещё должен я. */
    val iOweMinor: Long,
    val overdueCount: Int,
    /** Открытые долги со сроком в ближайшие [Loans.DUE_SOON_DAYS] дней. */
    val dueSoonCount: Int,
) {
    val netMinor: Long get() = owedToMeMinor - iOweMinor

    companion object {
        val EMPTY = LoanTotals(0, 0, 0, 0)
    }
}

object Loans {
    /** Обязательства с таким префиксом id означают долг, который нужно вернуть. */
    const val OBLIGATION_PREFIX = "loan:"

    /** За сколько дней до срока долг подсвечивается и приходит первое напоминание. */
    const val DUE_SOON_DAYS = 3L

    /**
     * Мои долги со сроком в основной валюте превращаются в разовые платежи: их остаток резервируется
     * из дневного лимита «Safe-to-Spend», попадает в прогноз и ближайшие платежи, а «Оплачено» записывает возврат.
     * Долги в другой валюте не резервируются: курс оффлайн неизвестен.
     */
    fun asObligations(loans: List<Loan>, baseCurrency: String): List<Obligation> = loans
        .filter { it.direction == LoanDirection.BORROWED && !it.isSettled && it.dueEpochDay != null && it.isInCurrency(baseCurrency) }
        .map { loan ->
            Obligation(
                id = OBLIGATION_PREFIX + loan.id,
                name = loan.person,
                amountMinor = loan.remainingMinor,
                bucket = Bucket.DEBT,
                dueEpochDay = loan.dueEpochDay!!,
                recurrence = Recurrence.NONE,
            )
        }

    fun loanIdOf(obligationId: String): String? = obligationId.takeIf { it.startsWith(OBLIGATION_PREFIX) }?.removePrefix(OBLIGATION_PREFIX)

    /** Направление денег при выдаче или получении долга. */
    fun openingType(direction: LoanDirection): TransactionType =
        if (direction == LoanDirection.LENT) TransactionType.LOAN_OUT else TransactionType.LOAN_IN

    /** Направление денег при возврате долга. */
    fun repaymentType(direction: LoanDirection): TransactionType =
        if (direction == LoanDirection.LENT) TransactionType.LOAN_IN else TransactionType.LOAN_OUT

    /** Подсвечивать ли долг как близкий к сроку (срок сегодня или в ближайшие [DUE_SOON_DAYS] дней). */
    fun isDueSoon(loan: Loan, today: LocalDate): Boolean {
        if (loan.isSettled) return false
        val days = loan.daysUntilDue(today.toEpochDay()) ?: return false
        return days in 0..DUE_SOON_DAYS
    }

    /** Дни напоминаний по долгу: за [DUE_SOON_DAYS] дней и в день срока, начиная с [today]. */
    fun reminderDates(loan: Loan, today: LocalDate): List<LocalDate> {
        if (!loan.remind || loan.isSettled) return emptyList()
        val due = loan.dueEpochDay?.let(LocalDate::ofEpochDay) ?: return emptyList()
        return listOf(due.minusDays(DUE_SOON_DAYS), due).filter { !it.isBefore(today) }.distinct()
    }

    fun totals(loans: List<Loan>, baseCurrency: String, today: LocalDate): LoanTotals {
        val open = loans.filter { !it.isSettled }
        val inBase = open.filter { it.isInCurrency(baseCurrency) }
        return LoanTotals(
            owedToMeMinor = inBase.filter { it.direction == LoanDirection.LENT }.sumOf { it.remainingMinor },
            iOweMinor = inBase.filter { it.direction == LoanDirection.BORROWED }.sumOf { it.remainingMinor },
            overdueCount = open.count { it.status(today.toEpochDay()) == LoanStatus.OVERDUE },
            dueSoonCount = open.count { isDueSoon(it, today) },
        )
    }

    /** Порядок в списке: просроченные, затем по сроку, без срока, закрытые в конце. */
    fun sorted(loans: List<Loan>, today: LocalDate): List<Loan> = loans.sortedWith(
        compareBy<Loan>(
            { if (it.isSettled) 2 else if (it.status(today.toEpochDay()) == LoanStatus.OVERDUE) 0 else 1 },
            { it.dueEpochDay ?: Long.MAX_VALUE },
            { -it.startEpochDay },
        ),
    )
}

/** Сохраняет долг; новый долг может сразу провести деньги, ушедшие со счёта или пришедшие на него. */
class SaveLoanUseCase @Inject constructor(
    private val loans: LoanRepository,
    private val addTransaction: AddTransactionUseCase,
) {
    suspend operator fun invoke(loan: Loan, isNew: Boolean, accountId: String?) {
        loans.upsert(loan)
        if (isNew && accountId != null && loan.isInCurrencyOfAccount()) {
            addTransaction(
                type = Loans.openingType(loan.direction),
                amountMinor = loan.amountMinor,
                accountId = accountId,
                merchant = loan.person,
                note = loan.note,
                loanId = loan.id,
            )
        }
    }

    // Счета ведутся в основной валюте; долг в другой валюте на баланс не проводится (UI не предлагает этот выбор).
    private fun Loan.isInCurrencyOfAccount(): Boolean = currency.isNullOrBlank()
}

/**
 * Записывает частичный или полный возврат долга. При [bookToAccount] деньги проводятся по счёту [accountId]
 * (основному, если null) связанной операцией, чтобы двигался реальный баланс.
 * Сумма больше остатка урезается до остатка.
 */
class RecordLoanRepaymentUseCase @Inject constructor(
    private val loans: LoanRepository,
    private val addTransaction: AddTransactionUseCase,
    private val time: TimeProvider,
) {
    suspend operator fun invoke(
        loanId: String,
        amountMinor: Long,
        accountId: String? = null,
        bookToAccount: Boolean = true,
        note: String = "",
    ): Boolean {
        val loan = loans.get(loanId) ?: return false
        if (amountMinor <= 0 || loan.isSettled) return false
        val amount = amountMinor.coerceAtMost(loan.remainingMinor)
        val transactionId = if (bookToAccount && loan.currency.isNullOrBlank()) {
            addTransaction(
                type = Loans.repaymentType(loan.direction),
                amountMinor = amount,
                accountId = accountId,
                merchant = loan.person,
                note = note,
                loanId = loan.id,
            )?.id ?: return false
        } else {
            null
        }
        loans.upsertRepayment(
            LoanRepayment(
                id = UUID.randomUUID().toString(),
                loanId = loan.id,
                amountMinor = amount,
                epochDay = time.today().toEpochDay(),
                note = note,
                transactionId = transactionId,
            ),
        )
        return true
    }
}

/** Удаляет запись о возврате вместе со связанной операцией по счёту, чтобы баланс вернулся назад. */
class DeleteLoanRepaymentUseCase @Inject constructor(
    private val loans: LoanRepository,
    private val transactions: TransactionRepository,
) {
    suspend operator fun invoke(repaymentId: String) {
        val repayment = loans.getRepayment(repaymentId) ?: return
        repayment.transactionId?.let { transactions.delete(it) }
        loans.deleteRepayment(repaymentId)
    }
}
