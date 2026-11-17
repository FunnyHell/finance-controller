package com.financecontroller.feature.planning

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.financecontroller.core.designsystem.OneUi
import com.financecontroller.core.designsystem.OneUiCard
import com.financecontroller.core.designsystem.PillButton
import com.financecontroller.core.designsystem.SectionTitle
import com.financecontroller.core.designsystem.SwitchRow
import com.financecontroller.core.domain.model.Account
import com.financecontroller.core.domain.model.AccountType
import com.financecontroller.core.domain.model.AppSettings
import com.financecontroller.core.domain.util.Money
import com.financecontroller.feature.transactions.ChoiceRow
import com.financecontroller.feature.transactions.FormDialog
import com.financecontroller.feature.transactions.FormField
import com.financecontroller.feature.transactions.moneyField
import com.financecontroller.feature.transactions.title
import com.financecontroller.feature.widgets.BankNotificationListener
import java.util.UUID
import com.financecontroller.core.designsystem.R as Res

/** What the account dialog hands back: the account, its corrected balance and which defaults it takes. */
data class AccountEdit(
    val account: Account,
    val desiredBalanceMinor: Long,
    val defaultForExpenses: Boolean,
    val defaultForIncome: Boolean,
)

@Composable
internal fun AccountsCard(
    accounts: List<Account>,
    settings: AppSettings,
    onSave: (AccountEdit) -> Unit,
    onDelete: (String) -> Unit,
) {
    var editing by remember { mutableStateOf<Account?>(null) }
    var creating by remember { mutableStateOf(false) }
    val expenseSuffix = stringResource(Res.string.default_expenses_suffix)
    val incomeSuffix = stringResource(Res.string.default_income_suffix)
    val incomeDefault = settings.defaultIncomeAccountId?.takeIf { id -> accounts.any { it.id == id } } ?: settings.defaultAccountId

    OneUiCard(Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)) {
        SectionTitle(
            stringResource(Res.string.accounts),
            trailing = { PillButton(stringResource(Res.string.action_add), { creating = true }, filled = false, minHeight = 36.dp) },
        )
        accounts.forEach { account ->
            Row(
                modifier = Modifier.fillMaxWidth().clickable { editing = account }.padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(account.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val details = buildList {
                        add(account.type.title())
                        account.cardEndings.takeIf { it.isNotEmpty() }?.let { add(it.joinToString { ending -> "•$ending" }) }
                        if (account.id == settings.defaultAccountId) add(expenseSuffix)
                        if (account.id == incomeDefault) add(incomeSuffix)
                    }
                    Text(details.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = OneUi.OnSurfaceDim)
                }
                Text(Money.format(account.balanceMinor, settings.currencySymbol), style = MaterialTheme.typography.titleMedium)
            }
        }
        Text(stringResource(Res.string.accounts_hint), style = MaterialTheme.typography.bodySmall, color = OneUi.OnSurfaceDim)
    }

    if (creating || editing != null) {
        AccountDialog(
            account = editing,
            isDefaultForExpenses = editing?.id == settings.defaultAccountId,
            isDefaultForIncome = editing != null && editing?.id == incomeDefault,
            onDismiss = {
                creating = false
                editing = null
            },
            onSave = {
                onSave(it)
                creating = false
                editing = null
            },
            onDelete = { id ->
                onDelete(id)
                editing = null
            },
        )
    }
}

@Composable
private fun AccountDialog(
    account: Account?,
    isDefaultForExpenses: Boolean,
    isDefaultForIncome: Boolean,
    onDismiss: () -> Unit,
    onSave: (AccountEdit) -> Unit,
    onDelete: (String) -> Unit,
) {
    val context = LocalContext.current
    val nameLabel = stringResource(Res.string.field_name)
    val balanceLabel = stringResource(Res.string.current_balance)
    val name = remember(account) { FormField(nameLabel, account?.name.orEmpty()) }
    val balance = remember(account) { moneyField(balanceLabel, account?.balanceMinor) }
    var type by remember(account) { mutableStateOf(account?.type ?: AccountType.CARD) }
    var digits by remember(account) { mutableStateOf(account?.cardDigits.orEmpty()) }
    var bankPackage by remember(account) { mutableStateOf(account?.bankPackage) }
    var forExpenses by remember(account) { mutableStateOf(isDefaultForExpenses) }
    var forIncome by remember(account) { mutableStateOf(isDefaultForIncome) }
    val bankApps = remember { BankNotificationListener.installedBankApps(context) }
    val typeNames = AccountType.entries.associateWith { it.title() }
    val anyApp = stringResource(Res.string.bank_app_none)

    FormDialog(
        title = stringResource(if (account == null) Res.string.new_account else Res.string.edit_account),
        fields = listOf(name, balance),
        onDismiss = onDismiss,
        confirmEnabled = name.text.isNotEmpty() && (balance.value.isBlank() || balance.signedMoney != null),
        onDelete = account?.let { { onDelete(it.id) } },
        onConfirm = {
            val base = account ?: Account(
                id = "acc-" + UUID.randomUUID().toString(),
                name = name.text,
                type = type,
                openingBalanceMinor = 0,
            )
            onSave(
                AccountEdit(
                    account = base.copy(
                        name = name.text,
                        type = type,
                        cardDigits = digits.trim().ifEmpty { null },
                        bankPackage = bankPackage,
                    ),
                    desiredBalanceMinor = balance.signedMoney ?: 0,
                    defaultForExpenses = forExpenses,
                    defaultForIncome = forIncome,
                ),
            )
        },
    ) {
        ChoiceRow(stringResource(Res.string.field_bucket), AccountType.entries.toList(), type, { typeNames.getValue(it) }) { type = it }
        OutlinedTextField(
            value = digits,
            onValueChange = { value -> digits = value.filter { it.isDigit() || it == ',' || it == ' ' }.take(40) },
            label = { Text(stringResource(Res.string.card_digits)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth(),
        )
        if (bankApps.isNotEmpty() || bankPackage != null) {
            val options = listOf<String?>(null) + bankApps.map { it.first } + listOfNotNull(bankPackage?.takeIf { pkg -> bankApps.none { it.first == pkg } })
            ChoiceRow(stringResource(Res.string.bank_app), options, bankPackage, { pkg ->
                if (pkg == null) anyApp else bankApps.firstOrNull { it.first == pkg }?.second ?: pkg
            }) { bankPackage = it }
        }
        Text(stringResource(Res.string.bank_link_hint), style = MaterialTheme.typography.bodySmall, color = OneUi.OnSurfaceDim)
        SwitchRow(title = stringResource(Res.string.default_for_expenses), checked = forExpenses, onCheckedChange = { forExpenses = it })
        SwitchRow(title = stringResource(Res.string.default_for_income), checked = forIncome, onCheckedChange = { forIncome = it }, accent = OneUi.Positive)
        if (account != null) {
            Text(stringResource(Res.string.account_delete_hint), style = MaterialTheme.typography.bodySmall, color = OneUi.OnSurfaceDim)
        }
    }
}
