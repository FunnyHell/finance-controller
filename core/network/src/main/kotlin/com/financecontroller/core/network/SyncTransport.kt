package com.financecontroller.core.network

import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.call
import io.ktor.server.cio.CIO
import io.ktor.server.engine.ApplicationEngine
import io.ktor.server.engine.embeddedServer
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.response.respondBytes
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket

/**
 * Embedded Ktor server exchanging change deltas. It listens on the Wi-Fi interface address only,
 * so it is reachable from the local subnet and never through a VPN tunnel or mobile data.
 */
internal class SyncServer(private val handler: suspend (ByteArray) -> ByteArray?) {

    private var engine: ApplicationEngine? = null

    /** Starts listening on [host] and returns the chosen port. */
    @Synchronized
    fun start(host: String): Int {
        stop()
        val port = (SyncPorts.HTTP_FIRST..SyncPorts.HTTP_LAST).firstOrNull { candidate -> isFree(host, candidate) }
            ?: throw IOException("No free sync port")
        val server = embeddedServer(CIO, port = port, host = host) {
            routing {
                post("/sync") {
                    // Anyone on the Wi-Fi can reach this port, so the body size is checked before it is read.
                    val length = call.request.headers[HttpHeaders.ContentLength]?.toLongOrNull()
                    if (length == null || length > SyncLimits.MAX_BODY_BYTES) {
                        call.respond(HttpStatusCode.PayloadTooLarge)
                        return@post
                    }
                    val reply = handler(call.receive<ByteArray>())
                    if (reply == null) {
                        call.respond(HttpStatusCode.Forbidden)
                    } else {
                        call.respondBytes(reply, ContentType.Application.OctetStream)
                    }
                }
            }
        }
        server.start(wait = false)
        engine = server
        return port
    }

    @Synchronized
    fun stop() {
        engine?.let { runCatching { it.stop(200, 800) } }
        engine = null
    }

    private fun isFree(host: String, port: Int): Boolean = runCatching {
        ServerSocket().use { socket ->
            socket.reuseAddress = true
            socket.bind(InetSocketAddress(host, port))
        }
    }.isSuccess
}

/**
 * Minimal HTTP/1.1 client over a socket that is bound to the physical Wi-Fi network before it
 * connects, which keeps the request on wlan0 even when a VPN owns the default route.
 */
internal class SyncClient(private val bindToWifi: (Socket) -> Unit) {

    @Throws(IOException::class)
    fun post(host: String, port: Int, body: ByteArray): ByteArray {
        Socket().use { socket ->
            bindToWifi(socket)
            socket.connect(InetSocketAddress(host, port), CONNECT_TIMEOUT_MS)
            socket.soTimeout = READ_TIMEOUT_MS
            val head = "POST /sync HTTP/1.1\r\n" +
                "Host: $host:$port\r\n" +
                "Content-Type: application/octet-stream\r\n" +
                "Content-Length: ${body.size}\r\n" +
                "Connection: close\r\n\r\n"
            val output = socket.getOutputStream()
            output.write(head.toByteArray(Charsets.US_ASCII))
            output.write(body)
            output.flush()
            return parse(readBounded(socket.getInputStream()))
        }
    }

    private fun parse(raw: ByteArray): ByteArray {
        val headerEnd = indexOf(raw, HEADER_END)
        if (headerEnd < 0) throw IOException("Malformed response")
        val headerLines = String(raw, 0, headerEnd, Charsets.ISO_8859_1).split("\r\n")
        val status = headerLines.firstOrNull()?.split(' ')?.getOrNull(1)?.toIntOrNull() ?: throw IOException("Malformed status line")
        if (status == 403) throw SecurityException("Peer rejected the sync key")
        if (status != 200) throw IOException("Peer answered HTTP $status")
        val headers = headerLines.drop(1).mapNotNull { line ->
            val colon = line.indexOf(':')
            if (colon <= 0) null else line.substring(0, colon).trim().lowercase() to line.substring(colon + 1).trim()
        }.toMap()
        val bodyStart = headerEnd + HEADER_END.size
        if (headers["transfer-encoding"]?.contains("chunked", ignoreCase = true) == true) {
            return decodeChunked(raw, bodyStart)
        }
        val length = headers["content-length"]?.toIntOrNull() ?: (raw.size - bodyStart)
        if (bodyStart + length > raw.size) throw IOException("Truncated response")
        return raw.copyOfRange(bodyStart, bodyStart + length)
    }

    private fun decodeChunked(raw: ByteArray, start: Int): ByteArray {
        val out = ByteArrayOutputStream()
        var position = start
        while (position < raw.size) {
            val lineEnd = indexOf(raw, CRLF, position)
            if (lineEnd < 0) break
            val size = String(raw, position, lineEnd - position, Charsets.US_ASCII).substringBefore(';').trim().toIntOrNull(16)
                ?: throw IOException("Malformed chunk")
            position = lineEnd + CRLF.size
            if (size == 0) break
            if (position + size > raw.size) throw IOException("Truncated chunk")
            out.write(raw, position, size)
            position += size + CRLF.size
        }
        return out.toByteArray()
    }

    private fun indexOf(data: ByteArray, pattern: ByteArray, from: Int = 0): Int {
        var index = from
        while (index <= data.size - pattern.size) {
            var match = true
            for (offset in pattern.indices) {
                if (data[index + offset] != pattern[offset]) {
                    match = false
                    break
                }
            }
            if (match) return index
            index++
        }
        return -1
    }

    private companion object {
        const val CONNECT_TIMEOUT_MS = 4_000
        const val READ_TIMEOUT_MS = 20_000
        val CRLF = byteArrayOf('\r'.code.toByte(), '\n'.code.toByte())
        val HEADER_END = CRLF + CRLF
    }
}

internal object SyncLimits {
    /** Upper bound for one sync message; a full history of years of records stays far below it. */
    const val MAX_BODY_BYTES = 32L * 1024 * 1024
}

/** Reads the whole stream, failing instead of exhausting memory when a peer sends too much. */
internal fun readBounded(input: java.io.InputStream): ByteArray {
    val out = ByteArrayOutputStream()
    val buffer = ByteArray(16 * 1024)
    while (true) {
        val read = input.read(buffer)
        if (read < 0) break
        out.write(buffer, 0, read)
        if (out.size() > SyncLimits.MAX_BODY_BYTES + 64 * 1024) throw IOException("Sync response too large")
    }
    return out.toByteArray()
}
