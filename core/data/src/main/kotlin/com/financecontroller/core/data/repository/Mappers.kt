package com.financecontroller.core.data.repository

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
    icon = account.icon,
    colorArgb = account.colorArgb,
)

internal fun Account.toEntity(hlc: String) =
    AccountEntity(id, name, type.name, openingBalanceMinor, hlc, cardDigits = cardDigits?.trim()?.ifEmpty { null }, bankPackage = bankPackage,
        creditLimitMinor = creditLimitMinor?.takeIf { type == AccountType.CREDIT }, icon = icon, colorArgb = colorArgb,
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

