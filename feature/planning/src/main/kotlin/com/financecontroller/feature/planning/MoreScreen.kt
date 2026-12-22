package com.financecontroller.feature.planning

import android.net.Uri
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.ui.res.stringResource
import com.financecontroller.core.domain.model.Category
import com.financecontroller.core.domain.repository.CategoryRepository
import com.financecontroller.core.domain.repository.TransactionRepository
import com.financecontroller.feature.transactions.title
import com.financecontroller.core.designsystem.R as Res
import com.financecontroller.feature.transactions.FormField
import com.financecontroller.feature.transactions.moneyField
import com.financecontroller.feature.transactions.FormDialog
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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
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
    val categories: List<Category> = emptyList(),
    val settings: AppSettings = AppSettings(),
    val sync: SyncState = SyncState(),
)

sealed interface MoreIntent {
    data class SaveAccount(val edit: AccountEdit) : MoreIntent
    data class DeleteAccount(val id: String) : MoreIntent
    data class SaveSafetyBuffer(val safetyBufferMinor: Long) : MoreIntent
    data class SetCurrency(val symbol: String) : MoreIntent
    data class SaveCategory(val category: Category) : MoreIntent
    data class DeleteCategory(val id: String) : MoreIntent
    data object SyncNow : MoreIntent
    data class AcceptPairing(val payload: String) : MoreIntent
    data object Unpair : MoreIntent
    data class SetCloudServer(val url: String?) : MoreIntent
}

sealed interface MoreEffect {
    data class Message(val text: String) : MoreEffect
    data class MessageRes(val res: Int, val args: List<Any> = emptyList()) : MoreEffect
}

@HiltViewModel
class MoreViewModel @Inject constructor(
    private val accounts: AccountRepository,
    private val categories: CategoryRepository,
    private val transactions: TransactionRepository,
    private val settings: SettingsRepository,
    private val sync: SyncController,
) : MviViewModel<MoreState, MoreIntent, MoreEffect>(MoreState()) {

    init {
        viewModelScope.launch {
            combine(accounts.observeAll(), categories.observeAll(), settings.settings, sync.state) { a, c, s, y -> MoreState(a, c, s, y) }
                .collect { next -> setState { next } }
        }
    }

    /** Creates the shared key on first use, so it is called only when the user asks for the QR code. */
    fun pairingPayload(): String = sync.pairingPayload()

    override fun onIntent(intent: MoreIntent) {
        when (intent) {
            is MoreIntent.SaveAccount -> viewModelScope.launch {
                val edit = intent.edit
                // The balance is derived from transactions, so a correction moves the opening balance.
                val correction = edit.desiredBalanceMinor - edit.account.balanceMinor
                accounts.upsert(edit.account.copy(openingBalanceMinor = edit.account.openingBalanceMinor + correction))
                val id = edit.account.id
                settings.update { current ->
                    current.copy(
                        defaultAccountId = when {
                            edit.defaultForExpenses -> id
                            current.defaultAccountId == id -> null
                            else -> current.defaultAccountId
                        },
                        defaultIncomeAccountId = when {
                            edit.defaultForIncome -> id
                            current.defaultIncomeAccountId == id -> null
                            else -> current.defaultIncomeAccountId
                        },
                    )
                }
            }
            is MoreIntent.DeleteAccount -> viewModelScope.launch {
                if (transactions.hasForAccount(intent.id)) {
                    emit(MoreEffect.MessageRes(Res.string.account_has_records))
                } else {
                    accounts.delete(intent.id)
                    settings.update { current ->
                        current.copy(
                            defaultAccountId = current.defaultAccountId.takeIf { it != intent.id },
                            defaultIncomeAccountId = current.defaultIncomeAccountId.takeIf { it != intent.id },
                        )
                    }
                }
            }
            is MoreIntent.SaveSafetyBuffer -> viewModelScope.launch {
                settings.update { it.copy(safetyBufferMinor = intent.safetyBufferMinor.coerceAtLeast(0)) }
            }
            is MoreIntent.SetCurrency -> viewModelScope.launch {
                val symbol = intent.symbol.trim().take(MAX_SYMBOL_LENGTH)
                if (symbol.isNotEmpty()) settings.update { it.copy(currencySymbol = symbol) }
            }
            is MoreIntent.SaveCategory -> viewModelScope.launch {
                val existing = current.categories
                val category = intent.category.let { category ->
                    if (existing.any { it.id == category.id }) category
                    else category.copy(sortOrder = (existing.maxOfOrNull { it.sortOrder } ?: 0) + 1)
                }
                categories.upsert(category)
            }
            is MoreIntent.DeleteCategory -> viewModelScope.launch { categories.delete(intent.id) }
            MoreIntent.SyncNow -> viewModelScope.launch {
                val report = sync.syncNow()
                val error = report.error
                emit(if (error != null) MoreEffect.Message(error) else MoreEffect.MessageRes(Res.string.sync_done, listOf(report.sent, report.received)))
            }
            is MoreIntent.AcceptPairing -> {
                val accepted = sync.acceptPairing(intent.payload)
                emit(MoreEffect.MessageRes(if (accepted) Res.string.pairing_done else Res.string.pairing_invalid))
            }
            MoreIntent.Unpair -> sync.unpair()
            is MoreIntent.SetCloudServer -> {
                val accepted = sync.setCloudServer(intent.url)
                emit(MoreEffect.MessageRes(if (accepted) (if (intent.url.isNullOrBlank()) Res.string.cloud_off else Res.string.cloud_saved) else Res.string.cloud_url_invalid))
            }
        }
    }

    private companion object {
        const val MAX_SYMBOL_LENGTH = 6
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MoreScreen(modifier: Modifier = Modifier, viewModel: MoreViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var editingBuffer by remember { mutableStateOf(false) }
    var pickingCurrency by remember { mutableStateOf(false) }
    var qrPayload by remember { mutableStateOf<String?>(null) }

    val scanPrompt = stringResource(Res.string.scan_prompt)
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

    LaunchedEffect(Unit) {
        viewModel.effects.collect { effect ->
            val text = when (effect) {
                is MoreEffect.Message -> effect.text
                is MoreEffect.MessageRes -> context.getString(effect.res, *effect.args.toTypedArray())
            }
            Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
        }
    }

    Column(
        modifier = modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(stringResource(Res.string.nav_more), style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(top = 12.dp, start = 4.dp))

        AccountsCard(
            accounts = state.accounts,
            settings = state.settings,
            onSave = { viewModel.onIntent(MoreIntent.SaveAccount(it)) },
            onDelete = { viewModel.onIntent(MoreIntent.DeleteAccount(it)) },
        )

        CategoriesCard(
            categories = state.categories,
            onSave = { viewModel.onIntent(MoreIntent.SaveCategory(it)) },
            onDelete = { viewModel.onIntent(MoreIntent.DeleteCategory(it)) },
        )

        OneUiCard(Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)) {
            SectionTitle(stringResource(Res.string.budget_settings))
            SettingRow(
                title = stringResource(Res.string.currency),
                value = state.settings.currencySymbol,
                onClick = { pickingCurrency = true },
            )
            SettingRow(
                title = stringResource(Res.string.safety_buffer),
                value = Money.format(state.settings.safetyBufferMinor, state.settings.currencySymbol),
                hint = stringResource(Res.string.safety_buffer_hint),
                onClick = { editingBuffer = true },
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                SettingRow(
                    title = stringResource(Res.string.language),
                    value = java.util.Locale.getDefault().getDisplayLanguage(java.util.Locale.getDefault())
                        .replaceFirstChar { it.titlecase(java.util.Locale.getDefault()) },
                    onClick = {
                        runCatching {
                            context.startActivity(
                                Intent(Settings.ACTION_APP_LOCALE_SETTINGS, Uri.fromParts("package", context.packageName, null))
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                            )
                        }
                    },
                )
            }
        }

        SyncCard(
            sync = state.sync,
            onShowQr = { qrPayload = viewModel.pairingPayload() },
            onScan = {
                scanner.launch(
                    ScanOptions()
                        .setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                        .setPrompt(scanPrompt)
                        .setBeepEnabled(false)
                        .setOrientationLocked(false),
                )
            },
            onSyncNow = { viewModel.onIntent(MoreIntent.SyncNow) },
            onUnpair = { viewModel.onIntent(MoreIntent.Unpair) },
            onCloudServer = { viewModel.onIntent(MoreIntent.SetCloudServer(it)) },
        )

        OneUiCard(Modifier.fillMaxWidth()) {
            SectionTitle(stringResource(Res.string.automation))
            StatusPill(
                stringResource(if (listenerEnabled) Res.string.notification_access_on else Res.string.notification_access_off),
                if (listenerEnabled) OneUi.Positive else OneUi.Warning,
            )
            VSpace(8.dp)
            Text(stringResource(Res.string.automation_hint), style = MaterialTheme.typography.bodyMedium, color = OneUi.OnSurfaceDim)
            VSpace(6.dp)
            Text(stringResource(Res.string.battery_hint), style = MaterialTheme.typography.bodySmall, color = OneUi.OnSurfaceDim)
            if (unrecognised.isNotEmpty()) {
                VSpace(8.dp)
                Text(stringResource(Res.string.unrecognised_title), style = MaterialTheme.typography.labelMedium, color = OneUi.Warning)
                unrecognised.forEach { line ->
                    Text(line.take(160), style = MaterialTheme.typography.bodySmall, color = OneUi.OnSurfaceDim, modifier = Modifier.padding(top = 4.dp))
                }
                Text(
                    stringResource(Res.string.clear_list),
                    style = MaterialTheme.typography.labelLarge,
                    color = OneUi.Accent,
                    modifier = Modifier
                        .clickable {
                            BankNotificationListener.clearUnrecognised(context)
                            unrecognised = emptyList()
                        }
                        .padding(vertical = 8.dp),
                )
            }
            VSpace(10.dp)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PillButton(
                    stringResource(Res.string.notification_access),
                    { runCatching { context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } },
                    filled = false,
                )
                PillButton(stringResource(Res.string.test_prompt), { BankPrompt.showSample(context, state.settings.currencySymbol) }, filled = false)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    PillButton(stringResource(Res.string.allow_prompts), { notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS) }, filled = false)
                }
            }
        }

        AboutCard()
        VSpace(12.dp)
    }

    if (editingBuffer) {
        val bufferLabel = stringResource(Res.string.safety_buffer)
        val buffer = remember { moneyField(bufferLabel, state.settings.safetyBufferMinor) }
        FormDialog(
            title = stringResource(Res.string.safety_buffer),
            fields = listOf(buffer),
            onDismiss = { editingBuffer = false },
            onConfirm = {
                viewModel.onIntent(MoreIntent.SaveSafetyBuffer(buffer.money ?: 0))
                editingBuffer = false
            },
        ) {
            Text(stringResource(Res.string.safety_buffer_hint), style = MaterialTheme.typography.bodySmall, color = OneUi.OnSurfaceDim)
        }
    }

    if (pickingCurrency) {
        CurrencyDialog(
            current = state.settings.currencySymbol,
            onDismiss = { pickingCurrency = false },
            onPick = {
                viewModel.onIntent(MoreIntent.SetCurrency(it))
                pickingCurrency = false
            },
        )
    }

    qrPayload?.let { payload ->
        AlertDialog(
            onDismissRequest = { qrPayload = null },
            containerColor = OneUi.Surface,
            title = { Text(stringResource(Res.string.pair_devices)) },
            text = {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                    QrCode(payload, Modifier.size(240.dp))
                    VSpace(12.dp)
                    Text(stringResource(Res.string.pair_hint), style = MaterialTheme.typography.bodySmall, color = OneUi.OnSurfaceDim)
                }
            },
            confirmButton = { TextButton(onClick = { qrPayload = null }) { Text(stringResource(Res.string.action_done)) } },
        )
    }
}

@Composable
private fun SettingRow(title: String, value: String, onClick: () -> Unit, hint: String? = null) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (hint != null) Text(hint, style = MaterialTheme.typography.bodySmall, color = OneUi.OnSurfaceDim)
        }
        Text(value, style = MaterialTheme.typography.titleMedium, color = OneUi.OnSurfaceDim, modifier = Modifier.padding(start = 12.dp))
    }
}

@Composable
private fun AboutCard() {
    val context = LocalContext.current
    val version = remember {
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull().orEmpty()
    }
    OneUiCard(Modifier.fillMaxWidth()) {
        SectionTitle(stringResource(Res.string.about))
        Text(stringResource(Res.string.about_version, version), style = MaterialTheme.typography.bodyMedium)
        VSpace(4.dp)
        Text(stringResource(Res.string.about_privacy), style = MaterialTheme.typography.bodySmall, color = OneUi.OnSurfaceDim)
    }
}

@Composable
private fun SyncCard(
    sync: SyncState,
    onShowQr: () -> Unit,
    onScan: () -> Unit,
    onSyncNow: () -> Unit,
    onUnpair: () -> Unit,
    onCloudServer: (String?) -> Unit,
) {
    OneUiCard(Modifier.fillMaxWidth()) {
        SectionTitle(stringResource(Res.string.sync_title))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatusPill(stringResource(if (sync.paired) Res.string.sync_paired else Res.string.sync_not_paired), if (sync.paired) OneUi.Positive else OneUi.OnSurfaceDim)
            StatusPill(stringResource(if (sync.wifiBound) Res.string.sync_wifi else Res.string.sync_no_wifi), if (sync.wifiBound) OneUi.Accent else OneUi.OnSurfaceDim)
            if (sync.peers.isNotEmpty()) StatusPill(stringResource(Res.string.sync_peers, sync.peers.size), OneUi.Positive)
        }
        VSpace(8.dp)
        sync.localAddress?.let { Text(stringResource(Res.string.sync_this_device, it), style = MaterialTheme.typography.bodySmall, color = OneUi.OnSurfaceDim) }
        sync.peers.forEach { peer ->
            Text("${peer.name} · ${peer.host}:${peer.port}", style = MaterialTheme.typography.bodyMedium)
        }
        sync.lastSyncMillis?.let {
            Text(
                stringResource(Res.string.sync_last, DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(it))),
                style = MaterialTheme.typography.bodySmall,
                color = OneUi.OnSurfaceDim,
            )
        }
        sync.lastMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = OneUi.OnSurfaceDim) }
        VSpace(10.dp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PillButton(stringResource(Res.string.sync_show_code), onShowQr, Modifier.weight(1f), filled = false)
            PillButton(stringResource(Res.string.sync_scan_code), onScan, Modifier.weight(1f), filled = false)
        }
        VSpace(8.dp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PillButton(stringResource(Res.string.sync_now), onSyncNow, Modifier.weight(1f), enabled = sync.paired)
            PillButton(stringResource(Res.string.sync_unpair), onUnpair, Modifier.weight(1f), filled = false, color = OneUi.Negative, enabled = sync.paired)
        }
        VSpace(14.dp)
        CloudSection(sync, onCloudServer)
    }
}

@Composable
private fun CloudSection(sync: SyncState, onCloudServer: (String?) -> Unit) {
    var input by remember(sync.cloudUrl) { mutableStateOf(sync.cloudUrl.orEmpty()) }
    SectionTitle(stringResource(Res.string.cloud_title))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        StatusPill(
            stringResource(if (sync.cloudUrl != null) Res.string.cloud_on else Res.string.cloud_off),
            if (sync.cloudUrl != null) OneUi.Positive else OneUi.OnSurfaceDim,
        )
        if (sync.cloudSyncing) StatusPill(stringResource(Res.string.cloud_syncing), OneUi.Accent)
    }
    VSpace(8.dp)
    OutlinedTextField(
        value = input,
        onValueChange = { input = it },
        modifier = Modifier.fillMaxWidth(),
        singleLine = true,
        label = { Text(stringResource(Res.string.cloud_server)) },
        placeholder = { Text("https://sync.example.com") },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
    )
    Text(stringResource(Res.string.cloud_hint), style = MaterialTheme.typography.bodySmall, color = OneUi.OnSurfaceDim)
    sync.cloudLastSyncMillis?.let {
        Text(
            stringResource(Res.string.sync_last, DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(it))),
            style = MaterialTheme.typography.bodySmall,
            color = OneUi.OnSurfaceDim,
        )
    }
    sync.cloudMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = OneUi.OnSurfaceDim) }
    VSpace(8.dp)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        PillButton(stringResource(Res.string.cloud_connect), { onCloudServer(input) }, Modifier.weight(1f), enabled = input.isNotBlank() && input.trim() != sync.cloudUrl)
        PillButton(stringResource(Res.string.cloud_disconnect), { onCloudServer(null) }, Modifier.weight(1f), filled = false, color = OneUi.Negative, enabled = sync.cloudUrl != null)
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
