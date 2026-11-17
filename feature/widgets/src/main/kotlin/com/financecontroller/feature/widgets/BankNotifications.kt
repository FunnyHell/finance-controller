package com.financecontroller.feature.widgets

import com.financecontroller.core.designsystem.R as Res
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.financecontroller.core.designsystem.Haptics
import com.financecontroller.core.domain.model.Bucket
import com.financecontroller.core.domain.model.TransactionSource
import com.financecontroller.core.domain.model.TransactionType
import com.financecontroller.core.domain.parser.AccountMatcher
import com.financecontroller.core.domain.util.Money
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Draft of a transaction recognised in a bank notification, carried inside the prompt's intents. */
data class BankDraft(
    val promptId: Int,
    val amountMinor: Long,
    val merchant: String,
    val isIncome: Boolean,
    val balanceMinor: Long,
    val impulse: Boolean,
    val firstId: String,
    val firstLabel: String,
    val secondId: String,
    val secondLabel: String,
    /** Account the record is booked on; empty means the default one. */
    val accountId: String = "",
    val accountName: String = "",
) {
    fun writeTo(intent: Intent): Intent = intent
        .putExtra("prompt_id", promptId)
        .putExtra("amount", amountMinor)
        .putExtra("merchant", merchant)
        .putExtra("income", isIncome)
        .putExtra("balance", balanceMinor)
        .putExtra("impulse", impulse)
        .putExtra("first_id", firstId)
        .putExtra("first_label", firstLabel)
        .putExtra("second_id", secondId)
        .putExtra("second_label", secondLabel)
        .putExtra("account_id", accountId)
        .putExtra("account_name", accountName)

    companion object {
        fun from(intent: Intent): BankDraft? {
            val amount = intent.getLongExtra("amount", 0L)
            if (amount <= 0) return null
            return BankDraft(
                promptId = intent.getIntExtra("prompt_id", 0),
                amountMinor = amount,
                merchant = intent.getStringExtra("merchant").orEmpty(),
                isIncome = intent.getBooleanExtra("income", false),
                balanceMinor = intent.getLongExtra("balance", -1L),
                impulse = intent.getBooleanExtra("impulse", false),
                firstId = intent.getStringExtra("first_id").orEmpty(),
                firstLabel = intent.getStringExtra("first_label").orEmpty(),
                secondId = intent.getStringExtra("second_id").orEmpty(),
                secondLabel = intent.getStringExtra("second_label").orEmpty(),
                accountId = intent.getStringExtra("account_id").orEmpty(),
                accountName = intent.getStringExtra("account_name").orEmpty(),
            )
        }
    }
}

/**
 * Listens to bank push notifications and parses them on-device with offline regex templates.
 * A recognised payment raises a heads-up prompt whose buttons file it in one tap.
 */
class BankNotificationListener : NotificationListenerService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val recent = ArrayDeque<String>()

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName == packageName || sbn.isOngoing) return
        if (sbn.notification?.flags?.and(Notification.FLAG_GROUP_SUMMARY) != 0) return
        val extras = sbn.notification?.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
        val texts = listOfNotNull(
            extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString(),
            extras.getCharSequence(Notification.EXTRA_TEXT)?.toString(),
            extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.joinToString("\n"),
            extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString(),
            sbn.notification?.tickerText?.toString(),
        ).filter { it.isNotBlank() }.distinct()
        val text = texts.firstOrNull()
        val isBank = sbn.packageName in BANK_PACKAGES
        // Known banks are always parsed; any other app only when the text names a currency explicitly.
        if (!isBank && !CURRENCY_HINT.containsMatchIn(title.orEmpty() + " " + texts.joinToString(" "))) return
        val entry = widgetEntryPoint(applicationContext)
        // Banks put the payment in different fields, so every field is tried, alone and with the title.
        val parsed = texts.firstNotNullOfOrNull { entry.parser().parse(title, it) }
            ?: texts.firstNotNullOfOrNull { entry.parser().parse(null, it) }
            ?: entry.parser().parse(title, null)
        if (parsed == null) {
            if (isBank) rememberUnrecognised(applicationContext, sbn.packageName, title, texts)
            return
        }

        // Banks often re-post the same notification (grouping, updates); handle each text once.
        val fingerprint = sbn.packageName + '|' + title + '|' + text
        synchronized(recent) {
            if (fingerprint in recent) return
            recent.addLast(fingerprint)
            while (recent.size > 30) recent.removeFirst()
        }

        scope.launch {
            val appSettings = entry.settings().settings.first()
            val currency = appSettings.currencySymbol
            val account = AccountMatcher.match(entry.accounts().observeAll().first(), parsed, sbn.packageName, appSettings)
            val wanted = if (parsed.isIncome) Bucket.INCOME else Bucket.VARIABLE
            val shortcuts = entry.categories().observeAll().first()
                .filter { it.bucket == wanted }
                .take(2)
                .map { it.id to it.name }
            val draft = BankDraft(
                promptId = (System.currentTimeMillis() % Int.MAX_VALUE).toInt().coerceAtLeast(1),
                amountMinor = parsed.amountMinor,
                merchant = parsed.merchant.orEmpty(),
                isIncome = parsed.isIncome,
                balanceMinor = parsed.balanceMinor ?: -1L,
                impulse = false,
                firstId = shortcuts.getOrNull(0)?.first.orEmpty(),
                firstLabel = shortcuts.getOrNull(0)?.second.orEmpty(),
                secondId = shortcuts.getOrNull(1)?.first.orEmpty(),
                secondLabel = shortcuts.getOrNull(1)?.second.orEmpty(),
                accountId = account?.id.orEmpty(),
                accountName = account?.name.orEmpty(),
            )
            BankPrompt.show(applicationContext, draft, currency)
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val DEBUG_PREFS = "bank_notification_debug"
        private const val DEBUG_KEY = "unrecognised"
        private const val DEBUG_LIMIT = 5

        private fun rememberUnrecognised(context: Context, pkg: String, title: String?, texts: List<String>) {
            val prefs = context.getSharedPreferences(DEBUG_PREFS, Context.MODE_PRIVATE)
            val entry = pkg + " | " + title.orEmpty() + " | " + texts.joinToString(" / ")
            val updated = (listOf(entry) + recentUnrecognised(context)).distinct().take(DEBUG_LIMIT)
            prefs.edit().putString(DEBUG_KEY, updated.joinToString("\u0001")).apply()
        }

        fun clearUnrecognised(context: Context) {
            context.getSharedPreferences(DEBUG_PREFS, Context.MODE_PRIVATE).edit().clear().apply()
        }

        /** Last bank notifications that no template matched; kept on this device to help adding a template. */
        fun recentUnrecognised(context: Context): List<String> =
            context.getSharedPreferences(DEBUG_PREFS, Context.MODE_PRIVATE).getString(DEBUG_KEY, null)
                ?.split('\u0001')?.filter { it.isNotEmpty() }.orEmpty()

        private val CURRENCY_HINT = Regex("₽|руб|RUB|USD|EUR|KZT|BYN|UAH|\\$|€|£|₸|₴", RegexOption.IGNORE_CASE)

        /** Banking apps from [BANK_PACKAGES] installed on this device, with their names, for linking accounts. */
        fun installedBankApps(context: Context): List<Pair<String, String>> {
            val pm = context.packageManager
            return BANK_PACKAGES.mapNotNull { pkg ->
                runCatching { pm.getApplicationInfo(pkg, 0) }.getOrNull()?.let { info -> pkg to pm.getApplicationLabel(info).toString() }
            }.sortedBy { it.second.lowercase() }
        }

        /** True once the user has granted notification access to this app in system settings. */
        fun isEnabled(context: Context): Boolean =
            androidx.core.app.NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)

        /** Banking, wallet and SMS apps whose notifications are worth parsing. */
        val BANK_PACKAGES: Set<String> = setOf(
            "ru.sberbankmobile",
            "com.idamob.tinkoff.android",
            "ru.tinkoff.investing",
            "ru.alfabank.mobile.android",
            "ru.vtb24.mobilebanking.android",
            "ru.raiffeisennews",
            "com.yandex.bank",
            "ru.yoo.money",
            "ru.gazprombank.android.mobilebank.app",
            "ru.rosbank.android",
            "ru.sovcomcard.halva.v1",
            "ru.ozon.app.android",
            "com.openbank",
            "ru.mts.money",
            "com.samsung.android.spay",
            "com.google.android.apps.walletnfcrel",
            "com.revolut.revolut",
            "com.wise.android",
            "com.paypal.android.p2pmobile",
            "com.samsung.android.messaging",
            "com.google.android.apps.messaging",
        )
    }
}

object BankPrompt {

    private const val CHANNEL_ID = "bank_prompt"
    const val ACTION_SAVE = "com.financecontroller.action.BANK_SAVE"
    const val ACTION_TOGGLE_IMPULSE = "com.financecontroller.action.BANK_TOGGLE_IMPULSE"
    const val EXTRA_CHOICE = "choice"

    fun show(context: Context, draft: BankDraft, currency: String) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, context.getString(Res.string.channel_detected), NotificationManager.IMPORTANCE_HIGH).apply {
                description = context.getString(Res.string.channel_detected_description)
            },
        )
        val sign = if (draft.isIncome) "+" else "−"
        val title = sign + Money.format(draft.amountMinor, currency) + if (draft.merchant.isNotBlank()) " · " + draft.merchant else ""
        val details = buildList {
            if (draft.accountName.isNotBlank()) add(draft.accountName)
            add(context.getString(if (draft.isIncome) Res.string.prompt_tap_source else Res.string.prompt_tap_category))
            if (draft.impulse) add(context.getString(Res.string.prompt_marked_impulse))
            if (draft.balanceMinor >= 0) add(context.getString(Res.string.prompt_balance, Money.format(draft.balanceMinor, currency)))
        }.joinToString(" · ")

        val open = PendingIntent.getActivity(
            context,
            draft.promptId,
            QuickEntryActivity.intent(
                context,
                if (draft.isIncome) TransactionType.INCOME else TransactionType.EXPENSE,
                TransactionSource.NOTIFICATION,
                draft.amountMinor,
                draft.merchant,
                draft.promptId,
                draft.accountId.ifEmpty { null },
            ),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        val builder = Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_finance)
            .setContentTitle(title)
            .setContentText(details)
            .setContentIntent(open)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_STATUS)
            .setColor(0xFF2D7BFF.toInt())

        if (draft.firstId.isNotEmpty()) builder.addAction(action(context, draft, 1, draft.firstLabel, ACTION_SAVE, draft.firstId))
        if (draft.secondId.isNotEmpty()) builder.addAction(action(context, draft, 2, draft.secondLabel, ACTION_SAVE, draft.secondId))
        if (!draft.isIncome) {
            builder.addAction(action(context, draft, 3, context.getString(Res.string.filter_impulse) + if (draft.impulse) " ✓" else "", ACTION_TOGGLE_IMPULSE, ""))
        }
        manager.notify(draft.promptId, builder.build())
    }

    /** Raises a sample prompt so the user can see what a recognised bank notification looks like. */
    fun showSample(context: Context, currency: String) {
        show(
            context,
            BankDraft(
                promptId = (System.currentTimeMillis() % Int.MAX_VALUE).toInt().coerceAtLeast(1),
                amountMinor = 450_00,
                merchant = context.getString(Res.string.sample_shop),
                isIncome = false,
                balanceMinor = -1,
                impulse = false,
                firstId = "",
                firstLabel = "",
                secondId = "",
                secondLabel = "",
            ),
            currency,
        )
    }

    fun dismiss(context: Context, promptId: Int) {
        context.getSystemService(NotificationManager::class.java)?.cancel(promptId)
    }

    /** Broadcast fired by a prompt button; [choice] is a category id or an income source. */
    fun actionIntent(context: Context, draft: BankDraft, action: String, choice: String): Intent =
        draft.writeTo(Intent(context, BankPromptReceiver::class.java).setAction(action)).putExtra(EXTRA_CHOICE, choice)

    private fun action(context: Context, draft: BankDraft, slot: Int, label: String, action: String, choice: String): Notification.Action {
        val pending = PendingIntent.getBroadcast(
            context,
            draft.promptId * 4 + slot,
            actionIntent(context, draft, action, choice),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return Notification.Action.Builder(null, label, pending).build()
    }
}

/** Handles the prompt buttons, so a detected payment is filed without opening the app. */
class BankPromptReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val draft = BankDraft.from(intent) ?: return
        val appContext = context.applicationContext
        Haptics(appContext).click()
        val entry = widgetEntryPoint(appContext)
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                when (intent.action) {
                    BankPrompt.ACTION_TOGGLE_IMPULSE -> {
                        val currency = entry.settings().settings.first().currencySymbol
                        BankPrompt.show(appContext, draft.copy(impulse = !draft.impulse), currency)
                    }
                    BankPrompt.ACTION_SAVE -> {
                        val choice = intent.getStringExtra(BankPrompt.EXTRA_CHOICE).orEmpty()
                        val category = entry.categories().observeAll().first().firstOrNull { it.id == choice }
                        entry.addTransaction()(
                            type = if (draft.isIncome) TransactionType.INCOME else TransactionType.EXPENSE,
                            amountMinor = draft.amountMinor,
                            accountId = draft.accountId.ifEmpty { null },
                            categoryId = category?.id,
                            isImpulse = draft.impulse,
                            merchant = draft.merchant,
                            source = TransactionSource.NOTIFICATION,
                            incomeSource = category?.name?.takeIf { draft.isIncome },
                        )
                        BankPrompt.dismiss(appContext, draft.promptId)
                    }
                }
            } finally {
                pending.finish()
            }
        }
    }
}
