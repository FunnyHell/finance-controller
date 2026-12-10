package com.financecontroller.feature.planning

import com.financecontroller.core.domain.model.Loan
import com.financecontroller.core.domain.repository.LoanRepository
import com.financecontroller.core.domain.usecase.CreditCards
import com.financecontroller.core.domain.usecase.DeleteLoanRepaymentUseCase
import com.financecontroller.core.domain.usecase.LoanTotals
import com.financecontroller.core.domain.usecase.Loans
import com.financecontroller.core.domain.usecase.RecordLoanRepaymentUseCase
import java.time.LocalDate
import com.financecontroller.core.domain.usecase.SaveLoanUseCase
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
    /** Debts from the planner plus credit cards that carry debt (ids start with [CreditCards.DEBT_PREFIX]). */
    val debts: List<Debt> = emptyList(),
    val loans: List<Loan> = emptyList(),
    val categories: List<Category> = emptyList(),
    val accounts: List<Account> = emptyList(),
    val strategy: DebtStrategy = DebtStrategy.AVALANCHE,
    val extraMonthlyMinor: Long = 0,
    val whatIf: WhatIfResult? = null,
) {
    val currency: String get() = snapshot.settings.currencySymbol

    /** Сегодняшний день из снимка; до первой загрузки — системная дата. */
    val today: LocalDate get() = snapshot.today.takeIf { it != LocalDate.MIN } ?: LocalDate.now()

    /** Счёт по умолчанию для проводок по долгам. */
    val defaultAccountId: String?
        get() = accounts.firstOrNull { it.id == snapshot.settings.defaultAccountId }?.id ?: accounts.firstOrNull { it.isLiquid }?.id ?: accounts.firstOrNull()?.id

    val loanTotals: LoanTotals get() = Loans.totals(loans, currency, today)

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
    data class SaveCreditTerms(val accountId: String, val aprBps: Int?, val minPaymentMinor: Long?) : PlanIntent
    data class SaveLoan(val loan: Loan, val isNew: Boolean, val accountId: String?) : PlanIntent
    data class DeleteLoan(val id: String) : PlanIntent
    data class RepayLoan(val id: String, val amountMinor: Long, val accountId: String?, val bookToAccount: Boolean, val note: String) : PlanIntent
    data class DeleteRepayment(val id: String) : PlanIntent
}

@HiltViewModel
class PlanViewModel @Inject constructor(
    observeSnapshot: ObserveFinanceSnapshotUseCase,
    private val accounts: AccountRepository,
    categories: CategoryRepository,
    private val loans: LoanRepository,
    private val saveLoan: SaveLoanUseCase,
    private val repayLoan: RecordLoanRepaymentUseCase,
    private val deleteRepayment: DeleteLoanRepaymentUseCase,
    private val obligations: ObligationRepository,
    private val incomes: IncomeScheduleRepository,
    private val debts: DebtRepository,
    private val markPaid: MarkObligationPaidUseCase,
) : MviViewModel<PlanState, PlanIntent, Nothing>(PlanState()) {

    private data class Lists(
        val obligations: List<Obligation>,
        val incomes: List<IncomeSchedule>,
        val debts: List<Debt>,
        val loans: List<Loan>,
    )

    init {
        val lists = combine(obligations.observeAll(), incomes.observeAll(), debts.observeAll(), loans.observeAll()) { o, i, d, l ->
            Lists(o, i, d, l)
        }
        viewModelScope.launch {
            combine(observeSnapshot(), lists, accounts.observeAll(), categories.observeAll()) { snapshot, l, accountList, categoryList ->
                val allDebts = l.debts + CreditCards.asDebts(accountList)
                setState {
                    copy(
                        snapshot = snapshot,
                        obligations = l.obligations,
                        incomes = l.incomes,
                        debts = allDebts,
                        loans = l.loans,
                        accounts = accountList,
                        categories = categoryList,
                        whatIf = simulate(allDebts, strategy, extraMonthlyMinor),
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
            is PlanIntent.SaveCreditTerms -> viewModelScope.launch {
                current.accounts.firstOrNull { it.id == intent.accountId }?.let { card ->
                    accounts.upsert(card.copy(creditAprBps = intent.aprBps, creditMinPaymentMinor = intent.minPaymentMinor))
                }
            }
            is PlanIntent.SaveLoan -> viewModelScope.launch { saveLoan(intent.loan, intent.isNew, intent.accountId) }
            is PlanIntent.DeleteLoan -> viewModelScope.launch { loans.delete(intent.id) }
            is PlanIntent.RepayLoan -> viewModelScope.launch {
                repayLoan(intent.id, intent.amountMinor, intent.accountId, intent.bookToAccount, intent.note)
            }
            is PlanIntent.DeleteRepayment -> viewModelScope.launch { deleteRepayment(intent.id) }
        }
    }

    private fun simulate(debts: List<Debt>, strategy: DebtStrategy, extra: Long): WhatIfResult? =
        if (debts.none { it.balanceMinor > 0 }) null else DebtSimulator.whatIf(debts, strategy, extra)
}
