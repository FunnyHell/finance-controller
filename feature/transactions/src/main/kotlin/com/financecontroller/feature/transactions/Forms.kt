package com.financecontroller.feature.transactions

import androidx.compose.ui.res.stringResource
import com.financecontroller.core.designsystem.R as Res
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.financecontroller.core.designsystem.OneUi
import com.financecontroller.core.designsystem.SelectableChip
import com.financecontroller.core.domain.util.ExpressionEvaluator
import com.financecontroller.core.domain.util.Money
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

class FormField(label: String, initial: String = "", val keyboard: KeyboardType = KeyboardType.Text) {
    var label by mutableStateOf(label)
    var value by mutableStateOf(initial)

    val text: String get() = value.trim()
    val money: Long? get() = ExpressionEvaluator.evaluateToMinor(value)

    /** Like [money], but a leading minus is allowed (an overdrawn card balance). */
    val signedMoney: Long?
        get() {
            val trimmed = value.trim()
            return if (trimmed.startsWith('-') || trimmed.startsWith('−')) {
                ExpressionEvaluator.evaluateToMinor(trimmed.drop(1))?.let { -it }
            } else {
                ExpressionEvaluator.evaluateToMinor(trimmed)
            }
        }
    val int: Int? get() = value.trim().toIntOrNull()
    val decimal: Double? get() = value.trim().replace(',', '.').toDoubleOrNull()
}

fun moneyField(label: String, minor: Long?) =
    FormField(label, minor?.takeIf { it != 0L }?.let(Money::plain).orEmpty(), KeyboardType.Decimal)

fun numberField(label: String, value: Int?) = FormField(label, value?.toString().orEmpty(), KeyboardType.Number)

@Composable
fun FormDialog(
    title: String,
    fields: List<FormField>,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
    confirmEnabled: Boolean = true,
    onDelete: (() -> Unit)? = null,
    extra: @Composable ColumnScope.() -> Unit = {},
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = OneUi.Surface,
        title = { Text(title) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                fields.forEach { field ->
                    OutlinedTextField(
                        value = field.value,
                        onValueChange = { field.value = it },
                        label = { Text(field.label) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = field.keyboard),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                extra()
            }
        },
        confirmButton = { TextButton(onClick = onConfirm, enabled = confirmEnabled) { Text(stringResource(Res.string.action_save)) } },
        dismissButton = {
            Row {
                if (onDelete != null) {
                    var armed by remember { mutableStateOf(false) }
                    TextButton(onClick = { if (armed) onDelete() else armed = true }) {
                        Text(
                            stringResource(if (armed) Res.string.action_delete_confirm else Res.string.action_delete),
                            color = OneUi.Negative,
                        )
                    }
                }
                TextButton(onClick = onDismiss) { Text(stringResource(Res.string.action_cancel)) }
            }
        },
    )
}

private val DATE_LABEL: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM yyyy")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DateChip(label: String, date: LocalDate, onPick: (LocalDate) -> Unit) {
    var open by remember { mutableStateOf(false) }
    SelectableChip(text = "$label: ${date.format(DATE_LABEL)}", selected = false, onClick = { open = true })
    if (open) {
        val state = rememberDatePickerState(
            initialSelectedDateMillis = date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
        )
        DatePickerDialog(
            onDismissRequest = { open = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        state.selectedDateMillis?.let { millis ->
                            onPick(Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate())
                        }
                        open = false
                    },
                ) { Text(stringResource(Res.string.action_ok)) }
            },
            dismissButton = { TextButton(onClick = { open = false }) { Text(stringResource(Res.string.action_cancel)) } },
        ) {
            DatePicker(state = state)
        }
    }
}

@Composable
fun <T> ChoiceRow(label: String, options: List<T>, selected: T, name: (T) -> String, onSelect: (T) -> Unit) {
    Column {
        Text(label, style = MaterialTheme.typography.labelMedium, color = OneUi.OnSurfaceDim)
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        ) {
            options.forEach { option ->
                SelectableChip(text = name(option), selected = option == selected, onClick = { onSelect(option) })
            }
        }
    }
}

/** Confirms a bill payment, letting the real amount differ from the planned one. */
@Composable
fun PayDialog(
    name: String,
    plannedMinor: Long,
    onDismiss: () -> Unit,
    onConfirm: (amountMinor: Long, updateEstimate: Boolean) -> Unit,
) {
    val amountLabel = stringResource(Res.string.pay_amount_paid)
    val amount = remember(plannedMinor) { moneyField(amountLabel, plannedMinor) }
    var updateEstimate by remember(plannedMinor) { mutableStateOf(false) }
    FormDialog(
        title = stringResource(Res.string.pay_title, name),
        fields = listOf(amount),
        onDismiss = onDismiss,
        confirmEnabled = (amount.money ?: 0) > 0,
        onConfirm = { onConfirm(amount.money ?: plannedMinor, updateEstimate) },
    ) {
        val thisAmount = stringResource(Res.string.pay_expect_this)
        val plannedAmount = stringResource(Res.string.pay_expect_planned)
        ChoiceRow(stringResource(Res.string.pay_expect_next), listOf(false, true), updateEstimate, { if (it) thisAmount else plannedAmount }) {
            updateEstimate = it
        }
    }
}
