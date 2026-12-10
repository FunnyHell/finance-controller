package com.financecontroller.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.financecontroller.core.database.entity.AccountEntity
import com.financecontroller.core.database.entity.AccountWithBalance
import com.financecontroller.core.database.entity.AnnotationEntity
import com.financecontroller.core.database.entity.CategoryEntity
import com.financecontroller.core.database.entity.DebtEntity
import com.financecontroller.core.database.entity.IncomeScheduleEntity
import com.financecontroller.core.database.entity.LoanEntity
import com.financecontroller.core.database.entity.LoanRepaymentEntity
import com.financecontroller.core.database.entity.LoanRepaymentRow
import com.financecontroller.core.database.entity.ObligationEntity
import com.financecontroller.core.database.entity.TransactionEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface AccountDao {
    @Query(
        """
        SELECT a.*, a.openingBalanceMinor + COALESCE((
            SELECT SUM(CASE WHEN t.type IN ('INCOME', 'LOAN_IN') THEN t.amountMinor ELSE -t.amountMinor END)
            FROM transactions t WHERE t.accountId = a.id AND t.is_deleted = 0
        ), 0) + COALESCE((
            SELECT SUM(t.amountMinor)
            FROM transactions t WHERE t.transferAccountId = a.id AND t.type = 'TRANSFER' AND t.is_deleted = 0
        ), 0) AS balance_minor
        FROM accounts a WHERE a.is_deleted = 0
        """,
    )
    fun observeWithBalance(): Flow<List<AccountWithBalance>>

    @Query("SELECT * FROM accounts WHERE id = :id")
    suspend fun find(id: String): AccountEntity?

    @Query("SELECT * FROM accounts WHERE hlc > :hlc")
    suspend fun changedSince(hlc: String): List<AccountEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: AccountEntity)

    @Query("UPDATE accounts SET is_deleted = 1, hlc = :hlc WHERE id = :id")
    suspend fun softDelete(id: String, hlc: String)
}

@Dao
interface CategoryDao {
    @Query("SELECT * FROM categories WHERE is_deleted = 0 ORDER BY sortOrder, name")
    fun observeAll(): Flow<List<CategoryEntity>>

    @Query("SELECT * FROM categories WHERE id = :id")
    suspend fun find(id: String): CategoryEntity?

    @Query("SELECT * FROM categories WHERE hlc > :hlc")
    suspend fun changedSince(hlc: String): List<CategoryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: CategoryEntity)

    @Query("UPDATE categories SET is_deleted = 1, hlc = :hlc WHERE id = :id")
    suspend fun softDelete(id: String, hlc: String)
}

@Dao
interface TransactionDao {
    @Query("SELECT * FROM transactions WHERE is_deleted = 0 AND timestamp >= :from AND timestamp < :to ORDER BY timestamp DESC")
    fun observeBetween(from: Long, to: Long): Flow<List<TransactionEntity>>

    @Query("SELECT * FROM transactions WHERE is_deleted = 0 ORDER BY timestamp DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<TransactionEntity>>

    @Query("SELECT EXISTS(SELECT 1 FROM transactions WHERE accountId = :accountId AND is_deleted = 0)")
    suspend fun hasForAccount(accountId: String): Boolean

    @Query("SELECT * FROM transactions WHERE id = :id")
    suspend fun find(id: String): TransactionEntity?

    @Query("SELECT * FROM transactions WHERE hlc > :hlc")
    suspend fun changedSince(hlc: String): List<TransactionEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: TransactionEntity)

    @Query("UPDATE transactions SET is_deleted = 1, hlc = :hlc WHERE id = :id")
    suspend fun softDelete(id: String, hlc: String)
}

@Dao
interface ObligationDao {
    @Query("SELECT * FROM obligations WHERE is_deleted = 0 ORDER BY dueEpochDay")
    fun observeAll(): Flow<List<ObligationEntity>>

    @Query("SELECT * FROM obligations WHERE id = :id")
    suspend fun find(id: String): ObligationEntity?

    @Query("SELECT * FROM obligations WHERE hlc > :hlc")
    suspend fun changedSince(hlc: String): List<ObligationEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: ObligationEntity)

    @Query("UPDATE obligations SET is_deleted = 1, hlc = :hlc WHERE id = :id")
    suspend fun softDelete(id: String, hlc: String)
}

@Dao
interface IncomeScheduleDao {
    @Query("SELECT * FROM income_schedules WHERE is_deleted = 0 ORDER BY nextEpochDay")
    fun observeAll(): Flow<List<IncomeScheduleEntity>>

    @Query("SELECT * FROM income_schedules WHERE id = :id")
    suspend fun find(id: String): IncomeScheduleEntity?

    @Query("SELECT * FROM income_schedules WHERE hlc > :hlc")
    suspend fun changedSince(hlc: String): List<IncomeScheduleEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: IncomeScheduleEntity)

    @Query("UPDATE income_schedules SET is_deleted = 1, hlc = :hlc WHERE id = :id")
    suspend fun softDelete(id: String, hlc: String)
}

@Dao
interface DebtDao {
    @Query("SELECT * FROM debts WHERE is_deleted = 0 ORDER BY name")
    fun observeAll(): Flow<List<DebtEntity>>

    @Query("SELECT * FROM debts WHERE id = :id")
    suspend fun find(id: String): DebtEntity?

    @Query("SELECT * FROM debts WHERE hlc > :hlc")
    suspend fun changedSince(hlc: String): List<DebtEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: DebtEntity)

    @Query("UPDATE debts SET is_deleted = 1, hlc = :hlc WHERE id = :id")
    suspend fun softDelete(id: String, hlc: String)
}

@Dao
interface LoanDao {
    @Query("SELECT * FROM loans WHERE is_deleted = 0")
    fun observeAll(): Flow<List<LoanEntity>>

    @Query("SELECT * FROM loans WHERE id = :id")
    suspend fun find(id: String): LoanEntity?

    @Query("SELECT * FROM loans WHERE hlc > :hlc")
    suspend fun changedSince(hlc: String): List<LoanEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: LoanEntity)

    @Query("UPDATE loans SET is_deleted = 1, hlc = :hlc WHERE id = :id")
    suspend fun softDelete(id: String, hlc: String)
}

@Dao
interface LoanRepaymentDao {
    /**
     * Действующие возвраты. Проведённый возврат живёт, пока жива его операция по счёту, и берёт сумму из неё:
     * правка или удаление операции в истории сразу меняет остаток долга.
     */
    @Query(
        """
        SELECT r.*, COALESCE(t.amountMinor, r.amountMinor) AS effective_amount
        FROM loan_repayments r
        LEFT JOIN transactions t ON t.id = r.transactionId
        WHERE r.is_deleted = 0 AND (r.transactionId IS NULL OR (t.id IS NOT NULL AND t.is_deleted = 0))
        ORDER BY r.epochDay, r.hlc
        """,
    )
    fun observeActive(): Flow<List<LoanRepaymentRow>>

    @Query("SELECT * FROM loan_repayments WHERE id = :id")
    suspend fun find(id: String): LoanRepaymentEntity?

    @Query("SELECT id FROM loan_repayments WHERE loanId = :loanId AND is_deleted = 0")
    suspend fun idsForLoan(loanId: String): List<String>

    @Query("SELECT * FROM loan_repayments WHERE hlc > :hlc")
    suspend fun changedSince(hlc: String): List<LoanRepaymentEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: LoanRepaymentEntity)

    @Query("UPDATE loan_repayments SET is_deleted = 1, hlc = :hlc WHERE id = :id")
    suspend fun softDelete(id: String, hlc: String)
}

@Dao
interface AnnotationDao {
    @Query("SELECT * FROM annotations WHERE id = :id AND is_deleted = 0")
    fun observe(id: String): Flow<AnnotationEntity?>

    @Query("SELECT * FROM annotations WHERE id = :id")
    suspend fun find(id: String): AnnotationEntity?

    @Query("SELECT * FROM annotations WHERE hlc > :hlc")
    suspend fun changedSince(hlc: String): List<AnnotationEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: AnnotationEntity)
}
