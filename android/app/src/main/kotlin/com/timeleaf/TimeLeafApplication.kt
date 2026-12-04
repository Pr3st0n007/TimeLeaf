package com.timeleaf

import android.app.Application
import android.net.ConnectivityManager
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import coil.ImageLoader
import coil.ImageLoaderFactory
import com.timeleaf.data.preferences.UserPreferencesRepository
import com.timeleaf.data.sync.ForegroundSyncObserver
import com.timeleaf.notifications.SystemNotifier
import com.timeleaf.ui.auth.BiometricLockController
import com.timeleaf.ui.auth.BiometricLockLifecycleObserver
import com.timeleaf.ui.widgets.MonthCalendarWidget
import com.timeleaf.ui.widgets.MonthWidgetConnectivityMonitor
import com.timeleaf.ui.widgets.MonthWidgetOfflineCheck
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject
import okhttp3.OkHttpClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

@HiltAndroidApp
class TimeLeafApplication : Application(), Configuration.Provider, ImageLoaderFactory {
    @Inject lateinit var biometricLockController: BiometricLockController
    @Inject lateinit var biometricLockLifecycleObserver: BiometricLockLifecycleObserver
    @Inject lateinit var userPreferencesRepository: UserPreferencesRepository
    @Inject lateinit var foregroundSyncObserver: ForegroundSyncObserver
    @Inject lateinit var authenticatedImageClient: OkHttpClient
    @Inject lateinit var systemNotifier: SystemNotifier

    override fun newImageLoader(): ImageLoader =
        ImageLoader.Builder(this)
            .okHttpClient { authenticatedImageClient }
            .build()

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val monthWidgetConnectivityMonitor by lazy {
        val connectivityManager = checkNotNull(getSystemService(ConnectivityManager::class.java))
        MonthWidgetConnectivityMonitor(connectivityManager) {
            val isOnline = MonthWidgetOfflineCheck.onNetworkChanged(this@TimeLeafApplication, connectivityManager)
            appScope.launch {
                MonthCalendarWidget.refreshAll(this@TimeLeafApplication, fetch = isOnline)
            }
        }
    }

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(
                dagger.hilt.android.EntryPointAccessors.fromApplication(
                    this,
                    WorkManagerEntryPoint::class.java
                ).workerFactory()
            )
            .build()

    @dagger.hilt.EntryPoint
    @dagger.hilt.InstallIn(dagger.hilt.components.SingletonComponent::class)
    interface WorkManagerEntryPoint {
        fun workerFactory(): HiltWorkerFactory
    }

    override fun onCreate() {
        super.onCreate()
        // Wire app-wide background / foreground detection for the biometric
        // gate. ProcessLifecycleOwner debounces transitions so transient UI
        // rotations or configuration changes do not re-lock the app.
        biometricLockLifecycleObserver.attach()
        foregroundSyncObserver.attach()
        monthWidgetConnectivityMonitor.start()
        // Channels exist (in the current app language) before the first notification arrives.
        systemNotifier.ensureChannels()
        // Restore the persisted "biometric enabled" setting before the first
        // composition runs so the lock screen is visible at cold start.
        appScope.launch {
            if (userPreferencesRepository.biometricEnabledFlow.first()) {
                biometricLockController.enable()
            }
        }
    }
}
