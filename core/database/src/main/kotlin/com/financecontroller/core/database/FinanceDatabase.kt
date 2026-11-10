package com.financecontroller.core.database

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import com.financecontroller.core.database.dao.AccountDao
import com.financecontroller.core.database.dao.AnnotationDao
import com.financecontroller.core.database.dao.CategoryDao
import com.financecontroller.core.database.dao.DebtDao
import com.financecontroller.core.database.dao.IncomeScheduleDao
import com.financecontroller.core.database.dao.ObligationDao
import com.financecontroller.core.database.dao.StudentDao
import com.financecontroller.core.database.dao.TransactionDao
import com.financecontroller.core.database.entity.AccountEntity
import com.financecontroller.core.database.entity.AnnotationEntity
import com.financecontroller.core.database.entity.CategoryEntity
import com.financecontroller.core.database.entity.DebtEntity
import com.financecontroller.core.database.entity.IncomeScheduleEntity
import com.financecontroller.core.database.entity.ObligationEntity
import com.financecontroller.core.database.entity.StudentEntity
import com.financecontroller.core.database.entity.TransactionEntity

@Database(
    entities = [
        AccountEntity::class,
        CategoryEntity::class,
        TransactionEntity::class,
        ObligationEntity::class,
        IncomeScheduleEntity::class,
        DebtEntity::class,
        StudentEntity::class,
        AnnotationEntity::class,
    ],
    version = 1,
    exportSchema = false,
)
abstract class FinanceDatabase : RoomDatabase() {
    abstract fun accountDao(): AccountDao
    abstract fun categoryDao(): CategoryDao
    abstract fun transactionDao(): TransactionDao
    abstract fun obligationDao(): ObligationDao
    abstract fun incomeScheduleDao(): IncomeScheduleDao
    abstract fun debtDao(): DebtDao
    abstract fun studentDao(): StudentDao
    abstract fun annotationDao(): AnnotationDao

    companion object {
        const val NAME = "finance.db"
    }
}

/**
 * First-run rows. Ids are fixed and the HLC is the lowest possible value, so two devices that
 * were both set up before pairing converge on one set of defaults and any real edit wins.
 */
internal object SeedData : RoomDatabase.Callback() {

    private const val SEED_HLC = "000000000000000-0000-seed"

    override fun onCreate(db: SupportSQLiteDatabase) {
        listOf(
            Triple("acc-card", "Card", "CARD"),
            Triple("acc-cash", "Cash", "CASH"),
            Triple("acc-savings", "Savings", "SAVINGS"),
        ).forEach { (id, name, type) ->
            db.execSQL(
                "INSERT OR IGNORE INTO accounts (id, name, type, openingBalanceMinor, hlc, is_deleted) VALUES (?, ?, ?, 0, ?, 0)",
                arrayOf<Any>(id, name, type, SEED_HLC),
            )
        }
        val categories = listOf(
            arrayOf<Any>("cat-groceries", "Groceries", "VARIABLE", 0xFF4CC38AL),
            arrayOf<Any>("cat-eating-out", "Eating out", "VARIABLE", 0xFFFFB547L),
            arrayOf<Any>("cat-transport", "Transport", "VARIABLE", 0xFF5AA9FFL),
            arrayOf<Any>("cat-health", "Health", "VARIABLE", 0xFFFF7A7AL),
            arrayOf<Any>("cat-fun", "Fun", "VARIABLE", 0xFFC792EAL),
            arrayOf<Any>("cat-shopping", "Shopping", "VARIABLE", 0xFFFF9F6EL),
            arrayOf<Any>("cat-rent", "Rent", "FIXED", 0xFF8E7CFFL),
            arrayOf<Any>("cat-utilities", "Utilities", "FIXED", 0xFF6F8CFFL),
            arrayOf<Any>("cat-subscriptions", "Subscriptions", "FIXED", 0xFF9AA5FFL),
            arrayOf<Any>("cat-debt", "Debt service", "DEBT", 0xFFFF6B6BL),
            arrayOf<Any>("cat-savings", "Savings", "SAVINGS", 0xFF35C9D6L),
        )
        categories.forEachIndexed { index, row ->
            db.execSQL(
                "INSERT OR IGNORE INTO categories (id, name, bucket, colorArgb, sortOrder, hlc, is_deleted) VALUES (?, ?, ?, ?, ?, ?, 0)",
                arrayOf<Any>(row[0], row[1], row[2], row[3], index, SEED_HLC),
            )
        }
    }
}
