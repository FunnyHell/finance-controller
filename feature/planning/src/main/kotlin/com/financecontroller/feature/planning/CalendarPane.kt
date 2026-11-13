package com.financecontroller.feature.planning

import androidx.compose.ui.res.stringResource
import com.financecontroller.core.designsystem.R as Res
import com.financecontroller.feature.transactions.PayDialog
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.financecontroller.core.designsystem.EmptyHint
import com.financecontroller.core.designsystem.MviViewModel
import com.financecontroller.core.designsystem.OneUi
import com.financecontroller.core.designsystem.OneUiCard
import com.financecontroller.core.designsystem.PillButton
import com.financecontroller.core.designsystem.SectionTitle
import com.financecontroller.core.designsystem.StatusPill
import com.financecontroller.core.designsystem.VSpace
import com.financecontroller.core.domain.engine.Schedule
import com.financecontroller.core.domain.model.TransactionType
import com.financecontroller.core.domain.repository.ObligationRepository
import com.financecontroller.core.domain.repository.TransactionRepository
import com.financecontroller.core.domain.usecase.MarkObligationPaidUseCase
import com.financecontroller.core.domain.usecase.ObserveFinanceSnapshotUseCase
import com.financecontroller.core.domain.usecase.ObserveMonthlySummaryUseCase
import com.financecontroller.core.domain.util.Money
import com.financecontroller.core.domain.util.TimeProvider
import com.financecontroller.feature.transactions.TransactionEditorDialog
import com.financecontroller.feature.transactions.TransactionRow
import com.financecontroller.feature.transactions.monthTitle
import com.financecontroller.feature.transactions.TransactionUi
import com.financecontroller.feature.transactions.toUi
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.launch

data class CalendarCell(
    val date: LocalDate,
    val inMonth: Boolean,
    val isToday: Boolean,
    val netMinor: Long?,
    val billsMinor: Long,
    val isGap: Boolean,
)

data class DayBill(val obligationId: String, val name: String, val amountMinor: Long)

data class CalendarState(
    val month: YearMonth,
    val selected: LocalDate,
    val cells: List<CalendarCell> = emptyList(),
    val currency: String = "₽",
    val incomeMinor: Long = 0,
    val expenseMinor: Long = 0,
    val safeTodayMinor: Long = 0,
    val liquidMinor: Long = 0,
    val gapDate: LocalDate? = null,
    val dayBills: List<DayBill> = emptyList(),
    val dayProjectedBalanceMinor: Long? = null,
    val dayTransactions: List<TransactionUi> = emptyList(),
    val monthTransactions: List<TransactionUi> = emptyList(),
)

sealed interface CalendarIntent {
    data class ShiftMonth(val delta: Long) : CalendarIntent
    data class Select(val date: LocalDate) : CalendarIntent
    data class MarkPaid(val obligationId: String, val amountMinor: Long? = null, val updateEstimate: Boolean = false) : CalendarIntent
    data class Delete(val transactionId: String) : CalendarIntent
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class CalendarViewModel @Inject constructor(
    observeMonth: ObserveMonthlySummaryUseCase,
    observeSnapshot: ObserveFinanceSnapshotUseCase,
    obligations: ObligationRepository,
    private val transactions: TransactionRepository,
    private val markPaid: MarkObligationPaidUseCase,
    private val time: TimeProvider,
) : MviViewModel<CalendarState, CalendarIntent, Nothing>(CalendarState(YearMonth.from(time.today()), time.today())) {

    private val month = MutableStateFlow(YearMonth.from(time.today()))
    private val selected = MutableStateFlow(time.today())

    init {
        viewModelScope.launch {
            combine(
                month.flatMapLatest { observeMonth(it) },
                observeSnapshot(),
                obligations.observeAll(),
                selected,
            ) { summary, snapshot, obligationList, selectedDate ->
                val today = snapshot.today
                val first = summary.month.atDay(1)
                val gridStart = first.minusDays((first.dayOfWeek.value - 1).toLong())
                val gridEnd = gridStart.plusDays(GRID_CELLS.toLong())

                val bills = HashMap<LocalDate, MutableList<DayBill>>()
                obligationList.forEach { obligation ->
                    Schedule.obligationOccurrences(obligation, today, maxOf(gridEnd, today.plusDays(1))).forEach { date ->
                        bills.getOrPut(date) { ArrayList() }.add(DayBill(obligation.id, obligation.name, obligation.amountMinor))
                    }
                }
                val runwayByDate = snapshot.runway.days.associateBy { it.date }
                val categories = summary.categories.associateBy { it.id }
                val accounts = summary.accounts.associateBy { it.id }
                val currency = snapshot.settings.currencySymbol
                val zone = time.zone()
                val ui = summary.transactions.map { tx ->
                    Instant.ofEpochMilli(tx.timestamp).atZone(zone).toLocalDate() to tx.toUi(categories, accounts, currency, zone)
                }

                CalendarState(
                    month = summary.month,
                    selected = selectedDate,
                    cells = (0 until GRID_CELLS).map { index ->
                        val date = gridStart.plusDays(index.toLong())
                        CalendarCell(
                            date = date,
                            inMonth = YearMonth.from(date) == summary.month,
                            isToday = date == today,
                            netMinor = summary.dailyNet[date],
                            billsMinor = bills[date]?.sumOf { it.amountMinor } ?: 0,
                            isGap = runwayByDate[date]?.isGap == true,
                        )
                    },
                    currency = currency,
                    incomeMinor = summary.incomeMinor,
                    expenseMinor = summary.expenseMinor,
                    safeTodayMinor = snapshot.safeToSpend.remainingTodayMinor,
                    liquidMinor = snapshot.liquidBalanceMinor,
                    gapDate = snapshot.runway.firstGapDate,
                    dayBills = bills[selectedDate].orEmpty(),
                    dayProjectedBalanceMinor = runwayByDate[selectedDate]?.balanceMinor,
                    dayTransactions = ui.filter { it.first == selectedDate }.map { it.second },
                    monthTransactions = ui.map { it.second },
                )
            }.collect { next -> setState { next } }
        }
    }

    override fun onIntent(intent: CalendarIntent) {
        when (intent) {
            is CalendarIntent.ShiftMonth -> month.value = month.value.plusMonths(intent.delta)
            is CalendarIntent.Select -> selected.value = intent.date
            is CalendarIntent.MarkPaid -> viewModelScope.launch { markPaid(intent.obligationId, intent.amountMinor, intent.updateEstimate) }
            is CalendarIntent.Delete -> viewModelScope.launch { transactions.delete(intent.transactionId) }
        }
    }

    private companion object {
        const val GRID_CELLS = 42
    }
}

private val SELECTED_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("EEEE, d MMMM")

/**
 * Tablet master pane: monthly cash-flow calendar, the agenda of the selected day and the
 * transaction list.
 */
@Composable
fun CalendarPane(
    onQuickEntry: (TransactionType) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: CalendarViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var editingId by remember { mutableStateOf<String?>(null) }
    editingId?.let { id -> TransactionEditorDialog(id, onDismiss = { editingId = null }) }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            OneUiCard(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(Res.string.safe_to_spend_today), style = MaterialTheme.typography.bodyMedium, color = OneUi.OnSurfaceDim)
                        Text(
                            Money.formatCompact(state.safeTodayMinor, state.currency),
                            style = MaterialTheme.typography.displayMedium,
                            color = if (state.safeTodayMinor < 0) OneUi.Negative else OneUi.OnSurface,
                        )
                        Text(
                            stringResource(Res.string.balance_amount, Money.formatCompact(state.liquidMinor, state.currency)),
                            style = MaterialTheme.typography.bodyMedium,
                            color = OneUi.OnSurfaceDim,
                        )
                    }
                    Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        PillButton(stringResource(Res.string.add_expense), { onQuickEntry(TransactionType.EXPENSE) })
                        PillButton(stringResource(Res.string.add_income), { onQuickEntry(TransactionType.INCOME) }, color = OneUi.Positive)
                    }
                }
                if (state.gapDate != null) {
                    VSpace(10.dp)
                    StatusPill(stringResource(Res.string.cash_gap_on, state.gapDate?.format(DateTimeFormatter.ofPattern("d MMM")).orEmpty()), OneUi.Negative)
                }
            }
        }
        item {
            OneUiCard(Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 6.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text(monthTitle(state.month), style = MaterialTheme.typography.titleLarge)
                        Text(
                            "+${Money.formatCompact(state.incomeMinor, state.currency)}   −${Money.formatCompact(state.expenseMinor, state.currency)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = OneUi.OnSurfaceDim,
                        )
                    }
                    PillButton("‹", { viewModel.onIntent(CalendarIntent.ShiftMonth(-1)) }, filled = false, minHeight = 40.dp)
                    Box(Modifier.size(8.dp))
                    PillButton("›", { viewModel.onIntent(CalendarIntent.ShiftMonth(1)) }, filled = false, minHeight = 40.dp)
                }
                VSpace(8.dp)
                Row(Modifier.fillMaxWidth()) {
                    java.time.DayOfWeek.entries.map { it.getDisplayName(java.time.format.TextStyle.SHORT_STANDALONE, java.util.Locale.getDefault()) }.forEach { label ->
                        Text(
                            label,
                            style = MaterialTheme.typography.labelSmall,
                            color = OneUi.OnSurfaceDim,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                state.cells.chunked(7).forEach { week ->
                    Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        week.forEach { cell ->
                            DayCell(
                                cell = cell,
                                selected = cell.date == state.selected,
                                currency = state.currency,
                                modifier = Modifier.weight(1f),
                                onClick = { viewModel.onIntent(CalendarIntent.Select(cell.date)) },
                            )
                        }
                    }
                }
            }
        }
        item {
            OneUiCard(Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)) {
                SectionTitle(stringResource(Res.string.agenda_for, state.selected.format(SELECTED_FORMAT)))
                state.dayProjectedBalanceMinor?.let { balance ->
                    Text(
                        stringResource(Res.string.projected_after_day, Money.formatCompact(balance, state.currency)),
                        style = MaterialTheme.typography.bodyMedium,
                        color = OneUi.OnSurfaceDim,
                        modifier = Modifier.padding(start = 8.dp, bottom = 4.dp),
                    )
                }
                if (state.dayBills.isEmpty() && state.dayTransactions.isEmpty()) EmptyHint(stringResource(Res.string.nothing_on_day))
                var paying by remember { mutableStateOf<DayBill?>(null) }
                paying?.let { bill ->
                    PayDialog(bill.name, bill.amountMinor, { paying = null }) { amount, update ->
                        viewModel.onIntent(CalendarIntent.MarkPaid(bill.obligationId, amount, update))
                        paying = null
                    }
                }
                state.dayBills.forEach { bill ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                        Text(bill.name, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(Money.formatCompact(bill.amountMinor, state.currency), style = MaterialTheme.typography.titleMedium)
                        PillButton(
                            stringResource(Res.string.action_paid),
                            { paying = bill },
                            Modifier.padding(start = 10.dp),
                            filled = false,
                            minHeight = 40.dp,
                        )
                    }
                }
                state.dayTransactions.forEach { item ->
                    TransactionRow(item, onClick = { editingId = item.id })
                }
            }
        }
        item { SectionTitle(stringResource(Res.string.transactions_this_month)) }
        if (state.monthTransactions.isEmpty()) {
            item { EmptyHint(stringResource(Res.string.no_transactions_month)) }
        }
        items(state.monthTransactions, key = { it.id }) { item ->
            TransactionRow(item, Modifier.padding(horizontal = 8.dp), onClick = { editingId = item.id })
        }
    }
}

@Composable
private fun DayCell(cell: CalendarCell, selected: Boolean, currency: String, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    val borderColor = when {
        selected -> OneUi.Accent
        cell.isGap -> OneUi.Negative
        cell.isToday -> OneUi.OnSurfaceDim
        else -> Color.Transparent
    }
    Column(
        modifier = modifier
            .height(62.dp)
            .clip(shape)
            .background(if (selected) OneUi.Accent.copy(alpha = 0.18f) else OneUi.SurfaceHigh.copy(alpha = if (cell.inMonth) 1f else 0.35f))
            .border(1.dp, borderColor, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            cell.date.dayOfMonth.toString(),
            style = MaterialTheme.typography.labelLarge,
            color = if (cell.inMonth) OneUi.OnSurface else OneUi.OnSurfaceDim,
        )
        val net = cell.netMinor
        if (net != null && net != 0L) {
            Text(
                (if (net > 0) "+" else "−") + compact(kotlin.math.abs(net)),
                fontSize = 10.sp,
                color = if (net > 0) OneUi.Positive else OneUi.OnSurfaceDim,
                maxLines = 1,
            )
        }
        if (cell.billsMinor > 0) {
            Text("● " + compact(cell.billsMinor), fontSize = 10.sp, color = OneUi.Warning, maxLines = 1)
        }
    }
}

/** 1 250 000 minor → "12.5k": keeps calendar cells readable. */
private fun compact(minor: Long): String {
    val units = minor / 100
    return when {
        units >= 1_000_000 -> "%.1fM".format(java.util.Locale.ROOT, units / 1_000_000.0)
        units >= 10_000 -> "${units / 1000}k"
        units >= 1_000 -> "%.1fk".format(java.util.Locale.ROOT, units / 1000.0)
        else -> units.toString()
    }
}
