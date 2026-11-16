package com.timeleaf.ui.widgets

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit

internal fun hasValidatedInternet(connectivityManager: ConnectivityManager): Boolean {
    val network = connectivityManager.activeNetwork ?: return false
    return connectivityManager.getNetworkCapabilities(network)
        ?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
}

internal object MonthWidgetOfflineCheck {
    private const val WORK_NAME = "month-widget-offline-check"

    fun onNetworkChanged(context: Context, connectivityManager: ConnectivityManager): Boolean =
        synchronized(MonthWidgetStore) {
            val online = hasValidatedInternet(connectivityManager)
            val delay = MonthWidgetStore.noteNetworkState(context, online)
            val workManager = WorkManager.getInstance(context)
            if (delay == null) {
                workManager.cancelUniqueWork(WORK_NAME)
            } else {
                val request = OneTimeWorkRequestBuilder<MonthWidgetOfflineWorker>()
                    .setInitialDelay(delay, TimeUnit.MILLISECONDS)
                    .build()
                workManager.enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.REPLACE, request)
            }
            online
        }
}

class MonthWidgetOfflineWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val connectivityManager = checkNotNull(applicationContext.getSystemService(ConnectivityManager::class.java))
        val remaining = synchronized(MonthWidgetStore) {
            if (hasValidatedInternet(connectivityManager)) {
                MonthWidgetStore.noteNetworkState(applicationContext, true)
                null
            } else {
                val delay = checkNotNull(MonthWidgetStore.noteNetworkState(applicationContext, false))
                if (delay == 0L) MonthWidgetStore.confirmNetworkOffline(applicationContext)
                delay
            }
        }
        return when {
            remaining == null -> Result.success()
            remaining > 0L -> Result.retry()
            else -> {
                MonthCalendarWidget.refreshAll(applicationContext, fetch = false)
                Result.success()
            }
        }
    }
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
