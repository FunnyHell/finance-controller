package com.financecontroller.core.data.repository

import androidx.room.withTransaction
import com.financecontroller.core.database.FinanceDatabase
import com.financecontroller.core.database.dao.LoanDao
import com.financecontroller.core.database.dao.LoanRepaymentDao
import com.financecontroller.core.domain.model.Loan
import com.financecontroller.core.domain.model.LoanRepayment
import com.financecontroller.core.domain.repository.LoanRepository
import kotlinx.coroutines.flow.first
import com.financecontroller.core.database.dao.AccountDao
import com.financecontroller.core.database.dao.AnnotationDao
import com.financecontroller.core.database.dao.CategoryDao
import com.financecontroller.core.database.dao.DebtDao
import com.financecontroller.core.database.dao.IncomeScheduleDao
import com.financecontroller.core.database.dao.ObligationDao
import com.financecontroller.core.database.dao.TransactionDao
import com.financecontroller.core.database.entity.AnnotationEntity
import com.financecontroller.core.domain.model.Account
import com.financecontroller.core.domain.model.Category
import com.financecontroller.core.domain.model.Debt
import com.financecontroller.core.domain.model.IncomeSchedule
import com.financecontroller.core.domain.model.Obligation
import com.financecontroller.core.domain.model.Transaction
import com.financecontroller.core.domain.repository.AccountRepository
import com.financecontroller.core.domain.repository.AnnotationRepository
import com.financecontroller.core.domain.repository.CategoryRepository
import com.financecontroller.core.domain.repository.DebtRepository
import com.financecontroller.core.domain.repository.IncomeScheduleRepository
import com.financecontroller.core.domain.repository.ObligationRepository
import com.financecontroller.core.domain.repository.TransactionRepository
import com.financecontroller.core.domain.sync.HlcSource
import com.financecontroller.core.domain.util.DataChangeBus
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

@Singleton
class AccountRepositoryImpl @Inject constructor(
    private val dao: AccountDao,
    private val hlc: HlcSource,
    private val bus: DataChangeBus,
) : AccountRepository {
    override fun observeAll(): Flow<List<Account>> = dao.observeWithBalance()
        .map { rows -> rows.map { it.toDomain() }.sortedWith(compareBy({ it.type.ordinal }, { it.name })) }
        .distinctUntilChanged()

    override suspend fun upsert(account: Account) {
        dao.upsert(account.toEntity(hlc.next()))
        bus.notifyChanged()
    }

    override suspend fun delete(id: String) {
        dao.softDelete(id, hlc.next())
        bus.notifyChanged()
    }
}

@Singleton
class CategoryRepositoryImpl @Inject constructor(
    private val dao: CategoryDao,
    private val hlc: HlcSource,
    private val bus: DataChangeBus,
) : CategoryRepository {
    override fun observeAll(): Flow<List<Category>> = dao.observeAll().map { rows -> rows.map { it.toDomain() } }

    override suspend fun upsert(category: Category) {
        dao.upsert(category.toEntity(hlc.next()))
        bus.notifyChanged()
    }

    override suspend fun delete(id: String) {
        dao.softDelete(id, hlc.next())
        bus.notifyChanged()
    }
}

@Singleton
class TransactionRepositoryImpl @Inject constructor(
    private val dao: TransactionDao,
    private val hlc: HlcSource,
    private val bus: DataChangeBus,
) : TransactionRepository {
    override fun observeBetween(fromMillis: Long, toMillisExclusive: Long): Flow<List<Transaction>> =
        dao.observeBetween(fromMillis, toMillisExclusive).map { rows -> rows.map { it.toDomain() } }

    override fun observeRecent(limit: Int): Flow<List<Transaction>> =
        dao.observeRecent(limit).map { rows -> rows.map { it.toDomain() } }

    override suspend fun get(id: String): Transaction? = dao.find(id)?.takeIf { !it.isDeleted }?.toDomain()

    override suspend fun hasForAccount(accountId: String): Boolean = dao.hasForAccount(accountId)

    override suspend fun upsert(transaction: Transaction) {
        dao.upsert(transaction.toEntity(hlc.next()))
        bus.notifyChanged()
    }

    override suspend fun delete(id: String) {
        dao.softDelete(id, hlc.next())
        bus.notifyChanged()
    }
}

@Singleton
class ObligationRepositoryImpl @Inject constructor(
    private val dao: ObligationDao,
    private val hlc: HlcSource,
    private val bus: DataChangeBus,
) : ObligationRepository {
    override fun observeAll(): Flow<List<Obligation>> = dao.observeAll().map { rows -> rows.map { it.toDomain() } }

    override suspend fun get(id: String): Obligation? = dao.find(id)?.takeIf { !it.isDeleted }?.toDomain()

    override suspend fun upsert(obligation: Obligation) {
        dao.upsert(obligation.toEntity(hlc.next()))
        bus.notifyChanged()
    }

    override suspend fun delete(id: String) {
        dao.softDelete(id, hlc.next())
        bus.notifyChanged()
    }
}

@Singleton
class IncomeScheduleRepositoryImpl @Inject constructor(
    private val dao: IncomeScheduleDao,
    private val hlc: HlcSource,
    private val bus: DataChangeBus,
) : IncomeScheduleRepository {
    override fun observeAll(): Flow<List<IncomeSchedule>> = dao.observeAll().map { rows -> rows.map { it.toDomain() } }

    override suspend fun upsert(schedule: IncomeSchedule) {
        dao.upsert(schedule.toEntity(hlc.next()))
        bus.notifyChanged()
    }

    override suspend fun delete(id: String) {
        dao.softDelete(id, hlc.next())
        bus.notifyChanged()
    }
}

@Singleton
class DebtRepositoryImpl @Inject constructor(
    private val dao: DebtDao,
    private val hlc: HlcSource,
    private val bus: DataChangeBus,
) : DebtRepository {
    override fun observeAll(): Flow<List<Debt>> = dao.observeAll().map { rows -> rows.map { it.toDomain() } }

    override suspend fun get(id: String): Debt? = dao.find(id)?.takeIf { !it.isDeleted }?.toDomain()

    override suspend fun upsert(debt: Debt) {
        dao.upsert(debt.toEntity(hlc.next()))
        bus.notifyChanged()
    }

    override suspend fun delete(id: String) {
        dao.softDelete(id, hlc.next())
        bus.notifyChanged()
    }
}

@Singleton
class LoanRepositoryImpl @Inject constructor(
    private val db: FinanceDatabase,
    private val dao: LoanDao,
    private val repaymentDao: LoanRepaymentDao,
    private val hlc: HlcSource,
    private val bus: DataChangeBus,
) : LoanRepository {
    override fun observeAll(): Flow<List<Loan>> =
        combine(dao.observeAll(), repaymentDao.observeActive()) { loans, repayments ->
            val byLoan = repayments.map { it.toDomain() }.groupBy { it.loanId }
            loans.map { it.toDomain(byLoan[it.id].orEmpty()) }
        }.distinctUntilChanged()

    override suspend fun get(id: String): Loan? = observeAll().first().firstOrNull { it.id == id }

    override suspend fun upsert(loan: Loan) {
        dao.upsert(loan.toEntity(hlc.next()))
        bus.notifyChanged()
    }

    override suspend fun delete(id: String) {
        db.withTransaction {
            repaymentDao.idsForLoan(id).forEach { repaymentDao.softDelete(it, hlc.next()) }
            dao.softDelete(id, hlc.next())
        }
        bus.notifyChanged()
    }

    override suspend fun getRepayment(id: String): LoanRepayment? = repaymentDao.find(id)?.takeIf { !it.isDeleted }?.toDomain()

    override suspend fun upsertRepayment(repayment: LoanRepayment) {
        repaymentDao.upsert(repayment.toEntity(hlc.next()))
        bus.notifyChanged()
    }

    override suspend fun deleteRepayment(id: String) {
        repaymentDao.softDelete(id, hlc.next())
        bus.notifyChanged()
    }
}

@Singleton
class AnnotationRepositoryImpl @Inject constructor(
    private val dao: AnnotationDao,
    private val hlc: HlcSource,
) : AnnotationRepository {
    override fun observe(key: String): Flow<String?> = dao.observe(key).map { it?.strokes }.distinctUntilChanged()

    override suspend fun save(key: String, strokes: String) {
        dao.upsert(AnnotationEntity(id = key, strokes = strokes, hlc = hlc.next()))
    }
}
