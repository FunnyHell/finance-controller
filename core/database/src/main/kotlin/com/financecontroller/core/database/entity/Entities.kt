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
) : SyncedEntity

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

@Serializable
@Entity(tableName = "students", indices = [Index("hlc")])
data class StudentEntity(
    @PrimaryKey override val id: String,
    val name: String,
    val packageSize: Int,
    val lessonsRemaining: Int,
    val packagePriceMinor: Long,
    val lessonsPerWeek: Int,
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
