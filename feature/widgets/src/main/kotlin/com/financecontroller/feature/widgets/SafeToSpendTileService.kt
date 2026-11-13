package com.financecontroller.feature.widgets

import com.financecontroller.core.designsystem.R as Res
import android.app.PendingIntent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.financecontroller.core.designsystem.Haptics
import com.financecontroller.core.domain.model.TransactionSource
import com.financecontroller.core.domain.model.TransactionType
import com.financecontroller.core.domain.util.Money
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Quick Settings tile: shows what is left of today's allowance and opens the quick-expense sheet. */
class SafeToSpendTileService : TileService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var refresh: Job? = null

    override fun onStartListening() {
        super.onStartListening()
        refresh?.cancel()
        refresh = scope.launch {
            val snapshot = withContext(Dispatchers.IO) { widgetEntryPoint(applicationContext).observeSnapshot().current() }
            val tile = qsTile ?: return@launch
            val remaining = snapshot.safeToSpend.remainingTodayMinor
            tile.label = getString(Res.string.tile_label)
            tile.subtitle = Money.formatCompact(remaining, snapshot.settings.currencySymbol)
            tile.state = if (remaining >= 0) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            tile.updateTile()
        }
    }

    override fun onStopListening() {
        refresh?.cancel()
        super.onStopListening()
    }

    override fun onClick() {
        super.onClick()
        Haptics(this).click()
        val intent = QuickEntryActivity.intent(this, TransactionType.EXPENSE, TransactionSource.WIDGET)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startActivityAndCollapse(
                PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT),
            )
        } else {
            @Suppress("DEPRECATION", "StartActivityAndCollapseDeprecated")
            startActivityAndCollapse(intent)
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
