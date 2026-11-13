package com.financecontroller.feature.sankey

import com.financecontroller.core.domain.util.DomainText
import androidx.compose.ui.geometry.Offset
import androidx.lifecycle.viewModelScope
import com.financecontroller.core.designsystem.MviViewModel
import com.financecontroller.core.designsystem.StrokeCodec
import com.financecontroller.core.domain.model.Bucket
import com.financecontroller.core.domain.model.TransactionType
import com.financecontroller.core.domain.repository.AnnotationRepository
import com.financecontroller.core.domain.repository.SettingsRepository
import com.financecontroller.core.domain.sankey.SankeyGraph
import com.financecontroller.core.domain.usecase.MonthlySummary
import com.financecontroller.core.domain.usecase.ObserveMonthlySummaryUseCase
import com.financecontroller.core.domain.util.Money
import com.financecontroller.core.domain.util.TimeProvider
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.YearMonth
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.launch

data class SankeyState(
    val month: YearMonth,
    val graph: SankeyGraph = SankeyGraph.EMPTY,
    val currency: String = "₽",
    val incomeMinor: Long = 0,
    val expenseMinor: Long = 0,
    val selectedNodeId: String? = null,
    /** Per node: the largest transactions behind it, shown in tooltips. */
    val breakdown: Map<String, List<String>> = emptyMap(),
    val annotating: Boolean = false,
    val strokes: List<List<Offset>> = emptyList(),
)

sealed interface SankeyIntent {
    data class ShiftMonth(val delta: Long) : SankeyIntent
    data class SelectNode(val id: String?) : SankeyIntent
    data class SetAnnotating(val value: Boolean) : SankeyIntent
    data class StrokesChanged(val strokes: List<List<Offset>>) : SankeyIntent
    data object ClearStrokes : SankeyIntent
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class SankeyViewModel @Inject constructor(
    observeMonth: ObserveMonthlySummaryUseCase,
    settings: SettingsRepository,
    private val annotations: AnnotationRepository,
    time: TimeProvider,
) : MviViewModel<SankeyState, SankeyIntent, Nothing>(SankeyState(YearMonth.from(time.today()))) {

    private val month = MutableStateFlow(YearMonth.from(time.today()))

    init {
        viewModelScope.launch {
            combine(month.flatMapLatest { observeMonth(it) }, settings.settings) { summary, appSettings -> summary to appSettings }
                .collect { (summary, appSettings) ->
                    setState {
                        copy(
                            month = summary.month,
                            graph = summary.graph,
                            currency = appSettings.currencySymbol,
                            incomeMinor = summary.incomeMinor,
                            expenseMinor = summary.expenseMinor,
                            selectedNodeId = selectedNodeId?.takeIf { id -> summary.graph.nodes.any { it.id == id } },
                            breakdown = buildBreakdown(summary, appSettings.currencySymbol),
                        )
                    }
                }
        }
        viewModelScope.launch {
            month.flatMapLatest { annotations.observe(annotationKey(it)) }
                .collect { encoded -> setState { copy(strokes = StrokeCodec.decode(encoded)) } }
        }
    }

    override fun onIntent(intent: SankeyIntent) {
        when (intent) {
            is SankeyIntent.ShiftMonth -> {
                month.value = month.value.plusMonths(intent.delta)
                setState { copy(selectedNodeId = null) }
            }
            is SankeyIntent.SelectNode -> setState { copy(selectedNodeId = if (selectedNodeId == intent.id) null else intent.id) }
            is SankeyIntent.SetAnnotating -> setState { copy(annotating = intent.value) }
            is SankeyIntent.StrokesChanged -> persist(intent.strokes)
            SankeyIntent.ClearStrokes -> persist(emptyList())
        }
    }

    private fun persist(strokes: List<List<Offset>>) {
        setState { copy(strokes = strokes) }
        val key = annotationKey(month.value)
        viewModelScope.launch { annotations.save(key, StrokeCodec.encode(strokes)) }
    }

    private fun annotationKey(month: YearMonth) = "sankey:$month"

    private fun buildBreakdown(summary: MonthlySummary, currency: String): Map<String, List<String>> {
        val categories = summary.categories.associateBy { it.id }
        val groups = HashMap<String, MutableList<Pair<String, Long>>>()
        fun add(nodeId: String, label: String, amount: Long) {
            groups.getOrPut(nodeId) { ArrayList() }.add(label to amount)
        }
        summary.transactions.forEach { tx ->
            val category = tx.categoryId?.let { categories[it] }
            val label = tx.merchant.ifBlank { tx.note.ifBlank { category?.name ?: tx.incomeSource ?: DomainText.uncategorized } }
            add("acc:${tx.accountId}", label, tx.amountMinor)
            if (tx.type == TransactionType.INCOME) {
                val source = tx.incomeSource?.takeIf { it.isNotBlank() } ?: category?.name ?: DomainText.otherIncome
                add("in:$source", label, tx.amountMinor)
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
            if (entries.size > top.size) lines + "+${entries.size - top.size} more" else lines
        }
    }

    private companion object {
        const val TOOLTIP_LINES = 4
    }
}
