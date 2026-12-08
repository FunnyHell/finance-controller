package com.financecontroller.feature.transactions

import androidx.compose.ui.res.stringResource
import com.financecontroller.core.designsystem.R as Res
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.financecontroller.core.designsystem.EmptyHint
import com.financecontroller.core.designsystem.MviViewModel
import com.financecontroller.core.designsystem.OneUi
import com.financecontroller.core.designsystem.OneUiCard
import com.financecontroller.core.designsystem.PillButton
import com.financecontroller.core.designsystem.SelectableChip
import com.financecontroller.core.designsystem.VSpace
import com.financecontroller.core.domain.model.Account
import com.financecontroller.core.domain.model.Bucket
import com.financecontroller.core.domain.model.Category
import com.financecontroller.core.domain.model.Transaction
import com.financecontroller.core.domain.model.TransactionSource
import com.financecontroller.core.domain.model.TransactionType
import com.financecontroller.core.domain.repository.TransactionRepository
import com.financecontroller.core.domain.usecase.ObserveMonthlySummaryUseCase
import com.financecontroller.core.domain.repository.SettingsRepository
import com.financecontroller.core.domain.usecase.CreditCards
import com.financecontroller.core.domain.util.DomainText
import com.financecontroller.core.domain.util.Money
import com.financecontroller.core.domain.util.TimeProvider
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.launch

/** Ledger filters; the names double as deep-link values (financecontroller://ledger?filter=IMPULSE). */
enum class LedgerFilter {
    ALL, FIXED, DEBT, LIVING, IMPULSE, INCOME;

    fun matches(transaction: Transaction, categories: Map<String, Category>): Boolean {
        val bucket = transaction.categoryId?.let { categories[it]?.bucket } ?: Bucket.VARIABLE
        val expense = transaction.type == TransactionType.EXPENSE
        if (transaction.type == TransactionType.TRANSFER || transaction.type == TransactionType.LOAN_IN ||
            transaction.type == TransactionType.LOAN_OUT
        ) {
            return this == ALL
        }
        return when (this) {
            ALL -> true
            INCOME -> transaction.type == TransactionType.INCOME
            IMPULSE -> expense && transaction.isImpulse
            FIXED -> expense && !transaction.isImpulse && bucket == Bucket.FIXED
            DEBT -> expense && !transaction.isImpulse && bucket == Bucket.DEBT
            LIVING -> expense && !transaction.isImpulse && (bucket == Bucket.VARIABLE || bucket == Bucket.SAVINGS)
        }
    }

    companion object {
        fun parse(value: String?): LedgerFilter = entries.firstOrNull { it.name.equals(value, ignoreCase = true) } ?: ALL
    }
}

data class TransactionUi(
    val id: String,
    val title: String,
    val subtitle: String,
    val amountText: String,
    val isIncome: Boolean,
    val isImpulse: Boolean,
    val color: Color,
)

fun Transaction.toUi(
    categories: Map<String, Category>,
    accounts: Map<String, Account>,
    currency: String,
    zone: ZoneId,
): TransactionUi {
    val category = categoryId?.let { categories[it] }
    val income = type == TransactionType.INCOME
    if (type == TransactionType.TRANSFER) return transferUi(accounts, currency, zone)
    if (type == TransactionType.LOAN_IN || type == TransactionType.LOAN_OUT) return loanUi(accounts, currency, zone)
    val onCredit = CreditCards.isCreditPurchase(this, accounts)
    val title = when {
        merchant.isNotBlank() -> merchant
        income -> category?.name ?: incomeSource ?: DomainText.income
        isImpulse && category == null -> DomainText.impulse
        else -> category?.name ?: note.ifBlank { DomainText.uncategorized }
    }
    val date = Instant.ofEpochMilli(timestamp).atZone(zone).format(ROW_DATE)
    val details = listOfNotNull(
        date,
        accounts[accountId]?.name,
        category?.name?.takeIf { it != title },
        note.takeIf { it.isNotBlank() && it != title },
        DomainText.onCredit.takeIf { onCredit },
        DomainText.autoTag.takeIf { source == TransactionSource.NOTIFICATION },
    )
    return TransactionUi(
        id = id,
        title = title,
        subtitle = details.joinToString(" · "),
        amountText = (if (income) "+" else "−") + Money.format(amountMinor, currency),
        isIncome = income,
        isImpulse = isImpulse,
        color = when {
            income -> OneUi.Positive
            isImpulse -> OneUi.Impulse
            category != null -> Color(category.colorArgb)
            else -> OneUi.OnSurfaceDim
        },
    )
}

private fun Transaction.transferUi(accounts: Map<String, Account>, currency: String, zone: ZoneId): TransactionUi {
    val repayment = CreditCards.isRepayment(this, accounts)
    val route = (accounts[accountId]?.name ?: DomainText.account) + " → " + (accounts[transferAccountId]?.name ?: DomainText.account)
    val date = Instant.ofEpochMilli(timestamp).atZone(zone).format(ROW_DATE)
    return TransactionUi(
        id = id,
        title = merchant.ifBlank { if (repayment) DomainText.creditRepayment else DomainText.transfer },
        subtitle = listOfNotNull(date, route, note.takeIf { it.isNotBlank() }).joinToString(" · "),
        // A repayment is spending; any other transfer just moves money.
        amountText = (if (repayment) "−" else "⇄ ") + Money.format(amountMinor, currency),
        isIncome = false,
        isImpulse = false,
        color = if (repayment) OneUi.Negative else OneUi.Accent,
    )
}

/** Money given, taken or paid back on a personal loan; the person is kept in the merchant field. */
private fun Transaction.loanUi(accounts: Map<String, Account>, currency: String, zone: ZoneId): TransactionUi {
    val incoming = type == TransactionType.LOAN_IN
    val date = Instant.ofEpochMilli(timestamp).atZone(zone).format(ROW_DATE)
    return TransactionUi(
        id = id,
        title = merchant.ifBlank { DomainText.loan },
        subtitle = listOfNotNull(date, accounts[accountId]?.name, DomainText.loan, note.takeIf { it.isNotBlank() }).joinToString(" · "),
        amountText = (if (incoming) "+" else "−") + Money.format(amountMinor, currency),
        isIncome = false,
        isImpulse = false,
        color = OneUi.Warning,
    )
}

private val ROW_DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM, HH:mm")

@Composable
fun TransactionRow(
    item: TransactionUi,
    modifier: Modifier = Modifier,
    onDelete: (() -> Unit)? = null,
    onClick: (() -> Unit)? = null,
) {
    Row(
        modifier = modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(item.color))
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(item.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                item.subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = OneUi.OnSurfaceDim,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            item.amountText,
            style = MaterialTheme.typography.titleMedium,
            color = if (item.isIncome) OneUi.Positive else OneUi.OnSurface,
        )
        if (onDelete != null) {
            IconButton(onClick = onDelete) {
                Icon(Icons.Filled.Delete, contentDescription = stringResource(Res.string.action_delete), tint = OneUi.OnSurfaceDim)
            }
        }
    }
}

data class LedgerState(
    val month: YearMonth,
    val filter: LedgerFilter = LedgerFilter.ALL,
    val items: List<TransactionUi> = emptyList(),
    val totalText: String = "",
)

sealed interface LedgerIntent {
    data class SetFilter(val filter: LedgerFilter) : LedgerIntent
    data class ShiftMonth(val delta: Long) : LedgerIntent
    data class Delete(val id: String) : LedgerIntent
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class LedgerViewModel @Inject constructor(
    observeMonth: ObserveMonthlySummaryUseCase,
    settings: SettingsRepository,
    private val transactions: TransactionRepository,
    private val time: TimeProvider,
) : MviViewModel<LedgerState, LedgerIntent, Nothing>(LedgerState(YearMonth.from(time.today()))) {

    private val month = MutableStateFlow(YearMonth.from(time.today()))
    private val filter = MutableStateFlow(LedgerFilter.ALL)

    init {
        viewModelScope.launch {
            combine(month.flatMapLatest { observeMonth(it) }, filter, settings.settings) { summary, activeFilter, appSettings ->
                val categories = summary.categories.associateBy { it.id }
                val accounts = summary.accounts.associateBy { it.id }
                val visible = summary.transactions.filter { activeFilter.matches(it, categories) }
                // Totals follow the statistics: purchases on credit and plain transfers are not spending.
                val total = CreditCards.forStatistics(visible, summary.accounts)
                    .sumOf { if (it.type == TransactionType.INCOME) it.amountMinor else -it.amountMinor }
                LedgerState(
                    month = summary.month,
                    filter = activeFilter,
                    items = visible.map { it.toUi(categories, accounts, appSettings.currencySymbol, time.zone()) },
                    totalText = Money.format(total, appSettings.currencySymbol),
                )
            }.collect { next -> setState { next } }
        }
    }

    override fun onIntent(intent: LedgerIntent) {
        when (intent) {
            is LedgerIntent.SetFilter -> filter.value = intent.filter
            is LedgerIntent.ShiftMonth -> month.value = month.value.plusMonths(intent.delta)
            is LedgerIntent.Delete -> viewModelScope.launch { transactions.delete(intent.id) }
        }
    }
}

@Composable
fun LedgerScreen(
    modifier: Modifier = Modifier,
    initialFilter: LedgerFilter = LedgerFilter.ALL,
    onClose: (() -> Unit)? = null,
    viewModel: LedgerViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(initialFilter) { viewModel.onIntent(LedgerIntent.SetFilter(initialFilter)) }
    var editingId by remember { mutableStateOf<String?>(null) }
    editingId?.let { id -> TransactionEditorDialog(id, onDismiss = { editingId = null }) }

    Column(modifier = modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(top = 12.dp)) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(Res.string.ledger_title, monthTitle(state.month)), style = MaterialTheme.typography.titleLarge)
                Text("${state.filter.title()}: ${state.totalText}", style = MaterialTheme.typography.bodyMedium, color = OneUi.OnSurfaceDim)
            }
            PillButton("‹", { viewModel.onIntent(LedgerIntent.ShiftMonth(-1)) }, filled = false)
            Box(Modifier.size(8.dp))
            PillButton("›", { viewModel.onIntent(LedgerIntent.ShiftMonth(1)) }, filled = false)
            if (onClose != null) {
                Box(Modifier.size(8.dp))
                PillButton(stringResource(Res.string.action_close), onClose, filled = false)
            }
        }
        VSpace(10.dp)
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        ) {
            LedgerFilter.entries.forEach { filter ->
                SelectableChip(
                    text = filter.title(),
                    selected = filter == state.filter,
                    onClick = { viewModel.onIntent(LedgerIntent.SetFilter(filter)) },
                )
            }
        }
        VSpace(10.dp)
        OneUiCard(modifier = Modifier.fillMaxWidth().weight(1f), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp)) {
            if (state.items.isEmpty()) {
                EmptyHint(stringResource(Res.string.ledger_empty))
            } else {
                LazyColumn {
                    items(state.items, key = { it.id }) { item ->
                        TransactionRow(item, onClick = { editingId = item.id })
                    }
                }
            }
        }
        VSpace(12.dp)
    }
}
