package com.financecontroller.core.domain.sync

import kotlinx.coroutines.flow.StateFlow

/** One row-level change travelling between devices. [payload] is the row serialized as JSON. */
data class ChangeRecord(
    val table: String,
    val id: String,
    val hlc: String,
    val deleted: Boolean,
    val payload: String,
)

/** Row-level access used by the sync engine; implemented by the data layer. */
interface SyncStore {
    /** Every row (tombstones included) stamped after [hlc]; all rows when [hlc] is null. */
    suspend fun changesSince(hlc: String?): List<ChangeRecord>

    /** Last-writer-wins merge by HLC. Returns the number of rows that were actually replaced. */
    suspend fun apply(changes: List<ChangeRecord>): Int
}

/** Stamps local writes and absorbs remote timestamps. */
interface HlcSource {
    val nodeId: String
    fun next(): String
    fun observe(remote: String)
    fun current(): String
}

data class PeerInfo(val nodeId: String, val name: String, val host: String, val port: Int)

data class SyncState(
    val running: Boolean = false,
    val paired: Boolean = false,
    val wifiBound: Boolean = false,
    val localAddress: String? = null,
    val peers: List<PeerInfo> = emptyList(),
    val lastSyncMillis: Long? = null,
    val lastMessage: String? = null,
    /** Адрес облачного сервера синхронизации; null — облако не настроено. */
    val cloudUrl: String? = null,
    val cloudSyncing: Boolean = false,
    val cloudLastSyncMillis: Long? = null,
    val cloudMessage: String? = null,
)

data class SyncReport(val peersReached: Int, val sent: Int, val received: Int, val error: String? = null)

interface SyncController {
    val state: StateFlow<SyncState>
    fun start()
    fun stop()
    suspend fun syncNow(): SyncReport

    /** Text to show as a QR code on this device; creates the shared key on first use. */
    fun pairingPayload(): String

    /** Stores the key scanned from the other device. False when the payload is not a pairing code. */
    fun acceptPairing(payload: String): Boolean
    fun unpair()

    /**
     * Включает облачную синхронизацию через сервер по адресу [url] (null или пустая строка — выключает).
     * Использует тот же ключ сопряжения, что и Wi-Fi. False, если адрес не похож на http(s)-адрес.
     */
    fun setCloudServer(url: String?): Boolean
}
