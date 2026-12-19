package com.custom.dadtvlauncher

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiManager

class NetworkHelper(
    context: Context,
    private val onStatusChanged: (String, Int) -> Unit
) {
    private val connectivityManager =
        context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    private val wifiManager =
        context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            reportCurrentStatus()
        }

        override fun onLost(network: Network) {
            reportCurrentStatus()
        }

        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
            reportCurrentStatus()
        }
    }

    fun start() {
        reportCurrentStatus()
        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        try {
            connectivityManager.registerNetworkCallback(request, callback)
        } catch (_: Exception) {
        }
    }

    fun stop() {
        try {
            connectivityManager.unregisterNetworkCallback(callback)
        } catch (_: Exception) {
        }
    }

    @Suppress("DEPRECATION")
    private fun reportCurrentStatus() {
        val active = connectivityManager.activeNetwork
        val caps = connectivityManager.getNetworkCapabilities(active)
        if (caps == null) {
            onStatusChanged("Offline", R.color.status_off)
            return
        }

        when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> {
                onStatusChanged("LAN Connected", R.color.status_ok)
            }
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> {
                val speedMbps = try {
                    wifiManager.connectionInfo.linkSpeed
                } catch (_: Exception) {
                    -1
                }
                val label = if (speedMbps > 0) "Wi-Fi • $speedMbps Mbps" else "Wi-Fi Connected"
                val color = if (speedMbps in 1..40) R.color.status_warn else R.color.status_ok
                onStatusChanged(label, color)
            }
            else -> {
                onStatusChanged("Connected", R.color.status_ok)
            }
        }
    }
}
