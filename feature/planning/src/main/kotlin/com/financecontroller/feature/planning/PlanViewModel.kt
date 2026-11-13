package com.financecontroller.feature.planning

import androidx.lifecycle.viewModelScope
import com.financecontroller.core.designsystem.MviViewModel
import com.financecontroller.core.domain.engine.DebtSimulator
import com.financecontroller.core.domain.engine.DebtStrategy
import com.financecontroller.core.domain.engine.WhatIfResult
import com.financecontroller.core.domain.model.Account
import com.financecontroller.core.domain.model.Category
import com.financecontroller.core.domain.model.Debt
import com.financecontroller.core.domain.model.IncomeSchedule
import com.financecontroller.core.domain.model.Obligation
import com.financecontroller.core.domain.repository.AccountRepository
import com.financecontroller.core.domain.repository.CategoryRepository
import com.financecontroller.core.domain.repository.DebtRepository
import com.financecontroller.core.domain.repository.IncomeScheduleRepository
import com.financecontroller.core.domain.repository.ObligationRepository
import com.financecontroller.core.domain.usecase.FinanceSnapshot
import com.financecontroller.core.domain.usecase.MarkObligationPaidUseCase
import com.financecontroller.core.domain.usecase.ObserveFinanceSnapshotUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

data class PlanState(
    val snapshot: FinanceSnapshot = FinanceSnapshot.EMPTY,
    val obligations: List<Obligation> = emptyList(),
    val incomes: List<IncomeSchedule> = emptyList(),
    val debts: List<Debt> = emptyList(),
    val categories: List<Category> = emptyList(),
    val accounts: List<Account> = emptyList(),
    val strategy: DebtStrategy = DebtStrategy.AVALANCHE,
    val extraMonthlyMinor: Long = 0,
    val whatIf: WhatIfResult? = null,
) {
    val currency: String get() = snapshot.settings.currencySymbol

    /** Upper bound of the what-if slider: a month of discretionary allowance, with a sensible floor. */
    val sliderMaxMinor: Long
        get() {
            val monthlySurplus = snapshot.safeToSpend.dailyAllowanceMinor.coerceAtLeast(0) * 30
            val floor = debts.sumOf { it.minPaymentMinor }.coerceAtLeast(1_000_00)
            return maxOf(monthlySurplus, floor, extraMonthlyMinor)
        }
}

sealed interface PlanIntent {
    data class SaveObligation(val value: Obligation) : PlanIntent
    data class DeleteObligation(val id: String) : PlanIntent
    data class MarkPaid(val id: String, val amountMinor: Long? = null, val updateEstimate: Boolean = false) : PlanIntent
    data class SaveIncome(val value: IncomeSchedule) : PlanIntent
    data class DeleteIncome(val id: String) : PlanIntent
    data class SaveDebt(val value: Debt) : PlanIntent
    data class DeleteDebt(val id: String) : PlanIntent
    data class SetStrategy(val value: DebtStrategy) : PlanIntent
    data class SetExtra(val minor: Long) : PlanIntent
}

@HiltViewModel
class PlanViewModel @Inject constructor(
    observeSnapshot: ObserveFinanceSnapshotUseCase,
    accounts: AccountRepository,
    categories: CategoryRepository,
    private val obligations: ObligationRepository,
    private val incomes: IncomeScheduleRepository,
    private val debts: DebtRepository,
    private val markPaid: MarkObligationPaidUseCase,
) : MviViewModel<PlanState, PlanIntent, Nothing>(PlanState()) {

    private data class Lists(
        val obligations: List<Obligation>,
        val incomes: List<IncomeSchedule>,
        val debts: List<Debt>,
    )

    init {
        val lists = combine(obligations.observeAll(), incomes.observeAll(), debts.observeAll()) { o, i, d ->
            Lists(o, i, d)
        }
        viewModelScope.launch {
            combine(observeSnapshot(), lists, accounts.observeAll(), categories.observeAll()) { snapshot, l, accountList, categoryList ->
                setState {
                    copy(
                        snapshot = snapshot,
                        obligations = l.obligations,
                        incomes = l.incomes,
                        debts = l.debts,
                        accounts = accountList,
                        categories = categoryList,
                        whatIf = simulate(l.debts, strategy, extraMonthlyMinor),
                    )
                }
            }.collect { }
        }
    }

    override fun onIntent(intent: PlanIntent) {
        when (intent) {
            is PlanIntent.SaveObligation -> viewModelScope.launch { obligations.upsert(intent.value) }
            is PlanIntent.DeleteObligation -> viewModelScope.launch { obligations.delete(intent.id) }
            is PlanIntent.MarkPaid -> viewModelScope.launch { markPaid(intent.id, intent.amountMinor, intent.updateEstimate) }
            is PlanIntent.SaveIncome -> viewModelScope.launch { incomes.upsert(intent.value) }
            is PlanIntent.DeleteIncome -> viewModelScope.launch { incomes.delete(intent.id) }
            is PlanIntent.SaveDebt -> viewModelScope.launch { debts.upsert(intent.value) }
            is PlanIntent.DeleteDebt -> viewModelScope.launch { debts.delete(intent.id) }
            is PlanIntent.SetStrategy -> setState {
                copy(strategy = intent.value, whatIf = simulate(debts, intent.value, extraMonthlyMinor))
            }
            is PlanIntent.SetExtra -> setState {
                copy(extraMonthlyMinor = intent.minor, whatIf = simulate(debts, strategy, intent.minor))
            }
        }
    }

    private fun simulate(debts: List<Debt>, strategy: DebtStrategy, extra: Long): WhatIfResult? =
        if (debts.none { it.balanceMinor > 0 }) null else DebtSimulator.whatIf(debts, strategy, extra)
}
