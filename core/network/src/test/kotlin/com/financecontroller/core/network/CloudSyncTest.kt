package com.financecontroller.core.network

import com.financecontroller.core.domain.sync.ChangeRecord
import com.financecontroller.core.domain.sync.HlcSource
import com.financecontroller.core.domain.sync.SyncStore
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CloudSyncTest {

    private class FakeStore : SyncStore {
        val rows = linkedMapOf<String, ChangeRecord>()
        override suspend fun changesSince(hlc: String?) = rows.values.filter { it.hlc > (hlc ?: "") }.sortedBy { it.hlc }
        override suspend fun apply(changes: List<ChangeRecord>): Int {
            var n = 0
            for (c in changes) {
                val key = c.table + "/" + c.id
                if ((rows[key]?.hlc ?: "") < c.hlc) { rows[key] = c; n++ }
            }
            return n
        }
    }

    private class MemoryCursors : CursorStore {
        val map = hashMapOf<String, String>()
        override fun get(key: String) = map[key]
        override fun put(key: String, value: String) { map[key] = value }
    }

    private class Hlc(override val nodeId: String) : HlcSource {
        override fun next() = ""
        override fun observe(remote: String) = Unit
        override fun current() = ""
    }

    /** Минимальный сервер: LWW по HLC и серверный курсор, как в :server. */
    private class FakeServer {
        val seen = mutableListOf<String>()
        private val rows = linkedMapOf<String, Pair<Long, ChangeDto>>()
        private var seq = 0L
        fun handle(vault: String, body: ByteArray): ByteArray {
            seen += vault
            val request = ProtocolJson.decodeFromString(CloudRequest.serializer(), String(body))
            val before = seq
            request.changes.forEach { c ->
                val key = c.table + "/" + c.id
                if ((rows[key]?.second?.hlc ?: "") < c.hlc) rows[key] = ++seq to c
            }
            val out = rows.values.filter { it.first > request.since && it.first <= before }.sortedBy { it.first }
            return ProtocolJson.encodeToString(CloudResponse.serializer(), CloudResponse(seq, out.map { it.second })).toByteArray()
        }
        fun payloads() = rows.values.map { it.second.payload }
    }

    private fun record(id: String, hlc: String, payload: String = """{"id":"$id"}""") = ChangeRecord("transactions", id, hlc, false, payload)

    private val key = ByteArray(32) { it.toByte() }

    private fun device(server: FakeServer, id: String, store: FakeStore) =
        CloudSync(store, Hlc(id), MemoryCursors()) { _, vault, body -> server.handle(vault, body) }

    @Test fun twoDevicesConvergeAndServerOnlySeesCiphertext() = runBlocking {
        val server = FakeServer()
        val a = FakeStore().apply { rows["transactions/1"] = record("1", "0001", """{"secret":"coffee"}""") }
        val b = FakeStore().apply { rows["transactions/2"] = record("2", "0002") }
        val syncA = device(server, "A", a)
        val syncB = device(server, "B", b)
        syncA.exchange("https://x", key)
        val reportB = syncB.exchange("https://x", key)
        syncA.exchange("https://x", key)
        assertEquals(setOf("transactions/1", "transactions/2"), a.rows.keys)
        assertEquals(setOf("transactions/1", "transactions/2"), b.rows.keys)
        assertEquals("""{"secret":"coffee"}""", b.rows.getValue("transactions/1").payload)
        assertEquals(1, reportB.received)
        assertTrue(server.payloads().none { it.contains("coffee") })
        assertEquals(setOf(CloudSync.vaultId(key)), server.seen.toSet())
    }

    @Test fun otherKeyCannotReadRows() = runBlocking {
        val server = FakeServer()
        val a = FakeStore().apply { rows["transactions/1"] = record("1", "0001") }
        device(server, "A", a).exchange("https://x", key)
        val intruder = FakeStore()
        // Сервер отдаёт чужие строки, если вдруг знать идентификатор хранилища; без ключа они не расшифровываются.
        val sync = CloudSync(intruder, Hlc("E"), MemoryCursors()) { _, _, body -> server.handle(CloudSync.vaultId(key), body) }
        val report = sync.exchange("https://x", ByteArray(32) { 7 })
        assertTrue(intruder.rows.isEmpty())
        assertNotNull(report.error)
    }

    @Test fun urlNormalization() {
        assertEquals("https://sync.example.com", CloudSync.normalizeUrl(" https://sync.example.com/ "))
        assertEquals("http://192.168.1.5:8080", CloudSync.normalizeUrl("http://192.168.1.5:8080"))
        assertEquals("http://203.0.113.10:8084", CloudSync.normalizeUrl(" http://203.0.113.10:8084/ "))
        assertEquals("http://[2001:db8::1]:8084", CloudSync.normalizeUrl("http://[2001:db8::1]:8084"))
        assertNull(CloudSync.normalizeUrl("ftp://example.com"))
        assertNull(CloudSync.normalizeUrl("example.com"))
        assertNull(CloudSync.normalizeUrl("https://user:pw@example.com"))
        assertNull(CloudSync.normalizeUrl(""))
    }
}
