package com.financecontroller.core.network

import androidx.test.ext.junit.runners.AndroidJUnit4
import java.net.ConnectException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SyncTransportTest {

    private val key = ByteArray(SyncCrypto.KEY_BYTES) { it.toByte() }

    @Test
    fun sealedRequestRoundTripsThroughEmbeddedServer() {
        val crypto = SyncCrypto(key)
        val server = SyncServer { envelope ->
            val plain = crypto.open(envelope, SyncCrypto.REQUEST_AAD) ?: return@SyncServer null
            crypto.seal(plain.reversedArray(), SyncCrypto.responseAad(envelope))
        }
        val port = server.start(LOOPBACK)
        try {
            val client = SyncClient { }
            val payload = ByteArray(300_000) { (it % 251).toByte() }
            val envelope = crypto.seal(payload, SyncCrypto.REQUEST_AAD)
            val reply = postWhenReady(client, port, envelope)

            val opened = crypto.open(reply, SyncCrypto.responseAad(envelope))
            assertNotNull("response must authenticate against the request nonce", opened)
            assertArrayEquals(payload.reversedArray(), opened)

            // A response cannot be replayed against a different request.
            val otherEnvelope = crypto.seal(payload, SyncCrypto.REQUEST_AAD)
            assertNull(crypto.open(reply, SyncCrypto.responseAad(otherEnvelope)))
        } finally {
            server.stop()
        }
    }

    @Test
    fun requestSealedWithAnotherKeyIsRejected() {
        val crypto = SyncCrypto(key)
        val server = SyncServer { envelope ->
            crypto.open(envelope, SyncCrypto.REQUEST_AAD)?.let { crypto.seal(it, SyncCrypto.responseAad(envelope)) }
        }
        val port = server.start(LOOPBACK)
        try {
            val client = SyncClient { }
            // Make sure the server is accepting before the negative case.
            postWhenReady(client, port, crypto.seal(byteArrayOf(1), SyncCrypto.REQUEST_AAD))
            val stranger = SyncCrypto(ByteArray(SyncCrypto.KEY_BYTES) { 7 })
            try {
                client.post(LOOPBACK, port, stranger.seal(byteArrayOf(1, 2, 3), SyncCrypto.REQUEST_AAD))
                fail("a request sealed with a different key must be refused")
            } catch (expected: SecurityException) {
                // expected
            }
        } finally {
            server.stop()
        }
    }

    private fun postWhenReady(client: SyncClient, port: Int, envelope: ByteArray): ByteArray {
        var lastFailure: Exception? = null
        repeat(40) {
            try {
                return client.post(LOOPBACK, port, envelope)
            } catch (notYetListening: ConnectException) {
                lastFailure = notYetListening
                Thread.sleep(250)
            }
        }
        throw AssertionError("server never started listening", lastFailure)
    }

    private companion object {
        const val LOOPBACK = "127.0.0.1"
    }
}
