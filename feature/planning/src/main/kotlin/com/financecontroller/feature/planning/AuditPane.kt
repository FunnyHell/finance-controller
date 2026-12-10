package com.financecontroller.feature.planning

import androidx.compose.ui.res.stringResource
import com.financecontroller.core.designsystem.R as Res
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.financecontroller.core.designsystem.AnnotationLayer
import com.financecontroller.core.designsystem.AnnotationTool
import com.financecontroller.core.designsystem.AnnotationToolbar
import com.financecontroller.core.designsystem.EmptyHint
import com.financecontroller.core.designsystem.MviViewModel
import com.financecontroller.core.designsystem.OneUi
import com.financecontroller.core.designsystem.OneUiCard
import com.financecontroller.core.designsystem.PillButton
import com.financecontroller.core.designsystem.SectionTitle
import com.financecontroller.core.designsystem.SelectableChip
import com.financecontroller.core.designsystem.StrokeCodec
import com.financecontroller.core.designsystem.VSpace
import com.financecontroller.core.domain.export.MarkdownExporter
import com.financecontroller.core.domain.model.TransactionSource
import com.financecontroller.core.domain.repository.AnnotationRepository
import com.financecontroller.core.domain.repository.SettingsRepository
import com.financecontroller.core.domain.usecase.Allocation
import com.financecontroller.core.domain.usecase.CategoryTotal
import com.financecontroller.core.domain.usecase.MonthlySummary
import com.financecontroller.core.domain.usecase.ObserveMonthlySummaryUseCase
import com.financecontroller.core.domain.util.Money
import com.financecontroller.core.domain.util.TimeProvider
import com.financecontroller.feature.transactions.TransactionEditorDialog
import com.financecontroller.feature.transactions.TransactionRow
import com.financecontroller.feature.transactions.monthTitle
import com.financecontroller.feature.transactions.TransactionUi
import com.financecontroller.feature.transactions.toUi
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.YearMonth
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.launch

data class AuditState(
    val month: YearMonth,
    val currency: String = "₽",
    val incomeMinor: Long = 0,
    val expenseMinor: Long = 0,
    val allocation: Allocation = Allocation.EMPTY,
    val categoryTotals: List<CategoryTotal> = emptyList(),
    val impulse: List<TransactionUi> = emptyList(),
    val autoParsed: List<TransactionUi> = emptyList(),
    val annotating: Boolean = false,
    val strokes: List<List<Offset>> = emptyList(),
)

sealed interface AuditIntent {
    data class ShiftMonth(val delta: Long) : AuditIntent
    data class SetAnnotating(val value: Boolean) : AuditIntent
    data class StrokesChanged(val strokes: List<List<Offset>>) : AuditIntent
    data object ClearStrokes : AuditIntent
    data object Export : AuditIntent
}

sealed interface AuditEffect {
    data class ExportReady(val fileName: String, val content: String) : AuditEffect
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class AuditViewModel @Inject constructor(
    observeMonth: ObserveMonthlySummaryUseCase,
    settings: SettingsRepository,
    private val annotations: AnnotationRepository,
    private val time: TimeProvider,
) : MviViewModel<AuditState, AuditIntent, AuditEffect>(AuditState(YearMonth.from(time.today()))) {

    private val month = MutableStateFlow(YearMonth.from(time.today()))
    private var latest: MonthlySummary? = null

    init {
        viewModelScope.launch {
            combine(month.flatMapLatest { observeMonth(it) }, settings.settings) { summary, appSettings -> summary to appSettings }
                .collect { (summary, appSettings) ->
                    latest = summary
                    val categories = summary.categories.associateBy { it.id }
                    val accounts = summary.accounts.associateBy { it.id }
                    val currency = appSettings.currencySymbol
                    setState {
                        copy(
                            month = summary.month,
                            currency = currency,
                            incomeMinor = summary.incomeMinor,
                            expenseMinor = summary.expenseMinor,
                            allocation = summary.allocation,
                            categoryTotals = summary.categoryTotals,
                            impulse = summary.transactions.filter { it.isImpulse }
                                .map { it.toUi(categories, accounts, currency, time.zone()) },
                            autoParsed = summary.transactions.filter { it.source == TransactionSource.NOTIFICATION }
                                .map { it.toUi(categories, accounts, currency, time.zone()) },
                        )
                    }
                }
        }
        viewModelScope.launch {
            month.flatMapLatest { annotations.observe(annotationKey(it)) }
                .collect { encoded -> setState { copy(strokes = StrokeCodec.decode(encoded)) } }
        }
    }

    override fun onIntent(intent: AuditIntent) {
        when (intent) {
            is AuditIntent.ShiftMonth -> month.value = month.value.plusMonths(intent.delta)
            is AuditIntent.SetAnnotating -> setState { copy(annotating = intent.value) }
            is AuditIntent.StrokesChanged -> persist(intent.strokes)
            AuditIntent.ClearStrokes -> persist(emptyList())
            AuditIntent.Export -> latest?.let { summary ->
                emit(
                    AuditEffect.ExportReady(
                        fileName = MarkdownExporter.fileName(summary),
                        content = MarkdownExporter.export(summary, time.zone(), time.today().toString(), current.currency),
                    ),
                )
            }
        }
    }

    private fun persist(strokes: List<List<Offset>>) {
        setState { copy(strokes = strokes) }
        val key = annotationKey(month.value)
        viewModelScope.launch { annotations.save(key, StrokeCodec.encode(strokes)) }
    }

    private fun annotationKey(month: YearMonth) = "report:$month"
}

/** Monthly audit report with an S Pen annotation layer and the Obsidian export. */
@Composable
fun AuditPane(modifier: Modifier = Modifier, viewModel: AuditViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var pendingExport by remember { mutableStateOf<String?>(null) }
    var editingId by remember { mutableStateOf<String?>(null) }
    var tool by remember { mutableStateOf(AnnotationTool.PEN) }
    editingId?.let { id -> TransactionEditorDialog(id, onDismiss = { editingId = null }) }

    val saveDocument = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/markdown")) { uri ->
        val content = pendingExport
        pendingExport = null
        if (uri != null && content != null) {
            val written = runCatching {
                context.contentResolver.openOutputStream(uri)?.use { it.write(content.toByteArray(Charsets.UTF_8)) }
            }.isSuccess
            Toast.makeText(context, if (written) Res.string.export_done else Res.string.export_failed, Toast.LENGTH_SHORT).show()
        }
    }
    LaunchedEffect(Unit) {
        viewModel.effects.collect { effect ->
            if (effect is AuditEffect.ExportReady) {
                pendingExport = effect.content
                saveDocument.launch(effect.fileName)
            }
        }
    }

    Column(modifier = modifier) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(Res.string.audit_title, monthTitle(state.month)), style = MaterialTheme.typography.titleLarge)
                Text(
                    stringResource(Res.string.audit_delta, Money.formatCompact(state.incomeMinor - state.expenseMinor, state.currency)),
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (state.incomeMinor >= state.expenseMinor) OneUi.Positive else OneUi.Negative,
                )
            }
            PillButton("‹", { viewModel.onIntent(AuditIntent.ShiftMonth(-1)) }, filled = false, minHeight = 40.dp)
            Box(Modifier.size(8.dp))
            PillButton("›", { viewModel.onIntent(AuditIntent.ShiftMonth(1)) }, filled = false, minHeight = 40.dp)
        }
        VSpace(8.dp)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState(), enabled = !state.annotating),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                AllocationCard(state)
                OneUiCard(Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)) {
                    SectionTitle(stringResource(Res.string.by_category))
                    if (state.categoryTotals.isEmpty()) EmptyHint(stringResource(Res.string.no_spending_month))
                    state.categoryTotals.forEach { total ->
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
                            Box(Modifier.size(10.dp).clip(CircleShape).background(Color(total.colorArgb)))
                            Text(
                                "${total.name} · ${total.count}",
                                style = MaterialTheme.typography.bodyLarge,
                                modifier = Modifier.weight(1f).padding(horizontal = 10.dp),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(Money.formatCompact(total.amountMinor, state.currency), style = MaterialTheme.typography.titleMedium)
                        }
                    }
                }
                OneUiCard(Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)) {
                    SectionTitle(stringResource(Res.string.impulse_spending))
                    if (state.impulse.isEmpty()) EmptyHint(stringResource(Res.string.no_impulse))
                    state.impulse.forEach { TransactionRow(it, onClick = { editingId = it.id }) }
                }
                OneUiCard(Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)) {
                    SectionTitle(stringResource(Res.string.captured_from_bank))
                    if (state.autoParsed.isEmpty()) EmptyHint(stringResource(Res.string.nothing_captured))
                    state.autoParsed.forEach { TransactionRow(it, onClick = { editingId = it.id }) }
                }
            }
            AnnotationLayer(
                strokes = state.strokes,
                enabled = state.annotating,
                onStrokesChange = { viewModel.onIntent(AuditIntent.StrokesChanged(it)) },
                tool = tool,
                modifier = Modifier.matchParentSize(),
            )
        }
        VSpace(8.dp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            AnnotationToolbar(
                annotating = state.annotating,
                onAnnotatingChange = { viewModel.onIntent(AuditIntent.SetAnnotating(it)) },
                tool = tool,
                onToolChange = { tool = it },
                strokes = state.strokes,
                onStrokesChange = { viewModel.onIntent(AuditIntent.StrokesChanged(it)) },
                modifier = Modifier.weight(1f),
            )
            PillButton(stringResource(Res.string.export_markdown), { viewModel.onIntent(AuditIntent.Export) }, filled = false, minHeight = 40.dp)
        }
        VSpace(8.dp)
    }
}

@Composable
private fun AllocationCard(state: AuditState) {
    val allocation = state.allocation
    val segments = listOf(
        Triple(stringResource(Res.string.bucket_fixed), allocation.fixedMinor, Color(0xFF8E7CFF)),
        Triple(stringResource(Res.string.bucket_debt), allocation.debtMinor, OneUi.Negative),
        Triple(stringResource(Res.string.filter_living), allocation.livingMinor, OneUi.Warning),
        Triple(stringResource(Res.string.filter_impulse), allocation.impulseMinor, OneUi.Impulse),
        Triple(stringResource(Res.string.bucket_savings), allocation.savingsMinor, Color(0xFF35C9D6)),
    )
    val total = allocation.totalMinor
    OneUiCard(Modifier.fillMaxWidth()) {
        SectionTitle(stringResource(Res.string.allocation_title, Money.formatCompact(total, state.currency), Money.formatCompact(state.incomeMinor, state.currency)))
        Row(Modifier.fillMaxWidth().height(16.dp).clip(CircleShape).background(OneUi.SurfaceHigh)) {
            segments.filter { it.second > 0 }.forEach { (_, value, color) ->
                Box(Modifier.weight(value.toFloat()).height(16.dp).background(color))
                Box(Modifier.width(2.dp))
            }
        }
        VSpace(10.dp)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            segments.forEach { (label, value, color) ->
                Column(Modifier.weight(1f)) {
                    Text(label, style = MaterialTheme.typography.labelMedium, color = color, maxLines = 1)
                    Text(Money.formatCompact(value, state.currency), style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                    if (total > 0) {
                        Text("${value * 100 / total}%", style = MaterialTheme.typography.bodySmall, color = OneUi.OnSurfaceDim)
                    }
                }
            }
        }
    }
}
