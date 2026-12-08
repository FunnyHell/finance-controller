package com.financecontroller.feature.planning

import com.financecontroller.core.domain.model.Account
import com.financecontroller.core.domain.usecase.CreditCards
import androidx.compose.ui.res.stringResource
import com.financecontroller.core.designsystem.R as Res
import com.financecontroller.feature.transactions.FormField
import com.financecontroller.feature.transactions.moneyField
import com.financecontroller.feature.transactions.FormDialog
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.financecontroller.core.designsystem.EmptyHint
import com.financecontroller.core.designsystem.OneUi
import com.financecontroller.core.designsystem.OneUiCard
import com.financecontroller.core.designsystem.PillButton
import com.financecontroller.core.designsystem.SectionTitle
import com.financecontroller.core.designsystem.SelectableChip
import com.financecontroller.core.designsystem.VSpace
import com.financecontroller.core.designsystem.rememberHaptics
import com.financecontroller.core.domain.engine.DebtPayoffResult
import com.financecontroller.core.domain.engine.DebtStrategy
import com.financecontroller.core.domain.model.Debt
import com.financecontroller.core.domain.util.Money
import java.util.UUID
import kotlin.math.roundToLong

/** Avalanche / snowball payoff planner with the what-if slider. Used on the phone and in the tablet detail pane. */
@Composable
internal fun DebtPlannerSection(state: PlanState, onIntent: (PlanIntent) -> Unit, modifier: Modifier = Modifier) {
    var editingCard by remember { mutableStateOf<Account?>(null) }
    var editing by remember { mutableStateOf<Debt?>(null) }
    var creating by remember { mutableStateOf(false) }
    val haptics = rememberHaptics()

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        OneUiCard(Modifier.fillMaxWidth()) {
            SectionTitle(stringResource(Res.string.tab_debts), trailing = { PillButton(stringResource(Res.string.action_add), { creating = true }, filled = false, minHeight = 36.dp) })
            if (state.debts.isEmpty()) EmptyHint(stringResource(Res.string.debts_empty))
            state.debts.forEach { debt ->
                Row(
                    modifier = Modifier.fillMaxWidth().clickable {
                        val cardId = debt.id.removePrefix(CreditCards.DEBT_PREFIX).takeIf { debt.id.startsWith(CreditCards.DEBT_PREFIX) }
                        if (cardId != null) editingCard = state.accounts.firstOrNull { it.id == cardId } else editing = debt
                    }.padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        val isCard = debt.id.startsWith(CreditCards.DEBT_PREFIX)
                        Text((if (isCard) "💳 " else "") + debt.name, style = MaterialTheme.typography.bodyLarge)
                        Text(
                            stringResource(Res.string.debt_line, "%.2f".format(debt.aprBps / 100.0), Money.formatCompact(debt.minPaymentMinor, state.currency)) +
                                if (isCard) " · " + stringResource(Res.string.account_credit) else "",
                            style = MaterialTheme.typography.bodySmall,
                            color = OneUi.OnSurfaceDim,
                        )
                    }
                    Text(Money.formatCompact(debt.balanceMinor, state.currency), style = MaterialTheme.typography.titleMedium)
                }
            }
        }

        val whatIf = state.whatIf
        if (whatIf != null) {
            OneUiCard(Modifier.fillMaxWidth()) {
                SectionTitle(stringResource(Res.string.payoff_simulator))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DebtStrategy.entries.forEach { strategy ->
                        SelectableChip(stringResource(if (strategy == DebtStrategy.AVALANCHE) Res.string.strategy_avalanche else Res.string.strategy_snowball), strategy == state.strategy, { onIntent(PlanIntent.SetStrategy(strategy)) })
                    }
                }
                VSpace(12.dp)
                Text(
                    stringResource(Res.string.extra_principal, Money.formatCompact(state.extraMonthlyMinor, state.currency)),
                    style = MaterialTheme.typography.titleMedium,
                )
                val max = state.sliderMaxMinor.toFloat()
                Slider(
                    value = state.extraMonthlyMinor.toFloat().coerceIn(0f, max),
                    onValueChange = { raw ->
                        // Snap to whole hundreds of the currency so the number stays readable.
                        val snapped = (raw / SLIDER_STEP_MINOR).roundToLong() * SLIDER_STEP_MINOR
                        if (snapped != state.extraMonthlyMinor) {
                            haptics.click()
                            onIntent(PlanIntent.SetExtra(snapped))
                        }
                    },
                    valueRange = 0f..max,
                    colors = SliderDefaults.colors(thumbColor = OneUi.Accent, activeTrackColor = OneUi.Accent),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    Metric(stringResource(Res.string.debt_free_in), monthsLabel(whatIf.withExtra), Modifier.weight(1f))
                    Metric(stringResource(Res.string.months_saved), whatIf.monthsSaved.toString(), Modifier.weight(1f), OneUi.Positive)
                    Metric(stringResource(Res.string.interest_saved), Money.formatCompact(whatIf.interestSavedMinor, state.currency), Modifier.weight(1f), OneUi.Positive)
                }
                VSpace(8.dp)
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    LegendDot(OneUi.OnSurfaceDim, stringResource(Res.string.legend_minimum))
                    LegendDot(OneUi.Accent, stringResource(Res.string.legend_extra))
                }
                VSpace(6.dp)
                val peak = maxOf(whatIf.baseline.balanceTimeline.maxOrNull() ?: 0L, whatIf.withExtra.balanceTimeline.maxOrNull() ?: 0L)
                Row(Modifier.fillMaxWidth()) {
                    Text(stringResource(Res.string.total_debt), style = MaterialTheme.typography.bodySmall, color = OneUi.OnSurfaceDim, modifier = Modifier.weight(1f))
                    Text(Money.formatCompact(peak, state.currency), style = MaterialTheme.typography.bodySmall, color = OneUi.OnSurfaceDim)
                }
                PayoffChart(whatIf.baseline, whatIf.withExtra, Modifier.fillMaxWidth().height(110.dp))
                Row(Modifier.fillMaxWidth()) {
                    Text(stringResource(Res.string.now), style = MaterialTheme.typography.bodySmall, color = OneUi.OnSurfaceDim, modifier = Modifier.weight(1f))
                    Text(
                        stringResource(Res.string.in_period, monthsLabel(if (whatIf.baseline.months >= whatIf.withExtra.months) whatIf.baseline else whatIf.withExtra)),
                        style = MaterialTheme.typography.bodySmall,
                        color = OneUi.OnSurfaceDim,
                    )
                }
                Text(
                    stringResource(Res.string.payoff_chart_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = OneUi.OnSurfaceDim,
                )
                Text(
                    stringResource(
                        Res.string.payoff_summary,
                        monthsLabel(whatIf.baseline),
                        Money.formatCompact(whatIf.baseline.totalInterestMinor, state.currency),
                        Money.formatCompact(whatIf.withExtra.totalInterestMinor, state.currency),
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = OneUi.OnSurfaceDim,
                )
                val order = whatIf.withExtra.payoffOrder.mapNotNull { id -> state.debts.firstOrNull { it.id == id }?.name }
                if (order.size > 1) {
                    Text(stringResource(Res.string.payoff_order, order.joinToString(" → ")), style = MaterialTheme.typography.bodySmall, color = OneUi.OnSurfaceDim)
                }
            }
        }
    }

    editingCard?.let { card ->
        val aprLabel = stringResource(Res.string.field_apr)
        val minimumLabel = stringResource(Res.string.field_min_payment)
        val apr = remember(card) { FormField(aprLabel, card.creditAprBps?.let { "%.2f".format(java.util.Locale.ROOT, it / 100.0) }.orEmpty(), KeyboardType.Decimal) }
        val minimum = remember(card) { moneyField(minimumLabel, card.creditMinPaymentMinor) }
        FormDialog(
            title = card.name,
            fields = listOf(apr, minimum),
            onDismiss = { editingCard = null },
            onConfirm = {
                onIntent(PlanIntent.SaveCreditTerms(card.id, apr.decimal?.let { (it * 100).toInt() }, minimum.money?.takeIf { it > 0 }))
                editingCard = null
            },
        ) {
            Text(stringResource(Res.string.credit_terms_hint), style = MaterialTheme.typography.bodySmall, color = OneUi.OnSurfaceDim)
        }
    }

    if (creating || editing != null) {
        val debt = editing
        val nameLabel = stringResource(Res.string.field_name)
        val balanceLabel = stringResource(Res.string.field_outstanding)
        val aprLabel = stringResource(Res.string.field_apr)
        val minimumLabel = stringResource(Res.string.field_min_payment)
        val name = remember(debt) { FormField(nameLabel, debt?.name.orEmpty()) }
        val balance = remember(debt) { moneyField(balanceLabel, debt?.balanceMinor) }
        val apr = remember(debt) { FormField(aprLabel, debt?.let { "%.2f".format(java.util.Locale.ROOT, it.aprBps / 100.0) }.orEmpty(), KeyboardType.Decimal) }
        val minimum = remember(debt) { moneyField(minimumLabel, debt?.minPaymentMinor) }
        val close = {
            creating = false
            editing = null
        }
        FormDialog(
            title = stringResource(if (debt == null) Res.string.new_debt else Res.string.edit_debt),
            fields = listOf(name, balance, apr, minimum),
            onDismiss = close,
            confirmEnabled = name.text.isNotEmpty() && balance.money != null,
            onDelete = debt?.let { { onIntent(PlanIntent.DeleteDebt(it.id)); close() } },
            onConfirm = {
                onIntent(
                    PlanIntent.SaveDebt(
                        Debt(
                            id = debt?.id ?: UUID.randomUUID().toString(),
                            name = name.text,
                            balanceMinor = balance.money ?: 0,
                            aprBps = ((apr.decimal ?: 0.0) * 100).toInt(),
                            minPaymentMinor = minimum.money ?: 0,
                        ),
                    ),
                )
                close()
            },
        )
    }
}

private const val SLIDER_STEP_MINOR = 100_00L

@Composable
private fun monthsLabel(result: DebtPayoffResult): String = when {
    !result.feasible -> stringResource(Res.string.never)
    result.months >= 24 -> stringResource(Res.string.years_short, "%.1f".format(result.months / 12.0))
    else -> stringResource(Res.string.months_short, result.months)
}

@Composable
private fun LegendDot(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Canvas(Modifier.size(8.dp)) { drawCircle(color) }
        Text(label, style = MaterialTheme.typography.bodySmall, color = OneUi.OnSurfaceDim, modifier = Modifier.padding(start = 6.dp))
    }
}

@Composable
private fun Metric(label: String, value: String, modifier: Modifier = Modifier, color: Color = OneUi.OnSurface) {
    Column(modifier) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = OneUi.OnSurfaceDim)
        Text(value, style = MaterialTheme.typography.titleLarge, color = color, maxLines = 1)
    }
}

@Composable
private fun PayoffChart(baseline: DebtPayoffResult, withExtra: DebtPayoffResult, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val longest = maxOf(baseline.balanceTimeline.size, withExtra.balanceTimeline.size)
        val peak = maxOf(baseline.balanceTimeline.maxOrNull() ?: 0L, withExtra.balanceTimeline.maxOrNull() ?: 0L).toFloat()
        if (longest < 2 || peak <= 0f) return@Canvas
        val inset = 4.dp.toPx()
        fun path(timeline: List<Long>): Path = Path().apply {
            timeline.forEachIndexed { index, value ->
                val x = inset + index * (size.width - 2 * inset) / (longest - 1)
                val y = inset + (1f - value / peak) * (size.height - 2 * inset)
                if (index == 0) moveTo(x, y) else lineTo(x, y)
            }
        }
        drawLine(OneUi.Outline, Offset(inset, size.height - inset), Offset(size.width - inset, size.height - inset), 1.dp.toPx())
        drawPath(path(baseline.balanceTimeline), OneUi.OnSurfaceDim, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
        drawPath(path(withExtra.balanceTimeline), OneUi.Accent, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round))
    }
}
