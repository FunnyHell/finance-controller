package com.financecontroller.core.network

import com.financecontroller.core.domain.sync.ChangeRecord
import com.financecontroller.core.domain.sync.HlcSource
import com.financecontroller.core.domain.sync.SyncReport
import com.financecontroller.core.domain.sync.SyncStore
import java.security.MessageDigest
import java.util.Base64
import kotlinx.serialization.Serializable

@Serializable
internal data class CloudRequest(val nodeId: String, val since: Long, val changes: List<ChangeDto>)

@Serializable
internal data class CloudResponse(val cursor: Long, val changes: List<ChangeDto> = emptyList(), val more: Boolean = false)

/** Маленькое хранилище курсоров; на устройстве — SharedPreferences, в тестах — карта. */
internal interface CursorStore {
    fun get(key: String): String?
    fun put(key: String, value: String)
}

/**
 * Обмен изменениями через облачный сервер. Сервер — «тупой» ретранслятор: он получает строки
 * (таблица, id, HLC, признак удаления) и хранит их last-writer-wins, а содержимое строки (payload)
 * шифруется на устройстве ключом сопряжения (AES-256-GCM) и читается только устройствами с этим ключом.
 * Хранилище на сервере определяется идентификатором, выведенным из ключа, — сам ключ на сервер не уходит.
 */
internal class CloudSync(
    private val store: SyncStore,
    private val hlc: HlcSource,
    private val cursors: CursorStore,
    private val post: (url: String, vault: String, body: ByteArray) -> ByteArray,
) {

    suspend fun exchange(url: String, key: ByteArray): SyncReport {
        val crypto = SyncCrypto(key)
        val vault = vaultId(key)
        var sent = 0
        var received = 0
        var undecryptable = 0

        suspend fun roundTrip(batch: List<ChangeRecord>): CloudResponse {
            val since = cursors.get(SINCE)?.toLongOrNull() ?: 0L
            val request = CloudRequest(hlc.nodeId, since, batch.map { seal(crypto, it) })
            val raw = post(url, vault, ProtocolJson.encodeToString(CloudRequest.serializer(), request).toByteArray(Charsets.UTF_8))
            val response = ProtocolJson.decodeFromString(CloudResponse.serializer(), String(raw, Charsets.UTF_8))
            val incoming = response.changes.mapNotNull { open(crypto, it) }
            undecryptable += response.changes.size - incoming.size
            store.apply(incoming)
            received += incoming.size
            // Курсор двигаем только после того, как строки применены: при сбое они придут снова.
            cursors.put(SINCE, response.cursor.toString())
            batch.maxOfOrNull { it.hlc }?.let { advanceSent(it) }
            sent += batch.size
            return response
        }

        val outgoing = store.changesSince(cursors.get(SENT))
        var last = roundTrip(outgoing.take(BATCH))
        outgoing.drop(BATCH).chunked(BATCH).forEach { last = roundTrip(it) }
        while (last.more) last = roundTrip(emptyList())

        val error = if (undecryptable > 0) "$undecryptable rows could not be decrypted (different key?)" else null
        return SyncReport(1, sent, received, error)
    }

    /** Новый адрес сервера — это новая история обмена. */
    fun reset() {
        cursors.put(SINCE, "0")
        cursors.put(SENT, "")
    }

    private fun advanceSent(candidate: String) {
        val current = cursors.get(SENT)?.takeIf { it.isNotEmpty() }
        if (current == null || candidate > current) cursors.put(SENT, candidate)
    }

    private fun seal(crypto: SyncCrypto, record: ChangeRecord): ChangeDto {
        val sealed = crypto.seal(record.payload.toByteArray(Charsets.UTF_8), aad(record.table, record.id, record.hlc))
        return ChangeDto(record.table, record.id, record.hlc, record.deleted, Base64.getEncoder().encodeToString(sealed))
    }

    private fun open(crypto: SyncCrypto, dto: ChangeDto): ChangeRecord? {
        val sealed = runCatching { Base64.getDecoder().decode(dto.payload) }.getOrNull() ?: return null
        val plain = crypto.open(sealed, aad(dto.table, dto.id, dto.hlc)) ?: return null
        return ChangeRecord(dto.table, dto.id, dto.hlc, dto.deleted, String(plain, Charsets.UTF_8))
    }

    private fun aad(table: String, id: String, hlc: String) = "fcsync1/cloud/$table/$id/$hlc".toByteArray(Charsets.UTF_8)

    companion object {
        private const val SINCE = "cloud_since"
        private const val SENT = "cloud_sent"
        private const val BATCH = 2000

        /** SHA-256 от ключа с меткой: по нему сервер не может восстановить ключ. */
        fun vaultId(key: ByteArray): String =
            MessageDigest.getInstance("SHA-256").digest("fcsync1/vault/".toByteArray(Charsets.US_ASCII) + key)
                .joinToString("") { "%02x".format(it) }

        /** Приводит введённый адрес к виду `http(s)://host[:port][/path]` (сервер владельца работает по `http://IP:8084`) без хвостового слэша; null, если это не http(s)-адрес. */
        fun normalizeUrl(input: String?): String? {
            val trimmed = input?.trim()?.trimEnd('/') ?: return null
            if (trimmed.isEmpty()) return null
            val uri = runCatching { java.net.URI(trimmed) }.getOrNull() ?: return null
            if (uri.scheme?.lowercase() !in setOf("http", "https") || uri.host.isNullOrEmpty()) return null
            if (uri.query != null || uri.fragment != null || uri.userInfo != null) return null
            return trimmed
        }
    }
}

/** HTTP-вызов сервера через системную сеть (в отличие от Wi-Fi-обмена, работает и по мобильному интернету). */
internal fun cloudPost(baseUrl: String, vault: String, body: ByteArray): ByteArray {
    val connection = java.net.URL("$baseUrl/v1/sync").openConnection() as java.net.HttpURLConnection
    try {
        connection.requestMethod = "POST"
        connection.doOutput = true
        connection.connectTimeout = 10_000
        connection.readTimeout = 60_000
        connection.setFixedLengthStreamingMode(body.size)
        connection.setRequestProperty("Content-Type", "application/json")
        connection.setRequestProperty("Authorization", "Bearer $vault")
        connection.outputStream.use { it.write(body) }
        return when (val code = connection.responseCode) {
            200 -> connection.inputStream.use { readBounded(it) }
            401 -> throw SecurityException("Server rejected the request")
            413 -> throw java.io.IOException("Too much data for one request")
            507 -> throw java.io.IOException("Server storage limit reached")
            else -> throw java.io.IOException("Server answered HTTP $code")
        }
    } finally {
        connection.disconnect()
    }
}
