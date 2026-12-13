package com.example.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.net.Inet4Address
import java.net.NetworkInterface

/**
 * Monitors local LAN interfaces WITHOUT requiring internet access.
 * Strictly avoids NET_CAPABILITY_VALIDATED per CONTRACT.md §3.2 & §4.4.1.
 */
class OneTubeNetworkMonitor(context: Context) {

    private val connectivityManager =
        context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    private val _hasLocalNetwork = MutableStateFlow(hasAnyActiveLocalIpv4Interface())
    val hasLocalNetwork: StateFlow<Boolean> = _hasLocalNetwork.asStateFlow()

    private var callback: ConnectivityManager.NetworkCallback? = null

    fun start(onNetworkAvailable: () -> Unit) {
        if (callback != null) return
        // Explicitly remove NET_CAPABILITY_INTERNET so LAN-only Wi-Fi, hotspot, Ethernet,
        // USB tethering, and Bluetooth PAN trigger callbacks with zero internet connectivity.
        val request = NetworkRequest.Builder()
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()

        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                _hasLocalNetwork.value = hasAnyActiveLocalIpv4Interface()
                onNetworkAvailable()
            }

            override fun onLost(network: Network) {
                _hasLocalNetwork.value = hasAnyActiveLocalIpv4Interface()
            }
        }
        callback = cb
        runCatching { connectivityManager.registerNetworkCallback(request, cb) }
    }

    fun stop() {
        callback?.let { runCatching { connectivityManager.unregisterNetworkCallback(it) } }
        callback = null
    }

    companion object {
        fun hasAnyActiveLocalIpv4Interface(): Boolean {
            val ifaces = runCatching { NetworkInterface.getNetworkInterfaces() }.getOrNull() ?: return false
            while (ifaces.hasMoreElements()) {
                val nif = ifaces.nextElement()
                val active = runCatching { nif.isUp && !nif.isLoopback }.getOrDefault(false)
                if (!active) continue
                val addrs = nif.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        return true
                    }
                }
            }
            return false
        }
    }
}
