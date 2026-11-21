package com.financecontroller.core.network

import android.content.Context
import androidx.work.WorkManager
import com.financecontroller.core.domain.sync.SyncController
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
abstract class NetworkModule {
    @Binds
    abstract fun syncController(engine: SyncEngine): SyncController
}

/**
 * Sync runs only while the app is open: two phones in the background are almost never awake at
 * the same moment, so a periodic job cost battery without reaching the other device. Installs that
 * scheduled the old job drop it here.
 */
object SyncScheduler {
    private const val LEGACY_WORK_NAME = "finance-lan-sync"

    fun cancelLegacyWork(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(LEGACY_WORK_NAME)
    }
}
