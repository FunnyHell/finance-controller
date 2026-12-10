package com.financecontroller.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable

/**
 * Every synced row carries the HLC of its last write and a soft-delete flag.
 * Deleted rows stay as tombstones so a peer cannot bring them back.
 */
interface SyncedEntity {
    val id: String
    val hlc: String
    val isDeleted: Boolean
}

@Serializable
@Entity(tableName = "accounts", indices = [Index("hlc")])
data class AccountEntity(
    @PrimaryKey override val id: String,
    val name: String,
    val type: String,
    val openingBalanceMinor: Long,
    override val hlc: String,
    @ColumnInfo(name = "is_deleted") override val isDeleted: Boolean = false,
    val cardDigits: String? = null,
    val bankPackage: String? = null,
    val creditLimitMinor: Long? = null,
    val creditAprBps: Int? = null,
    val creditMinPaymentMinor: Long? = null,
    val icon: String? = null,
    val colorArgb: Long? = null,
) : SyncedEntity

@Serializable
@Entity(tableName = "categories", indices = [Index("hlc")])
data class CategoryEntity(
    @PrimaryKey override val id: String,
    val name: String,
    val bucket: String,
    val colorArgb: Long,
    val sortOrder: Int,
    override val hlc: String,
    @ColumnInfo(name = "is_deleted") override val isDeleted: Boolean = false,
) : SyncedEntity

@Serializable
@Entity(tableName = "transactions", indices = [Index("hlc"), Index("timestamp"), Index("accountId")])
data class TransactionEntity(
    @PrimaryKey override val id: String,
    val type: String,
    val amountMinor: Long,
    val accountId: String,
    val categoryId: String? = null,
    val note: String = "",
    val merchant: String = "",
    val timestamp: Long,
    val isImpulse: Boolean = false,
    val source: String,
    val incomeSource: String? = null,
    val obligationId: String? = null,
    override val hlc: String,
    @ColumnInfo(name = "is_deleted") override val isDeleted: Boolean = false,
    val transferAccountId: String? = null,
    val loanId: String? = null,
) : SyncedEntity

@Serializable
@Entity(tableName = "loans", indices = [Index("hlc")])
data class LoanEntity(
    @PrimaryKey override val id: String,
    val direction: String,
    val person: String,
    val amountMinor: Long,
    val startEpochDay: Long,
    val dueEpochDay: Long? = null,
    val remind: Boolean = false,
    val note: String = "",
    val closed: Boolean = false,
    override val hlc: String,
    @ColumnInfo(name = "is_deleted") override val isDeleted: Boolean = false,
    /** Контакт контрагента (телефон, ник); добавлено в версии 7. */
    @ColumnInfo(defaultValue = "''") val contact: String = "",
    /** Символ валюты долга; null — основная валюта приложения. Добавлено в версии 7. */
    val currency: String? = null,
) : SyncedEntity

/**
 * Возврат по долгу (версия 7). [transactionId] — связанная операция по счёту, если возврат проведён через баланс.
 * Строки синхронизируются по Wi-Fi так же, как остальные таблицы.
 */
@Serializable
@Entity(tableName = "loan_repayments", indices = [Index("hlc"), Index("loanId")])
data class LoanRepaymentEntity(
    @PrimaryKey override val id: String,
    val loanId: String,
    val amountMinor: Long,
    val epochDay: Long,
    val note: String = "",
    val transactionId: String? = null,
    override val hlc: String,
    @ColumnInfo(name = "is_deleted") override val isDeleted: Boolean = false,
) : SyncedEntity

/** Возврат с актуальной суммой: у проведённого возврата она берётся из связанной операции. */
data class LoanRepaymentRow(
    @androidx.room.Embedded val repayment: LoanRepaymentEntity,
    @ColumnInfo(name = "effective_amount") val effectiveAmountMinor: Long,
)

@Serializable
@Entity(tableName = "obligations", indices = [Index("hlc")])
data class ObligationEntity(
    @PrimaryKey override val id: String,
    val name: String,
    val amountMinor: Long,
    val bucket: String,
    val categoryId: String? = null,
    val accountId: String? = null,
    val debtId: String? = null,
    val dueEpochDay: Long,
    val recurrence: String,
    val isPaid: Boolean = false,
    val dayOfMonth: Int? = null,
    override val hlc: String,
    @ColumnInfo(name = "is_deleted") override val isDeleted: Boolean = false,
) : SyncedEntity

@Serializable
@Entity(tableName = "income_schedules", indices = [Index("hlc")])
data class IncomeScheduleEntity(
    @PrimaryKey override val id: String,
    val name: String,
    val amountMinor: Long,
    val accountId: String? = null,
    val nextEpochDay: Long,
    val recurrence: String,
    override val hlc: String,
    @ColumnInfo(name = "is_deleted") override val isDeleted: Boolean = false,
) : SyncedEntity

@Serializable
@Entity(tableName = "debts", indices = [Index("hlc")])
data class DebtEntity(
    @PrimaryKey override val id: String,
    val name: String,
    val balanceMinor: Long,
    val aprBps: Int,
    val minPaymentMinor: Long,
    override val hlc: String,
    @ColumnInfo(name = "is_deleted") override val isDeleted: Boolean = false,
) : SyncedEntity

/** Stylus strokes drawn over a report; [id] is the report key such as "sankey:2026-11". */
@Serializable
@Entity(tableName = "annotations", indices = [Index("hlc")])
data class AnnotationEntity(
    @PrimaryKey override val id: String,
    val strokes: String,
    override val hlc: String,
    @ColumnInfo(name = "is_deleted") override val isDeleted: Boolean = false,
) : SyncedEntity

data class AccountWithBalance(
    @androidx.room.Embedded val account: AccountEntity,
    @ColumnInfo(name = "balance_minor") val balanceMinor: Long,
)
