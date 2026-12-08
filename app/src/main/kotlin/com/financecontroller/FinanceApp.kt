package com.financecontroller

import android.app.Application
import android.content.res.Configuration
import com.financecontroller.core.network.SyncScheduler
import com.financecontroller.feature.transactions.installDomainText
import com.financecontroller.feature.widgets.LoanReminderScheduler
import com.financecontroller.feature.widgets.WidgetUpdater
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

@HiltAndroidApp
class FinanceApp : Application() {

    @Inject
    lateinit var widgetUpdater: WidgetUpdater

    @Inject
    lateinit var loanReminders: LoanReminderScheduler

    override fun onCreate() {
        super.onCreate()
        installDomainText(this)
        widgetUpdater.start()
        loanReminders.start()
        SyncScheduler.cancelLegacyWork(this)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        installDomainText(this)
    }
}
