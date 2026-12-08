package com.financecontroller.core.domain.usecase

import com.financecontroller.core.domain.model.Bucket
import com.financecontroller.core.domain.model.Loan
import com.financecontroller.core.domain.model.LoanDirection
import com.financecontroller.core.domain.model.Obligation
import com.financecontroller.core.domain.model.Recurrence
import com.financecontroller.core.domain.model.TransactionType
import com.financecontroller.core.domain.repository.LoanRepository
import javax.inject.Inject

object Loans {
    /** Obligation ids starting with this stand for a loan to pay back. */
    const val OBLIGATION_PREFIX = "loan:"

    /**
     * Money I owe with a deadline, as one-off bills: they are reserved from the daily allowance,
     * appear in the runway and the upcoming bills, and "Paid" records the repayment.
     */
    fun asObligations(loans: List<Loan>): List<Obligation> = loans
        .filter { it.direction == LoanDirection.BORROWED && !it.isSettled && it.dueEpochDay != null }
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

    /** Direction of money when the loan is given or taken. */
    fun openingType(direction: LoanDirection): TransactionType =
        if (direction == LoanDirection.LENT) TransactionType.LOAN_OUT else TransactionType.LOAN_IN

    /** Direction of money when the loan is paid back. */
    fun repaymentType(direction: LoanDirection): TransactionType =
        if (direction == LoanDirection.LENT) TransactionType.LOAN_IN else TransactionType.LOAN_OUT
}

/** Stores a loan; a new one can also book the money that left or reached an account. */
class SaveLoanUseCase @Inject constructor(
    private val loans: LoanRepository,
    private val addTransaction: AddTransactionUseCase,
) {
    suspend operator fun invoke(loan: Loan, isNew: Boolean, accountId: String?) {
        loans.upsert(loan)
        if (isNew && accountId != null) {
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
}

/** Records (part of) a loan paid back as money reaching or leaving [accountId] (the default account when null). */
class RecordLoanRepaymentUseCase @Inject constructor(
    private val loans: LoanRepository,
    private val addTransaction: AddTransactionUseCase,
) {
    suspend operator fun invoke(loanId: String, amountMinor: Long, accountId: String? = null): Boolean {
        val loan = loans.get(loanId) ?: return false
        if (amountMinor <= 0) return false
        return addTransaction(
            type = Loans.repaymentType(loan.direction),
            amountMinor = amountMinor,
            accountId = accountId,
            merchant = loan.person,
            loanId = loan.id,
        ) != null
    }
}
