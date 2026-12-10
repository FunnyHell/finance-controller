package com.financecontroller.core.database

import android.content.Context
import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.financecontroller.core.database.dao.AccountDao
import com.financecontroller.core.database.dao.AnnotationDao
import com.financecontroller.core.database.dao.CategoryDao
import com.financecontroller.core.database.dao.DebtDao
import com.financecontroller.core.database.dao.LoanDao
import com.financecontroller.core.database.dao.LoanRepaymentDao
import com.financecontroller.core.database.dao.IncomeScheduleDao
import com.financecontroller.core.database.dao.ObligationDao
import com.financecontroller.core.database.dao.TransactionDao
import com.financecontroller.core.database.entity.AccountEntity
import com.financecontroller.core.database.entity.AnnotationEntity
import com.financecontroller.core.database.entity.CategoryEntity
import com.financecontroller.core.database.entity.DebtEntity
import com.financecontroller.core.database.entity.LoanEntity
import com.financecontroller.core.database.entity.LoanRepaymentEntity
import com.financecontroller.core.database.entity.IncomeScheduleEntity
import com.financecontroller.core.database.entity.ObligationEntity
import com.financecontroller.core.database.entity.TransactionEntity

@Database(
    entities = [
        AccountEntity::class,
        CategoryEntity::class,
        TransactionEntity::class,
        ObligationEntity::class,
        IncomeScheduleEntity::class,
        DebtEntity::class,
        LoanEntity::class,
        LoanRepaymentEntity::class,
        AnnotationEntity::class,
    ],
    version = 7,
    exportSchema = false,
)
abstract class FinanceDatabase : RoomDatabase() {
    abstract fun accountDao(): AccountDao
    abstract fun categoryDao(): CategoryDao
    abstract fun transactionDao(): TransactionDao
    abstract fun obligationDao(): ObligationDao
    abstract fun incomeScheduleDao(): IncomeScheduleDao
    abstract fun debtDao(): DebtDao
    abstract fun loanDao(): LoanDao
    abstract fun loanRepaymentDao(): LoanRepaymentDao
    abstract fun annotationDao(): AnnotationDao

    companion object {
        const val NAME = "finance.db"
    }
}

/**
 * First-run rows. Ids are fixed and the HLC is the lowest possible value, so two devices that
 * were both set up before pairing converge on one set of defaults and any real edit wins.
 * Names are taken in the language the app runs in on first launch.
 */
internal class SeedData(private val context: Context) : RoomDatabase.Callback() {

    override fun onCreate(db: SupportSQLiteDatabase) {
        listOf(
            Triple("acc-card", R.string.seed_account_card, "CARD"),
            Triple("acc-cash", R.string.seed_account_cash, "CASH"),
            Triple("acc-savings", R.string.seed_account_savings, "SAVINGS"),
        ).forEach { (id, name, type) ->
            db.execSQL(
                "INSERT OR IGNORE INTO accounts (id, name, type, openingBalanceMinor, hlc, is_deleted) VALUES (?, ?, ?, 0, ?, 0)",
                arrayOf<Any>(id, context.getString(name), type, SEED_HLC),
            )
        }
        insertCategories(db, context, EXPENSE_CATEGORIES + INCOME_CATEGORIES)
    }

    companion object {
        private const val SEED_HLC = "000000000000000-0000-seed"

        private class SeedCategory(val id: String, val name: Int, val bucket: String, val color: Long)

        private val EXPENSE_CATEGORIES = listOf(
            SeedCategory("cat-groceries", R.string.seed_category_groceries, "VARIABLE", 0xFF4CC38AL),
            SeedCategory("cat-eating-out", R.string.seed_category_eating_out, "VARIABLE", 0xFFFFB547L),
            SeedCategory("cat-transport", R.string.seed_category_transport, "VARIABLE", 0xFF5AA9FFL),
            SeedCategory("cat-health", R.string.seed_category_health, "VARIABLE", 0xFFFF7A7AL),
            SeedCategory("cat-fun", R.string.seed_category_fun, "VARIABLE", 0xFFC792EAL),
            SeedCategory("cat-shopping", R.string.seed_category_shopping, "VARIABLE", 0xFFFF9F6EL),
            SeedCategory("cat-rent", R.string.seed_category_rent, "FIXED", 0xFF8E7CFFL),
            SeedCategory("cat-utilities", R.string.seed_category_utilities, "FIXED", 0xFF6F8CFFL),
            SeedCategory("cat-subscriptions", R.string.seed_category_subscriptions, "FIXED", 0xFF9AA5FFL),
            SeedCategory("cat-debt", R.string.seed_category_debt, "DEBT", 0xFFFF6B6BL),
            SeedCategory("cat-savings", R.string.seed_category_savings, "SAVINGS", 0xFF35C9D6L),
        )

        private val INCOME_CATEGORIES = listOf(
            SeedCategory("cat-income-salary", R.string.seed_category_salary, "INCOME", 0xFF36C28BL),
            SeedCategory("cat-income-other", R.string.seed_category_other_income, "INCOME", 0xFF7FD6A8L),
        )

        private fun insertCategories(db: SupportSQLiteDatabase, context: Context, categories: List<SeedCategory>) {
            categories.forEachIndexed { index, category ->
                db.execSQL(
                    "INSERT OR IGNORE INTO categories (id, name, bucket, colorArgb, sortOrder, hlc, is_deleted) VALUES (?, ?, ?, ?, ?, ?, 0)",
                    arrayOf<Any>(category.id, context.getString(category.name), category.bucket, category.color, index, SEED_HLC),
                )
            }
        }

        /** Version 2 drops the tutoring ledger and adds income categories. */
        fun migration1to2(context: Context) = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("DROP TABLE IF EXISTS students")
                insertCategories(db, context, INCOME_CATEGORIES)
            }
        }

        /**
         * Версия 7: история частичных возвратов, контакт и валюта долга.
         * Старые возвраты (операции LOAN_IN/LOAN_OUT по долгу в обратную сторону) переносятся в loan_repayments.
         * Id и HLC перенесённых строк выводятся из операции, поэтому два устройства после миграции
         * получают одинаковые строки и синхронизация не плодит дубликатов.
         */
        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE loans ADD COLUMN `contact` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE loans ADD COLUMN `currency` TEXT")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `loan_repayments` (`id` TEXT NOT NULL, `loanId` TEXT NOT NULL, `amountMinor` INTEGER NOT NULL, " +
                        "`epochDay` INTEGER NOT NULL, `note` TEXT NOT NULL, `transactionId` TEXT, `hlc` TEXT NOT NULL, " +
                        "`is_deleted` INTEGER NOT NULL, PRIMARY KEY(`id`))",
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_loan_repayments_hlc` ON `loan_repayments` (`hlc`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_loan_repayments_loanId` ON `loan_repayments` (`loanId`)")
                db.execSQL(
                    "INSERT OR IGNORE INTO loan_repayments (id, loanId, amountMinor, epochDay, note, transactionId, hlc, is_deleted) " +
                        "SELECT 'tx:' || t.id, t.loanId, t.amountMinor, t.timestamp / $MILLIS_PER_DAY, t.note, t.id, t.hlc, 0 " +
                        "FROM transactions t JOIN loans l ON l.id = t.loanId " +
                        "WHERE t.is_deleted = 0 AND t.type = CASE l.direction WHEN 'LENT' THEN 'LOAN_IN' ELSE 'LOAN_OUT' END",
                )
            }
        }

        private const val MILLIS_PER_DAY = 86_400_000L

        /** Version 6 adds personal loans and credit card terms for the debt planner. */
        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE accounts ADD COLUMN creditAprBps INTEGER")
                db.execSQL("ALTER TABLE accounts ADD COLUMN creditMinPaymentMinor INTEGER")
                db.execSQL("ALTER TABLE transactions ADD COLUMN loanId TEXT")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `loans` (`id` TEXT NOT NULL, `direction` TEXT NOT NULL, `person` TEXT NOT NULL, " +
                        "`amountMinor` INTEGER NOT NULL, `startEpochDay` INTEGER NOT NULL, `dueEpochDay` INTEGER, `remind` INTEGER NOT NULL, " +
                        "`note` TEXT NOT NULL, `closed` INTEGER NOT NULL, `hlc` TEXT NOT NULL, `is_deleted` INTEGER NOT NULL, PRIMARY KEY(`id`))",
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_loans_hlc` ON `loans` (`hlc`)")
            }
        }

        /** Version 5 adds credit cards, account icons and transfers between accounts. */
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE accounts ADD COLUMN creditLimitMinor INTEGER")
                db.execSQL("ALTER TABLE accounts ADD COLUMN icon TEXT")
                db.execSQL("ALTER TABLE accounts ADD COLUMN colorArgb INTEGER")
                db.execSQL("ALTER TABLE transactions ADD COLUMN transferAccountId TEXT")
            }
        }

        /** Version 4 links accounts to card endings and banking apps. */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE accounts ADD COLUMN cardDigits TEXT")
                db.execSQL("ALTER TABLE accounts ADD COLUMN bankPackage TEXT")
            }
        }

        /** Version 3 remembers the day of the month a monthly bill belongs to. */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE obligations ADD COLUMN dayOfMonth INTEGER")
            }
        }
    }
}
