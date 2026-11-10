package com.financecontroller.feature.planning

import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.financecontroller.core.designsystem.MviViewModel
import com.financecontroller.core.designsystem.OneUi
import com.financecontroller.core.designsystem.OneUiCard
import com.financecontroller.core.designsystem.PillButton
import com.financecontroller.core.designsystem.SectionTitle
import com.financecontroller.core.designsystem.SelectableChip
import com.financecontroller.core.designsystem.StatusPill
import com.financecontroller.core.designsystem.VSpace
import com.financecontroller.core.domain.model.Account
import com.financecontroller.core.domain.model.AppSettings
import com.financecontroller.core.domain.model.WidgetTheme
import com.financecontroller.feature.widgets.BankNotificationListener
import com.financecontroller.feature.widgets.BankPrompt
import com.financecontroller.core.domain.repository.AccountRepository
import com.financecontroller.core.domain.repository.SettingsRepository
import com.financecontroller.core.domain.sync.SyncController
import com.financecontroller.core.domain.sync.SyncState
import com.financecontroller.core.domain.util.Money
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import dagger.hilt.android.lifecycle.HiltViewModel
import java.text.DateFormat
import java.util.Date
import javax.inject.Inject
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

data class MoreState(
    val accounts: List<Account> = emptyList(),
    val settings: AppSettings = AppSettings(),
    val sync: SyncState = SyncState(),
)

sealed interface MoreIntent {
    data class SaveAccount(val account: Account, val desiredBalanceMinor: Long) : MoreIntent
    data class SaveSettings(val safetyBufferMinor: Long, val currency: String) : MoreIntent
    data class SetDefaultAccount(val id: String) : MoreIntent
    data class SetWidgetTheme(val theme: WidgetTheme) : MoreIntent
    data class SetWidgetOpacity(val percent: Int) : MoreIntent
    data object SyncNow : MoreIntent
    data class AcceptPairing(val payload: String) : MoreIntent
    data object Unpair : MoreIntent
}

sealed interface MoreEffect {
    data class Message(val text: String) : MoreEffect
}

@HiltViewModel
class MoreViewModel @Inject constructor(
    private val accounts: AccountRepository,
    private val settings: SettingsRepository,
    private val sync: SyncController,
) : MviViewModel<MoreState, MoreIntent, MoreEffect>(MoreState()) {

    init {
        viewModelScope.launch {
            combine(accounts.observeAll(), settings.settings, sync.state) { a, s, y -> MoreState(a, s, y) }
                .collect { next -> setState { next } }
        }
    }

    /** Creates the shared key on first use, so it is called only when the user asks for the QR code. */
    fun pairingPayload(): String = sync.pairingPayload()

    override fun onIntent(intent: MoreIntent) {
        when (intent) {
            is MoreIntent.SaveAccount -> viewModelScope.launch {
                // The balance is derived from transactions, so a correction moves the opening balance.
                val correction = intent.desiredBalanceMinor - intent.account.balanceMinor
                accounts.upsert(intent.account.copy(openingBalanceMinor = intent.account.openingBalanceMinor + correction))
            }
            is MoreIntent.SaveSettings -> viewModelScope.launch {
                settings.update { it.copy(safetyBufferMinor = intent.safetyBufferMinor, currencySymbol = intent.currency) }
            }
            is MoreIntent.SetDefaultAccount -> viewModelScope.launch { settings.update { it.copy(defaultAccountId = intent.id) } }
            is MoreIntent.SetWidgetTheme -> viewModelScope.launch { settings.update { it.copy(widgetTheme = intent.theme) } }
            is MoreIntent.SetWidgetOpacity -> viewModelScope.launch { settings.update { it.copy(widgetOpacityPercent = intent.percent.coerceIn(20, 100)) } }
            MoreIntent.SyncNow -> viewModelScope.launch {
                val report = sync.syncNow()
                emit(MoreEffect.Message(report.error ?: "Synced: sent ${report.sent}, received ${report.received}"))
            }
            is MoreIntent.AcceptPairing -> {
                val accepted = sync.acceptPairing(intent.payload)
                emit(MoreEffect.Message(if (accepted) "Devices paired" else "This is not a pairing code"))
            }
            MoreIntent.Unpair -> sync.unpair()
        }
    }
}

@Composable
fun MoreScreen(modifier: Modifier = Modifier, viewModel: MoreViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var editingAccount by remember { mutableStateOf<Account?>(null) }
    var editingSettings by remember { mutableStateOf(false) }
    var qrPayload by remember { mutableStateOf<String?>(null) }

    val scanner = rememberLauncherForActivityResult(ScanContract()) { result ->
        result.contents?.let { viewModel.onIntent(MoreIntent.AcceptPairing(it)) }
    }
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    var listenerEnabled by remember { mutableStateOf(BankNotificationListener.isEnabled(context)) }
    var unrecognised by remember { mutableStateOf(BankNotificationListener.recentUnrecognised(context)) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                listenerEnabled = BankNotificationListener.isEnabled(context)
                unrecognised = BankNotificationListener.recentUnrecognised(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    var opacity by remember(state.settings.widgetOpacityPercent) { mutableStateOf(state.settings.widgetOpacityPercent.toFloat()) }

    LaunchedEffect(Unit) {
        viewModel.effects.collect { effect ->
            if (effect is MoreEffect.Message) Toast.makeText(context, effect.text, Toast.LENGTH_SHORT).show()
        }
    }

    Column(
        modifier = modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("More", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(top = 12.dp, start = 4.dp))

        OneUiCard(Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)) {
            SectionTitle("Accounts")
            state.accounts.forEach { account ->
                Row(
                    modifier = Modifier.fillMaxWidth().clickable { editingAccount = account }.padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(account.name, style = MaterialTheme.typography.bodyLarge)
                        Text(
                            account.type.label + if (account.id == state.settings.defaultAccountId) " · default" else "",
                            style = MaterialTheme.typography.bodySmall,
                            color = OneUi.OnSurfaceDim,
                        )
                    }
                    Text(Money.format(account.balanceMinor, state.settings.currencySymbol), style = MaterialTheme.typography.titleMedium)
                }
            }
        }

        OneUiCard(Modifier.fillMaxWidth(), onClick = { editingSettings = true }) {
            SectionTitle("Budget settings")
            Text("Safety buffer: ${Money.format(state.settings.safetyBufferMinor, state.settings.currencySymbol)}", style = MaterialTheme.typography.bodyLarge)
            Text(
                "A cash gap warning appears when the projected balance drops below this amount.",
                style = MaterialTheme.typography.bodySmall,
                color = OneUi.OnSurfaceDim,
            )
        }

        SyncCard(
            sync = state.sync,
            onShowQr = { qrPayload = viewModel.pairingPayload() },
            onScan = {
                scanner.launch(
                    ScanOptions()
                        .setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                        .setPrompt("Scan the pairing code shown on the other device")
                        .setBeepEnabled(false)
                        .setOrientationLocked(false),
                )
            },
            onSyncNow = { viewModel.onIntent(MoreIntent.SyncNow) },
            onUnpair = { viewModel.onIntent(MoreIntent.Unpair) },
        )

        OneUiCard(Modifier.fillMaxWidth()) {
            SectionTitle("Widgets")
            Text("Background", style = MaterialTheme.typography.labelMedium, color = OneUi.OnSurfaceDim)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                WidgetTheme.entries.forEach { theme ->
                    SelectableChip(theme.label, theme == state.settings.widgetTheme, { viewModel.onIntent(MoreIntent.SetWidgetTheme(theme)) })
                }
            }
            VSpace(8.dp)
            Text("Opacity: ${opacity.toInt()}%", style = MaterialTheme.typography.labelMedium, color = OneUi.OnSurfaceDim)
            Slider(
                value = opacity,
                onValueChange = { opacity = (it / 5f).toInt() * 5f },
                onValueChangeFinished = { viewModel.onIntent(MoreIntent.SetWidgetOpacity(opacity.toInt())) },
                valueRange = 20f..100f,
                colors = SliderDefaults.colors(thumbColor = OneUi.Accent, activeTrackColor = OneUi.Accent),
            )
            Text("Applies to all widgets.", style = MaterialTheme.typography.bodySmall, color = OneUi.OnSurfaceDim)
        }

        OneUiCard(Modifier.fillMaxWidth()) {
            SectionTitle("Automation")
            StatusPill(
                if (listenerEnabled) "Notification access is on" else "Notification access is off",
                if (listenerEnabled) OneUi.Positive else OneUi.Warning,
            )
            VSpace(8.dp)
            Text(
                "Bank notifications are parsed on this device only. When a card payment notification arrives, a prompt " +
                    "with category buttons appears. Turn on access for this app in the list that opens. If the switch is " +
                    "greyed out: system Settings > Apps > this app > ⋮ > Allow restricted settings.",
                style = MaterialTheme.typography.bodyMedium,
                color = OneUi.OnSurfaceDim,
            )
            if (unrecognised.isNotEmpty()) {
                VSpace(8.dp)
                Text("Bank notifications that were not recognised (stored only on this device):", style = MaterialTheme.typography.labelMedium, color = OneUi.Warning)
                unrecognised.forEach { line ->
                    Text(line.take(160), style = MaterialTheme.typography.bodySmall, color = OneUi.OnSurfaceDim, modifier = Modifier.padding(top = 4.dp))
                }
            }
            VSpace(10.dp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PillButton(
                    "Notification access",
                    { runCatching { context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } },
                    filled = false,
                )
                PillButton("Test prompt", { BankPrompt.showSample(context, state.settings.currencySymbol) }, filled = false)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    PillButton("Allow prompts", { notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS) }, filled = false)
                }
            }
        }
        VSpace(12.dp)
    }

    editingAccount?.let { account ->
        val name = remember(account) { FormField("Name", account.name) }
        val balance = remember(account) { FormField("Current balance", Money.plain(account.balanceMinor), androidx.compose.ui.text.input.KeyboardType.Decimal) }
        FormDialog(
            title = "Account",
            fields = listOf(name, balance),
            onDismiss = { editingAccount = null },
            confirmEnabled = name.text.isNotEmpty(),
            onConfirm = {
                val desired = balance.value.trim().replace(',', '.').toBigDecimalOrNull()
                    ?.multiply(java.math.BigDecimal(100))?.setScale(0, java.math.RoundingMode.HALF_UP)?.toLong()
                    ?: account.balanceMinor
                viewModel.onIntent(MoreIntent.SaveAccount(account.copy(name = name.text), desired))
                editingAccount = null
            },
        ) {
            PillButton(
                "Use as default account",
                {
                    viewModel.onIntent(MoreIntent.SetDefaultAccount(account.id))
                    editingAccount = null
                },
                filled = false,
            )
        }
    }

    if (editingSettings) {
        val buffer = remember { moneyField("Safety buffer", state.settings.safetyBufferMinor) }
        val currency = remember { FormField("Currency symbol", state.settings.currencySymbol) }
        FormDialog(
            title = "Budget settings",
            fields = listOf(buffer, currency),
            onDismiss = { editingSettings = false },
            onConfirm = {
                viewModel.onIntent(MoreIntent.SaveSettings(buffer.money ?: 0, currency.text.ifEmpty { "₽" }))
                editingSettings = false
            },
        )
    }

    qrPayload?.let { payload ->
        AlertDialog(
            onDismissRequest = { qrPayload = null },
            containerColor = OneUi.Surface,
            title = { Text("Pair devices") },
            text = {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                    QrCode(payload, Modifier.size(240.dp))
                    VSpace(12.dp)
                    Text(
                        "Open More → Scan pairing code on the other device. The key is exchanged once and never leaves your local network.",
                        style = MaterialTheme.typography.bodySmall,
                        color = OneUi.OnSurfaceDim,
                    )
                }
            },
            confirmButton = { TextButton(onClick = { qrPayload = null }) { Text("Done") } },
        )
    }
}

@Composable
private fun SyncCard(sync: SyncState, onShowQr: () -> Unit, onScan: () -> Unit, onSyncNow: () -> Unit, onUnpair: () -> Unit) {
    OneUiCard(Modifier.fillMaxWidth()) {
        SectionTitle("Local sync · Wi-Fi only")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatusPill(if (sync.paired) "Paired" else "Not paired", if (sync.paired) OneUi.Positive else OneUi.OnSurfaceDim)
            StatusPill(if (sync.wifiBound) "Wi-Fi bound" else "No Wi-Fi", if (sync.wifiBound) OneUi.Accent else OneUi.OnSurfaceDim)
            if (sync.peers.isNotEmpty()) StatusPill("${sync.peers.size} peer", OneUi.Positive)
        }
        VSpace(8.dp)
        sync.localAddress?.let { Text("This device: $it", style = MaterialTheme.typography.bodySmall, color = OneUi.OnSurfaceDim) }
        sync.peers.forEach { peer ->
            Text("${peer.name} · ${peer.host}:${peer.port}", style = MaterialTheme.typography.bodyMedium)
        }
        sync.lastSyncMillis?.let {
            Text(
                "Last sync: " + DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(it)),
                style = MaterialTheme.typography.bodySmall,
                color = OneUi.OnSurfaceDim,
            )
        }
        sync.lastMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = OneUi.OnSurfaceDim) }
        VSpace(10.dp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PillButton("Show code", onShowQr, Modifier.weight(1f), filled = false)
            PillButton("Scan code", onScan, Modifier.weight(1f), filled = false)
        }
        VSpace(8.dp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PillButton("Sync now", onSyncNow, Modifier.weight(1f), enabled = sync.paired)
            PillButton("Unpair", onUnpair, Modifier.weight(1f), filled = false, color = OneUi.Negative, enabled = sync.paired)
        }
    }
}

@Composable
private fun QrCode(payload: String, modifier: Modifier = Modifier) {
    val matrix = remember(payload) { QRCodeWriter().encode(payload, BarcodeFormat.QR_CODE, 0, 0) }
    Canvas(modifier.background(Color.White)) {
        val cell = size.minDimension / matrix.width
        for (y in 0 until matrix.height) {
            for (x in 0 until matrix.width) {
                if (matrix.get(x, y)) {
                    drawRect(Color.Black, topLeft = Offset(x * cell, y * cell), size = Size(cell + 0.5f, cell + 0.5f))
                }
            }
        }
    }
}
