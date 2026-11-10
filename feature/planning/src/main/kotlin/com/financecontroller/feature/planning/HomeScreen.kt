package com.financecontroller.feature.planning

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.financecontroller.core.designsystem.EmptyHint
import com.financecontroller.core.designsystem.MviViewModel
import com.financecontroller.core.designsystem.OneUi
import com.financecontroller.core.designsystem.OneUiCard
import com.financecontroller.core.designsystem.OneUiSplitScaffold
import com.financecontroller.core.designsystem.PillButton
import com.financecontroller.core.designsystem.SectionTitle
import com.financecontroller.core.designsystem.StatusPill
import com.financecontroller.core.designsystem.VSpace
import com.financecontroller.core.domain.model.TransactionType
import com.financecontroller.core.domain.repository.AccountRepository
import com.financecontroller.core.domain.repository.CategoryRepository
import com.financecontroller.core.domain.repository.TransactionRepository
import com.financecontroller.core.domain.usecase.AgendaItem
import com.financecontroller.core.domain.usecase.FinanceSnapshot
import com.financecontroller.core.domain.usecase.MarkObligationPaidUseCase
import com.financecontroller.core.domain.usecase.ObserveFinanceSnapshotUseCase
import com.financecontroller.core.domain.util.Money
import com.financecontroller.core.domain.util.TimeProvider
import com.financecontroller.feature.transactions.TransactionRow
import com.financecontroller.feature.transactions.TransactionUi
import com.financecontroller.feature.transactions.toUi
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.format.DateTimeFormatter
import javax.inject.Inject
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

data class HomeState(
    val snapshot: FinanceSnapshot = FinanceSnapshot.EMPTY,
    val recent: List<TransactionUi> = emptyList(),
    val loaded: Boolean = false,
)

sealed interface HomeIntent {
    data class MarkPaid(val obligationId: String, val amountMinor: Long? = null, val updateEstimate: Boolean = false) : HomeIntent
    data class DeleteTransaction(val id: String) : HomeIntent
}

@HiltViewModel
class HomeViewModel @Inject constructor(
    observeSnapshot: ObserveFinanceSnapshotUseCase,
    accounts: AccountRepository,
    categories: CategoryRepository,
    private val transactions: TransactionRepository,
    private val markPaid: MarkObligationPaidUseCase,
    private val time: TimeProvider,
) : MviViewModel<HomeState, HomeIntent, Nothing>(HomeState()) {

    init {
        viewModelScope.launch {
            combine(
                observeSnapshot(),
                transactions.observeRecent(RECENT_LIMIT),
                accounts.observeAll(),
                categories.observeAll(),
            ) { snapshot, recent, accountList, categoryList ->
                val categoryMap = categoryList.associateBy { it.id }
                val accountMap = accountList.associateBy { it.id }
                HomeState(
                    snapshot = snapshot,
                    recent = recent.map { it.toUi(categoryMap, accountMap, snapshot.settings.currencySymbol, time.zone()) },
                    loaded = true,
                )
            }.collect { next -> setState { next } }
        }
    }

    override fun onIntent(intent: HomeIntent) {
        when (intent) {
            is HomeIntent.MarkPaid -> viewModelScope.launch { markPaid(intent.obligationId, intent.amountMinor, intent.updateEstimate) }
            is HomeIntent.DeleteTransaction -> viewModelScope.launch { transactions.delete(intent.id) }
        }
    }

    private companion object {
        const val RECENT_LIMIT = 30
    }
}

private val DAY_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM")

/**
 * Phone home screen. The upper part is the viewing area with today's allowance; every control
 * sits in the lower interaction area within thumb reach.
 */
@Composable
fun HomeScreen(
    onQuickEntry: (TransactionType) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: HomeViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snapshot = state.snapshot
    val currency = snapshot.settings.currencySymbol
    val safe = snapshot.safeToSpend

    OneUiSplitScaffold(
        modifier = modifier.statusBarsPadding(),
        viewing = {
            Column(modifier = Modifier.fillMaxWidth().padding(bottom = 18.dp)) {
                Text("Safe to spend today", style = MaterialTheme.typography.titleMedium, color = OneUi.OnSurfaceDim)
                Text(
                    text = Money.formatCompact(safe.remainingTodayMinor, currency),
                    style = MaterialTheme.typography.displayLarge,
                    color = if (safe.remainingTodayMinor < 0) OneUi.Negative else OneUi.OnSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "of ${Money.formatCompact(safe.dailyAllowanceMinor, currency)} a day · " +
                        "${safe.daysUntilIncome} d to income · balance ${Money.formatCompact(snapshot.liquidBalanceMinor, currency)}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = OneUi.OnSurfaceDim,
                )
                VSpace(10.dp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (snapshot.runway.hasGap) {
                        StatusPill("Cash gap on ${snapshot.runway.firstGapDate?.format(DAY_FORMAT)}", OneUi.Negative)
                    } else if (state.loaded) {
                        StatusPill("Bills covered", OneUi.Positive)
                    }
                    if (safe.committedMinor > 0) {
                        StatusPill("Reserved ${Money.formatCompact(safe.committedMinor, currency)}", OneUi.Accent)
                    }
                }
            }
        },
        interaction = {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        PillButton("+ Expense", { onQuickEntry(TransactionType.EXPENSE) }, Modifier.weight(1f), minHeight = 56.dp)
                        PillButton(
                            "+ Income",
                            { onQuickEntry(TransactionType.INCOME) },
                            Modifier.weight(1f),
                            color = OneUi.Positive,
                            minHeight = 56.dp,
                        )
                    }
                }
                item {
                    OneUiCard(Modifier.fillMaxWidth()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Runway · 30 days", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                            Text(
                                "low " + Money.formatCompact(snapshot.runway.minBalanceMinor, currency),
                                style = MaterialTheme.typography.bodySmall,
                                color = if (snapshot.runway.hasGap) OneUi.Negative else OneUi.OnSurfaceDim,
                            )
                        }
                        RunwayChart(snapshot.runway, Modifier.fillMaxWidth().height(84.dp).padding(top = 8.dp))
                    }
                }
                item { AgendaCard(snapshot.agenda, currency) { id, amount, update -> viewModel.onIntent(HomeIntent.MarkPaid(id, amount, update)) } }
                item {
                    OneUiCard(Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)) {
                        SectionTitle("Recent")
                        if (state.recent.isEmpty()) EmptyHint("Nothing logged yet. Tap + Expense to start.")
                        state.recent.take(12).forEach { item ->
                            TransactionRow(item, onDelete = { viewModel.onIntent(HomeIntent.DeleteTransaction(item.id)) })
                        }
                    }
                }
            }
        },
    )
}

@Composable
internal fun AgendaCard(agenda: List<AgendaItem>, currency: String, modifier: Modifier = Modifier, onPaid: (String, Long, Boolean) -> Unit) {
    var paying by remember { mutableStateOf<AgendaItem?>(null) }
    paying?.let { item ->
        PayDialog(item.name, item.amountMinor, { paying = null }) { amount, update ->
            onPaid(item.obligationId, amount, update)
            paying = null
        }
    }
    OneUiCard(modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)) {
        SectionTitle("Upcoming bills")
        if (agenda.isEmpty()) EmptyHint("No bills in the next 30 days. Add them in Plan.")
        agenda.take(8).forEach { item ->
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(item.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val countdown = when {
                        item.overdue -> "overdue ${-item.daysLeft} d"
                        item.daysLeft == 0 -> "today"
                        item.daysLeft == 1 -> "tomorrow"
                        else -> "in ${item.daysLeft} d"
                    }
                    Text(
                        "$countdown · ${item.date.format(DAY_FORMAT)} · ${item.bucket.label}",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (item.overdue || item.daysLeft <= 1) OneUi.Warning else OneUi.OnSurfaceDim,
                    )
                }
                Text(Money.formatCompact(item.amountMinor, currency), style = MaterialTheme.typography.titleMedium)
                PillButton("Paid", { paying = item }, Modifier.padding(start = 10.dp), filled = false, minHeight = 40.dp)
            }
        }
    }
}
