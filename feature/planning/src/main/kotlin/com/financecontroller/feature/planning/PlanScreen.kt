package com.financecontroller.feature.planning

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
import com.financecontroller.core.domain.model.Student
import com.financecontroller.core.domain.util.Money
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.UUID

private enum class PlanTab(val label: String) {
    BILLS("Bills"), INCOME("Income"), TUTORING("Tutoring"), DEBTS("Debts"), RUNWAY("Runway"), AUDIT("Audit")
}

private val DATE_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM")

/** Planning hub for the phone: bills, income, tutoring ledger, debt planner, runway and audit. */
@Composable
fun PlanScreen(modifier: Modifier = Modifier, viewModel: PlanViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var tabName by rememberSaveable { mutableStateOf(PlanTab.BILLS.name) }
    val tab = PlanTab.valueOf(tabName)

    Column(modifier = modifier.fillMaxSize().statusBarsPadding().padding(horizontal = 16.dp)) {
        Text("Plan", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(top = 12.dp, start = 4.dp))
        VSpace(8.dp)
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        ) {
            PlanTab.entries.forEach { entry ->
                SelectableChip(entry.label, entry == tab, { tabName = entry.name })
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
                    PlanTab.TUTORING -> TutoringSection(state, viewModel::onIntent)
                    PlanTab.DEBTS -> DebtPlannerSection(state, viewModel::onIntent)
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
        VSpace(12.dp)
        TutoringSection(state, viewModel::onIntent)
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
        SectionTitle("Fixed obligations", trailing = { PillButton("Add", { creating = true }, filled = false, minHeight = 36.dp) })
        val open = state.obligations.filter { !(it.recurrence == Recurrence.NONE && it.isPaid) }
        if (open.isEmpty()) EmptyHint("Rent, loan payments, utilities and subscriptions go here. They are reserved before the daily allowance is computed.")
        open.forEach { obligation ->
            val due = LocalDate.ofEpochDay(obligation.dueEpochDay)
            Row(
                modifier = Modifier.fillMaxWidth().clickable { editing = obligation }.padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(obligation.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        "${due.format(DATE_FORMAT)} · ${obligation.recurrence.label} · ${obligation.bucket.label}",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (today != LocalDate.MIN && due.isBefore(today)) OneUi.Warning else OneUi.OnSurfaceDim,
                    )
                }
                Text(Money.formatCompact(obligation.amountMinor, state.currency), style = MaterialTheme.typography.titleMedium)
                PillButton("Paid", { paying = obligation }, Modifier.padding(start = 10.dp), filled = false, minHeight = 40.dp)
            }
        }
    }

    if (creating || editing != null) {
        val obligation = editing
        val name = remember(obligation) { FormField("Name", obligation?.name.orEmpty()) }
        val amount = remember(obligation) { moneyField("Amount", obligation?.amountMinor) }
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
            title = if (obligation == null) "New obligation" else "Edit obligation",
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
                        ),
                    ),
                )
                close()
            },
        ) {
            DateChip("Due", due) { due = it }
            ChoiceRow("Repeats", Recurrence.entries.toList(), recurrence, { it.label }) { recurrence = it }
            ChoiceRow("Bucket", listOf(Bucket.FIXED, Bucket.DEBT), bucket, { it.label }) {
                bucket = it
                categoryId = null
            }
            val bucketCategories = state.categories.filter { it.bucket == bucket }
            if (bucketCategories.size > 1) {
                ChoiceRow("Category", bucketCategories.map { it.id }, categoryId ?: bucketCategories.first().id, { id ->
                    bucketCategories.firstOrNull { it.id == id }?.name.orEmpty()
                }) { categoryId = it }
            }
            if (bucket == Bucket.DEBT && state.debts.isNotEmpty()) {
                ChoiceRow<String?>("Pays down", listOf<String?>(null) + state.debts.map { it.id }, debtId, { id ->
                    state.debts.firstOrNull { it.id == id }?.name ?: "None"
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
        SectionTitle("Expected income", trailing = { PillButton("Add", { creating = true }, filled = false, minHeight = 36.dp) })
        if (state.incomes.isEmpty()) EmptyHint("Add salary or other scheduled income. The next date sets how many days the balance has to last.")
        state.incomes.forEach { income ->
            Row(
                modifier = Modifier.fillMaxWidth().clickable { editing = income }.padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(income.name, style = MaterialTheme.typography.bodyLarge)
                    Text(
                        "${LocalDate.ofEpochDay(income.nextEpochDay).format(DATE_FORMAT)} · ${income.recurrence.label}",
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
        val name = remember(income) { FormField("Name", income?.name.orEmpty()) }
        val amount = remember(income) { moneyField("Amount", income?.amountMinor) }
        var next by remember(income) { mutableStateOf(income?.let { LocalDate.ofEpochDay(it.nextEpochDay) } ?: today.takeIf { it != LocalDate.MIN } ?: LocalDate.now()) }
        var recurrence by remember(income) { mutableStateOf(income?.recurrence ?: Recurrence.MONTHLY) }
        val close = {
            creating = false
            editing = null
        }
        FormDialog(
            title = if (income == null) "New income" else "Edit income",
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
            DateChip("Next", next) { next = it }
            ChoiceRow("Repeats", Recurrence.entries.toList(), recurrence, { it.label }) { recurrence = it }
        }
    }
}

@Composable
internal fun TutoringSection(state: PlanState, onIntent: (PlanIntent) -> Unit) {
    var editing by remember { mutableStateOf<Student?>(null) }
    var creating by remember { mutableStateOf(false) }
    val today = state.snapshot.today

    OneUiCard(Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)) {
        SectionTitle("Tutoring ledger", trailing = { PillButton("Add", { creating = true }, filled = false, minHeight = 36.dp) })
        if (state.students.isEmpty()) EmptyHint("Track prepaid lesson packages. When one lesson is left, the expected renewal joins the runway forecast.")
        state.students.forEach { student ->
            val renewal = if (today != LocalDate.MIN) Schedule.anticipatedRenewal(student, today) else null
            Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { editing = student }) {
                    Column(Modifier.weight(1f)) {
                        Text(student.name, style = MaterialTheme.typography.bodyLarge)
                        Text(
                            "${student.packageSize} prepaid / ${student.lessonsRemaining} remaining · " +
                                Money.formatCompact(student.packagePriceMinor, state.currency),
                            style = MaterialTheme.typography.bodySmall,
                            color = if (student.lessonsRemaining <= 1) OneUi.Warning else OneUi.OnSurfaceDim,
                        )
                    }
                    if (renewal != null) StatusPill("renewal ~${renewal.format(DATE_FORMAT)}", OneUi.Positive)
                }
                VSpace(6.dp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PillButton(
                        "Lesson done",
                        { onIntent(PlanIntent.CompleteLesson(student.id)) },
                        enabled = student.lessonsRemaining > 0,
                        minHeight = 40.dp,
                    )
                    PillButton("Package paid", { onIntent(PlanIntent.RenewPackage(student.id)) }, filled = false, color = OneUi.Positive, minHeight = 40.dp)
                }
            }
        }
    }

    if (creating || editing != null) {
        val student = editing
        val name = remember(student) { FormField("Student", student?.name.orEmpty()) }
        val size = remember(student) { numberField("Lessons in a package", student?.packageSize ?: 8) }
        val remaining = remember(student) { numberField("Lessons remaining", student?.lessonsRemaining ?: 8) }
        val price = remember(student) { moneyField("Package price", student?.packagePriceMinor) }
        val perWeek = remember(student) { numberField("Lessons per week", student?.lessonsPerWeek ?: 1) }
        val close = {
            creating = false
            editing = null
        }
        FormDialog(
            title = if (student == null) "New student" else "Edit student",
            fields = listOf(name, size, remaining, price, perWeek),
            onDismiss = close,
            confirmEnabled = name.text.isNotEmpty() && size.int != null,
            onDelete = student?.let { { onIntent(PlanIntent.DeleteStudent(it.id)); close() } },
            onConfirm = {
                onIntent(
                    PlanIntent.SaveStudent(
                        Student(
                            id = student?.id ?: UUID.randomUUID().toString(),
                            name = name.text,
                            packageSize = (size.int ?: 1).coerceAtLeast(1),
                            lessonsRemaining = (remaining.int ?: 0).coerceAtLeast(0),
                            packagePriceMinor = price.money ?: 0,
                            lessonsPerWeek = (perWeek.int ?: 1).coerceAtLeast(1),
                        ),
                    ),
                )
                close()
            },
        )
    }
}

@Composable
private fun RunwaySection(state: PlanState) {
    val runway = state.snapshot.runway
    OneUiCard(Modifier.fillMaxWidth()) {
        SectionTitle("Cash flow runway · 30 days")
        if (runway.hasGap) {
            StatusPill(
                "Cash gap warning: balance falls below the ${Money.formatCompact(runway.safetyBufferMinor, state.currency)} buffer on " +
                    "${runway.firstGapDate?.format(DATE_FORMAT)}",
                OneUi.Negative,
                Modifier.fillMaxWidth(),
            )
        } else {
            StatusPill("No cash gap projected", OneUi.Positive)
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
                                RunwayEventKind.ANTICIPATED_RENEWAL -> OneUi.Positive.copy(alpha = 0.7f)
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
