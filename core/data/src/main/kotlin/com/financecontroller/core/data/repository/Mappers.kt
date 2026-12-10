package com.financecontroller.core.data.repository

import com.financecontroller.core.database.entity.LoanEntity
import com.financecontroller.core.database.entity.LoanRepaymentEntity
import com.financecontroller.core.database.entity.LoanRepaymentRow
import com.financecontroller.core.domain.model.LoanRepayment
import com.financecontroller.core.domain.model.Loan
import com.financecontroller.core.domain.model.LoanDirection
import com.financecontroller.core.database.entity.AccountEntity
import com.financecontroller.core.database.entity.AccountWithBalance
import com.financecontroller.core.database.entity.CategoryEntity
import com.financecontroller.core.database.entity.DebtEntity
import com.financecontroller.core.database.entity.IncomeScheduleEntity
import com.financecontroller.core.database.entity.ObligationEntity
import com.financecontroller.core.database.entity.TransactionEntity
import com.financecontroller.core.domain.model.Account
import com.financecontroller.core.domain.model.AccountType
import com.financecontroller.core.domain.model.Bucket
import com.financecontroller.core.domain.model.Category
import com.financecontroller.core.domain.model.Debt
import com.financecontroller.core.domain.model.IncomeSchedule
import com.financecontroller.core.domain.model.Obligation
import com.financecontroller.core.domain.model.Recurrence
import com.financecontroller.core.domain.model.Transaction
import com.financecontroller.core.domain.model.TransactionSource
import com.financecontroller.core.domain.model.TransactionType

// Enum values arriving from another device may be newer than this build knows; fall back instead of crashing.
private inline fun <reified T : Enum<T>> enumOr(name: String, fallback: T): T =
    enumValues<T>().firstOrNull { it.name == name } ?: fallback

internal fun AccountWithBalance.toDomain() = Account(
    id = account.id,
    name = account.name,
    type = enumOr(account.type, AccountType.CARD),
    openingBalanceMinor = account.openingBalanceMinor,
    balanceMinor = balanceMinor,
    cardDigits = account.cardDigits,
    bankPackage = account.bankPackage,
    creditLimitMinor = account.creditLimitMinor,
    creditAprBps = account.creditAprBps,
    creditMinPaymentMinor = account.creditMinPaymentMinor,
    icon = account.icon,
    colorArgb = account.colorArgb,
)

internal fun Account.toEntity(hlc: String) =
    AccountEntity(id, name, type.name, openingBalanceMinor, hlc, cardDigits = cardDigits?.trim()?.ifEmpty { null }, bankPackage = bankPackage,
        creditLimitMinor = creditLimitMinor?.takeIf { type == AccountType.CREDIT },
        creditAprBps = creditAprBps?.takeIf { type == AccountType.CREDIT },
        creditMinPaymentMinor = creditMinPaymentMinor?.takeIf { type == AccountType.CREDIT },
        icon = icon, colorArgb = colorArgb,
    )

internal fun CategoryEntity.toDomain() = Category(id, name, enumOr(bucket, Bucket.VARIABLE), colorArgb, sortOrder)

internal fun Category.toEntity(hlc: String) = CategoryEntity(id, name, bucket.name, colorArgb, sortOrder, hlc)

internal fun TransactionEntity.toDomain() = Transaction(
    id = id,
    type = enumOr(type, TransactionType.EXPENSE),
    amountMinor = amountMinor,
    accountId = accountId,
    categoryId = categoryId,
    note = note,
    merchant = merchant,
    timestamp = timestamp,
    isImpulse = isImpulse,
    source = enumOr(source, TransactionSource.MANUAL),
    incomeSource = incomeSource,
    obligationId = obligationId,
    transferAccountId = transferAccountId,
    loanId = loanId,
)

internal fun Transaction.toEntity(hlc: String) = TransactionEntity(
    id = id,
    type = type.name,
    amountMinor = amountMinor,
    accountId = accountId,
    categoryId = categoryId,
    note = note,
    merchant = merchant,
    timestamp = timestamp,
    isImpulse = isImpulse,
    source = source.name,
    incomeSource = incomeSource,
    obligationId = obligationId,
    transferAccountId = transferAccountId,
    loanId = loanId,
    hlc = hlc,
)

internal fun ObligationEntity.toDomain() = Obligation(
    id = id,
    name = name,
    amountMinor = amountMinor,
    bucket = enumOr(bucket, Bucket.FIXED),
    categoryId = categoryId,
    accountId = accountId,
    debtId = debtId,
    dueEpochDay = dueEpochDay,
    recurrence = enumOr(recurrence, Recurrence.NONE),
    isPaid = isPaid,
    dayOfMonth = dayOfMonth?.takeIf { it in 1..31 },
)

internal fun Obligation.toEntity(hlc: String) = ObligationEntity(
    id = id,
    name = name,
    amountMinor = amountMinor,
    bucket = bucket.name,
    categoryId = categoryId,
    accountId = accountId,
    debtId = debtId,
    dueEpochDay = dueEpochDay,
    recurrence = recurrence.name,
    isPaid = isPaid,
    dayOfMonth = dayOfMonth,
    hlc = hlc,
)

internal fun IncomeScheduleEntity.toDomain() =
    IncomeSchedule(id, name, amountMinor, accountId, nextEpochDay, enumOr(recurrence, Recurrence.NONE))

internal fun IncomeSchedule.toEntity(hlc: String) =
    IncomeScheduleEntity(id, name, amountMinor, accountId, nextEpochDay, recurrence.name, hlc)

internal fun DebtEntity.toDomain() = Debt(id, name, balanceMinor, aprBps, minPaymentMinor)

internal fun Debt.toEntity(hlc: String) = DebtEntity(id, name, balanceMinor, aprBps, minPaymentMinor, hlc)


internal fun LoanEntity.toDomain(repayments: List<LoanRepayment>) = Loan(
    id = id,
    direction = enumOr(direction, LoanDirection.LENT),
    person = person,
    amountMinor = amountMinor,
    startEpochDay = startEpochDay,
    dueEpochDay = dueEpochDay,
    remind = remind,
    note = note,
    closed = closed,
    contact = contact,
    currency = currency?.takeIf { it.isNotBlank() },
    repayments = repayments,
)

internal fun Loan.toEntity(hlc: String) = LoanEntity(
    id = id,
    direction = direction.name,
    person = person,
    amountMinor = amountMinor,
    startEpochDay = startEpochDay,
    dueEpochDay = dueEpochDay,
    remind = remind,
    note = note,
    closed = closed,
    hlc = hlc,
    contact = contact.trim(),
    currency = currency?.trim()?.ifEmpty { null },
)

internal fun LoanRepaymentRow.toDomain() = LoanRepayment(
    id = repayment.id,
    loanId = repayment.loanId,
    amountMinor = effectiveAmountMinor,
    epochDay = repayment.epochDay,
    note = repayment.note,
    transactionId = repayment.transactionId,
)

internal fun LoanRepaymentEntity.toDomain() = LoanRepayment(id, loanId, amountMinor, epochDay, note, transactionId)

internal fun LoanRepayment.toEntity(hlc: String) = LoanRepaymentEntity(
    id = id,
    loanId = loanId,
    amountMinor = amountMinor,
    epochDay = epochDay,
    note = note,
    transactionId = transactionId,
    hlc = hlc,
)
