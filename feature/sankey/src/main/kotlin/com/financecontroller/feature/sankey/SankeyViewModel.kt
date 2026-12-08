package com.financecontroller.feature.sankey

import androidx.compose.ui.geometry.Offset
import androidx.lifecycle.viewModelScope
import com.financecontroller.core.designsystem.MviViewModel
import com.financecontroller.core.designsystem.StrokeCodec
import com.financecontroller.core.domain.model.Account
import com.financecontroller.core.domain.model.Bucket
import com.financecontroller.core.domain.model.Category
import com.financecontroller.core.domain.model.TransactionType
import com.financecontroller.core.domain.repository.AccountRepository
import com.financecontroller.core.domain.repository.AnnotationRepository
import com.financecontroller.core.domain.repository.CategoryRepository
import com.financecontroller.core.domain.repository.SettingsRepository
import com.financecontroller.core.domain.usecase.CreditCards
import com.financecontroller.core.domain.usecase.FlowReport
import com.financecontroller.core.domain.usecase.FlowReportCalculator
import com.financecontroller.core.domain.usecase.ObserveFlowReportUseCase
import com.financecontroller.core.domain.usecase.Period
import com.financecontroller.core.domain.usecase.PeriodKind
import com.financecontroller.core.domain.util.DomainText
import com.financecontroller.core.domain.util.Money
import com.financecontroller.core.domain.util.TimeProvider
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.LocalDate
import java.time.YearMonth
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** How the money flow is shown. */
enum class FlowView { GRAPH, TABLE, CHARTS }

data class SankeyState(
    val period: Period,
    val report: FlowReport? = null,
    val accounts: List<Account> = emptyList(),
    /** Accounts the report is limited to; empty means all accounts. */
    val accountIds: Set<String> = emptySet(),
    val view: FlowView = FlowView.GRAPH,
    val currency: String = "₽",
    val selectedNodeId: String? = null,
    /** Per node: the largest transactions behind it, shown in tooltips. */
    val breakdown: Map<String, List<String>> = emptyMap(),
    val annotating: Boolean = false,
    val strokes: List<List<Offset>> = emptyList(),
) {
    val incomeMinor: Long get() = report?.incomeMinor ?: 0
    val expenseMinor: Long get() = report?.expenseMinor ?: 0
}

sealed interface SankeyIntent {
    data class Shift(val delta: Int) : SankeyIntent
    data class SetPeriodKind(val kind: PeriodKind) : SankeyIntent
    data class SetCustomPeriod(val start: LocalDate, val endInclusive: LocalDate) : SankeyIntent
    data class ToggleAccount(val id: String) : SankeyIntent
    data object AllAccounts : SankeyIntent
    data class SetView(val view: FlowView) : SankeyIntent
    data class SelectNode(val id: String?) : SankeyIntent
    data class SetAnnotating(val value: Boolean) : SankeyIntent
    data class StrokesChanged(val strokes: List<List<Offset>>) : SankeyIntent
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class SankeyViewModel @Inject constructor(
    observeReport: ObserveFlowReportUseCase,
    accounts: AccountRepository,
    categories: CategoryRepository,
    settings: SettingsRepository,
    private val annotations: AnnotationRepository,
    private val time: TimeProvider,
) : MviViewModel<SankeyState, SankeyIntent, Nothing>(SankeyState(Period.of(PeriodKind.MONTH, time.today()))) {

    private data class Query(val period: Period, val accountIds: Set<String>)

    private val query = MutableStateFlow(Query(Period.of(PeriodKind.MONTH, time.today()), emptySet()))

    init {
        viewModelScope.launch {
            combine(
                query.flatMapLatest { q -> observeReport(q.period, q.accountIds) },
                accounts.observeAll(),
                categories.observeAll(),
                settings.settings,
            ) { report, accountList, categoryList, appSettings -> Loaded(report, accountList, categoryList, appSettings.currencySymbol) }
                .collect { loaded ->
                    setState {
                        copy(
                            period = loaded.report.period,
                            report = loaded.report,
                            accounts = loaded.accounts,
                            accountIds = accountIds.filterTo(HashSet()) { id -> loaded.accounts.any { it.id == id } },
                            currency = loaded.currency,
                            selectedNodeId = selectedNodeId?.takeIf { id -> loaded.report.graph.nodes.any { it.id == id } },
                            breakdown = buildBreakdown(loaded.report, loaded.categories, loaded.currency),
                        )
                    }
                }
        }
        viewModelScope.launch {
            query.map { annotationKey(it.period) }.flatMapLatest { annotations.observe(it) }
                .collect { encoded -> setState { copy(strokes = StrokeCodec.decode(encoded)) } }
        }
    }

    private data class Loaded(val report: FlowReport, val accounts: List<Account>, val categories: List<Category>, val currency: String)

    override fun onIntent(intent: SankeyIntent) {
        when (intent) {
            is SankeyIntent.Shift -> setPeriod(query.value.period.shift(intent.delta))
            is SankeyIntent.SetPeriodKind -> {
                // Switching the kind keeps the moment in view: the period around the current start, or today.
                val current = query.value.period
                val today = time.today()
                val anchor = if (!today.isBefore(current.start) && !today.isAfter(current.endInclusive)) today else current.start
                setPeriod(Period.of(intent.kind, anchor))
            }
            is SankeyIntent.SetCustomPeriod -> setPeriod(Period.custom(intent.start, intent.endInclusive))
            is SankeyIntent.ToggleAccount -> {
                val ids = query.value.accountIds
                val next = if (intent.id in ids) ids - intent.id else ids + intent.id
                // Selecting every account is the same as no filter.
                val normalised = if (next.size >= current.accounts.size) emptySet() else next
                query.value = query.value.copy(accountIds = normalised)
                setState { copy(accountIds = normalised, selectedNodeId = null) }
            }
            SankeyIntent.AllAccounts -> {
                query.value = query.value.copy(accountIds = emptySet())
                setState { copy(accountIds = emptySet(), selectedNodeId = null) }
            }
            is SankeyIntent.SetView -> setState { copy(view = intent.view, annotating = annotating && intent.view == FlowView.GRAPH) }
            is SankeyIntent.SelectNode -> setState { copy(selectedNodeId = if (selectedNodeId == intent.id) null else intent.id) }
            is SankeyIntent.SetAnnotating -> setState { copy(annotating = intent.value) }
            is SankeyIntent.StrokesChanged -> persist(intent.strokes)
        }
    }

    private fun setPeriod(period: Period) {
        query.value = query.value.copy(period = period)
        setState { copy(period = period, selectedNodeId = null) }
    }

    private fun persist(strokes: List<List<Offset>>) {
        setState { copy(strokes = strokes) }
        val key = annotationKey(query.value.period)
        viewModelScope.launch { annotations.save(key, StrokeCodec.encode(strokes)) }
    }

    /** Monthly notes keep their old key, so notes drawn before periods existed stay where they were. */
    private fun annotationKey(period: Period): String =
        if (period.kind == PeriodKind.MONTH) "sankey:${YearMonth.from(period.start)}"
        else "sankey:${period.kind.name.lowercase()}:${period.start}..${period.endInclusive}"

    private fun buildBreakdown(report: FlowReport, categoryList: List<Category>, currency: String): Map<String, List<String>> {
        val categories = CreditCards.withRepayment(categoryList).associateBy { it.id }
        val groups = HashMap<String, MutableList<Pair<String, Long>>>()
        fun add(nodeId: String, label: String, amount: Long) {
            groups.getOrPut(nodeId) { ArrayList() }.add(label to amount)
        }
        report.transactions.forEach { tx ->
            val category = tx.categoryId?.let { categories[it] }
            val label = tx.merchant.ifBlank { tx.note.ifBlank { category?.name ?: tx.incomeSource ?: DomainText.uncategorized } }
            add("acc:${tx.accountId}", label, tx.amountMinor)
            if (tx.type == TransactionType.INCOME) {
                add("in:${FlowReportCalculator.incomeName(tx, categories)}", label, tx.amountMinor)
            } else {
                val bucket = if (tx.isImpulse) Bucket.VARIABLE else category?.bucket ?: Bucket.VARIABLE
                add("bucket:${bucket.name}", label, tx.amountMinor)
                val leaf = when {
                    tx.isImpulse -> "leaf:impulse"
                    category != null -> "leaf:${category.id}"
                    else -> "leaf:uncategorized"
                }
                add(leaf, label, tx.amountMinor)
            }
        }
        return groups.mapValues { (_, entries) ->
            val top = entries.sortedByDescending { it.second }.take(TOOLTIP_LINES)
            val lines = top.map { (label, amount) -> "$label  ${Money.format(amount, currency)}" }
            if (entries.size > top.size) lines + "+${entries.size - top.size}" else lines
        }
    }

    private companion object {
        const val TOOLTIP_LINES = 4
    }
}
