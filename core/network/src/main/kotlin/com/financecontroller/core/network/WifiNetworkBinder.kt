package com.financecontroller.core.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkAddress
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.IOException
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.Socket
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Tracks the physical Wi-Fi network and binds sockets to it.
 *
 * With a VPN up, unbound sockets follow the VPN routing table and never reach LAN peers.
 * A socket bound through [Network.bindSocket] is routed over wlan0 regardless of the VPN.
 */
@Singleton
class WifiNetworkBinder @Inject constructor(
    @ApplicationContext context: Context,
) {
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private val _network = MutableStateFlow<Network?>(null)
    val network: StateFlow<Network?> = _network.asStateFlow()

    private var callback: ConnectivityManager.NetworkCallback? = null

    @Synchronized
    fun acquire() {
        if (callback != null) return
        // NOT_VPN is removed so the request is not filtered out while a VPN is the default network.
        // A VPN that runs over Wi-Fi also reports TRANSPORT_WIFI, so those are rejected explicitly below.
        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        val networkCallback = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                if (isPhysicalWifi(capabilities)) {
                    _network.value = network
                } else if (_network.value == network) {
                    _network.value = null
                }
            }

            override fun onLost(network: Network) {
                if (_network.value == network) _network.value = null
            }
        }
        connectivity.registerNetworkCallback(request, networkCallback)
        callback = networkCallback
    }

    @Synchronized
    fun release() {
        callback?.let { runCatching { connectivity.unregisterNetworkCallback(it) } }
        callback = null
        _network.value = null
    }

    @Throws(IOException::class)
    fun bind(socket: Socket) {
        (_network.value ?: throw IOException("Wi-Fi network is not available")).bindSocket(socket)
    }

    @Throws(IOException::class)
    fun bind(socket: DatagramSocket) {
        (_network.value ?: throw IOException("Wi-Fi network is not available")).bindSocket(socket)
    }

    /** Private (RFC 1918) IPv4 address of this device on the Wi-Fi network. */
    fun localAddress(): Inet4Address? = wifiLinkAddress()?.address as? Inet4Address

    /** Directed broadcast address of the Wi-Fi subnet. */
    fun broadcastAddress(): InetAddress? {
        val link = wifiLinkAddress() ?: return null
        val address = (link.address as? Inet4Address)?.address ?: return null
        val prefix = link.prefixLength.coerceIn(0, 32)
        val ip = ((address[0].toInt() and 0xFF) shl 24) or ((address[1].toInt() and 0xFF) shl 16) or
            ((address[2].toInt() and 0xFF) shl 8) or (address[3].toInt() and 0xFF)
        val mask = if (prefix == 0) 0 else -1 shl (32 - prefix)
        val broadcast = ip or mask.inv()
        return InetAddress.getByAddress(
            byteArrayOf((broadcast ushr 24).toByte(), (broadcast ushr 16).toByte(), (broadcast ushr 8).toByte(), broadcast.toByte()),
        )
    }

    private fun wifiLinkAddress(): LinkAddress? {
        val current = _network.value ?: return null
        return connectivity.getLinkProperties(current)?.linkAddresses?.firstOrNull { link ->
            val address = link.address
            address is Inet4Address && address.isSiteLocalAddress
        }
    }

    private fun isPhysicalWifi(capabilities: NetworkCapabilities): Boolean =
        capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
            !capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
}
