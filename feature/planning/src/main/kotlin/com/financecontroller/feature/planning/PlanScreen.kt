package com.financecontroller.feature.planning

import androidx.compose.ui.res.stringResource
import com.financecontroller.core.designsystem.R as Res
import com.financecontroller.feature.transactions.FormField
import com.financecontroller.feature.transactions.moneyField
import com.financecontroller.feature.transactions.FormDialog
import com.financecontroller.feature.transactions.DateChip
import com.financecontroller.feature.transactions.ChoiceRow
import com.financecontroller.feature.transactions.PayDialog
import com.financecontroller.feature.transactions.title
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.financecontroller.core.designsystem.EmptyHint
import com.financecontroller.core.designsystem.OneUi
import com.financecontroller.core.designsystem.OneUiCard
import com.financecontroller.core.designsystem.PillButton
import com.financecontroller.core.designsystem.SectionTitle
import com.financecontroller.core.designsystem.SelectableChip
import com.financecontroller.core.designsystem.StatusPill
import com.financecontroller.core.designsystem.VSpace
import com.financecontroller.core.domain.engine.RunwayEventKind
import com.financecontroller.core.domain.engine.Schedule
import com.financecontroller.core.domain.model.Bucket
import com.financecontroller.core.domain.model.IncomeSchedule
import com.financecontroller.core.domain.model.Obligation
import com.financecontroller.core.domain.model.Recurrence
import com.financecontroller.core.domain.util.Money
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.UUID

private enum class PlanTab(val label: Int) {
    BILLS(Res.string.tab_bills), INCOME(Res.string.tab_income), DEBTS(Res.string.tab_debts), LOANS(Res.string.tab_loans), RUNWAY(Res.string.tab_runway), AUDIT(Res.string.tab_audit)
}

private val DATE_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM")

/** Planning hub for the phone: bills, income, debt planner, runway and audit. */
@Composable
fun PlanScreen(modifier: Modifier = Modifier, viewModel: PlanViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var tabName by rememberSaveable { mutableStateOf(PlanTab.BILLS.name) }
    val tab = PlanTab.valueOf(tabName)

    Column(modifier = modifier.fillMaxSize().statusBarsPadding().padding(horizontal = 16.dp)) {
        Text(stringResource(Res.string.nav_plan), style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(top = 12.dp, start = 4.dp))
        VSpace(8.dp)
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        ) {
            PlanTab.entries.forEach { entry ->
                SelectableChip(stringResource(entry.label), entry == tab, { tabName = entry.name })
            }
        }
        VSpace(10.dp)
        if (tab == PlanTab.AUDIT) {
            AuditPane(Modifier.fillMaxWidth().weight(1f))
        } else {
            Column(
                modifier = Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                when (tab) {
                    PlanTab.BILLS -> BillsSection(state, viewModel::onIntent)
                    PlanTab.INCOME -> IncomeSection(state, viewModel::onIntent)
                    PlanTab.DEBTS -> DebtPlannerSection(state, viewModel::onIntent)
                    PlanTab.LOANS -> LoansSection(state, viewModel::onIntent)
                    PlanTab.RUNWAY -> RunwaySection(state)
                    PlanTab.AUDIT -> Unit
                }
                VSpace(12.dp)
            }
        }
    }
}

/** Debt planner as a standalone pane for the tablet detail area. */
@Composable
fun DebtPlannerPane(modifier: Modifier = Modifier, viewModel: PlanViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    Column(modifier = modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp)) {
        DebtPlannerSection(state, viewModel::onIntent)
    }
}

/**
 * Раздел «Долги и займы» отдельной панелью планшета. [wide] раскладывает «Мне должны» и «Я должен»
 * в две колонки; в узком split-screen они идут друг под другом.
 */
@Composable
fun LoansPane(modifier: Modifier = Modifier, wide: Boolean = true, viewModel: PlanViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    Column(
        modifier = modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        LoansSection(state, viewModel::onIntent, wide = wide)
        VSpace(12.dp)
    }
}

/** Bills and income editors as a pane for the tablet. */
@Composable
fun CommitmentsPane(modifier: Modifier = Modifier, viewModel: PlanViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    Column(
        modifier = modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        BillsSection(state, viewModel::onIntent)
        IncomeSection(state, viewModel::onIntent)
        RunwaySection(state)
    }
}

@Composable
private fun BillsSection(state: PlanState, onIntent: (PlanIntent) -> Unit) {
    var editing by remember { mutableStateOf<Obligation?>(null) }
    var creating by remember { mutableStateOf(false) }
    var paying by remember { mutableStateOf<Obligation?>(null) }
    val today = state.snapshot.today

    paying?.let { bill ->
        PayDialog(
            name = bill.name,
            plannedMinor = bill.amountMinor,
            onDismiss = { paying = null },
            onConfirm = { amountMinor, updateEstimate ->
                onIntent(PlanIntent.MarkPaid(bill.id, amountMinor, updateEstimate))
                paying = null
            },
        )
    }

    OneUiCard(Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)) {
        SectionTitle(stringResource(Res.string.fixed_obligations), trailing = { PillButton(stringResource(Res.string.action_add), { creating = true }, filled = false, minHeight = 36.dp) })
        val open = state.obligations.filter { !(it.recurrence == Recurrence.NONE && it.isPaid) }
        if (open.isEmpty()) EmptyHint(stringResource(Res.string.obligations_empty))
        open.forEach { obligation ->
            val due = LocalDate.ofEpochDay(obligation.dueEpochDay)
            Row(
                modifier = Modifier.fillMaxWidth().clickable { editing = obligation }.padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(obligation.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        "${due.format(DATE_FORMAT)} · ${obligation.recurrence.title()} · ${obligation.bucket.title()}",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (today != LocalDate.MIN && due.isBefore(today)) OneUi.Warning else OneUi.OnSurfaceDim,
                    )
                }
                Text(Money.formatCompact(obligation.amountMinor, state.currency), style = MaterialTheme.typography.titleMedium)
                PillButton(stringResource(Res.string.action_paid), { paying = obligation }, Modifier.padding(start = 10.dp), filled = false, minHeight = 40.dp)
            }
        }
    }

    if (creating || editing != null) {
        val obligation = editing
        val nameLabel = stringResource(Res.string.field_name)
        val amountLabel = stringResource(Res.string.field_amount)
        val recurrenceNames = Recurrence.entries.associateWith { it.title() }
        val bucketNames = Bucket.entries.associateWith { it.title() }
        val noneLabel = stringResource(Res.string.none)
        val name = remember(obligation) { FormField(nameLabel, obligation?.name.orEmpty()) }
        val amount = remember(obligation) { moneyField(amountLabel, obligation?.amountMinor) }
        var due by remember(obligation) { mutableStateOf(obligation?.let { LocalDate.ofEpochDay(it.dueEpochDay) } ?: today.takeIf { it != LocalDate.MIN } ?: LocalDate.now()) }
        var recurrence by remember(obligation) { mutableStateOf(obligation?.recurrence ?: Recurrence.MONTHLY) }
        var bucket by remember(obligation) { mutableStateOf(obligation?.bucket ?: Bucket.FIXED) }
        var debtId by remember(obligation) { mutableStateOf(obligation?.debtId) }
        var categoryId by remember(obligation) { mutableStateOf(obligation?.categoryId) }
        val close = {
            creating = false
            editing = null
        }
        FormDialog(
            title = stringResource(if (obligation == null) Res.string.new_obligation else Res.string.edit_obligation),
            fields = listOf(name, amount),
            onDismiss = close,
            confirmEnabled = name.text.isNotEmpty() && amount.money != null,
            onDelete = obligation?.let { { onIntent(PlanIntent.DeleteObligation(it.id)); close() } },
            onConfirm = {
                val category = categoryId ?: state.categories.firstOrNull { it.bucket == bucket }?.id
                onIntent(
                    PlanIntent.SaveObligation(
                        Obligation(
                            id = obligation?.id ?: UUID.randomUUID().toString(),
                            name = name.text,
                            amountMinor = amount.money ?: 0,
                            bucket = bucket,
                            categoryId = category,
                            accountId = obligation?.accountId,
                            debtId = debtId.takeIf { bucket == Bucket.DEBT },
                            dueEpochDay = due.toEpochDay(),
                            recurrence = recurrence,
                            isPaid = false,
                            // A date picked by hand sets the day the bill returns to after shorter months.
                            dayOfMonth = if (obligation != null && due.toEpochDay() == obligation.dueEpochDay) {
                                obligation.dayOfMonth ?: due.dayOfMonth
                            } else {
                                due.dayOfMonth
                            },
                        ),
                    ),
                )
                close()
            },
        ) {
            DateChip(stringResource(Res.string.field_due), due) { due = it }
            ChoiceRow(stringResource(Res.string.field_repeats), Recurrence.entries.toList(), recurrence, { recurrenceNames.getValue(it) }) { recurrence = it }
            ChoiceRow(stringResource(Res.string.field_bucket), listOf(Bucket.FIXED, Bucket.DEBT), bucket, { bucketNames.getValue(it) }) {
                bucket = it
                categoryId = null
            }
            val bucketCategories = state.categories.filter { it.bucket == bucket }
            if (bucketCategories.size > 1) {
                ChoiceRow(stringResource(Res.string.field_category), bucketCategories.map { it.id }, categoryId ?: bucketCategories.first().id, { id ->
                    bucketCategories.firstOrNull { it.id == id }?.name.orEmpty()
                }) { categoryId = it }
            }
            if (bucket == Bucket.DEBT && state.debts.isNotEmpty()) {
                ChoiceRow<String?>(stringResource(Res.string.field_pays_down), listOf<String?>(null) + state.debts.map { it.id }, debtId, { id ->
                    state.debts.firstOrNull { it.id == id }?.name ?: noneLabel
                }) { debtId = it }
            }
        }
    }
}

@Composable
private fun IncomeSection(state: PlanState, onIntent: (PlanIntent) -> Unit) {
    var editing by remember { mutableStateOf<IncomeSchedule?>(null) }
    var creating by remember { mutableStateOf(false) }
    val today = state.snapshot.today

    OneUiCard(Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)) {
        SectionTitle(stringResource(Res.string.expected_income), trailing = { PillButton(stringResource(Res.string.action_add), { creating = true }, filled = false, minHeight = 36.dp) })
        if (state.incomes.isEmpty()) EmptyHint(stringResource(Res.string.incomes_empty))
        state.incomes.forEach { income ->
            Row(
                modifier = Modifier.fillMaxWidth().clickable { editing = income }.padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(income.name, style = MaterialTheme.typography.bodyLarge)
                    Text(
                        "${(if (today != LocalDate.MIN) Schedule.nextIncomeOccurrence(income, today) else LocalDate.ofEpochDay(income.nextEpochDay))?.format(DATE_FORMAT) ?: "—"} · ${income.recurrence.title()}",
                        style = MaterialTheme.typography.bodySmall,
                        color = OneUi.OnSurfaceDim,
                    )
                }
                Text("+" + Money.formatCompact(income.amountMinor, state.currency), style = MaterialTheme.typography.titleMedium, color = OneUi.Positive)
            }
        }
    }

    if (creating || editing != null) {
        val income = editing
        val nameLabel = stringResource(Res.string.field_name)
        val amountLabel = stringResource(Res.string.field_amount)
        val recurrenceNames = Recurrence.entries.associateWith { it.title() }
        val name = remember(income) { FormField(nameLabel, income?.name.orEmpty()) }
        val amount = remember(income) { moneyField(amountLabel, income?.amountMinor) }
        var next by remember(income) { mutableStateOf(income?.let { LocalDate.ofEpochDay(it.nextEpochDay) } ?: today.takeIf { it != LocalDate.MIN } ?: LocalDate.now()) }
        var recurrence by remember(income) { mutableStateOf(income?.recurrence ?: Recurrence.MONTHLY) }
        val close = {
            creating = false
            editing = null
        }
        FormDialog(
            title = stringResource(if (income == null) Res.string.new_income else Res.string.edit_income),
            fields = listOf(name, amount),
            onDismiss = close,
            confirmEnabled = name.text.isNotEmpty() && amount.money != null,
            onDelete = income?.let { { onIntent(PlanIntent.DeleteIncome(it.id)); close() } },
            onConfirm = {
                onIntent(
                    PlanIntent.SaveIncome(
                        IncomeSchedule(
                            id = income?.id ?: UUID.randomUUID().toString(),
                            name = name.text,
                            amountMinor = amount.money ?: 0,
                            accountId = income?.accountId,
                            nextEpochDay = next.toEpochDay(),
                            recurrence = recurrence,
                        ),
                    ),
                )
                close()
            },
        ) {
            DateChip(stringResource(Res.string.field_next), next) { next = it }
            ChoiceRow(stringResource(Res.string.field_repeats), Recurrence.entries.toList(), recurrence, { recurrenceNames.getValue(it) }) { recurrence = it }
        }
    }
}

@Composable
private fun RunwaySection(state: PlanState) {
    val runway = state.snapshot.runway
    OneUiCard(Modifier.fillMaxWidth()) {
        SectionTitle(stringResource(Res.string.runway_section))
        if (runway.hasGap) {
            StatusPill(
                stringResource(
                    Res.string.cash_gap_warning,
                    Money.formatCompact(runway.safetyBufferMinor, state.currency),
                    runway.firstGapDate?.format(DATE_FORMAT).orEmpty(),
                ),
                OneUi.Negative,
                Modifier.fillMaxWidth(),
            )
        } else {
            StatusPill(stringResource(Res.string.no_cash_gap), OneUi.Positive)
        }
        RunwayChart(runway, Modifier.fillMaxWidth().height(140.dp).padding(top = 10.dp))
        VSpace(6.dp)
        runway.days.filter { it.events.isNotEmpty() }.forEach { day ->
            Row(modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(day.date.format(DATE_FORMAT), style = MaterialTheme.typography.bodyMedium, color = OneUi.OnSurfaceDim, modifier = Modifier.padding(end = 12.dp))
                Column(Modifier.weight(1f)) {
                    day.events.forEach { event ->
                        Text(
                            text = (if (event.amountMinor >= 0) "+" else "−") +
                                Money.formatCompact(kotlin.math.abs(event.amountMinor), state.currency) + "  " + event.label,
                            style = MaterialTheme.typography.bodyMedium,
                            color = when (event.kind) {
                                RunwayEventKind.INCOME -> OneUi.Positive
                                RunwayEventKind.OBLIGATION -> OneUi.OnSurface
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Text(
                    Money.formatCompact(day.balanceMinor, state.currency),
                    style = MaterialTheme.typography.titleMedium,
                    color = if (day.isGap) OneUi.Negative else OneUi.OnSurface,
                )
            }
        }
    }
}
