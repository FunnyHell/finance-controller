package com.financecontroller.core.data.sync

import androidx.room.withTransaction
import com.financecontroller.core.database.FinanceDatabase
import com.financecontroller.core.database.entity.AccountEntity
import com.financecontroller.core.database.entity.AnnotationEntity
import com.financecontroller.core.database.entity.CategoryEntity
import com.financecontroller.core.database.entity.DebtEntity
import com.financecontroller.core.database.entity.LoanEntity
import com.financecontroller.core.database.entity.LoanRepaymentEntity
import com.financecontroller.core.database.entity.IncomeScheduleEntity
import com.financecontroller.core.database.entity.ObligationEntity
import com.financecontroller.core.database.entity.SyncedEntity
import com.financecontroller.core.database.entity.TransactionEntity
import com.financecontroller.core.domain.sync.ChangeRecord
import com.financecontroller.core.domain.sync.HlcSource
import com.financecontroller.core.domain.sync.SyncStore
import com.financecontroller.core.domain.util.DataChangeBus
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json

/**
 * Row-level delta source and last-writer-wins merge target for the sync engine.
 * A row is replaced only by a strictly newer HLC, so replays and echoes are harmless.
 */
@Singleton
class RoomSyncStore @Inject constructor(
    private val db: FinanceDatabase,
    private val hlc: HlcSource,
    private val bus: DataChangeBus,
) : SyncStore {

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private class Table<E : SyncedEntity>(
        val name: String,
        val serializer: KSerializer<E>,
        val changedSince: suspend (String) -> List<E>,
        val find: suspend (String) -> E?,
        val upsert: suspend (E) -> Unit,
    )

    private val tables: List<Table<out SyncedEntity>> = listOf(
        Table("accounts", AccountEntity.serializer(), db.accountDao()::changedSince, db.accountDao()::find, db.accountDao()::upsert),
        Table("categories", CategoryEntity.serializer(), db.categoryDao()::changedSince, db.categoryDao()::find, db.categoryDao()::upsert),
        Table("transactions", TransactionEntity.serializer(), db.transactionDao()::changedSince, db.transactionDao()::find, db.transactionDao()::upsert),
        Table("obligations", ObligationEntity.serializer(), db.obligationDao()::changedSince, db.obligationDao()::find, db.obligationDao()::upsert),
        Table("income_schedules", IncomeScheduleEntity.serializer(), db.incomeScheduleDao()::changedSince, db.incomeScheduleDao()::find, db.incomeScheduleDao()::upsert),
        Table("debts", DebtEntity.serializer(), db.debtDao()::changedSince, db.debtDao()::find, db.debtDao()::upsert),
        Table("loans", LoanEntity.serializer(), db.loanDao()::changedSince, db.loanDao()::find, db.loanDao()::upsert),
        Table("loan_repayments", LoanRepaymentEntity.serializer(), db.loanRepaymentDao()::changedSince, db.loanRepaymentDao()::find, db.loanRepaymentDao()::upsert),
        Table("annotations", AnnotationEntity.serializer(), db.annotationDao()::changedSince, db.annotationDao()::find, db.annotationDao()::upsert),
    )

    override suspend fun changesSince(hlc: String?): List<ChangeRecord> {
        val since = hlc ?: ""
        return tables.flatMap { table -> collect(table, since) }.sortedBy { it.hlc }
    }

    private suspend fun <E : SyncedEntity> collect(table: Table<E>, since: String): List<ChangeRecord> =
        table.changedSince(since).map { entity ->
            ChangeRecord(table.name, entity.id, entity.hlc, entity.isDeleted, json.encodeToString(table.serializer, entity))
        }

    override suspend fun apply(changes: List<ChangeRecord>): Int {
        if (changes.isEmpty()) return 0
        var applied = 0
        db.withTransaction {
            changes.forEach { change ->
                val table = tables.firstOrNull { it.name == change.table } ?: return@forEach
                if (merge(table, change)) applied++
            }
        }
        changes.maxByOrNull { it.hlc }?.let { hlc.observe(it.hlc) }
        if (applied > 0) bus.notifyChanged()
        return applied
    }

    private suspend fun <E : SyncedEntity> merge(table: Table<E>, change: ChangeRecord): Boolean {
        val incoming = runCatching { json.decodeFromString(table.serializer, change.payload) }.getOrNull() ?: return false
        if (incoming.id != change.id) return false
        val local = table.find(incoming.id)
        if (local != null && local.hlc >= incoming.hlc) return false
        table.upsert(incoming)
        return true
    }
}
