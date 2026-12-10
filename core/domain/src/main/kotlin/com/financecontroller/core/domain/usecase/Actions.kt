package com.financecontroller.core.domain.usecase

import com.financecontroller.core.domain.engine.Schedule
import com.financecontroller.core.domain.model.Account
import com.financecontroller.core.domain.model.Recurrence
import com.financecontroller.core.domain.model.Transaction
import com.financecontroller.core.domain.model.TransactionSource
import com.financecontroller.core.domain.model.TransactionType
import com.financecontroller.core.domain.repository.AccountRepository
import com.financecontroller.core.domain.repository.DebtRepository
import com.financecontroller.core.domain.repository.LoanRepository
import com.financecontroller.core.domain.repository.ObligationRepository
import com.financecontroller.core.domain.repository.SettingsRepository
import com.financecontroller.core.domain.repository.TransactionRepository
import com.financecontroller.core.domain.util.TimeProvider
import java.time.LocalDate
import java.util.UUID
import javax.inject.Inject
import kotlin.math.roundToLong
import kotlinx.coroutines.flow.first

class ResolveDefaultAccountUseCase @Inject constructor(
    private val accounts: AccountRepository,
    private val settings: SettingsRepository,
) {
    suspend operator fun invoke(preferredId: String? = null, type: TransactionType = TransactionType.EXPENSE): Account? {
        val all = accounts.observeAll().first()
        val appSettings = settings.settings.first()
        val configured = (if (type == TransactionType.INCOME) appSettings.defaultIncomeAccountId else null)
            ?.takeIf { id -> all.any { it.id == id } }
            ?: appSettings.defaultAccountId
        return all.firstOrNull { it.id == preferredId }
            ?: all.firstOrNull { it.id == configured }
            ?: all.firstOrNull { it.isLiquid }
            ?: all.firstOrNull()
    }
}

class AddTransactionUseCase @Inject constructor(
    private val transactions: TransactionRepository,
    private val resolveAccount: ResolveDefaultAccountUseCase,
    private val time: TimeProvider,
) {
    /** Returns the stored transaction, or null when there is no account to book it on. */
    suspend operator fun invoke(
        type: TransactionType,
        amountMinor: Long,
        accountId: String? = null,
        categoryId: String? = null,
        isImpulse: Boolean = false,
        note: String = "",
        merchant: String = "",
        source: TransactionSource = TransactionSource.MANUAL,
        incomeSource: String? = null,
        timestamp: Long? = null,
        transferAccountId: String? = null,
        loanId: String? = null,
    ): Transaction? {
        if (amountMinor <= 0) return null
        if (type == TransactionType.TRANSFER && (transferAccountId == null || transferAccountId == accountId)) return null
        val account = resolveAccount(accountId, type) ?: return null
        val transaction = Transaction(
            id = UUID.randomUUID().toString(),
            type = type,
            amountMinor = amountMinor,
            accountId = account.id,
            categoryId = categoryId,
            note = note,
            merchant = merchant,
            timestamp = timestamp ?: time.nowMillis(),
            isImpulse = isImpulse && type == TransactionType.EXPENSE,
            source = source,
            incomeSource = incomeSource,
            transferAccountId = transferAccountId.takeIf { type == TransactionType.TRANSFER },
            loanId = loanId,
        )
        transactions.upsert(transaction)
        return transaction
    }
}

/**
 * Books the bill as an expense, then either closes a one-off obligation or moves a recurring one
 * to its next due date. A linked debt is reduced by the principal part of the payment.
 */
class MarkObligationPaidUseCase @Inject constructor(
    private val obligations: ObligationRepository,
    private val transactions: TransactionRepository,
    private val debts: DebtRepository,
    private val resolveAccount: ResolveDefaultAccountUseCase,
    private val time: TimeProvider,
    private val repayLoan: RecordLoanRepaymentUseCase,
    private val loans: LoanRepository,
) {
    /**
     * [actualAmountMinor] is what was really paid when it differs from the planned amount;
     * [updateEstimate] also stores it as the planned amount of the next occurrence.
     */
    suspend operator fun invoke(
        obligationId: String,
        actualAmountMinor: Long? = null,
        updateEstimate: Boolean = false,
    ): Boolean {
        // Долг среди платежей оплачивается как возврат долга с проводкой по основному счёту.
        Loans.loanIdOf(obligationId)?.let { loanId ->
            val loan = loans.get(loanId) ?: return false
            return repayLoan(loanId, actualAmountMinor?.takeIf { it > 0 } ?: loan.remainingMinor, accountId = null, bookToAccount = true)
        }
        val obligation = obligations.get(obligationId) ?: return false
        val paidMinor = actualAmountMinor?.takeIf { it > 0 } ?: obligation.amountMinor
        if (obligation.recurrence == Recurrence.NONE && obligation.isPaid) return false
        val account = resolveAccount(obligation.accountId) ?: return false
        transactions.upsert(
            Transaction(
                id = UUID.randomUUID().toString(),
                type = TransactionType.EXPENSE,
                amountMinor = paidMinor,
                accountId = account.id,
                categoryId = obligation.categoryId,
                note = obligation.name,
                timestamp = time.nowMillis(),
                source = TransactionSource.BILL,
                obligationId = obligation.id,
            ),
        )
        obligation.debtId?.let { debtId ->
            debts.get(debtId)?.let { debt ->
                val interest = (debt.balanceMinor * (debt.aprBps / 10_000.0) / 12.0).roundToLong()
                val principal = (paidMinor - interest).coerceAtLeast(0)
                debts.upsert(debt.copy(balanceMinor = (debt.balanceMinor - principal).coerceAtLeast(0)))
            }
        }
        val updated = if (obligation.recurrence == Recurrence.NONE) {
            obligation.copy(isPaid = true, amountMinor = if (updateEstimate) paidMinor else obligation.amountMinor)
        } else {
            val due = LocalDate.ofEpochDay(obligation.dueEpochDay)
            val day = obligation.dayOfMonth ?: due.dayOfMonth
            val next = Schedule.advance(due, obligation.recurrence, day)
            obligation.copy(dueEpochDay = next.toEpochDay(), dayOfMonth = day, amountMinor = if (updateEstimate) paidMinor else obligation.amountMinor)
        }
        obligations.upsert(updated)
        return true
    }
}
