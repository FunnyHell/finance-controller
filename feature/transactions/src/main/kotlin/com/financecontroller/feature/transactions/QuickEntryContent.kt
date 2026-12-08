package com.financecontroller.feature.transactions

import androidx.compose.ui.res.stringResource
import com.financecontroller.core.designsystem.R as Res
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.financecontroller.core.designsystem.OneUi
import com.financecontroller.core.designsystem.SelectableChip
import com.financecontroller.core.designsystem.SwitchRow
import com.financecontroller.core.designsystem.VSpace
import com.financecontroller.core.designsystem.rememberHaptics
import com.financecontroller.core.domain.model.TransactionSource
import com.financecontroller.core.domain.model.TransactionType
import com.financecontroller.core.domain.util.Money

/**
 * Quick entry sheet body: amount on top, selectors in the middle, a large keypad at the bottom
 * where the thumb rests. Everything needed to log a purchase fits on one screen without scrolling.
 */
/** What the quick entry sheet opens with; a transfer can come with its target and amount, e.g. paying a card back. */
data class QuickEntryRequest(
    val type: TransactionType,
    val amountMinor: Long? = null,
    val transferToAccountId: String? = null,
)

@Composable
fun QuickEntryContent(
    initialType: TransactionType,
    source: TransactionSource,
    onSaved: () -> Unit,
    modifier: Modifier = Modifier,
    presetAmountMinor: Long? = null,
    presetMerchant: String? = null,
    presetAccountId: String? = null,
    presetTransferToAccountId: String? = null,
    viewModel: QuickEntryViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    LaunchedEffect(initialType, source, presetAmountMinor, presetMerchant, presetAccountId, presetTransferToAccountId) {
        viewModel.onIntent(QuickEntryIntent.Start(initialType, source, presetAmountMinor, presetMerchant, presetAccountId, presetTransferToAccountId))
    }
    LaunchedEffect(Unit) {
        viewModel.effects.collect { effect ->
            if (effect is QuickEntryEffect.Saved) onSaved()
        }
    }

    QuickEntryLayout(state = state, onIntent = viewModel::onIntent, modifier = modifier)
}

@Composable
private fun QuickEntryLayout(state: QuickEntryState, onIntent: (QuickEntryIntent) -> Unit, modifier: Modifier = Modifier) {
    val isExpense = state.type == TransactionType.EXPENSE
    val isTransfer = state.type == TransactionType.TRANSFER
    val accent = when (state.type) {
        TransactionType.EXPENSE -> MaterialTheme.colorScheme.primary
        TransactionType.INCOME -> OneUi.Positive
        TransactionType.TRANSFER -> OneUi.Warning
    }

    Column(modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            SelectableChip(stringResource(Res.string.type_expense), isExpense, { onIntent(QuickEntryIntent.SetType(TransactionType.EXPENSE)) })
            SelectableChip(stringResource(Res.string.type_income), state.type == TransactionType.INCOME, { onIntent(QuickEntryIntent.SetType(TransactionType.INCOME)) }, selectedColor = OneUi.Positive)
            if (state.accounts.size > 1) {
                SelectableChip(stringResource(Res.string.type_transfer), isTransfer, { onIntent(QuickEntryIntent.SetType(TransactionType.TRANSFER)) }, selectedColor = OneUi.Warning)
            }
            Box(Modifier.weight(1f))
            Text(
                text = stringResource(Res.string.left_today, Money.formatCompact(state.remainingTodayMinor, state.currency)),
                style = MaterialTheme.typography.labelMedium,
                color = if (state.remainingTodayMinor < 0) OneUi.Negative else OneUi.OnSurfaceDim,
            )
        }
        VSpace(10.dp)
        AmountDisplay(state, accent)
        VSpace(10.dp)

        if (isTransfer) {
            Text(stringResource(Res.string.transfer_from), style = MaterialTheme.typography.labelMedium, color = OneUi.OnSurfaceDim)
        }
        AccountChips(state.accounts, state.selectedAccountId) { onIntent(QuickEntryIntent.SelectAccount(it)) }
        VSpace(8.dp)
        if (isTransfer) {
            Text(stringResource(Res.string.transfer_to), style = MaterialTheme.typography.labelMedium, color = OneUi.OnSurfaceDim)
            AccountChips(state.accounts.filter { it.id != state.selectedAccountId }, state.transferToAccountId, OneUi.Warning) {
                onIntent(QuickEntryIntent.SelectTransferTarget(it))
            }
            VSpace(8.dp)
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        ) {
            state.visibleCategories.forEach { category ->
                SelectableChip(
                    text = category.name,
                    selected = category.id == state.selectedCategoryId,
                    onClick = { onIntent(QuickEntryIntent.SelectCategory(category.id)) },
                    leadingDot = Color(category.colorArgb),
                    selectedColor = if (isExpense) MaterialTheme.colorScheme.primary else OneUi.Positive,
                )
            }
        }

        if (isExpense) {
            VSpace(8.dp)
            SwitchRow(
                title = stringResource(Res.string.impulse_switch),
                checked = state.isImpulse,
                onCheckedChange = { onIntent(QuickEntryIntent.SetImpulse(it)) },
                accent = OneUi.Impulse,
            )
        }
        VSpace(10.dp)
        Keypad(canSave = state.canSave, accent = accent, onIntent = onIntent)
    }
}

@Composable
private fun AccountChips(accounts: List<com.financecontroller.core.domain.model.Account>, selectedId: String?, color: Color = MaterialTheme.colorScheme.primary, onSelect: (String) -> Unit) {
    // With up to three accounts the chips share the width; more accounts scroll sideways.
    val few = accounts.size <= 3
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth().then(if (few) Modifier else Modifier.horizontalScroll(rememberScrollState())),
    ) {
        accounts.forEach { account ->
            SelectableChip(
                text = (account.icon?.takeIf { !it.startsWith("img:") }?.let { "$it " } ?: "") + account.name,
                selected = account.id == selectedId,
                onClick = { onSelect(account.id) },
                modifier = if (few) Modifier.weight(1f) else Modifier,
                selectedColor = color,
            )
        }
    }
}

@Composable
private fun AmountDisplay(state: QuickEntryState, accent: Color) {
    val result = state.amountMinor
    val showsExpression = state.expression.any { it in "+-*" }
    Column(modifier = Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End) {
        Text(
            text = when {
                state.expression.isEmpty() -> "0"
                else -> state.expression.replace("*", " × ").replace("+", " + ").replace("-", " − ")
            },
            style = MaterialTheme.typography.displayMedium.copy(fontSize = if (state.expression.length > 12) 28.sp else 40.sp),
            color = if (state.expression.isEmpty()) OneUi.OnSurfaceDim else OneUi.OnSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.End,
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            text = when {
                state.merchant.isNotBlank() && !showsExpression -> state.merchant
                showsExpression && result != null -> "= " + Money.format(result, state.currency)
                showsExpression -> "…"
                else -> state.currency
            },
            style = MaterialTheme.typography.titleMedium,
            color = if (showsExpression && result != null) accent else OneUi.OnSurfaceDim,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun Keypad(canSave: Boolean, accent: Color, onIntent: (QuickEntryIntent) -> Unit) {
    val rows = listOf(
        listOf("7", "8", "9", "⌫"),
        listOf("4", "5", "6", "+"),
        listOf("1", "2", "3", "−"),
        listOf(".", "0", "×", "OK"),
    )
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        rows.forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                row.forEach { label ->
                    val isSave = label == "OK"
                    val isOperator = label in setOf("+", "−", "×", "⌫")
                    KeypadKey(
                        label = label,
                        description = when (label) {
                            "⌫" -> stringResource(Res.string.key_backspace)
                            "+" -> stringResource(Res.string.key_plus)
                            "−" -> stringResource(Res.string.key_minus)
                            "×" -> stringResource(Res.string.key_multiply)
                            "." -> stringResource(Res.string.key_decimal)
                            "OK" -> stringResource(Res.string.action_save)
                            else -> label
                        },
                        background = when {
                            isSave && canSave -> accent
                            isSave -> OneUi.SurfaceHigh
                            isOperator -> OneUi.SurfaceHigh
                            else -> OneUi.Surface
                        },
                        contentColor = when {
                            isSave && canSave -> Color.White
                            isSave -> OneUi.OnSurfaceDim
                            isOperator -> accent
                            else -> OneUi.OnSurface
                        },
                        modifier = Modifier.weight(1f),
                        onClick = {
                            when (label) {
                                "⌫" -> onIntent(QuickEntryIntent.Backspace)
                                "OK" -> onIntent(QuickEntryIntent.Save)
                                "−" -> onIntent(QuickEntryIntent.Key('-'))
                                "×" -> onIntent(QuickEntryIntent.Key('*'))
                                else -> onIntent(QuickEntryIntent.Key(label[0]))
                            }
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun KeypadKey(
    label: String,
    description: String,
    background: Color,
    contentColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = rememberHaptics()
    Box(
        modifier = modifier
            .height(58.dp)
            .clip(OneUi.ChipShape)
            .background(background)
            .clickable {
                haptics.click()
                onClick()
            }
            .clearAndSetSemantics {
                contentDescription = description
                role = Role.Button
            },
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = contentColor, style = MaterialTheme.typography.titleLarge.copy(fontSize = 24.sp))
    }
}
