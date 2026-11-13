package com.financecontroller.feature.sankey

import com.financecontroller.feature.transactions.monthTitle
import androidx.compose.ui.res.stringResource
import com.financecontroller.core.designsystem.R as Res
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.financecontroller.core.designsystem.AnnotationLayer
import com.financecontroller.core.designsystem.EmptyHint
import com.financecontroller.core.designsystem.OneUi
import com.financecontroller.core.designsystem.OneUiCard
import com.financecontroller.core.designsystem.PillButton
import com.financecontroller.core.designsystem.SelectableChip
import com.financecontroller.core.designsystem.VSpace
import com.financecontroller.core.domain.util.Money

@Composable
fun SankeyScreen(modifier: Modifier = Modifier, viewModel: SankeyViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    Column(modifier = modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(top = 12.dp)) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(Res.string.money_flow_title, monthTitle(state.month)), style = MaterialTheme.typography.titleLarge)
                Text(
                    stringResource(Res.string.flow_in_out, Money.formatCompact(state.incomeMinor, state.currency), Money.formatCompact(state.expenseMinor, state.currency)),
                    style = MaterialTheme.typography.bodyMedium,
                    color = OneUi.OnSurfaceDim,
                )
            }
            PillButton("‹", { viewModel.onIntent(SankeyIntent.ShiftMonth(-1)) }, filled = false)
            Box(Modifier.size(8.dp))
            PillButton("›", { viewModel.onIntent(SankeyIntent.ShiftMonth(1)) }, filled = false)
        }
        VSpace(10.dp)
        OneUiCard(modifier = Modifier.fillMaxWidth().weight(1f), contentPadding = PaddingValues(0.dp)) {
            Box(Modifier.fillMaxSize()) {
                if (state.graph.isEmpty) {
                    EmptyHint(stringResource(Res.string.flow_empty), Modifier.padding(16.dp))
                } else {
                    SankeyCanvas(
                        graph = state.graph,
                        currency = state.currency,
                        selectedNodeId = state.selectedNodeId,
                        breakdown = state.breakdown,
                        onSelectNode = { viewModel.onIntent(SankeyIntent.SelectNode(it)) },
                        gesturesEnabled = !state.annotating,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                AnnotationLayer(
                    strokes = state.strokes,
                    enabled = state.annotating,
                    onStrokesChange = { viewModel.onIntent(SankeyIntent.StrokesChanged(it)) },
                )
            }
        }
        VSpace(10.dp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            SelectableChip(
                text = stringResource(if (state.annotating) Res.string.annotating else Res.string.annotate),
                selected = state.annotating,
                onClick = { viewModel.onIntent(SankeyIntent.SetAnnotating(!state.annotating)) },
                selectedColor = OneUi.Warning,
            )
            if (state.strokes.isNotEmpty()) {
                SelectableChip(stringResource(Res.string.clear_notes), false, { viewModel.onIntent(SankeyIntent.ClearStrokes) })
            }
            Text(
                stringResource(Res.string.flow_hint),
                style = MaterialTheme.typography.bodySmall,
                color = OneUi.OnSurfaceDim,
                modifier = Modifier.weight(1f),
            )
        }
        VSpace(12.dp)
    }
}
