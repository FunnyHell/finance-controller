package com.financecontroller.feature.planning

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.Icon
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Velocity
import com.financecontroller.core.domain.model.Account
import com.financecontroller.core.domain.usecase.CreditCards
import com.financecontroller.feature.transactions.AccountIcon
import com.financecontroller.feature.transactions.QuickEntryRequest
import androidx.compose.ui.res.stringResource
import com.financecontroller.core.designsystem.R as Res
import com.financecontroller.feature.transactions.PayDialog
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
import androidx.compose.ui.platform.LocalContext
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
import com.financecontroller.feature.transactions.TransactionEditorDialog
import com.financecontroller.feature.transactions.TransactionRow
import com.financecontroller.feature.transactions.countdownText
import com.financecontroller.feature.transactions.title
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
    onRequest: (QuickEntryRequest) -> Unit = {},
    viewModel: HomeViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snapshot = state.snapshot
    val currency = snapshot.settings.currencySymbol
    val safe = snapshot.safeToSpend
    var editingId by remember { mutableStateOf<String?>(null) }
    editingId?.let { id -> TransactionEditorDialog(id, onDismiss = { editingId = null }) }

    OneUiSplitScaffold(
        modifier = modifier.statusBarsPadding(),
        viewing = {
            Column(modifier = Modifier.fillMaxWidth().padding(bottom = 18.dp)) {
                Text(stringResource(Res.string.safe_to_spend_today), style = MaterialTheme.typography.titleMedium, color = OneUi.OnSurfaceDim)
                Text(
                    text = Money.formatCompact(safe.remainingTodayMinor, currency),
                    style = MaterialTheme.typography.displayLarge,
                    color = if (safe.remainingTodayMinor < 0) OneUi.Negative else OneUi.OnSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = stringResource(
                        Res.string.home_allowance_line,
                        Money.formatCompact(safe.dailyAllowanceMinor, currency),
                        safe.daysUntilIncome,
                        Money.formatCompact(snapshot.liquidBalanceMinor, currency),
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = OneUi.OnSurfaceDim,
                )
                VSpace(10.dp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (snapshot.runway.hasGap) {
                        StatusPill(stringResource(Res.string.cash_gap_on, snapshot.runway.firstGapDate?.format(DAY_FORMAT).orEmpty()), OneUi.Negative)
                    } else if (state.loaded) {
                        StatusPill(stringResource(Res.string.bills_covered), OneUi.Positive)
                    }
                    if (safe.committedMinor > 0) {
                        StatusPill(stringResource(Res.string.reserved_amount, Money.formatCompact(safe.committedMinor, currency)), OneUi.Accent)
                    }
                }
            }
        },
        interaction = {
            var accountsOpen by rememberSaveable { mutableStateOf(false) }
            val listState = rememberLazyListState()
            val pullThreshold = with(LocalDensity.current) { 56.dp.toPx() }
            // Pulling the list down at its top opens the accounts; pushing it up at its top closes them.
            val pull = remember(listState) {
                object : NestedScrollConnection {
                    var dragged = 0f

                    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                        val atTop = listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0
                        if (source == NestedScrollSource.UserInput && accountsOpen && atTop && available.y < 0) {
                            dragged += available.y
                            if (dragged < -pullThreshold / 2) {
                                accountsOpen = false
                                dragged = 0f
                            }
                            return available
                        }
                        return Offset.Zero
                    }

                    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                        if (source == NestedScrollSource.UserInput && available.y > 0 && !accountsOpen) {
                            dragged += available.y
                            if (dragged > pullThreshold) {
                                accountsOpen = true
                                dragged = 0f
                            }
                        } else if (available.y <= 0f && !accountsOpen) {
                            dragged = 0f
                        }
                        return Offset.Zero
                    }

                    override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                        dragged = 0f
                        return Velocity.Zero
                    }
                }
            }
            Column(Modifier.fillMaxSize()) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                ) {
                    PillButton(stringResource(Res.string.add_expense), { onQuickEntry(TransactionType.EXPENSE) }, Modifier.weight(1f), minHeight = 56.dp)
                    PillButton(
                        stringResource(Res.string.add_income),
                        { onQuickEntry(TransactionType.INCOME) },
                        Modifier.weight(1f),
                        color = OneUi.Positive,
                        minHeight = 56.dp,
                    )
                }
                AccountsHandle(
                    accounts = snapshot.accounts,
                    currency = currency,
                    open = accountsOpen,
                    onToggle = { accountsOpen = !accountsOpen },
                    onDrag = { down -> accountsOpen = down },
                )
                Box(
                    Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
                        .background(OneUi.Sheet),
                ) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize().nestedScroll(pull),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item {
                    androidx.compose.animation.AnimatedVisibility(visible = accountsOpen, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                        AccountsBreakdown(
                            accounts = snapshot.accounts,
                            currency = currency,
                            onPayCard = { account -> onRequest(QuickEntryRequest(TransactionType.TRANSFER, account.debtMinor, account.id)) },
                            onTransfer = { onQuickEntry(TransactionType.TRANSFER) },
                        )
                    }
                }
                item {
                    OneUiCard(Modifier.fillMaxWidth()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(Res.string.runway_30_days), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                            Text(
                                stringResource(Res.string.low_amount, Money.formatCompact(snapshot.runway.minBalanceMinor, currency)),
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
                        SectionTitle(stringResource(Res.string.recent))
                        if (state.recent.isEmpty()) EmptyHint(stringResource(Res.string.recent_empty))
                        state.recent.take(12).forEach { item ->
                            TransactionRow(item, onClick = { editingId = item.id })
                        }
                    }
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
        SectionTitle(stringResource(Res.string.upcoming_bills))
        if (agenda.isEmpty()) EmptyHint(stringResource(Res.string.upcoming_bills_empty))
        agenda.take(8).forEach { item ->
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(item.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val countdown = countdownText(LocalContext.current, item.daysLeft, item.overdue)
                    Text(
                        "$countdown · ${item.date.format(DAY_FORMAT)} · ${item.bucket.title()}",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (item.overdue || item.daysLeft <= 1) OneUi.Warning else OneUi.OnSurfaceDim,
                    )
                }
                Text(Money.formatCompact(item.amountMinor, currency), style = MaterialTheme.typography.titleMedium)
                PillButton(stringResource(Res.string.action_paid), { paying = item }, Modifier.padding(start = 10.dp), filled = false, minHeight = 40.dp)
            }
        }
    }
}

/** The hint under the entry buttons: an arrow to pull and the money across all accounts. */
@Composable
private fun AccountsHandle(accounts: List<Account>, currency: String, open: Boolean, onToggle: () -> Unit, onDrag: (Boolean) -> Unit) {
    val rotation by animateFloatAsState(if (open) 180f else 0f, label = "handle")
    val own = ownMoney(accounts)
    val debt = CreditCards.totalDebt(accounts)
    var dragged by remember { mutableStateOf(0f) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggle)
            .pointerInput(Unit) {
                detectVerticalDragGestures(
                    onDragStart = { dragged = 0f },
                    onVerticalDrag = { _, amount -> dragged += amount },
                    onDragEnd = { if (kotlin.math.abs(dragged) > 24.dp.toPx()) onDrag(dragged > 0) },
                )
            }
            .padding(top = 6.dp, bottom = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            stringResource(Res.string.accounts_total, Money.formatCompact(own, currency)) +
                if (debt > 0) "  ·  " + stringResource(Res.string.debt_amount, Money.formatCompact(debt, currency)) else "",
            style = MaterialTheme.typography.labelMedium,
            color = OneUi.OnSurfaceDim,
        )
        Icon(
            Icons.Filled.KeyboardArrowDown,
            contentDescription = stringResource(if (open) Res.string.accounts_hide else Res.string.accounts_show),
            tint = OneUi.OnSurfaceDim,
            modifier = Modifier.rotate(rotation),
        )
    }
}

/** Own money: everything except credit card debt; an overpaid credit card counts with its surplus. */
private fun ownMoney(accounts: List<Account>): Long =
    accounts.filter { !it.isCredit }.sumOf { it.balanceMinor } + accounts.filter { it.isCredit }.sumOf { it.balanceMinor.coerceAtLeast(0) }

@Composable
private fun AccountsBreakdown(accounts: List<Account>, currency: String, onPayCard: (Account) -> Unit, onTransfer: () -> Unit) {
    OneUiCard(Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)) {
        SectionTitle(
            stringResource(Res.string.accounts),
            trailing = if (accounts.size > 1) {
                { PillButton(stringResource(Res.string.type_transfer), onTransfer, filled = false, minHeight = 36.dp) }
            } else {
                null
            },
        )
        accounts.forEach { account ->
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                AccountIcon(account, size = 40.dp)
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(account.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (account.isCredit) {
                        Text(
                            stringResource(Res.string.credit_available, Money.formatCompact(account.availableMinor, currency)),
                            style = MaterialTheme.typography.bodySmall,
                            color = OneUi.OnSurfaceDim,
                        )
                    } else {
                        Text(account.type.title(), style = MaterialTheme.typography.bodySmall, color = OneUi.OnSurfaceDim)
                    }
                }
                if (account.isCredit && account.debtMinor > 0) {
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            stringResource(Res.string.debt_amount, Money.formatCompact(account.debtMinor, currency)),
                            style = MaterialTheme.typography.titleMedium,
                            color = OneUi.Negative,
                        )
                        Text(
                            stringResource(Res.string.pay_off),
                            style = MaterialTheme.typography.labelLarge,
                            color = OneUi.Accent,
                            modifier = Modifier.clickable { onPayCard(account) }.padding(top = 2.dp),
                        )
                    }
                } else {
                    Text(
                        Money.formatCompact(if (account.isCredit) account.balanceMinor.coerceAtLeast(0) else account.balanceMinor, currency),
                        style = MaterialTheme.typography.titleMedium,
                        color = if (account.balanceMinor < 0) OneUi.Negative else OneUi.OnSurface,
                    )
                }
            }
        }
        Text(stringResource(Res.string.accounts_pull_hint), style = MaterialTheme.typography.bodySmall, color = OneUi.OnSurfaceDim)
    }
}
