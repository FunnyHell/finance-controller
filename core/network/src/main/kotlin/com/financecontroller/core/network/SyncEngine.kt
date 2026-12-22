package com.financecontroller.core.network

import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.first
import android.content.Context
import android.os.Build
import android.util.Base64
import com.financecontroller.core.domain.sync.HlcSource
import com.financecontroller.core.domain.sync.SyncController
import com.financecontroller.core.domain.sync.SyncReport
import com.financecontroller.core.domain.sync.SyncState
import com.financecontroller.core.domain.sync.SyncStore
import com.financecontroller.core.domain.util.DataChangeBus
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * LAN-only multi-master sync. Each device runs a small server and is also a client of its peer;
 * rows are merged last-writer-wins by Hybrid Logical Clock, deletions travel as tombstones.
 */
@Singleton
class SyncEngine @Inject constructor(
    @ApplicationContext private val context: Context,
    private val binder: WifiNetworkBinder,
    private val store: SyncStore,
    private val hlc: HlcSource,
    private val secrets: SyncSecretStore,
    private val bus: DataChangeBus,
    private val cloudSettings: CloudSettings,
) : SyncController {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val cursors = context.getSharedPreferences("sync_cursors", Context.MODE_PRIVATE)
    private val deviceName: String = Build.MODEL ?: "Android"

    private val _state = MutableStateFlow(SyncState(paired = secrets.key() != null, cloudUrl = cloudSettings.url()))
    override val state: StateFlow<SyncState> = _state.asStateFlow()

    private val syncMutex = Mutex()
    private val server = SyncServer(::handleRequest)
    private val client = SyncClient { socket -> binder.bind(socket) }
    private val discovery = PeerDiscovery(context, binder, hlc.nodeId, deviceName)

    private val cloudMutex = Mutex()
    private val cloud = CloudSync(
        store,
        hlc,
        object : CursorStore {
            override fun get(key: String): String? = cursors.getString(key, null)
            override fun put(key: String, value: String) = cursors.edit().putString(key, value).apply()
        },
        ::cloudPost,
    )

    private var runtime: Job? = null
    private var cloudJob: Job? = null
    private var foreground = false

    override fun start() {
        foreground = true
        startRuntime()
        startCloud()
    }

    override fun stop() {
        foreground = false
        stopRuntime()
        stopCloud()
    }

    /** Облако синхронизируется, пока приложение открыто: сразу, после правок и раз в несколько минут. */
    @OptIn(FlowPreview::class)
    @Synchronized
    private fun startCloud() {
        if (cloudJob != null) return
        cloudJob = scope.launch {
            launch { bus.events.debounce(WRITE_DEBOUNCE_MS).collect { cloudExchange() } }
            launch {
                while (true) {
                    cloudExchange()
                    delay(CLOUD_POLL_MS)
                }
            }
        }
    }

    @Synchronized
    private fun stopCloud() {
        cloudJob?.cancel()
        cloudJob = null
    }

    override fun setCloudServer(url: String?): Boolean {
        val normalized = if (url.isNullOrBlank()) null else CloudSync.normalizeUrl(url) ?: return false
        cloudSettings.setUrl(normalized)
        cloud.reset()
        _state.update { it.copy(cloudUrl = normalized, cloudLastSyncMillis = null, cloudMessage = null) }
        if (normalized != null) scope.launch { cloudExchange() }
        return true
    }

    /** Null, когда облако не настроено. */
    private suspend fun cloudExchange(): SyncReport? = withContext(Dispatchers.IO) {
        val url = cloudSettings.url() ?: return@withContext null
        cloudMutex.withLock {
            val key = secrets.key()
            if (key == null) {
                return@withLock SyncReport(0, 0, 0, "Not paired").also { report -> _state.update { it.copy(cloudMessage = report.error) } }
            }
            _state.update { it.copy(cloudSyncing = true) }
            val report = try {
                cloud.exchange(url, key)
            } catch (failure: kotlinx.coroutines.CancellationException) {
                throw failure
            } catch (failure: Exception) {
                SyncReport(0, 0, 0, failure.message ?: failure.javaClass.simpleName)
            }
            _state.update {
                it.copy(
                    cloudSyncing = false,
                    cloudLastSyncMillis = if (report.error == null || report.peersReached > 0) System.currentTimeMillis() else it.cloudLastSyncMillis,
                    cloudMessage = report.error ?: "Synced: sent ${report.sent}, received ${report.received}",
                )
            }
            report
        }
    }

    @OptIn(FlowPreview::class)
    @Synchronized
    private fun startRuntime() {
        if (runtime != null) return
        binder.acquire()
        runtime = scope.launch {
            launch {
                binder.network.collectLatest { network ->
                    server.stop()
                    discovery.stop()
                    val address = binder.localAddress()?.hostAddress
                    if (network == null || address == null || secrets.key() == null) {
                        _state.update { it.copy(running = false, wifiBound = network != null, localAddress = null, peers = emptyList()) }
                        return@collectLatest
                    }
                    try {
                        val port = server.start(address)
                        discovery.start(this, port)
                        discovery.browse()
                        _state.update { it.copy(running = true, wifiBound = true, localAddress = "$address:$port", lastMessage = null) }
                    } catch (failure: Exception) {
                        _state.update { it.copy(running = false, wifiBound = true, lastMessage = failure.message ?: "Server failed to start") }
                    }
                }
            }
            launch {
                discovery.peers.collect { peers -> _state.update { it.copy(peers = peers.values.sortedBy { peer -> peer.name }) } }
            }
            launch {
                // A newly visible peer triggers a sync right away.
                discovery.peers.map { it.keys }.distinctUntilChanged().collect { ids ->
                    if (ids.isNotEmpty()) exchange()
                }
            }
            launch {
                // Local writes are pushed shortly after they settle; with no peer known yet a short search starts.
                bus.events.debounce(WRITE_DEBOUNCE_MS).collect {
                    if (discovery.peers.value.isNotEmpty()) exchange() else discovery.browse()
                }
            }
        }
    }

    @Synchronized
    private fun stopRuntime() {
        runtime?.cancel()
        runtime = null
        server.stop()
        discovery.stop()
        binder.release()
        _state.update { it.copy(running = false, wifiBound = false, localAddress = null, peers = emptyList()) }
    }

    /** Manual sync: when no device is known yet it searches briefly before giving up. */
    override suspend fun syncNow(): SyncReport {
        val cloudReport = cloudExchange()
        val lan = lanSyncNow(search = cloudReport == null)
        if (cloudReport == null) return lan
        // Без пиров в Wi-Fi-сети при рабочем облаке ошибка «нет пира» не нужна.
        val lanError = if (lan.peersReached == 0) null else lan.error
        return SyncReport(
            peersReached = lan.peersReached + if (cloudReport.error == null) 1 else 0,
            sent = lan.sent + cloudReport.sent,
            received = lan.received + cloudReport.received,
            error = cloudReport.error ?: lanError,
        )
    }

    private suspend fun lanSyncNow(search: Boolean): SyncReport {
        if (search && runtime != null && secrets.key() != null && discovery.peers.value.isEmpty()) {
            discovery.browse()
            withTimeoutOrNull(MANUAL_SEARCH_MS) { discovery.peers.first { it.isNotEmpty() } }
        }
        return exchange()
    }

    private suspend fun exchange(): SyncReport = withContext(Dispatchers.IO) {
        syncMutex.withLock {
            val key = secrets.key()
            if (key == null) {
                return@withLock SyncReport(0, 0, 0, "Not paired").also { report -> _state.update { it.copy(lastMessage = report.error) } }
            }
            val crypto = SyncCrypto(key)
            val peers = discovery.peers.value.values.toList()
            if (peers.isEmpty()) {
                return@withLock SyncReport(0, 0, 0, "No peer on this Wi-Fi network").also { report ->
                    _state.update { it.copy(lastMessage = report.error) }
                }
            }
            var reached = 0
            var sent = 0
            var received = 0
            var error: String? = null
            for (peer in peers) {
                try {
                    val outgoing = store.changesSince(cursors.getString(sentKey(peer.nodeId), null))
                    val request = SyncRequest(
                        nodeId = hlc.nodeId,
                        name = deviceName,
                        since = cursors.getString(receivedKey(peer.nodeId), null),
                        changes = outgoing.map { ChangeDto.from(it) },
                    )
                    val envelope = crypto.seal(
                        ProtocolJson.encodeToString(SyncRequest.serializer(), request).toByteArray(Charsets.UTF_8),
                        SyncCrypto.REQUEST_AAD,
                    )
                    val reply = client.post(peer.host, peer.port, envelope)
                    val plain = crypto.open(reply, SyncCrypto.responseAad(envelope))
                        ?: throw SecurityException("Peer response failed authentication")
                    val response = ProtocolJson.decodeFromString(SyncResponse.serializer(), String(plain, Charsets.UTF_8))
                    if (response.nodeId != peer.nodeId) throw SecurityException("Unexpected peer identity")
                    val incoming = response.changes.map { it.toDomain() }
                    store.apply(incoming)
                    advance(sentKey(peer.nodeId), outgoing.maxOfOrNull { it.hlc })
                    advance(receivedKey(peer.nodeId), incoming.maxOfOrNull { it.hlc })
                    reached++
                    sent += outgoing.size
                    received += incoming.size
                } catch (failure: Exception) {
                    error = failure.message ?: failure.javaClass.simpleName
                }
            }
            val report = SyncReport(reached, sent, received, error)
            _state.update {
                it.copy(
                    lastSyncMillis = if (reached > 0) System.currentTimeMillis() else it.lastSyncMillis,
                    lastMessage = error ?: "Synced: sent $sent, received $received",
                )
            }
            report
        }
    }

    /** Server side of the exchange. Returns null when the request does not authenticate. */
    private suspend fun handleRequest(envelope: ByteArray): ByteArray? {
        val key = secrets.key() ?: return null
        val crypto = SyncCrypto(key)
        val plain = crypto.open(envelope, SyncCrypto.REQUEST_AAD) ?: return null
        val request = runCatching {
            ProtocolJson.decodeFromString(SyncRequest.serializer(), String(plain, Charsets.UTF_8))
        }.getOrNull() ?: return null
        if (request.nodeId == hlc.nodeId) return null

        val incoming = request.changes.map { it.toDomain() }
        val incomingKeys = incoming.map { it.table + '/' + it.id + '/' + it.hlc }.toSet()
        // Collect before applying so rows that just arrived are not echoed back.
        val outgoing = store.changesSince(request.since).filter { (it.table + '/' + it.id + '/' + it.hlc) !in incomingKeys }
        store.apply(incoming)
        advance(receivedKey(request.nodeId), incoming.maxOfOrNull { it.hlc })
        advance(sentKey(request.nodeId), outgoing.maxOfOrNull { it.hlc })
        _state.update { it.copy(lastSyncMillis = System.currentTimeMillis(), lastMessage = "Synced with ${request.name}") }

        val response = SyncResponse(hlc.nodeId, deviceName, outgoing.map { ChangeDto.from(it) })
        return crypto.seal(
            ProtocolJson.encodeToString(SyncResponse.serializer(), response).toByteArray(Charsets.UTF_8),
            SyncCrypto.responseAad(envelope),
        )
    }

    override fun pairingPayload(): String {
        val key = secrets.key() ?: secrets.generate().also {
            secrets.store(it)
            onPairingChanged()
        }
        return PAIRING_PREFIX + Base64.encodeToString(key, Base64.NO_WRAP or Base64.URL_SAFE)
    }

    override fun acceptPairing(payload: String): Boolean {
        val trimmed = payload.trim()
        if (!trimmed.startsWith(PAIRING_PREFIX)) return false
        val key = runCatching { Base64.decode(trimmed.removePrefix(PAIRING_PREFIX), Base64.NO_WRAP or Base64.URL_SAFE) }.getOrNull()
        if (key == null || key.size != SyncCrypto.KEY_BYTES) return false
        secrets.store(key)
        onPairingChanged()
        return true
    }

    override fun unpair() {
        secrets.clear()
        onPairingChanged()
    }

    private fun onPairingChanged() {
        cursors.edit().clear().apply()
        _state.update { it.copy(paired = secrets.key() != null, lastMessage = null, cloudLastSyncMillis = null, cloudMessage = null) }
        if (secrets.key() != null) scope.launch { cloudExchange() }
        if (runtime != null) {
            stopRuntime()
            if (foreground) startRuntime()
        }
    }

    private fun advance(key: String, candidate: String?) {
        if (candidate == null) return
        val current = cursors.getString(key, null)
        if (current == null || candidate > current) cursors.edit().putString(key, candidate).apply()
    }

    private fun sentKey(peerId: String) = "sent_$peerId"
    private fun receivedKey(peerId: String) = "received_$peerId"

    private companion object {
        const val PAIRING_PREFIX = "fcsync1:"
        const val WRITE_DEBOUNCE_MS = 1_500L
        const val MANUAL_SEARCH_MS = 10_000L
        const val CLOUD_POLL_MS = 5 * 60_000L
    }
}
