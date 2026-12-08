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
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import com.financecontroller.feature.transactions.ACCOUNT_COLORS
import com.financecontroller.feature.transactions.ACCOUNT_EMOJI
import com.financecontroller.feature.transactions.AccountIcon
import com.financecontroller.feature.transactions.AccountImages
import com.financecontroller.feature.transactions.defaultAccountColor
import kotlinx.coroutines.launch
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
    val debtLabel = stringResource(Res.string.debt_amount).replace("%1\$s", "%s")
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
                AccountIcon(account, size = 36.dp)
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text(account.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val details = buildList {
                        add(account.type.title())
                        if (account.isCredit && account.debtMinor > 0) add(debtLabel.format(Money.formatCompact(account.debtMinor, settings.currencySymbol)))
                        account.cardEndings.takeIf { it.isNotEmpty() }?.let { add(it.joinToString { ending -> "•$ending" }) }
                        if (account.id == settings.defaultAccountId) add(expenseSuffix)
                        if (account.id == incomeDefault) add(incomeSuffix)
                    }
                    Text(details.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = OneUi.OnSurfaceDim)
                }
                Text(
                    Money.format(if (account.isCredit) account.availableMinor else account.balanceMinor, settings.currencySymbol),
                    style = MaterialTheme.typography.titleMedium,
                )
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
    val availableLabel = stringResource(Res.string.available_now)
    val limitLabel = stringResource(Res.string.credit_limit)
    val name = remember(account) { FormField(nameLabel, account?.name.orEmpty()) }
    // For a credit card the balance is entered the way the bank shows it: what is available now.
    val balance = remember(account) { moneyField(balanceLabel, if (account?.isCredit == true) account.availableMinor else account?.balanceMinor) }
    val limit = remember(account) { moneyField(limitLabel, account?.creditLimitMinor) }
    var type by remember(account) { mutableStateOf(account?.type ?: AccountType.CARD) }
    val newId = remember(account) { account?.id ?: ("acc-" + UUID.randomUUID().toString()) }
    var icon by remember(account) { mutableStateOf(account?.icon) }
    var color by remember(account) { mutableStateOf(account?.colorArgb) }
    balance.label = if (type == AccountType.CREDIT) availableLabel else balanceLabel
    var digits by remember(account) { mutableStateOf(account?.cardDigits.orEmpty()) }
    var bankPackage by remember(account) { mutableStateOf(account?.bankPackage) }
    var forExpenses by remember(account) { mutableStateOf(isDefaultForExpenses) }
    var forIncome by remember(account) { mutableStateOf(isDefaultForIncome) }
    val bankApps = remember { BankNotificationListener.installedBankApps(context) }
    val typeNames = AccountType.entries.associateWith { it.title() }
    val anyApp = stringResource(Res.string.bank_app_none)

    FormDialog(
        title = stringResource(if (account == null) Res.string.new_account else Res.string.edit_account),
        fields = if (type == AccountType.CREDIT) listOf(name, limit, balance) else listOf(name, balance),
        onDismiss = onDismiss,
        confirmEnabled = name.text.isNotEmpty() && (balance.value.isBlank() || balance.signedMoney != null) &&
            (type != AccountType.CREDIT || (limit.money ?: 0) > 0),
        onDelete = account?.let { { onDelete(it.id) } },
        onConfirm = {
            val creditLimit = if (type == AccountType.CREDIT) limit.money ?: 0 else null
            val entered = balance.signedMoney ?: 0
            if (account != null && account.icon != icon) AccountImages.delete(context, account.icon)
            val base = account ?: Account(
                id = newId,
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
                        creditLimitMinor = creditLimit,
                        icon = icon,
                        colorArgb = color,
                    ),
                    // Available minus the limit is the card's own balance: below zero it is debt.
                    desiredBalanceMinor = if (creditLimit != null) entered - creditLimit else entered,
                    defaultForExpenses = forExpenses,
                    defaultForIncome = forIncome,
                ),
            )
        },
    ) {
        ChoiceRow(stringResource(Res.string.field_bucket), AccountType.entries.toList(), type, { typeNames.getValue(it) }) { type = it }
        if (type == AccountType.CREDIT) {
            Text(stringResource(Res.string.credit_hint), style = MaterialTheme.typography.bodySmall, color = OneUi.OnSurfaceDim)
        }
        IconPicker(
            accountId = newId,
            name = name.text,
            icon = icon,
            colorArgb = color ?: defaultAccountColor(type),
            onIcon = { picked ->
                // A picture replaced before saving is not referenced anywhere, so it goes right away.
                if (icon != account?.icon) AccountImages.delete(context, icon)
                icon = picked
            },
            onColor = { color = it },
        )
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun IconPicker(
    accountId: String,
    name: String,
    icon: String?,
    colorArgb: Long,
    onIcon: (String?) -> Unit,
    onColor: (Long) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch { AccountImages.import(context, uri, accountId)?.let(onIcon) }
    }
    Text(stringResource(Res.string.account_icon), style = MaterialTheme.typography.labelMedium, color = OneUi.OnSurfaceDim)
    Row(verticalAlignment = Alignment.CenterVertically) {
        AccountIcon(icon, colorArgb, name.ifBlank { "?" }, size = 48.dp)
        PillButton(
            stringResource(Res.string.account_picture),
            { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
            Modifier.padding(start = 12.dp),
            filled = false,
            minHeight = 36.dp,
        )
        if (icon != null) {
            PillButton(stringResource(Res.string.account_icon_reset), { onIcon(null) }, Modifier.padding(start = 8.dp), filled = false, minHeight = 36.dp)
        }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        ACCOUNT_EMOJI.forEach { emoji ->
            Box(
                Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(if (emoji == icon) OneUi.Accent.copy(alpha = 0.25f) else OneUi.SurfaceHigh)
                    .clickable { onIcon(emoji) },
                contentAlignment = Alignment.Center,
            ) { Text(emoji) }
        }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ACCOUNT_COLORS.forEach { option ->
            Box(
                Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(Color(option))
                    .border(3.dp, if (option == colorArgb) OneUi.OnSurface else Color.Transparent, CircleShape)
                    .clickable { onColor(option) },
            )
        }
    }
}
