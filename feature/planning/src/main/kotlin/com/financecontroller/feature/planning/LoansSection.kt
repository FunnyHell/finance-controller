package com.financecontroller.feature.planning

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import com.financecontroller.core.designsystem.EmptyHint
import com.financecontroller.core.designsystem.OneUi
import com.financecontroller.core.designsystem.OneUiCard
import com.financecontroller.core.designsystem.PillButton
import com.financecontroller.core.designsystem.SectionTitle
import com.financecontroller.core.designsystem.SelectableChip
import com.financecontroller.core.designsystem.SwitchRow
import com.financecontroller.core.domain.model.Loan
import com.financecontroller.core.domain.model.LoanDirection
import com.financecontroller.core.domain.util.Money
import com.financecontroller.feature.transactions.ChoiceRow
import com.financecontroller.feature.transactions.DateChip
import com.financecontroller.feature.transactions.FormDialog
import com.financecontroller.feature.transactions.FormField
import com.financecontroller.feature.transactions.moneyField
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID
import com.financecontroller.core.designsystem.R as Res

/** Money lent to people and borrowed from them, with deadlines and repayments. */
@Composable
internal fun LoansSection(state: PlanState, onIntent: (PlanIntent) -> Unit) {
    var editing by remember { mutableStateOf<Loan?>(null) }
    var creating by remember { mutableStateOf(false) }
    var repaying by remember { mutableStateOf<Loan?>(null) }
    val today = state.snapshot.today.takeIf { it != LocalDate.MIN } ?: LocalDate.now()
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    val context = LocalContext.current

    LoanGroup(
        title = stringResource(Res.string.loans_i_owe),
        loans = state.loans.filter { it.direction == LoanDirection.BORROWED },
        currency = state.currency,
        today = today,
        actionLabel = stringResource(Res.string.loan_paid_back),
        onAdd = { creating = true },
        onOpen = { editing = it },
        onRepay = { repaying = it },
    )
    LoanGroup(
        title = stringResource(Res.string.loans_owed_to_me),
        loans = state.loans.filter { it.direction == LoanDirection.LENT },
        currency = state.currency,
        today = today,
        actionLabel = stringResource(Res.string.loan_got_back),
        onAdd = null,
        onOpen = { editing = it },
        onRepay = { repaying = it },
    )
    if (state.loans.isEmpty()) {
        EmptyHint(stringResource(Res.string.loans_empty))
    }

    if (creating || editing != null) {
        LoanDialog(
            loan = editing,
            state = state,
            today = today,
            onDismiss = {
                creating = false
                editing = null
            },
            onIntent = {
                // A reminder needs permission to post notifications on Android 13+.
                if (it is PlanIntent.SaveLoan && it.loan.remind && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                ) {
                    notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
                onIntent(it)
                creating = false
                editing = null
            },
        )
    }
    repaying?.let { loan ->
        RepayDialog(loan, state, onDismiss = { repaying = null }) { amount, accountId ->
            onIntent(PlanIntent.RepayLoan(loan.id, amount, accountId))
            repaying = null
        }
    }
}

@Composable
private fun LoanGroup(
    title: String,
    loans: List<Loan>,
    currency: String,
    today: LocalDate,
    actionLabel: String,
    onAdd: (() -> Unit)?,
    onOpen: (Loan) -> Unit,
    onRepay: (Loan) -> Unit,
) {
    if (loans.isEmpty() && onAdd == null) return
    val open = loans.filter { !it.isSettled }
    val settled = loans.filter { it.isSettled }
    val dateFormat = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.getDefault())
    OneUiCard(Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)) {
        SectionTitle(
            title + if (open.isNotEmpty()) " · " + Money.formatCompact(open.sumOf { it.remainingMinor }, currency) else "",
            trailing = onAdd?.let { { PillButton(stringResource(Res.string.action_add), it, filled = false, minHeight = 36.dp) } },
        )
        (open + settled).forEach { loan ->
            val due = loan.dueEpochDay?.let { LocalDate.ofEpochDay(it) }
            val overdue = due != null && !loan.isSettled && due.isBefore(today)
            Row(
                Modifier.fillMaxWidth().clickable { onOpen(loan) }.padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        loan.person,
                        style = MaterialTheme.typography.bodyLarge,
                        color = if (loan.isSettled) OneUi.OnSurfaceDim else OneUi.OnSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val details = buildList {
                        if (loan.isSettled) {
                            add(stringResource(Res.string.loan_settled))
                        } else if (loan.repaidMinor > 0) {
                            add(stringResource(Res.string.loan_of_total, Money.formatCompact(loan.amountMinor, currency)))
                        }
                        due?.let { add(stringResource(Res.string.loan_due, it.format(dateFormat))) }
                        if (loan.remind && !loan.isSettled && due != null) add("🔔")
                    }
                    if (details.isNotEmpty()) {
                        Text(
                            details.joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            color = if (overdue) OneUi.Negative else OneUi.OnSurfaceDim,
                        )
                    }
                }
                Text(
                    Money.formatCompact(if (loan.isSettled) loan.amountMinor else loan.remainingMinor, currency),
                    style = MaterialTheme.typography.titleMedium,
                    color = if (loan.isSettled) OneUi.OnSurfaceDim else OneUi.OnSurface,
                )
                if (!loan.isSettled) {
                    PillButton(actionLabel, { onRepay(loan) }, Modifier.padding(start = 10.dp), filled = false, minHeight = 40.dp)
                }
            }
        }
        if (loans.isEmpty()) EmptyHint(stringResource(Res.string.loans_group_empty))
    }
}

@Composable
private fun LoanDialog(loan: Loan?, state: PlanState, today: LocalDate, onDismiss: () -> Unit, onIntent: (PlanIntent) -> Unit) {
    val personLabel = stringResource(Res.string.loan_person)
    val amountLabel = stringResource(Res.string.field_amount)
    val noteLabel = stringResource(Res.string.field_note)
    val person = remember(loan) { FormField(personLabel, loan?.person.orEmpty()) }
    val amount = remember(loan) { moneyField(amountLabel, loan?.amountMinor) }
    val note = remember(loan) { FormField(noteLabel, loan?.note.orEmpty()) }
    var direction by remember(loan) { mutableStateOf(loan?.direction ?: LoanDirection.BORROWED) }
    var hasDue by remember(loan) { mutableStateOf(loan?.dueEpochDay != null) }
    var due by remember(loan) { mutableStateOf(loan?.dueEpochDay?.let { LocalDate.ofEpochDay(it) } ?: today.plusMonths(1)) }
    var remind by remember(loan) { mutableStateOf(loan?.remind ?: true) }
    var closed by remember(loan) { mutableStateOf(loan?.closed ?: false) }
    var viaAccount by remember(loan) { mutableStateOf(true) }
    var accountId by remember(loan) { mutableStateOf(state.accounts.firstOrNull { it.id == state.snapshot.settings.defaultAccountId }?.id ?: state.accounts.firstOrNull()?.id) }

    FormDialog(
        title = stringResource(if (loan == null) Res.string.new_loan else Res.string.edit_loan),
        fields = listOf(person, amount, note),
        onDismiss = onDismiss,
        confirmEnabled = person.text.isNotEmpty() && (amount.money ?: 0) > 0,
        onDelete = loan?.let { { onIntent(PlanIntent.DeleteLoan(it.id)) } },
        onConfirm = {
            val saved = Loan(
                id = loan?.id ?: UUID.randomUUID().toString(),
                direction = direction,
                person = person.text,
                amountMinor = amount.money ?: 0,
                startEpochDay = loan?.startEpochDay ?: today.toEpochDay(),
                dueEpochDay = due.toEpochDay().takeIf { hasDue },
                remind = remind && hasDue,
                note = note.text,
                closed = closed,
                repaidMinor = loan?.repaidMinor ?: 0,
            )
            onIntent(PlanIntent.SaveLoan(saved, isNew = loan == null, accountId = accountId.takeIf { loan == null && viaAccount }))
        },
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SelectableChip(stringResource(Res.string.loan_i_borrowed), direction == LoanDirection.BORROWED, { direction = LoanDirection.BORROWED }, selectedColor = OneUi.Negative)
            SelectableChip(stringResource(Res.string.loan_i_lent), direction == LoanDirection.LENT, { direction = LoanDirection.LENT }, selectedColor = OneUi.Positive)
        }
        SwitchRow(title = stringResource(Res.string.loan_has_deadline), checked = hasDue, onCheckedChange = { hasDue = it })
        if (hasDue) {
            DateChip(stringResource(Res.string.field_due), due) { due = it }
            SwitchRow(title = stringResource(Res.string.loan_remind), checked = remind, onCheckedChange = { remind = it }, accent = OneUi.Warning)
        }
        if (loan == null && state.accounts.isNotEmpty()) {
            SwitchRow(
                title = stringResource(if (direction == LoanDirection.LENT) Res.string.loan_paid_from_account else Res.string.loan_received_on_account),
                checked = viaAccount,
                onCheckedChange = { viaAccount = it },
            )
            if (viaAccount) {
                ChoiceRow(stringResource(Res.string.field_account), state.accounts.map { it.id }, accountId, { id ->
                    state.accounts.firstOrNull { it.id == id }?.name.orEmpty()
                }) { accountId = it }
            }
        }
        if (loan != null) {
            SwitchRow(title = stringResource(Res.string.loan_closed), checked = closed, onCheckedChange = { closed = it })
        }
        Text(stringResource(Res.string.loan_hint), style = MaterialTheme.typography.bodySmall, color = OneUi.OnSurfaceDim)
    }
}

@Composable
private fun RepayDialog(loan: Loan, state: PlanState, onDismiss: () -> Unit, onConfirm: (Long, String?) -> Unit) {
    val amountLabel = stringResource(Res.string.field_amount)
    val amount = remember(loan) { moneyField(amountLabel, loan.remainingMinor) }
    var accountId by remember(loan) {
        mutableStateOf(state.accounts.firstOrNull { it.id == state.snapshot.settings.defaultAccountId }?.id ?: state.accounts.firstOrNull()?.id)
    }
    FormDialog(
        title = stringResource(
            if (loan.direction == LoanDirection.LENT) Res.string.loan_got_back_from else Res.string.loan_paid_back_to,
            loan.person,
        ),
        fields = listOf(amount),
        onDismiss = onDismiss,
        confirmEnabled = (amount.money ?: 0) > 0,
        onConfirm = { onConfirm(amount.money ?: loan.remainingMinor, accountId) },
    ) {
        ChoiceRow(stringResource(Res.string.field_account), state.accounts.map { it.id }, accountId, { id ->
            state.accounts.firstOrNull { it.id == id }?.name.orEmpty()
        }) { accountId = it }
    }
}
