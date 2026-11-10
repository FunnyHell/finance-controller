package com.financecontroller.core.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.financecontroller.core.data.repository.AccountRepositoryImpl
import com.financecontroller.core.data.repository.TransactionRepositoryImpl
import com.financecontroller.core.data.sync.RoomSyncStore
import com.financecontroller.core.database.FinanceDatabase
import com.financecontroller.core.domain.model.Account
import com.financecontroller.core.domain.model.AccountType
import com.financecontroller.core.domain.model.Transaction
import com.financecontroller.core.domain.model.TransactionType
import com.financecontroller.core.domain.sync.Hlc
import com.financecontroller.core.domain.sync.HlcSource
import com.financecontroller.core.domain.sync.HybridLogicalClock
import com.financecontroller.core.domain.util.DataChangeBus
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Two encrypted databases stand in for the phone and the tablet. */
@RunWith(AndroidJUnit4::class)
class SyncMergeTest {

    private class Device(context: Context, name: String, wallClock: () -> Long) {
        private val clock = HybridLogicalClock(name, wallClock)
        val hlc = object : HlcSource {
            override val nodeId: String = name
            override fun next(): String = clock.tick().encode()
            override fun observe(remote: String) {
                Hlc.parse(remote)?.let(clock::receive)
            }
            override fun current(): String = clock.current().encode()
        }
        val fileName = "sync-test-$name.db"
        val db: FinanceDatabase = run {
            context.deleteDatabase(fileName)
            Room.databaseBuilder(context, FinanceDatabase::class.java, fileName)
                .openHelperFactory(SupportOpenHelperFactory("passphrase-$name".toByteArray()))
                .build()
        }
        val bus = DataChangeBus()
        val accounts = AccountRepositoryImpl(db.accountDao(), hlc, bus)
        val transactions = TransactionRepositoryImpl(db.transactionDao(), hlc, bus)
        val store = RoomSyncStore(db, hlc, bus)
    }

    private lateinit var context: Context
    private lateinit var phone: Device
    private lateinit var tablet: Device

    @Before
    fun setUp() {
        System.loadLibrary("sqlcipher")
        context = ApplicationProvider.getApplicationContext()
        // The tablet clock runs five minutes behind: ordering must not depend on wall clocks agreeing.
        phone = Device(context, "phone") { System.currentTimeMillis() }
        tablet = Device(context, "tablet") { System.currentTimeMillis() - 300_000 }
    }

    @After
    fun tearDown() {
        listOf(phone, tablet).forEach { device ->
            device.db.close()
            context.deleteDatabase(device.fileName)
        }
    }

    @Test
    fun deltasMergeAndTombstonesSurviveReplay() = runBlocking {
        phone.accounts.upsert(Account("card", "Card", AccountType.CARD, 100_000))
        phone.transactions.upsert(Transaction("t1", TransactionType.EXPENSE, 45_000, "card", timestamp = 1_000))

        // Phone → tablet.
        val firstDelta = phone.store.changesSince(null)
        assertEquals(2, firstDelta.size)
        assertEquals(2, tablet.store.apply(firstDelta))
        assertEquals(55_000L, tablet.accounts.observeAll().first().single().balanceMinor)

        // Applying the same delta again changes nothing.
        assertEquals(0, tablet.store.apply(firstDelta))

        // The tablet deletes the transaction even though its wall clock is behind; the HLC still orders it later.
        val cursor = firstDelta.maxOf { it.hlc }
        tablet.transactions.delete("t1")
        val tombstones = tablet.store.changesSince(cursor)
        assertEquals(1, tombstones.size)
        assertTrue(tombstones.single().deleted)
        assertTrue(tombstones.single().hlc > cursor)

        // Tablet → phone: the deletion wins.
        assertEquals(1, phone.store.apply(tombstones))
        assertTrue(phone.transactions.observeRecent(10).first().isEmpty())
        assertEquals(100_000L, phone.accounts.observeAll().first().single().balanceMinor)

        // A stale copy of the original row must not resurrect it.
        assertEquals(0, phone.store.apply(firstDelta))
        assertTrue(phone.transactions.observeRecent(10).first().isEmpty())
    }

    @Test
    fun concurrentEditsConvergeOnTheLaterWrite() = runBlocking {
        phone.accounts.upsert(Account("card", "Card", AccountType.CARD, 0))
        tablet.store.apply(phone.store.changesSince(null))

        phone.accounts.upsert(Account("card", "Phone name", AccountType.CARD, 0))
        tablet.accounts.upsert(Account("card", "Tablet name", AccountType.CARD, 0))

        val fromPhone = phone.store.changesSince(null)
        val fromTablet = tablet.store.changesSince(null)
        phone.store.apply(fromTablet)
        tablet.store.apply(fromPhone)

        val onPhone = phone.accounts.observeAll().first().single().name
        val onTablet = tablet.accounts.observeAll().first().single().name
        assertEquals(onPhone, onTablet)
    }
}
