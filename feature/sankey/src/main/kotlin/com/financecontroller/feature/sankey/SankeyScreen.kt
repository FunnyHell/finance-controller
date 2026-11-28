package com.financecontroller.feature.sankey

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.financecontroller.core.designsystem.AnnotationLayer
import com.financecontroller.core.designsystem.AnnotationTool
import com.financecontroller.core.designsystem.AnnotationToolbar
import com.financecontroller.core.designsystem.EmptyHint
import com.financecontroller.core.designsystem.OneUi
import com.financecontroller.core.designsystem.OneUiCard
import com.financecontroller.core.designsystem.PillButton
import com.financecontroller.core.designsystem.SelectableChip
import com.financecontroller.core.designsystem.VSpace
import com.financecontroller.core.domain.usecase.Period
import com.financecontroller.core.domain.usecase.PeriodKind
import com.financecontroller.core.domain.util.Money
import com.financecontroller.feature.transactions.monthTitle
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import com.financecontroller.core.designsystem.R as Res

@Composable
fun SankeyScreen(modifier: Modifier = Modifier, viewModel: SankeyViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var tool by remember { mutableStateOf(AnnotationTool.PEN) }
    var pickingRange by remember { mutableStateOf(false) }
    val report = state.report

    Column(modifier = modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(top = 12.dp)) {
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(Res.string.money_flow_title, periodTitle(state.period)),
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    stringResource(
                        Res.string.flow_in_out,
                        Money.formatCompact(state.incomeMinor, state.currency),
                        Money.formatCompact(state.expenseMinor, state.currency),
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = OneUi.OnSurfaceDim,
                )
            }
            PillButton("‹", { viewModel.onIntent(SankeyIntent.Shift(-1)) }, filled = false)
            Box(Modifier.size(8.dp))
            PillButton("›", { viewModel.onIntent(SankeyIntent.Shift(1)) }, filled = false)
        }
        VSpace(8.dp)
        ChipRow {
            FlowView.entries.forEach { view ->
                SelectableChip(stringResource(view.label()), view == state.view, { viewModel.onIntent(SankeyIntent.SetView(view)) })
            }
        }
        VSpace(6.dp)
        ChipRow {
            PeriodKind.entries.forEach { kind ->
                SelectableChip(
                    text = stringResource(kind.label()),
                    selected = kind == state.period.kind,
                    onClick = {
                        if (kind == PeriodKind.CUSTOM) pickingRange = true else viewModel.onIntent(SankeyIntent.SetPeriodKind(kind))
                    },
                    selectedColor = OneUi.Positive,
                )
            }
        }
        if (state.accounts.size > 1) {
            VSpace(6.dp)
            ChipRow {
                SelectableChip(
                    stringResource(Res.string.all_accounts),
                    state.accountIds.isEmpty(),
                    { viewModel.onIntent(SankeyIntent.AllAccounts) },
                    selectedColor = OneUi.Warning,
                )
                state.accounts.forEach { account ->
                    SelectableChip(
                        account.name,
                        account.id in state.accountIds,
                        { viewModel.onIntent(SankeyIntent.ToggleAccount(account.id)) },
                        selectedColor = OneUi.Warning,
                    )
                }
            }
        }
        VSpace(10.dp)
        OneUiCard(modifier = Modifier.fillMaxWidth().weight(1f), contentPadding = PaddingValues(0.dp)) {
            Box(Modifier.fillMaxSize()) {
                when {
                    report == null -> Unit
                    report.isEmpty -> EmptyHint(stringResource(Res.string.flow_empty_period), Modifier.padding(16.dp))
                    state.view == FlowView.GRAPH -> {
                        SankeyCanvas(
                            graph = report.graph,
                            currency = state.currency,
                            selectedNodeId = state.selectedNodeId,
                            breakdown = state.breakdown,
                            onSelectNode = { viewModel.onIntent(SankeyIntent.SelectNode(it)) },
                            gesturesEnabled = !state.annotating,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    state.view == FlowView.TABLE -> FlowTable(report, state.currency, Modifier.fillMaxSize())
                    else -> FlowCharts(report, state.currency, Modifier.fillMaxSize())
                }
                if (state.view == FlowView.GRAPH) {
                    AnnotationLayer(
                        strokes = state.strokes,
                        enabled = state.annotating,
                        onStrokesChange = { viewModel.onIntent(SankeyIntent.StrokesChanged(it)) },
                        tool = tool,
                    )
                }
            }
        }
        VSpace(10.dp)
        if (state.view == FlowView.GRAPH) {
            AnnotationToolbar(
                annotating = state.annotating,
                onAnnotatingChange = { viewModel.onIntent(SankeyIntent.SetAnnotating(it)) },
                tool = tool,
                onToolChange = { tool = it },
                strokes = state.strokes,
                onStrokesChange = { viewModel.onIntent(SankeyIntent.StrokesChanged(it)) },
            )
            if (!state.annotating) {
                Text(
                    stringResource(Res.string.flow_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = OneUi.OnSurfaceDim,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
            VSpace(12.dp)
        }
    }

    if (pickingRange) {
        RangeDialog(
            initial = state.period,
            onDismiss = { pickingRange = false },
            onPick = { start, end ->
                viewModel.onIntent(SankeyIntent.SetCustomPeriod(start, end))
                pickingRange = false
            },
        )
    }
}

@Composable
private fun ChipRow(content: @Composable () -> Unit) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
    ) { content() }
}

private fun FlowView.label(): Int = when (this) {
    FlowView.GRAPH -> Res.string.view_graph
    FlowView.TABLE -> Res.string.view_table
    FlowView.CHARTS -> Res.string.view_charts
}

private fun PeriodKind.label(): Int = when (this) {
    PeriodKind.WEEK -> Res.string.period_week
    PeriodKind.MONTH -> Res.string.period_month
    PeriodKind.QUARTER -> Res.string.period_quarter
    PeriodKind.YEAR -> Res.string.period_year
    PeriodKind.CUSTOM -> Res.string.period_custom
}

/** "November 2026", "Q4 2026", "2026" or "23 Nov – 29 Nov 2026". */
@Composable
internal fun periodTitle(period: Period): String = when (period.kind) {
    PeriodKind.MONTH -> monthTitle(java.time.YearMonth.from(period.start))
    PeriodKind.YEAR -> period.start.year.toString()
    PeriodKind.QUARTER -> stringResource(Res.string.quarter_title, (period.start.monthValue - 1) / 3 + 1, period.start.year)
    PeriodKind.WEEK, PeriodKind.CUSTOM -> rangeTitle(period.start, period.endInclusive)
}

internal fun rangeTitle(start: LocalDate, end: LocalDate): String {
    val locale = Locale.getDefault()
    val full = DateTimeFormatter.ofPattern("d MMM yyyy", locale)
    val short = DateTimeFormatter.ofPattern("d MMM", locale)
    return when {
        start == end -> start.format(full)
        start.year == end.year -> start.format(short) + " – " + end.format(full)
        else -> start.format(full) + " – " + end.format(full)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RangeDialog(initial: Period, onDismiss: () -> Unit, onPick: (LocalDate, LocalDate) -> Unit) {
    fun millis(date: LocalDate) = date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    fun date(millis: Long) = Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate()
    val pickerState = rememberDateRangePickerState(
        initialSelectedStartDateMillis = millis(initial.start),
        initialSelectedEndDateMillis = millis(initial.endInclusive),
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                onClick = {
                    val start = pickerState.selectedStartDateMillis
                    if (start != null) onPick(date(start), date(pickerState.selectedEndDateMillis ?: start))
                },
                enabled = pickerState.selectedStartDateMillis != null,
            ) { Text(stringResource(Res.string.action_ok)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.action_cancel)) } },
    ) {
        DateRangePicker(state = pickerState, modifier = Modifier.height(520.dp))
    }
}
