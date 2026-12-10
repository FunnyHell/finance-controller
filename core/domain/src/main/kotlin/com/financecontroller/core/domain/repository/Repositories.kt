package com.financecontroller.core.domain.repository

import com.financecontroller.core.domain.model.Account
import com.financecontroller.core.domain.model.AppSettings
import com.financecontroller.core.domain.model.Category
import com.financecontroller.core.domain.model.Debt
import com.financecontroller.core.domain.model.IncomeSchedule
import com.financecontroller.core.domain.model.Loan
import com.financecontroller.core.domain.model.LoanRepayment
import com.financecontroller.core.domain.model.Obligation
import com.financecontroller.core.domain.model.Transaction
import kotlinx.coroutines.flow.Flow

interface AccountRepository {
    fun observeAll(): Flow<List<Account>>
    suspend fun upsert(account: Account)
    suspend fun delete(id: String)
}

interface CategoryRepository {
    fun observeAll(): Flow<List<Category>>
    suspend fun upsert(category: Category)
    suspend fun delete(id: String)
}

interface TransactionRepository {
    fun observeBetween(fromMillis: Long, toMillisExclusive: Long): Flow<List<Transaction>>
    fun observeRecent(limit: Int): Flow<List<Transaction>>
    suspend fun get(id: String): Transaction?
    suspend fun hasForAccount(accountId: String): Boolean
    suspend fun upsert(transaction: Transaction)
    suspend fun delete(id: String)
}

interface ObligationRepository {
    fun observeAll(): Flow<List<Obligation>>
    suspend fun get(id: String): Obligation?
    suspend fun upsert(obligation: Obligation)
    suspend fun delete(id: String)
}

interface IncomeScheduleRepository {
    fun observeAll(): Flow<List<IncomeSchedule>>
    suspend fun upsert(schedule: IncomeSchedule)
    suspend fun delete(id: String)
}

interface DebtRepository {
    fun observeAll(): Flow<List<Debt>>
    suspend fun get(id: String): Debt?
    suspend fun upsert(debt: Debt)
    suspend fun delete(id: String)
}

interface LoanRepository {
    /** Все долги вместе с историей возвратов. */
    fun observeAll(): Flow<List<Loan>>
    suspend fun get(id: String): Loan?

    /** Сохраняет поля долга; история возвратов хранится отдельно. */
    suspend fun upsert(loan: Loan)

    /** Удаляет долг и все его возвраты. */
    suspend fun delete(id: String)
    suspend fun getRepayment(id: String): LoanRepayment?
    suspend fun upsertRepayment(repayment: LoanRepayment)
    suspend fun deleteRepayment(id: String)
}

interface AnnotationRepository {
    fun observe(key: String): Flow<String?>
    suspend fun save(key: String, strokes: String)
}

interface SettingsRepository {
    val settings: Flow<AppSettings>
    suspend fun update(transform: (AppSettings) -> AppSettings)
}
