package com.financecontroller.feature.planning

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.financecontroller.core.designsystem.EmptyHint
import com.financecontroller.core.designsystem.OneUi
import com.financecontroller.core.designsystem.OneUiCard
import com.financecontroller.core.designsystem.PillButton
import com.financecontroller.core.designsystem.SectionTitle
import com.financecontroller.core.designsystem.SelectableChip
import com.financecontroller.core.designsystem.StatusPill
import com.financecontroller.core.designsystem.SwitchRow
import com.financecontroller.core.domain.model.Loan
import com.financecontroller.core.domain.model.LoanDirection
import com.financecontroller.core.domain.model.LoanRepayment
import com.financecontroller.core.domain.model.LoanStatus
import com.financecontroller.core.domain.usecase.Loans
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

/**
 * Раздел «Долги и займы»: итоги, списки «Мне должны» и «Я должен» с прогрессом возврата,
 * подсветкой просроченных и близких сроков. На широком экране (планшет, split-screen) списки идут в две колонки.
 */
@Composable
internal fun LoansSection(state: PlanState, onIntent: (PlanIntent) -> Unit, wide: Boolean = false) {
    var editing by remember { mutableStateOf<Loan?>(null) }
    var creating by remember { mutableStateOf<LoanDirection?>(null) }
    var repaying by remember { mutableStateOf<Loan?>(null) }
    val today = state.today
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    val context = LocalContext.current
    val sorted = Loans.sorted(state.loans, today)

    LoanSummaryCard(state)

    val lent: @Composable (Modifier) -> Unit = { modifier ->
        LoanGroup(
            title = stringResource(Res.string.loans_owed_to_me),
            loans = sorted.filter { it.direction == LoanDirection.LENT },
            state = state,
            accent = OneUi.Positive,
            actionLabel = stringResource(Res.string.loan_got_back),
            onAdd = { creating = LoanDirection.LENT },
            onOpen = { editing = it },
            onRepay = { repaying = it },
            modifier = modifier,
        )
    }
    val borrowed: @Composable (Modifier) -> Unit = { modifier ->
        LoanGroup(
            title = stringResource(Res.string.loans_i_owe),
            loans = sorted.filter { it.direction == LoanDirection.BORROWED },
            state = state,
            accent = OneUi.Negative,
            actionLabel = stringResource(Res.string.loan_paid_back),
            onAdd = { creating = LoanDirection.BORROWED },
            onOpen = { editing = it },
            onRepay = { repaying = it },
            modifier = modifier,
        )
    }
    if (wide) {
        Row(Modifier.fillMaxWidth().wrapContentHeight(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            lent(Modifier.weight(1f))
            borrowed(Modifier.weight(1f))
        }
    } else {
        lent(Modifier.fillMaxWidth())
        borrowed(Modifier.fillMaxWidth())
    }
    if (state.loans.isEmpty()) {
        EmptyHint(stringResource(Res.string.loans_empty))
    }

    val dialogLoan = editing
    val dialogDirection = creating
    if (dialogLoan != null || dialogDirection != null) {
        val close = {
            creating = null
            editing = null
        }
        LoanDialog(
            loan = dialogLoan,
            initialDirection = dialogDirection ?: LoanDirection.BORROWED,
            state = state,
            onDismiss = close,
            onDeleteRepayment = { onIntent(PlanIntent.DeleteRepayment(it.id)) },
            onIntent = {
                // На Android 13+ для напоминания нужно разрешение на уведомления.
                if (it is PlanIntent.SaveLoan && it.loan.remind && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                ) {
                    notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
                onIntent(it)
                close()
            },
        )
    }
    repaying?.let { loan ->
        RepayDialog(loan, state, onDismiss = { repaying = null }) { amount, accountId, book, note ->
            onIntent(PlanIntent.RepayLoan(loan.id, amount, accountId, book, note))
            repaying = null
        }
    }
}

/** Итоги в основной валюте: сколько должны мне, сколько должен я и чистая позиция. */
@Composable
private fun LoanSummaryCard(state: PlanState) {
    val totals = state.loanTotals
    OneUiCard(Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp)) {
        Text(stringResource(Res.string.loans_title), style = MaterialTheme.typography.titleMedium)
        Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            SummaryFigure(stringResource(Res.string.loans_owed_to_me), Money.formatCompact(totals.owedToMeMinor, state.currency), OneUi.Positive, Modifier.weight(1f))
            SummaryFigure(stringResource(Res.string.loans_i_owe), Money.formatCompact(totals.iOweMinor, state.currency), OneUi.Negative, Modifier.weight(1f))
            SummaryFigure(
                stringResource(Res.string.loans_net),
                (if (totals.netMinor > 0) "+" else "") + Money.formatCompact(totals.netMinor, state.currency),
                if (totals.netMinor >= 0) OneUi.OnSurface else OneUi.Negative,
                Modifier.weight(1f),
            )
        }
        if (totals.overdueCount > 0 || totals.dueSoonCount > 0) {
            Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (totals.overdueCount > 0) StatusPill(stringResource(Res.string.loans_overdue_count, totals.overdueCount), OneUi.Negative)
                if (totals.dueSoonCount > 0) StatusPill(stringResource(Res.string.loans_due_soon_count, totals.dueSoonCount), OneUi.Warning)
            }
        }
    }
}

@Composable
private fun SummaryFigure(label: String, value: String, color: Color, modifier: Modifier) {
    Column(modifier) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = OneUi.OnSurfaceDim, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(value, style = MaterialTheme.typography.titleLarge, color = color, maxLines = 1)
    }
}

@Composable
private fun LoanGroup(
    title: String,
    loans: List<Loan>,
    state: PlanState,
    accent: Color,
    actionLabel: String,
    onAdd: () -> Unit,
    onOpen: (Loan) -> Unit,
    onRepay: (Loan) -> Unit,
    modifier: Modifier,
) {
    val open = loans.filter { !it.isSettled }
    val openInBase = open.filter { it.isInCurrency(state.currency) }
    OneUiCard(modifier, contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)) {
        SectionTitle(
            title + if (openInBase.isNotEmpty()) " · " + Money.formatCompact(openInBase.sumOf { it.remainingMinor }, state.currency) else "",
            trailing = { PillButton(stringResource(Res.string.action_add), onAdd, filled = false, minHeight = 36.dp) },
        )
        loans.forEach { loan -> LoanRow(loan, state, accent, actionLabel, onOpen, onRepay) }
        if (loans.isEmpty()) EmptyHint(stringResource(Res.string.loans_group_empty))
    }
}

@Composable
private fun LoanRow(
    loan: Loan,
    state: PlanState,
    accent: Color,
    actionLabel: String,
    onOpen: (Loan) -> Unit,
    onRepay: (Loan) -> Unit,
) {
    val today = state.today
    val status = loan.status(today.toEpochDay())
    val dueSoon = Loans.isDueSoon(loan, today)
    val currency = loan.currencyOr(state.currency)
    val due = loan.dueEpochDay?.let { LocalDate.ofEpochDay(it) }
    val dimmed = status == LoanStatus.CLOSED
    Column(Modifier.fillMaxWidth().clickable { onOpen(loan) }.padding(vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    loan.person,
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (dimmed) OneUi.OnSurfaceDim else OneUi.OnSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val details = buildList {
                    if (loan.contact.isNotBlank()) add(loan.contact)
                    due?.let { add(stringResource(Res.string.loan_due, it.format(DATE_FORMAT))) }
                    if (loan.remind && !loan.isSettled && due != null) add("🔔")
                }
                if (details.isNotEmpty()) {
                    Text(
                        details.joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = when {
                            status == LoanStatus.OVERDUE -> OneUi.Negative
                            dueSoon -> OneUi.Warning
                            else -> OneUi.OnSurfaceDim
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Text(
                Money.formatCompact(if (loan.isSettled) loan.amountMinor else loan.remainingMinor, currency),
                style = MaterialTheme.typography.titleMedium,
                color = if (dimmed) OneUi.OnSurfaceDim else OneUi.OnSurface,
            )
        }
        Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            LoanProgress(loan.progress, if (status == LoanStatus.OVERDUE) OneUi.Negative else accent, Modifier.weight(1f))
            Text(
                stringResource(Res.string.loan_remaining_of, Money.formatCompact(loan.repaidMinor, currency), Money.formatCompact(loan.amountMinor, currency)),
                style = MaterialTheme.typography.bodySmall,
                color = OneUi.OnSurfaceDim,
                modifier = Modifier.padding(start = 10.dp),
            )
        }
        Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            StatusPill(statusLabel(status, dueSoon), statusColor(status, dueSoon))
            Box(Modifier.weight(1f))
            if (!loan.isSettled) {
                PillButton(actionLabel, { onRepay(loan) }, filled = false, minHeight = 36.dp)
            }
        }
    }
}

/** Индикатор возврата в стиле One UI: скруглённая дорожка с заливкой. */
@Composable
private fun LoanProgress(progress: Float, color: Color, modifier: Modifier) {
    Box(modifier.height(6.dp).clip(OneUi.ChipShape).background(OneUi.Outline)) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(progress.coerceIn(0f, 1f)).clip(OneUi.ChipShape).background(color))
    }
}

@Composable
private fun statusLabel(status: LoanStatus, dueSoon: Boolean): String = stringResource(
    when {
        status == LoanStatus.OVERDUE -> Res.string.loan_status_overdue
        status == LoanStatus.CLOSED -> Res.string.loan_status_closed
        dueSoon -> Res.string.loan_status_due_soon
        status == LoanStatus.PARTIALLY_REPAID -> Res.string.loan_status_partial
        else -> Res.string.loan_status_active
    },
)

private fun statusColor(status: LoanStatus, dueSoon: Boolean): Color = when {
    status == LoanStatus.OVERDUE -> OneUi.Negative
    status == LoanStatus.CLOSED -> OneUi.OnSurfaceDim
    dueSoon -> OneUi.Warning
    status == LoanStatus.PARTIALLY_REPAID -> OneUi.Accent
    else -> OneUi.Positive
}

@Composable
private fun LoanDialog(
    loan: Loan?,
    initialDirection: LoanDirection,
    state: PlanState,
    onDismiss: () -> Unit,
    onDeleteRepayment: (LoanRepayment) -> Unit,
    onIntent: (PlanIntent) -> Unit,
) {
    val today = state.today
    val personLabel = stringResource(Res.string.loan_person)
    val contactLabel = stringResource(Res.string.loan_contact)
    val amountLabel = stringResource(Res.string.field_amount)
    val currencyLabel = stringResource(Res.string.loan_currency, state.currency)
    val noteLabel = stringResource(Res.string.field_note)
    val person = remember(loan) { FormField(personLabel, loan?.person.orEmpty()) }
    val contact = remember(loan) { FormField(contactLabel, loan?.contact.orEmpty()) }
    val amount = remember(loan) { moneyField(amountLabel, loan?.amountMinor) }
    val currency = remember(loan) { FormField(currencyLabel, loan?.currency.orEmpty()) }
    val note = remember(loan) { FormField(noteLabel, loan?.note.orEmpty()) }
    var direction by remember(loan) { mutableStateOf(loan?.direction ?: initialDirection) }
    var hasDue by remember(loan) { mutableStateOf(loan?.dueEpochDay != null) }
    var due by remember(loan) { mutableStateOf(loan?.dueEpochDay?.let { LocalDate.ofEpochDay(it) } ?: today.plusMonths(1)) }
    var remind by remember(loan) { mutableStateOf(loan?.remind ?: true) }
    var closed by remember(loan) { mutableStateOf(loan?.closed ?: false) }
    var viaAccount by remember(loan) { mutableStateOf(true) }
    var accountId by remember(loan) { mutableStateOf(state.defaultAccountId) }
    // Валюта, совпадающая с основной, хранится как «основная», чтобы долг участвовал в расчётах.
    val foreignCurrency = currency.text.takeIf { it.isNotEmpty() && it != state.currency }

    FormDialog(
        title = stringResource(if (loan == null) Res.string.new_loan else Res.string.edit_loan),
        fields = listOf(person, contact, amount, currency, note),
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
                contact = contact.text,
                currency = foreignCurrency,
                repayments = loan?.repayments.orEmpty(),
            )
            val bookOn = accountId.takeIf { loan == null && viaAccount && foreignCurrency == null }
            onIntent(PlanIntent.SaveLoan(saved, isNew = loan == null, accountId = bookOn))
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
        if (loan == null && state.accounts.isNotEmpty() && foreignCurrency == null) {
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
        if (foreignCurrency != null) {
            Text(stringResource(Res.string.loan_foreign_currency_hint), style = MaterialTheme.typography.bodySmall, color = OneUi.Warning)
        }
        if (loan != null) {
            SwitchRow(title = stringResource(Res.string.loan_closed), checked = closed, onCheckedChange = { closed = it })
            RepaymentHistory(loan, loan.currencyOr(state.currency), onDeleteRepayment)
        }
        Text(stringResource(Res.string.loan_hint), style = MaterialTheme.typography.bodySmall, color = OneUi.OnSurfaceDim)
    }
}

/** История частичных возвратов; удаление возврата откатывает и его операцию по счёту. */
@Composable
private fun RepaymentHistory(loan: Loan, currency: String, onDelete: (LoanRepayment) -> Unit) {
    Text(stringResource(Res.string.loan_repayments), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 4.dp))
    if (loan.repayments.isEmpty()) {
        Text(stringResource(Res.string.loan_repayments_empty), style = MaterialTheme.typography.bodySmall, color = OneUi.OnSurfaceDim)
        return
    }
    loan.repayments.sortedByDescending { it.epochDay }.forEach { repayment ->
        var armed by remember(repayment.id) { mutableStateOf(false) }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(Money.format(repayment.amountMinor, currency), style = MaterialTheme.typography.bodyMedium)
                val details = listOfNotNull(
                    LocalDate.ofEpochDay(repayment.epochDay).format(DATE_FORMAT),
                    stringResource(Res.string.loan_repayment_booked).takeIf { repayment.transactionId != null },
                    repayment.note.takeIf { it.isNotBlank() },
                )
                Text(details.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = OneUi.OnSurfaceDim)
            }
            TextButton(onClick = { if (armed) onDelete(repayment) else armed = true }) {
                Text(stringResource(if (armed) Res.string.action_delete_confirm else Res.string.action_delete), color = OneUi.Negative)
            }
        }
    }
}

@Composable
private fun RepayDialog(loan: Loan, state: PlanState, onDismiss: () -> Unit, onConfirm: (Long, String?, Boolean, String) -> Unit) {
    val amountLabel = stringResource(Res.string.field_amount)
    val noteLabel = stringResource(Res.string.field_note)
    val amount = remember(loan) { moneyField(amountLabel, loan.remainingMinor) }
    val note = remember(loan) { FormField(noteLabel) }
    val inBase = loan.currency.isNullOrBlank()
    var book by remember(loan) { mutableStateOf(inBase && state.accounts.isNotEmpty()) }
    var accountId by remember(loan) { mutableStateOf(state.defaultAccountId) }
    val currency = loan.currencyOr(state.currency)
    val value = amount.money ?: 0
    FormDialog(
        title = stringResource(
            if (loan.direction == LoanDirection.LENT) Res.string.loan_got_back_from else Res.string.loan_paid_back_to,
            loan.person,
        ),
        fields = listOf(amount, note),
        onDismiss = onDismiss,
        confirmEnabled = value in 1..loan.remainingMinor,
        onConfirm = { onConfirm(value, accountId, book, note.text) },
    ) {
        Text(
            stringResource(Res.string.loan_remaining_of, Money.formatCompact(loan.repaidMinor, currency), Money.formatCompact(loan.amountMinor, currency)),
            style = MaterialTheme.typography.bodySmall,
            color = OneUi.OnSurfaceDim,
        )
        if (value > loan.remainingMinor) {
            Text(stringResource(Res.string.loan_amount_exceeds, Money.format(loan.remainingMinor, currency)), style = MaterialTheme.typography.bodySmall, color = OneUi.Negative)
        }
        if (inBase && state.accounts.isNotEmpty()) {
            SwitchRow(title = stringResource(Res.string.loan_book_to_account), checked = book, onCheckedChange = { book = it })
            if (book) {
                ChoiceRow(stringResource(Res.string.field_account), state.accounts.map { it.id }, accountId, { id ->
                    state.accounts.firstOrNull { it.id == id }?.name.orEmpty()
                }) { accountId = it }
            }
        }
    }
}

private val DATE_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.getDefault())
