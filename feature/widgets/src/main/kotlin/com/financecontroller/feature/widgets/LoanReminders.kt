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
import com.financecontroller.core.domain.usecase.Loans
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
 * Держит напоминания по открытым долгам со сроком: разовые задания WorkManager в 10:00
 * за [Loans.DUE_SOON_DAYS] дня до срока и в сам день срока. Между ними ничего не работает;
 * изменённый, погашенный или удалённый долг заменяет или отменяет свои задания.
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
        dropLegacyJobs()
        scope.launch { loans.observeAll().collect { sync(it) } }
    }

    private fun sync(all: List<Loan>) {
        val work = WorkManager.getInstance(context)
        val today = time.today()
        val wanted = all.associate { loan -> loan.id to Loans.reminderDates(loan, today) }.filterValues { it.isNotEmpty() }
        wanted.forEach { (loanId, dates) ->
            // Ключ — набор дат: пока срок не меняется, задания не пересоздаются.
            val signature = dates.joinToString(",") { it.toEpochDay().toString() }
            if (prefs.getString(loanId, null) == signature) return@forEach
            cancel(work, loanId)
            dates.forEachIndexed { index, date ->
                val fireAt = date.atTime(REMIND_AT).atZone(time.zone()).toInstant().toEpochMilli()
                val request = OneTimeWorkRequestBuilder<LoanReminderWorker>()
                    .setInitialDelay((fireAt - time.nowMillis()).coerceAtLeast(0), TimeUnit.MILLISECONDS)
                    .setInputData(workDataOf(LoanReminderWorker.KEY_LOAN to loanId))
                    .build()
                work.enqueueUniqueWork(workName(loanId, index), ExistingWorkPolicy.REPLACE, request)
            }
            prefs.edit().putString(loanId, signature).apply()
        }
        prefs.all.keys.filter { it !in wanted.keys }.forEach { id ->
            cancel(work, id)
            prefs.edit().remove(id).apply()
        }
    }

    /** Задания прежней версии (одно на долг, ключ «loan-reminder-<id>») заменяются новыми. */
    private fun dropLegacyJobs() {
        val legacy = context.getSharedPreferences(LEGACY_PREFS, Context.MODE_PRIVATE)
        if (legacy.all.isEmpty()) return
        val work = WorkManager.getInstance(context)
        legacy.all.keys.forEach { work.cancelUniqueWork("loan-reminder-$it") }
        legacy.edit().clear().apply()
    }

    private fun cancel(work: WorkManager, loanId: String) {
        repeat(SLOTS) { work.cancelUniqueWork(workName(loanId, it)) }
    }

    companion object {
        private const val PREFS = "loan_reminders_v2"
        private const val LEGACY_PREFS = "loan_reminders"
        private const val SLOTS = 2
        private val REMIND_AT: LocalTime = LocalTime.of(10, 0)
        fun workName(loanId: String, slot: Int) = "loan-reminder-$loanId-$slot"
    }
}

class LoanReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val loanId = inputData.getString(KEY_LOAN) ?: return Result.success()
        val entry = widgetEntryPoint(applicationContext)
        val loan = entry.loans().observeAll().first().firstOrNull { it.id == loanId } ?: return Result.success()
        if (loan.isSettled || !loan.remind) return Result.success()
        val currency = loan.currencyOr(entry.settings().settings.first().currencySymbol)
        val daysLeft = loan.daysUntilDue(LocalDate.now().toEpochDay()) ?: return Result.success()
        show(applicationContext, loan, currency, daysLeft)
        return Result.success()
    }

    private fun show(context: Context, loan: Loan, currency: String, daysLeft: Long) {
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
            .setContentTitle(
                if (daysLeft > 0) {
                    context.resources.getQuantityString(Res.plurals.reminder_title_soon, daysLeft.toInt(), daysLeft.toInt())
                } else {
                    context.getString(Res.string.reminder_title)
                },
            )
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
