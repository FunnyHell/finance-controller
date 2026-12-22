package com.financecontroller.server

import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.testApplication
import java.io.File
import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue

class ServerTest {
    private val vault = "a".repeat(64)
    private val other = "b".repeat(64)

    private fun store(limits: VaultStore.Limits = VaultStore.Limits()) =
        VaultStore(File.createTempFile("sync", ".db").also { it.deleteOnExit() }, limits)

    private fun change(id: String, hlc: String, deleted: Boolean = false, payload: String = "p-$hlc") = Change("transactions", id, hlc, deleted, payload)

    @Test fun newerHlcWinsAndOlderIsIgnored() {
        store().use { s ->
            s.sync(vault, 0, listOf(change("1", "0002")))
            s.sync(vault, 0, listOf(change("1", "0001"), change("1", "0002", payload = "other")))
            val all = s.sync(vault, 0, emptyList()).changes
            assertEquals(listOf("p-0002"), all.map { it.payload })
            s.sync(vault, 0, listOf(change("1", "0003", deleted = true)))
            assertTrue(s.sync(vault, 0, emptyList()).changes.single().deleted)
        }
    }

    @Test fun cursorReturnsOnlyNewRowsAndNotTheCallersOwn() {
        store().use { s ->
            val first = s.sync(vault, 0, listOf(change("1", "0001")))
            assertTrue("own push is not echoed", first.changes.isEmpty())
            val second = s.sync(other, 0, listOf(change("9", "0001")))
            assertTrue(second.changes.isEmpty())
            val pull = s.sync(vault, 0, emptyList())
            assertEquals(listOf("1"), pull.changes.map { it.id })
            assertTrue(s.sync(vault, pull.cursor, emptyList()).changes.isEmpty())
            s.sync(vault, pull.cursor, listOf(change("2", "0002")))
            assertEquals(listOf("2"), s.sync(vault, pull.cursor, emptyList()).changes.map { it.id })
        }
    }

    @Test fun vaultsAreIsolated() {
        store().use { s ->
            s.sync(vault, 0, listOf(change("1", "0001")))
            assertTrue(s.sync(other, 0, emptyList()).changes.isEmpty())
        }
    }

    @Test fun pagesLargePulls() {
        store(VaultStore.Limits(pageSize = 2)).use { s ->
            s.sync(vault, 0, (1..5).map { change("$it", "000$it") })
            var cursor = 0L
            val got = mutableListOf<String>()
            do {
                val page = s.sync(other.replace('b', 'a'), cursor, emptyList())
                got += page.changes.map { it.id }
                cursor = page.cursor
            } while (page.more)
            assertEquals(listOf("1", "2", "3", "4", "5"), got)
        }
    }

    @Test fun quotasAreEnforced() {
        store(VaultStore.Limits(maxVaults = 1, maxRowsPerVault = 2)).use { s ->
            s.sync(vault, 0, listOf(change("1", "0001"), change("2", "0002")))
            runCatching { s.sync(vault, 0, listOf(change("3", "0003"))) }.let { assertTrue(it.exceptionOrNull() is LimitExceededException) }
            runCatching { s.sync(other, 0, listOf(change("1", "0001"))) }.let { assertTrue(it.exceptionOrNull() is LimitExceededException) }
        }
    }

    @Test fun httpRoundTripAndAuth() = testApplication {
        val s = store()
        application { syncModule(s, "test") }
        assertEquals("ok", client.get("/health").bodyAsText())
        val body = ProtocolJson.encodeToString(SyncRequest.serializer(), SyncRequest("n1", 0, listOf(change("1", "0001"))))
        val denied = client.post("/v1/sync") { setBody(body); header(HttpHeaders.ContentType, ContentType.Application.Json.toString()) }
        assertEquals(HttpStatusCode.Unauthorized, denied.status)
        val badToken = client.post("/v1/sync") { header(HttpHeaders.Authorization, "Bearer nope"); setBody(body) }
        assertEquals(HttpStatusCode.Unauthorized, badToken.status)
        val ok = client.post("/v1/sync") { header(HttpHeaders.Authorization, "Bearer $vault"); setBody(body) }
        assertEquals(HttpStatusCode.OK, ok.status)
        val pull = client.post("/v1/sync") {
            header(HttpHeaders.Authorization, "Bearer $vault")
            setBody(ProtocolJson.encodeToString(SyncRequest.serializer(), SyncRequest("n2", 0)))
        }
        assertTrue(pull.bodyAsText().contains("p-0001"))
        val garbage = client.post("/v1/sync") { header(HttpHeaders.Authorization, "Bearer $vault"); setBody("{") }
        assertEquals(HttpStatusCode.BadRequest, garbage.status)
        s.close()
    }
}
