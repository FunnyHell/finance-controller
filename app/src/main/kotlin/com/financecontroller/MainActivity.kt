package com.financecontroller

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.windowsizeclass.ExperimentalMaterial3WindowSizeClassApi
import androidx.compose.material3.windowsizeclass.calculateWindowSizeClass
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.financecontroller.core.designsystem.FinanceTheme
import com.financecontroller.core.domain.sync.SyncController
import com.financecontroller.feature.transactions.LedgerFilter
import com.financecontroller.feature.transactions.installDomainText
import com.financecontroller.feature.widgets.DeepLinks
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var sync: SyncController

    private var ledgerFilter by mutableStateOf<LedgerFilter?>(null)

    @OptIn(ExperimentalMaterial3WindowSizeClassApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        // The activity carries the per-app language, which the application context may not have yet.
        installDomainText(this)
        if (savedInstanceState == null) handleDeepLink(intent)
        setContent {
            FinanceTheme {
                val windowSizeClass = calculateWindowSizeClass(this)
                AppShell(
                    widthClass = windowSizeClass.widthSizeClass,
                    ledgerFilter = ledgerFilter,
                    onCloseLedger = { ledgerFilter = null },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleDeepLink(intent)
    }

    override fun onStart() {
        super.onStart()
        // Discovery and the embedded server only run while the app is visible; the periodic worker covers the rest.
        sync.start()
    }

    override fun onStop() {
        sync.stop()
        super.onStop()
    }

    private fun handleDeepLink(intent: Intent?) {
        val data = intent?.data ?: return
        if (data.scheme == DeepLinks.SCHEME && data.host == DeepLinks.HOST_LEDGER) {
            ledgerFilter = LedgerFilter.parse(data.getQueryParameter(DeepLinks.PARAM_FILTER))
        }
    }
}
