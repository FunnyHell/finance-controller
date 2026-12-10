package com.financecontroller.core.database

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Миграция 6 → 7 на настоящем SQLite: старая база создаётся по схеме версии 6 с данными,
 * затем Room открывает её как версию 7, прогоняет миграцию и сверяет итоговую схему с сущностями
 * (несовпадение схемы бросает исключение). Шифрование SQLCipher на схему не влияет, поэтому здесь не используется.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MigrationTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val name = "migration-test.db"

    @Before
    fun clean() {
        context.deleteDatabase(name)
    }

    @After
    fun tearDown() {
        context.deleteDatabase(name)
    }

    private fun createVersion6(fill: (SupportSQLiteDatabase) -> Unit) {
        val config = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(name)
            .callback(object : SupportSQLiteOpenHelper.Callback(6) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    V6_SCHEMA.forEach(db::execSQL)
                }

                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            })
            .build()
        val helper = FrameworkSQLiteOpenHelperFactory().create(config)
        fill(helper.writableDatabase)
        helper.close()
    }

    private fun openVersion7(): FinanceDatabase = Room.databaseBuilder(context, FinanceDatabase::class.java, name)
        .addMigrations(SeedData.MIGRATION_6_7)
        .allowMainThreadQueries()
        .build()

    @Test
    fun migrationKeepsDataAndMovesRepaymentsIntoHistory() = runBlocking {
        val day = 20_000L
        val ts = day * 86_400_000L + 3_600_000L
        createVersion6 { db ->
            db.execSQL("INSERT INTO accounts (id, name, type, openingBalanceMinor, hlc, is_deleted) VALUES ('card', 'Карта', 'CARD', 100000, 'h0', 0)")
            db.execSQL("INSERT INTO loans (id, direction, person, amountMinor, startEpochDay, dueEpochDay, remind, note, closed, hlc, is_deleted) VALUES ('L1', 'LENT', 'Петя', 10000, $day, ${day + 30}, 1, 'на ремонт', 0, 'h1', 0)")
            db.execSQL("INSERT INTO loans (id, direction, person, amountMinor, startEpochDay, dueEpochDay, remind, note, closed, hlc, is_deleted) VALUES ('L2', 'BORROWED', 'Маша', 5000, $day, NULL, 0, '', 0, 'h2', 0)")
            val tx = listOf(
                // id, type, amount, loanId, deleted
                arrayOf<Any?>("t1", "LOAN_OUT", 10000, "L1", 0), // выдача L1 — не возврат
                arrayOf<Any?>("t2", "LOAN_IN", 3000, "L1", 0), // возврат по L1
                arrayOf<Any?>("t3", "LOAN_IN", 2000, "L1", 1), // удалённый возврат — не переносится
                arrayOf<Any?>("t4", "LOAN_IN", 5000, "L2", 0), // получение L2 — не возврат
                arrayOf<Any?>("t5", "LOAN_OUT", 1000, "L2", 0), // возврат по L2
                arrayOf<Any?>("t6", "EXPENSE", 700, null, 0),
            )
            tx.forEachIndexed { i, row ->
                db.execSQL(
                    "INSERT INTO transactions (id, type, amountMinor, accountId, note, merchant, timestamp, isImpulse, source, hlc, is_deleted, loanId) " +
                        "VALUES (?, ?, ?, 'card', 'n$i', '', $ts, 0, 'MANUAL', ?, ?, ?)",
                    arrayOf(row[0], row[1], row[2], "hx$i", row[4], row[3]),
                )
            }
        }

        val db = openVersion7()
        try {
            val l1 = db.loanDao().find("L1")!!
            assertEquals("Петя", l1.person)
            assertEquals("на ремонт", l1.note)
            assertEquals(day + 30, l1.dueEpochDay)
            assertEquals("", l1.contact)
            assertNull(l1.currency)
            assertEquals(2, db.loanDao().observeAll().first().size)
            assertEquals(1, db.accountDao().observeWithBalance().first().size)
            assertEquals(5, db.transactionDao().observeRecent(100).first().size)

            val repayments = db.loanRepaymentDao().observeActive().first().associateBy { it.repayment.id }
            assertEquals(setOf("tx:t2", "tx:t5"), repayments.keys)
            val r2 = repayments.getValue("tx:t2")
            assertEquals("L1", r2.repayment.loanId)
            assertEquals(3000L, r2.effectiveAmountMinor)
            assertEquals(day, r2.repayment.epochDay)
            assertEquals("t2", r2.repayment.transactionId)
            // HLC берётся из операции: на втором устройстве миграция даст ту же строку.
            assertEquals("hx1", r2.repayment.hlc)
            assertEquals(1000L, repayments.getValue("tx:t5").effectiveAmountMinor)

            // Правка операции меняет сумму возврата, удаление операции убирает возврат.
            val t5 = db.transactionDao().find("t5")!!
            db.transactionDao().upsert(t5.copy(amountMinor = 1500, hlc = "hz1"))
            db.transactionDao().softDelete("t2", "hz2")
            val after = db.loanRepaymentDao().observeActive().first()
            assertEquals(listOf("tx:t5" to 1500L), after.map { it.repayment.id to it.effectiveAmountMinor })
        } finally {
            db.close()
        }
    }

    @Test
    fun emptyVersion6DatabaseMigratesToAValidSchema() = runBlocking {
        createVersion6 { }
        val db = openVersion7()
        try {
            assertEquals(0, db.loanRepaymentDao().observeActive().first().size)
            assertEquals(0, db.loanDao().observeAll().first().size)
        } finally {
            db.close()
        }
    }

    private companion object {
        /** Схема версии 6 в точности как её создавал Room (FinanceDatabase_Impl до появления loan_repayments). */
        val V6_SCHEMA = listOf(
            "CREATE TABLE IF NOT EXISTS `accounts` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `type` TEXT NOT NULL, `openingBalanceMinor` INTEGER NOT NULL, `hlc` TEXT NOT NULL, `is_deleted` INTEGER NOT NULL, `cardDigits` TEXT, `bankPackage` TEXT, `creditLimitMinor` INTEGER, `creditAprBps` INTEGER, `creditMinPaymentMinor` INTEGER, `icon` TEXT, `colorArgb` INTEGER, PRIMARY KEY(`id`))",
            "CREATE INDEX IF NOT EXISTS `index_accounts_hlc` ON `accounts` (`hlc`)",
            "CREATE TABLE IF NOT EXISTS `categories` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `bucket` TEXT NOT NULL, `colorArgb` INTEGER NOT NULL, `sortOrder` INTEGER NOT NULL, `hlc` TEXT NOT NULL, `is_deleted` INTEGER NOT NULL, PRIMARY KEY(`id`))",
            "CREATE INDEX IF NOT EXISTS `index_categories_hlc` ON `categories` (`hlc`)",
            "CREATE TABLE IF NOT EXISTS `transactions` (`id` TEXT NOT NULL, `type` TEXT NOT NULL, `amountMinor` INTEGER NOT NULL, `accountId` TEXT NOT NULL, `categoryId` TEXT, `note` TEXT NOT NULL, `merchant` TEXT NOT NULL, `timestamp` INTEGER NOT NULL, `isImpulse` INTEGER NOT NULL, `source` TEXT NOT NULL, `incomeSource` TEXT, `obligationId` TEXT, `hlc` TEXT NOT NULL, `is_deleted` INTEGER NOT NULL, `transferAccountId` TEXT, `loanId` TEXT, PRIMARY KEY(`id`))",
            "CREATE INDEX IF NOT EXISTS `index_transactions_hlc` ON `transactions` (`hlc`)",
            "CREATE INDEX IF NOT EXISTS `index_transactions_timestamp` ON `transactions` (`timestamp`)",
            "CREATE INDEX IF NOT EXISTS `index_transactions_accountId` ON `transactions` (`accountId`)",
            "CREATE TABLE IF NOT EXISTS `obligations` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `amountMinor` INTEGER NOT NULL, `bucket` TEXT NOT NULL, `categoryId` TEXT, `accountId` TEXT, `debtId` TEXT, `dueEpochDay` INTEGER NOT NULL, `recurrence` TEXT NOT NULL, `isPaid` INTEGER NOT NULL, `dayOfMonth` INTEGER, `hlc` TEXT NOT NULL, `is_deleted` INTEGER NOT NULL, PRIMARY KEY(`id`))",
            "CREATE INDEX IF NOT EXISTS `index_obligations_hlc` ON `obligations` (`hlc`)",
            "CREATE TABLE IF NOT EXISTS `income_schedules` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `amountMinor` INTEGER NOT NULL, `accountId` TEXT, `nextEpochDay` INTEGER NOT NULL, `recurrence` TEXT NOT NULL, `hlc` TEXT NOT NULL, `is_deleted` INTEGER NOT NULL, PRIMARY KEY(`id`))",
            "CREATE INDEX IF NOT EXISTS `index_income_schedules_hlc` ON `income_schedules` (`hlc`)",
            "CREATE TABLE IF NOT EXISTS `debts` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `balanceMinor` INTEGER NOT NULL, `aprBps` INTEGER NOT NULL, `minPaymentMinor` INTEGER NOT NULL, `hlc` TEXT NOT NULL, `is_deleted` INTEGER NOT NULL, PRIMARY KEY(`id`))",
            "CREATE INDEX IF NOT EXISTS `index_debts_hlc` ON `debts` (`hlc`)",
            "CREATE TABLE IF NOT EXISTS `loans` (`id` TEXT NOT NULL, `direction` TEXT NOT NULL, `person` TEXT NOT NULL, `amountMinor` INTEGER NOT NULL, `startEpochDay` INTEGER NOT NULL, `dueEpochDay` INTEGER, `remind` INTEGER NOT NULL, `note` TEXT NOT NULL, `closed` INTEGER NOT NULL, `hlc` TEXT NOT NULL, `is_deleted` INTEGER NOT NULL, PRIMARY KEY(`id`))",
            "CREATE INDEX IF NOT EXISTS `index_loans_hlc` ON `loans` (`hlc`)",
            "CREATE TABLE IF NOT EXISTS `annotations` (`id` TEXT NOT NULL, `strokes` TEXT NOT NULL, `hlc` TEXT NOT NULL, `is_deleted` INTEGER NOT NULL, PRIMARY KEY(`id`))",
            "CREATE INDEX IF NOT EXISTS `index_annotations_hlc` ON `annotations` (`hlc`)",
        )
    }
}
