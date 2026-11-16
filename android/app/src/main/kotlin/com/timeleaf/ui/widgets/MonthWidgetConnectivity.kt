package com.timeleaf.ui.widgets

import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities

internal fun hasValidatedInternet(connectivityManager: ConnectivityManager): Boolean {
    val network = connectivityManager.activeNetwork ?: return false
    return connectivityManager.getNetworkCapabilities(network)
        ?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
}

internal class MonthWidgetConnectivityMonitor(
    private val connectivityManager: ConnectivityManager,
    private val onStateChanged: (Boolean) -> Unit,
) {
    private val stateLock = Any()
    private var lastKnownOnline: Boolean? = null

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) = publishState()

        override fun onLost(network: Network) = publishState()

        override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) = publishState()
    }

    fun start() {
        connectivityManager.registerDefaultNetworkCallback(callback)
        publishState()
    }

    private fun publishState() {
        val online = hasValidatedInternet(connectivityManager)
        val changed = synchronized(stateLock) {
            if (online == lastKnownOnline) {
                false
            } else {
                lastKnownOnline = online
                true
            }
        }
        if (changed) onStateChanged(online)
    }
}
