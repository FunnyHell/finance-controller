package com.financecontroller.feature.planning

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.financecontroller.core.designsystem.OneUi
import java.util.Currency
import java.util.Locale
import com.financecontroller.core.designsystem.R as Res

/** ISO code and the symbol shown next to amounts. */
private data class CurrencyOption(val code: String, val symbol: String)

private val CURRENCIES = listOf(
    CurrencyOption("RUB", "₽"), CurrencyOption("USD", "$"), CurrencyOption("EUR", "€"), CurrencyOption("GBP", "£"),
    CurrencyOption("KZT", "₸"), CurrencyOption("BYN", "Br"), CurrencyOption("UAH", "₴"), CurrencyOption("UZS", "сўм"),
    CurrencyOption("KGS", "сом"), CurrencyOption("GEL", "₾"), CurrencyOption("AMD", "֏"), CurrencyOption("AZN", "₼"),
    CurrencyOption("TRY", "₺"), CurrencyOption("PLN", "zł"), CurrencyOption("CZK", "Kč"), CurrencyOption("CHF", "CHF"),
    CurrencyOption("CNY", "¥"), CurrencyOption("JPY", "¥"), CurrencyOption("INR", "₹"), CurrencyOption("AED", "AED"),
    CurrencyOption("RSD", "дин."), CurrencyOption("THB", "฿"), CurrencyOption("VND", "₫"), CurrencyOption("ILS", "₪"),
)

/** Picks the currency symbol shown with amounts; any custom symbol can be typed in as well. */
@Composable
internal fun CurrencyDialog(current: String, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    var custom by remember { mutableStateOf(current.takeIf { symbol -> CURRENCIES.none { it.symbol == symbol } }.orEmpty()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = OneUi.Surface,
        title = { Text(stringResource(Res.string.currency)) },
        text = {
            Column {
                Text(stringResource(Res.string.currency_hint), style = MaterialTheme.typography.bodySmall, color = OneUi.OnSurfaceDim)
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 320.dp).padding(top = 8.dp)) {
                    items(CURRENCIES, key = { it.code }) { option ->
                        val name = runCatching { Currency.getInstance(option.code).getDisplayName(Locale.getDefault()) }.getOrDefault(option.code)
                        Row(
                            modifier = Modifier.fillMaxWidth().clickable { onPick(option.symbol) }.padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(option.symbol, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(0.22f))
                            Text(
                                "$name · ${option.code}",
                                style = MaterialTheme.typography.bodyLarge,
                                color = if (option.symbol == current) MaterialTheme.colorScheme.primary else OneUi.OnSurface,
                                modifier = Modifier.weight(0.78f),
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = custom,
                    onValueChange = { custom = it.take(6) },
                    label = { Text(stringResource(Res.string.currency_custom)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onPick(custom) }, enabled = custom.isNotBlank()) { Text(stringResource(Res.string.action_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.action_cancel)) } },
    )
}
