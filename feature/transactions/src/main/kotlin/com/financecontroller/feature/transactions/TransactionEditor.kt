package com.financecontroller.feature.transactions

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.financecontroller.core.designsystem.MviViewModel
import com.financecontroller.core.designsystem.OneUi
import com.financecontroller.core.designsystem.SelectableChip
import com.financecontroller.core.designsystem.SwitchRow
import com.financecontroller.core.domain.model.Account
import com.financecontroller.core.domain.model.Bucket
import com.financecontroller.core.domain.model.Category
import com.financecontroller.core.domain.model.Transaction
import com.financecontroller.core.domain.model.TransactionType
import com.financecontroller.core.domain.repository.AccountRepository
import com.financecontroller.core.domain.repository.CategoryRepository
import com.financecontroller.core.domain.repository.TransactionRepository
import com.financecontroller.core.domain.util.TimeProvider
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Instant
import java.time.LocalDate
import javax.inject.Inject
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import com.financecontroller.core.designsystem.R as Res

data class TransactionEditorState(
    val transaction: Transaction? = null,
    val accounts: List<Account> = emptyList(),
    val categories: List<Category> = emptyList(),
    val missing: Boolean = false,
)

sealed interface TransactionEditorIntent {
    data class Load(val id: String) : TransactionEditorIntent
    data class Save(val transaction: Transaction) : TransactionEditorIntent
    data class Delete(val id: String) : TransactionEditorIntent
}

@HiltViewModel
class TransactionEditorViewModel @Inject constructor(
    private val transactions: TransactionRepository,
    private val accounts: AccountRepository,
    private val categories: CategoryRepository,
    private val time: TimeProvider,
) : MviViewModel<TransactionEditorState, TransactionEditorIntent, Nothing>(TransactionEditorState()) {

    init {
        viewModelScope.launch {
            combine(accounts.observeAll(), categories.observeAll()) { a, c -> a to c }
                .collect { (accountList, categoryList) -> setState { copy(accounts = accountList, categories = categoryList) } }
        }
    }

    fun zone() = time.zone()

    override fun onIntent(intent: TransactionEditorIntent) {
        when (intent) {
            is TransactionEditorIntent.Load -> viewModelScope.launch {
                if (current.transaction?.id == intent.id) return@launch
                val loaded = transactions.get(intent.id)
                setState { copy(transaction = loaded, missing = loaded == null) }
            }
            is TransactionEditorIntent.Save -> viewModelScope.launch { transactions.upsert(intent.transaction) }
            is TransactionEditorIntent.Delete -> viewModelScope.launch { transactions.delete(intent.id) }
        }
    }
}

/** Edits any stored transaction: amount, type, account, category, date, merchant and note. */
@Composable
fun TransactionEditorDialog(
    transactionId: String,
    onDismiss: () -> Unit,
    viewModel: TransactionEditorViewModel = hiltViewModel(key = "transaction-editor-$transactionId"),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(transactionId) { viewModel.onIntent(TransactionEditorIntent.Load(transactionId)) }
    if (state.missing) {
        LaunchedEffect(Unit) { onDismiss() }
        return
    }
    val original = state.transaction ?: return
    val zone = viewModel.zone()
    val originalDateTime = remember(original.id) { Instant.ofEpochMilli(original.timestamp).atZone(zone) }

    val amountLabel = stringResource(Res.string.field_amount)
    val merchantLabel = stringResource(Res.string.field_merchant)
    val noteLabel = stringResource(Res.string.field_note)
    val amount = remember(original.id) { moneyField(amountLabel, original.amountMinor) }
    val merchant = remember(original.id) { FormField(merchantLabel, original.merchant) }
    val note = remember(original.id) { FormField(noteLabel, original.note) }
    var type by remember(original.id) { mutableStateOf(original.type) }
    var accountId by remember(original.id) { mutableStateOf(original.accountId) }
    var categoryId by remember(original.id) { mutableStateOf(original.categoryId) }
    var impulse by remember(original.id) { mutableStateOf(original.isImpulse) }
    var transferTo by remember(original.id) { mutableStateOf(original.transferAccountId) }
    var date by remember(original.id) { mutableStateOf(originalDateTime.toLocalDate()) }

    val isIncome = type == TransactionType.INCOME
    val isTransfer = type == TransactionType.TRANSFER
    val isLoan = type == TransactionType.LOAN_IN || type == TransactionType.LOAN_OUT
    val visibleCategories = if (isTransfer) emptyList() else state.categories.filter { (it.bucket == Bucket.INCOME) == isIncome }

    FormDialog(
        title = stringResource(Res.string.edit_transaction),
        fields = listOf(amount, merchant, note),
        onDismiss = onDismiss,
        confirmEnabled = (amount.money ?: 0) > 0 && (!isTransfer || (transferTo != null && transferTo != accountId)),
        onDelete = {
            viewModel.onIntent(TransactionEditorIntent.Delete(original.id))
            onDismiss()
        },
        onConfirm = {
            val category = categoryId?.let { id -> visibleCategories.firstOrNull { it.id == id } }
            val timestamp = if (date == originalDateTime.toLocalDate()) {
                original.timestamp
            } else {
                originalDateTime.with(date).toInstant().toEpochMilli()
            }
            viewModel.onIntent(
                TransactionEditorIntent.Save(
                    original.copy(
                        type = type,
                        amountMinor = amount.money ?: original.amountMinor,
                        accountId = accountId,
                        categoryId = category?.id,
                        incomeSource = if (isIncome) category?.name ?: original.incomeSource else null,
                        isImpulse = impulse && type == TransactionType.EXPENSE,
                        transferAccountId = transferTo.takeIf { isTransfer },
                        merchant = merchant.text,
                        note = note.text,
                        timestamp = timestamp,
                    ),
                ),
            )
            onDismiss()
        },
    ) {
        // A loan record keeps its type: it belongs to the loan and changes only its amount, date or account.
        if (!isLoan) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SelectableChip(stringResource(Res.string.type_expense), type == TransactionType.EXPENSE, {
                if (type != TransactionType.EXPENSE) categoryId = null
                type = TransactionType.EXPENSE
            })
            SelectableChip(stringResource(Res.string.type_income), isIncome, {
                if (!isIncome) categoryId = null
                type = TransactionType.INCOME
            }, selectedColor = OneUi.Positive)
            if (state.accounts.size > 1) {
                SelectableChip(stringResource(Res.string.type_transfer), isTransfer, {
                    categoryId = null
                    type = TransactionType.TRANSFER
                    if (transferTo == null || transferTo == accountId) transferTo = state.accounts.firstOrNull { it.id != accountId }?.id
                }, selectedColor = OneUi.Warning)
            }
        }
        DateChip(stringResource(Res.string.field_date), date) { picked -> date = picked.coerceAtMost(LocalDate.now(zone).plusYears(1)) }
        ChoiceRow(stringResource(if (isTransfer) Res.string.transfer_from else Res.string.field_account), state.accounts.map { it.id }, accountId, { id ->
            state.accounts.firstOrNull { it.id == id }?.name.orEmpty()
        }) { accountId = it }
        if (isTransfer) {
            val targets = state.accounts.filter { it.id != accountId }
            ChoiceRow<String?>(stringResource(Res.string.transfer_to), targets.map { it.id }, transferTo, { id ->
                targets.firstOrNull { it.id == id }?.name.orEmpty()
            }) { transferTo = it }
        }
        if (visibleCategories.isNotEmpty()) {
            Text(stringResource(Res.string.field_category), style = MaterialTheme.typography.labelMedium, color = OneUi.OnSurfaceDim)
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            ) {
                visibleCategories.forEach { category ->
                    SelectableChip(
                        text = category.name,
                        selected = category.id == categoryId,
                        onClick = { categoryId = if (categoryId == category.id) null else category.id },
                        leadingDot = Color(category.colorArgb),
                    )
                }
            }
        }
        if (type == TransactionType.EXPENSE) {
            SwitchRow(
                title = stringResource(Res.string.impulse_switch),
                checked = impulse,
                onCheckedChange = { impulse = it },
                accent = OneUi.Impulse,
            )
        }
    }
}
