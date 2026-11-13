package com.financecontroller.feature.transactions

import androidx.lifecycle.viewModelScope
import com.financecontroller.core.designsystem.MviViewModel
import com.financecontroller.core.domain.model.Account
import com.financecontroller.core.domain.model.Bucket
import com.financecontroller.core.domain.model.Category
import com.financecontroller.core.domain.model.TransactionSource
import com.financecontroller.core.domain.model.TransactionType
import com.financecontroller.core.domain.repository.AccountRepository
import com.financecontroller.core.domain.repository.CategoryRepository
import com.financecontroller.core.domain.repository.SettingsRepository
import com.financecontroller.core.domain.usecase.AddTransactionUseCase
import com.financecontroller.core.domain.usecase.ObserveFinanceSnapshotUseCase
import com.financecontroller.core.domain.util.ExpressionEvaluator
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

data class QuickEntryState(
    val type: TransactionType = TransactionType.EXPENSE,
    val source: TransactionSource = TransactionSource.MANUAL,
    val expression: String = "",
    val accounts: List<Account> = emptyList(),
    val categories: List<Category> = emptyList(),
    val selectedAccountId: String? = null,
    val selectedCategoryId: String? = null,
    val isImpulse: Boolean = false,
    val note: String = "",
    val merchant: String = "",
    val currency: String = "₽",
    val remainingTodayMinor: Long = 0,
    val saving: Boolean = false,
) {
    /** Null while the expression is empty or incomplete. */
    val amountMinor: Long? get() = ExpressionEvaluator.evaluateToMinor(expression)?.takeIf { it > 0 }
    val canSave: Boolean get() = amountMinor != null && selectedAccountId != null && !saving

    /** Categories that fit the current type: income categories for income, everything else for expenses. */
    val visibleCategories: List<Category>
        get() = categories.filter { (it.bucket == Bucket.INCOME) == (type == TransactionType.INCOME) }
}

sealed interface QuickEntryIntent {
    data class Start(
        val type: TransactionType,
        val source: TransactionSource,
        val presetAmountMinor: Long? = null,
        val presetMerchant: String? = null,
    ) : QuickEntryIntent
    data class Key(val symbol: Char) : QuickEntryIntent
    data object Backspace : QuickEntryIntent
    data object Clear : QuickEntryIntent
    data class SetType(val type: TransactionType) : QuickEntryIntent
    data class SelectAccount(val id: String) : QuickEntryIntent
    data class SelectCategory(val id: String) : QuickEntryIntent
    data class SetImpulse(val value: Boolean) : QuickEntryIntent
    data object Save : QuickEntryIntent
}

sealed interface QuickEntryEffect {
    data object Saved : QuickEntryEffect
}

@HiltViewModel
class QuickEntryViewModel @Inject constructor(
    accounts: AccountRepository,
    categories: CategoryRepository,
    settings: SettingsRepository,
    snapshot: ObserveFinanceSnapshotUseCase,
    private val addTransaction: AddTransactionUseCase,
) : MviViewModel<QuickEntryState, QuickEntryIntent, QuickEntryEffect>(QuickEntryState()) {

    init {
        viewModelScope.launch {
            combine(accounts.observeAll(), categories.observeAll(), settings.settings) { a, c, s -> Triple(a, c, s) }
                .collect { (accountList, categoryList, appSettings) ->
                    setState {
                        copy(
                            accounts = accountList,
                            categories = categoryList,
                            currency = appSettings.currencySymbol,
                            selectedAccountId = selectedAccountId?.takeIf { id -> accountList.any { it.id == id } }
                                ?: appSettings.defaultAccountId?.takeIf { id -> accountList.any { it.id == id } }
                                ?: accountList.firstOrNull()?.id,
                        )
                    }
                }
        }
        viewModelScope.launch {
            snapshot().collect { setState { copy(remainingTodayMinor = it.safeToSpend.remainingTodayMinor) } }
        }
    }

    override fun onIntent(intent: QuickEntryIntent) {
        when (intent) {
            is QuickEntryIntent.Start -> setState {
                copy(
                    type = intent.type,
                    source = intent.source,
                    expression = intent.presetAmountMinor?.let(::minorToExpression) ?: "",
                    merchant = intent.presetMerchant.orEmpty(),
                    isImpulse = false,
                    selectedCategoryId = null,
                    saving = false,
                )
            }
            is QuickEntryIntent.Key -> setState { copy(expression = appendKey(expression, intent.symbol)) }
            QuickEntryIntent.Backspace -> setState { copy(expression = expression.dropLast(1)) }
            QuickEntryIntent.Clear -> setState { copy(expression = "") }
            is QuickEntryIntent.SetType -> setState {
                copy(
                    type = intent.type,
                    isImpulse = isImpulse && intent.type == TransactionType.EXPENSE,
                    selectedCategoryId = selectedCategoryId.takeIf { intent.type == type },
                )
            }
            is QuickEntryIntent.SelectAccount -> setState { copy(selectedAccountId = intent.id) }
            is QuickEntryIntent.SelectCategory -> setState {
                copy(selectedCategoryId = if (selectedCategoryId == intent.id) null else intent.id)
            }
            is QuickEntryIntent.SetImpulse -> setState { copy(isImpulse = intent.value) }
            QuickEntryIntent.Save -> save()
        }
    }

    private fun save() {
        val snapshot = current
        val amount = snapshot.amountMinor ?: return
        if (!snapshot.canSave) return
        val category = snapshot.visibleCategories.firstOrNull { it.id == snapshot.selectedCategoryId }
        setState { copy(saving = true) }
        viewModelScope.launch {
            val stored = addTransaction(
                type = snapshot.type,
                amountMinor = amount,
                accountId = snapshot.selectedAccountId,
                categoryId = category?.id,
                isImpulse = snapshot.isImpulse,
                note = snapshot.note,
                merchant = snapshot.merchant,
                source = snapshot.source,
                incomeSource = category?.name?.takeIf { snapshot.type == TransactionType.INCOME },
            )
            setState { copy(saving = false, expression = if (stored != null) "" else expression, isImpulse = false, selectedCategoryId = null, merchant = "") }
            if (stored != null) emit(QuickEntryEffect.Saved)
        }
    }

    private fun appendKey(expression: String, symbol: Char): String {
        if (expression.length >= MAX_LENGTH) return expression
        val last = expression.lastOrNull()
        return when {
            symbol.isDigit() -> {
                val currentNumber = expression.takeLastWhile { it.isDigit() || it == '.' }
                val fraction = currentNumber.substringAfter('.', "")
                if (currentNumber.contains('.') && fraction.length >= 2) expression else expression + symbol
            }
            symbol == '.' -> {
                val currentNumber = expression.takeLastWhile { it.isDigit() || it == '.' }
                when {
                    currentNumber.contains('.') -> expression
                    currentNumber.isEmpty() -> expression + "0."
                    else -> expression + symbol
                }
            }
            symbol in OPERATORS -> when {
                last == null -> expression
                last in OPERATORS -> expression.dropLast(1) + symbol
                last == '.' -> expression.dropLast(1) + symbol
                else -> expression + symbol
            }
            else -> expression
        }
    }

    private fun minorToExpression(minor: Long): String {
        val whole = minor / 100
        val fraction = minor % 100
        return if (fraction == 0L) whole.toString() else "$whole.${fraction.toString().padStart(2, '0')}"
    }

    private companion object {
        const val OPERATORS = "+-*"
        const val MAX_LENGTH = 32
    }
}
