package com.timeleaf.ui.sync

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.timeleaf.data.repository.SyncRepository
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent

/**
 * Lightweight bridge used by Composable screens that need a [SyncRepository]
 * reference (currently pull-to-refresh in CalendarScreen and TaskListScreen)
 * without going through a dedicated ViewModel layer.
 */
@EntryPoint
@InstallIn(SingletonComponent::class)
interface SyncRepositoryEntryPoint {
    fun syncRepository(): SyncRepository
}

fun Context.syncRepository(): SyncRepository =
    EntryPointAccessors.fromApplication(applicationContext, SyncRepositoryEntryPoint::class.java)
        .syncRepository()

@Composable
fun rememberSyncRepository(): SyncRepository {
    val context = LocalContext.current
    return remember(context.applicationContext) { context.syncRepository() }
}
