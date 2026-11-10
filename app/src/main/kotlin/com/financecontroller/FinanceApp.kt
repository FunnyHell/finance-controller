package com.financecontroller

import android.app.Application
import com.financecontroller.core.network.SyncScheduler
import com.financecontroller.feature.widgets.WidgetUpdater
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

@HiltAndroidApp
class FinanceApp : Application() {

    @Inject
    lateinit var widgetUpdater: WidgetUpdater

    override fun onCreate() {
        super.onCreate()
        widgetUpdater.start()
        SyncScheduler.schedule(this)
    }
}
