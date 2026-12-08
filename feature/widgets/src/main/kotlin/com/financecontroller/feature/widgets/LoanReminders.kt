package com.financecontroller.feature.widgets

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.financecontroller.core.domain.model.Loan
import com.financecontroller.core.domain.model.LoanDirection
import com.financecontroller.core.domain.repository.LoanRepository
import com.financecontroller.core.domain.util.Money
import com.financecontroller.core.domain.util.TimeProvider
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.LocalDate
import java.time.LocalTime
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import com.financecontroller.core.designsystem.R as Res

/**
 * Keeps one reminder per open loan with a deadline: a one-off job at 10:00 on the due day.
 * Nothing runs in between; a changed, settled or deleted loan replaces or cancels its job.
 */
@Singleton
class LoanReminderScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
    private val loans: LoanRepository,
    private val time: TimeProvider,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private var started = false

    @Synchronized
    fun start() {
        if (started) return
        started = true
        scope.launch { loans.observeAll().collect { sync(it) } }
    }

    private fun sync(all: List<Loan>) {
        val work = WorkManager.getInstance(context)
        val today = time.today()
        val wanted = all.filter { it.remind && !it.isSettled && it.dueEpochDay != null && !LocalDate.ofEpochDay(it.dueEpochDay!!).isBefore(today) }
        wanted.forEach { loan ->
            val due = loan.dueEpochDay!!
            if (prefs.getLong(loan.id, Long.MIN_VALUE) == due) return@forEach
            val fireAt = LocalDate.ofEpochDay(due).atTime(REMIND_AT).atZone(time.zone()).toInstant().toEpochMilli()
            val request = OneTimeWorkRequestBuilder<LoanReminderWorker>()
                .setInitialDelay((fireAt - time.nowMillis()).coerceAtLeast(0), TimeUnit.MILLISECONDS)
                .setInputData(workDataOf(LoanReminderWorker.KEY_LOAN to loan.id))
                .build()
            work.enqueueUniqueWork(workName(loan.id), ExistingWorkPolicy.REPLACE, request)
            prefs.edit().putLong(loan.id, due).apply()
        }
        val keep = wanted.map { it.id }.toSet()
        prefs.all.keys.filter { it !in keep }.forEach { id ->
            work.cancelUniqueWork(workName(id))
            prefs.edit().remove(id).apply()
        }
    }

    companion object {
        private const val PREFS = "loan_reminders"
        private val REMIND_AT: LocalTime = LocalTime.of(10, 0)
        fun workName(loanId: String) = "loan-reminder-$loanId"
    }
}

class LoanReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val loanId = inputData.getString(KEY_LOAN) ?: return Result.success()
        val entry = widgetEntryPoint(applicationContext)
        val loan = entry.loans().observeAll().first().firstOrNull { it.id == loanId } ?: return Result.success()
        if (loan.isSettled || !loan.remind) return Result.success()
        val currency = entry.settings().settings.first().currencySymbol
        show(applicationContext, loan, currency)
        return Result.success()
    }

    private fun show(context: Context, loan: Loan, currency: String) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, context.getString(Res.string.channel_loans), NotificationManager.IMPORTANCE_DEFAULT),
        )
        val amount = Money.format(loan.remainingMinor, currency)
        val text = context.getString(
            if (loan.direction == LoanDirection.BORROWED) Res.string.reminder_pay_back else Res.string.reminder_get_back,
            loan.person,
            amount,
        )
        val open = DeepLinks.home(context)?.let {
            PendingIntent.getActivity(context, loan.id.hashCode(), it, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        }
        val notification = Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_finance)
            .setContentTitle(context.getString(Res.string.reminder_title))
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setCategory(Notification.CATEGORY_REMINDER)
            .setColor(0xFF2D7BFF.toInt())
            .apply { if (open != null) setContentIntent(open) }
            .build()
        manager.notify(NOTIFICATION_BASE + (loan.id.hashCode() and 0xFFFF), notification)
    }

    companion object {
        const val KEY_LOAN = "loan_id"
        private const val CHANNEL_ID = "loan_reminders"
        private const val NOTIFICATION_BASE = 70_000
    }
}
