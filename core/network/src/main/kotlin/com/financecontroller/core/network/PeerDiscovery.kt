package com.financecontroller.core.network

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import com.financecontroller.core.domain.sync.PeerInfo
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Finds the other device on the LAN. Primary path is mDNS/DNS-SD through [NsdManager];
 * a UDP broadcast beacon on sockets bound to the Wi-Fi network covers routers that drop multicast.
 *
 * To save battery only passive parts run all the time: the registered mDNS service (answered by
 * the system) and a blocking beacon listener. Active searching — the multicast lock, mDNS browsing
 * and sending beacons — runs in short windows opened by [browse] and then switches itself off.
 */
internal class PeerDiscovery(
    context: Context,
    private val binder: WifiNetworkBinder,
    private val nodeId: String,
    private val deviceName: String,
) {
    private val nsd = context.getSystemService(NsdManager::class.java)
    private val wifi = context.applicationContext.getSystemService(WifiManager::class.java)

    private val _peers = MutableStateFlow<Map<String, PeerInfo>>(emptyMap())
    val peers: StateFlow<Map<String, PeerInfo>> = _peers.asStateFlow()

    private var jobs: List<Job> = emptyList()
    private var browseJob: Job? = null
    private var window = 0
    private var scope: CoroutineScope? = null
    private var port: Int = 0
    private var registrationListener: NsdManager.RegistrationListener? = null
    private var discoveryListener: NsdManager.DiscoveryListener? = null
    private var beaconSocket: DatagramSocket? = null
    private var listenSocket: DatagramSocket? = null
    private var multicastLock: WifiManager.MulticastLock? = null

    /** Advertises this device and listens for beacons; call [browse] to look for the other device. */
    @Synchronized
    fun start(scope: CoroutineScope, port: Int) {
        stop()
        this.scope = scope
        this.port = port
        registerNsd(port)
        jobs = listOf(scope.launch { listenForBeacons() })
    }

    /**
     * Searches actively for [durationMs], then stops searching. Calling it again while a window is
     * open restarts the window, so repeated triggers never stack up.
     */
    @Synchronized
    fun browse(durationMs: Long = BROWSE_WINDOW_MS) {
        val owner = scope ?: return
        browseJob?.cancel()
        stopBrowsing()
        multicastLock = runCatching {
            wifi?.createMulticastLock("finance-sync")?.apply {
                setReferenceCounted(false)
                acquire()
            }
        }.getOrNull()
        val resolveQueue = Channel<NsdServiceInfo>(Channel.BUFFERED)
        startNsdDiscovery(resolveQueue)
        val current = ++window
        browseJob = owner.launch {
            val resolver = launch { resolveLoop(resolveQueue) }
            val beacons = launch { sendBeacons(port) }
            delay(durationMs)
            resolver.cancel()
            beacons.cancel()
            resolveQueue.close()
            // A newer window may have started meanwhile; only the latest one switches searching off.
            synchronized(this@PeerDiscovery) { if (window == current) stopBrowsing() }
        }
    }

    private fun stopBrowsing() {
        discoveryListener?.let { runCatching { nsd?.stopServiceDiscovery(it) } }
        discoveryListener = null
        runCatching { beaconSocket?.close() }
        beaconSocket = null
        runCatching { multicastLock?.release() }
        multicastLock = null
    }

    @Synchronized
    fun stop() {
        browseJob?.cancel()
        browseJob = null
        jobs.forEach { it.cancel() }
        jobs = emptyList()
        stopBrowsing()
        registrationListener?.let { runCatching { nsd?.unregisterService(it) } }
        registrationListener = null
        runCatching { listenSocket?.close() }
        listenSocket = null
        scope = null
        _peers.value = emptyMap()
    }

    private fun registerNsd(port: Int) {
        val manager = nsd ?: return
        val info = NsdServiceInfo().apply {
            serviceName = SyncPorts.SERVICE_PREFIX + nodeId
            serviceType = SyncPorts.SERVICE_TYPE
            setPort(port)
        }
        val registration = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(serviceInfo: NsdServiceInfo) = Unit
            override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) = Unit
            override fun onServiceUnregistered(serviceInfo: NsdServiceInfo) = Unit
            override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) = Unit
        }
        runCatching { manager.registerService(info, NsdManager.PROTOCOL_DNS_SD, registration) }
            .onSuccess { registrationListener = registration }
    }

    private fun startNsdDiscovery(resolveQueue: Channel<NsdServiceInfo>) {
        val manager = nsd ?: return
        val discovery = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(serviceType: String) = Unit
            override fun onDiscoveryStopped(serviceType: String) = Unit
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = Unit

            override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                val peerId = peerIdOf(serviceInfo.serviceName) ?: return
                if (peerId != nodeId) resolveQueue.trySend(serviceInfo)
            }

            override fun onServiceLost(serviceInfo: NsdServiceInfo) {
                val peerId = peerIdOf(serviceInfo.serviceName) ?: return
                _peers.update { it - peerId }
            }
        }
        runCatching { manager.discoverServices(SyncPorts.SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, discovery) }
            .onSuccess { discoveryListener = discovery }
    }

    /** NsdManager resolves one service at a time on older Android versions, so resolutions are queued. */
    private suspend fun resolveLoop(queue: Channel<NsdServiceInfo>) {
        val manager = nsd ?: return
        for (service in queue) {
            val resolved = CompletableDeferred<NsdServiceInfo?>()
            val listener = object : NsdManager.ResolveListener {
                override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                    resolved.complete(null)
                }

                override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                    resolved.complete(serviceInfo)
                }
            }
            @Suppress("DEPRECATION")
            runCatching { manager.resolveService(service, listener) }.onFailure { resolved.complete(null) }
            val info = withTimeoutOrNull(RESOLVE_TIMEOUT_MS) { resolved.await() } ?: continue
            val peerId = peerIdOf(info.serviceName) ?: continue
            @Suppress("DEPRECATION")
            val host = info.host as? Inet4Address ?: continue
            if (!host.isSiteLocalAddress) continue
            register(PeerInfo(peerId, peerId, host.hostAddress ?: continue, info.port))
        }
    }

    private suspend fun listenForBeacons() {
        while (currentJobActive()) {
            try {
                val socket = DatagramSocket(null).apply {
                    reuseAddress = true
                    bind(InetSocketAddress(SyncPorts.UDP))
                }
                binder.bind(socket)
                listenSocket = socket
                val buffer = ByteArray(512)
                while (currentJobActive()) {
                    val packet = DatagramPacket(buffer, buffer.size)
                    socket.receive(packet)
                    val parts = String(packet.data, packet.offset, packet.length, Charsets.UTF_8).split('|')
                    if (parts.size < 4 || parts[0] != SyncPorts.BEACON_MAGIC) continue
                    val peerId = parts[1]
                    val port = parts[2].toIntOrNull() ?: continue
                    val address = packet.address as? Inet4Address ?: continue
                    if (peerId == nodeId || !address.isSiteLocalAddress) continue
                    register(PeerInfo(peerId, parts[3], address.hostAddress ?: continue, port))
                }
            } catch (expected: Exception) {
                // Socket closed on stop, or Wi-Fi not ready yet: retry while the scope is alive.
                delay(RETRY_DELAY_MS)
            }
        }
    }

    private suspend fun sendBeacons(port: Int) {
        val payload = listOf(SyncPorts.BEACON_MAGIC, nodeId, port.toString(), deviceName.replace('|', ' '))
            .joinToString("|").toByteArray(Charsets.UTF_8)
        while (currentJobActive()) {
            try {
                val socket = beaconSocket ?: DatagramSocket().apply { broadcast = true }.also {
                    binder.bind(it)
                    beaconSocket = it
                }
                val targets = listOfNotNull(binder.broadcastAddress(), InetAddress.getByName("255.255.255.255")).distinct()
                targets.forEach { target ->
                    runCatching { socket.send(DatagramPacket(payload, payload.size, target, SyncPorts.UDP)) }
                }
            } catch (expected: Exception) {
                runCatching { beaconSocket?.close() }
                beaconSocket = null
            }
            delay(BEACON_INTERVAL_MS)
        }
    }

    private fun register(peer: PeerInfo) {
        _peers.update { current ->
            val known = current[peer.nodeId]
            // Keep the friendlier device name learned from a beacon when mDNS only knows the node id.
            val name = if (peer.name == peer.nodeId && known != null) known.name else peer.name
            current + (peer.nodeId to peer.copy(name = name))
        }
    }

    private fun peerIdOf(serviceName: String?): String? =
        serviceName?.takeIf { it.startsWith(SyncPorts.SERVICE_PREFIX) }
            ?.removePrefix(SyncPorts.SERVICE_PREFIX)
            ?.substringBefore(' ')
            ?.takeIf { it.isNotEmpty() }

    private suspend fun currentJobActive(): Boolean = kotlin.coroutines.coroutineContext.isActive

    private companion object {
        const val RESOLVE_TIMEOUT_MS = 5_000L
        const val RETRY_DELAY_MS = 3_000L
        const val BEACON_INTERVAL_MS = 3_000L

        /** Long enough for mDNS and a few beacons to meet the other device, short enough to stay cheap. */
        const val BROWSE_WINDOW_MS = 20_000L
    }
}
