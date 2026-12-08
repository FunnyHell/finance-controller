package com.financecontroller.feature.widgets

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.glance.appwidget.updateAll
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.financecontroller.core.domain.parser.BankNotificationParser
import com.financecontroller.core.domain.repository.AccountRepository
import com.financecontroller.core.domain.repository.CategoryRepository
import com.financecontroller.core.domain.repository.LoanRepository
import com.financecontroller.core.domain.repository.SettingsRepository
import com.financecontroller.core.domain.usecase.AddTransactionUseCase
import com.financecontroller.core.domain.usecase.MarkObligationPaidUseCase
import com.financecontroller.core.domain.usecase.ObserveFinanceSnapshotUseCase
import com.financecontroller.core.domain.usecase.ObserveMonthlySummaryUseCase
import com.financecontroller.core.domain.util.DataChangeBus
import com.financecontroller.core.domain.util.TimeProvider
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch

/** Dependencies for components the system instantiates (widgets, tile, listener, workers). */
@EntryPoint
@InstallIn(SingletonComponent::class)
interface WidgetEntryPoint {
    fun observeSnapshot(): ObserveFinanceSnapshotUseCase
    fun observeMonth(): ObserveMonthlySummaryUseCase
    fun markPaid(): MarkObligationPaidUseCase
    fun addTransaction(): AddTransactionUseCase
    fun categories(): CategoryRepository
    fun accounts(): AccountRepository
    fun loans(): LoanRepository
    fun settings(): SettingsRepository
    fun parser(): BankNotificationParser
    fun time(): TimeProvider
}

internal fun widgetEntryPoint(context: Context): WidgetEntryPoint =
    EntryPointAccessors.fromApplication(context.applicationContext, WidgetEntryPoint::class.java)

/**
 * Redraws home-screen widgets. It is driven only by committed data writes (and the midnight
 * rollover worker), so nothing wakes up while the data is idle.
 */
@Singleton
class WidgetUpdater @Inject constructor(
    @ApplicationContext private val context: Context,
    private val bus: DataChangeBus,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var started = false

    @OptIn(FlowPreview::class)
    @Synchronized
    fun start() {
        if (started) return
        started = true
        scope.launch {
            bus.events.debounce(DEBOUNCE_MS).collect { refreshAll(context) }
        }
        MidnightRolloverWorker.schedule(context, ExistingWorkPolicy.KEEP)
    }

    companion object {
        // A sync applies many rows at once; one redraw after the burst is enough.
        private const val DEBOUNCE_MS = 1_000L

        suspend fun refreshAll(context: Context) {
            runCatching { SafeToSpendWidget().updateAll(context) }
            runCatching { AgendaWidget().updateAll(context) }
            runCatching { RunwayWidget().updateAll(context) }
            runCatching { AllocationWidget().updateAll(context) }
        }
    }
}

/** Recomputes the daily allowance on widgets right after midnight, then re-arms itself. */
class MidnightRolloverWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        WidgetUpdater.refreshAll(applicationContext)
        schedule(applicationContext, ExistingWorkPolicy.APPEND_OR_REPLACE)
        return Result.success()
    }

    companion object {
        private const val WORK_NAME = "finance-midnight-rollover"

        fun schedule(context: Context, policy: ExistingWorkPolicy) {
            val delay = widgetEntryPoint(context).time().millisUntilNextMidnight() + 30_000L
            val request = OneTimeWorkRequestBuilder<MidnightRolloverWorker>()
                .setInitialDelay(delay, TimeUnit.MILLISECONDS)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(WORK_NAME, policy, request)
        }
    }
}

object DeepLinks {
    const val SCHEME = "financecontroller"
    const val HOST_LEDGER = "ledger"
    const val PARAM_FILTER = "filter"

    fun ledger(context: Context, filter: String): Intent =
        Intent(Intent.ACTION_VIEW, Uri.parse("$SCHEME://$HOST_LEDGER?$PARAM_FILTER=$filter"))
            .setPackage(context.packageName)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)

    fun home(context: Context): Intent? =
        context.packageManager.getLaunchIntentForPackage(context.packageName)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
}
