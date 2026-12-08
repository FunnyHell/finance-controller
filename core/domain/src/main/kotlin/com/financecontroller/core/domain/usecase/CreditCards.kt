package com.financecontroller.core.domain.usecase

import com.financecontroller.core.domain.model.Account
import com.financecontroller.core.domain.model.Bucket
import com.financecontroller.core.domain.model.Category
import com.financecontroller.core.domain.model.Transaction
import com.financecontroller.core.domain.model.TransactionType
import com.financecontroller.core.domain.sankey.SankeyGraphBuilder
import com.financecontroller.core.domain.util.DomainText

/**
 * How credit cards and transfers count in statistics.
 *
 * - A purchase on a credit card is borrowing: it is kept in the history with its category, but it is
 *   not spending yet, so it stays out of totals.
 * - Paying a credit card back from own money is the spending: it counts as an expense of the paying
 *   account in the debt group.
 * - Any other transfer, including taking cash from a credit card, only moves money and is neither.
 */
object CreditCards {

    const val REPAYMENT_CATEGORY_ID = "\u0000credit-repayment"

    fun repaymentCategory(): Category =
        Category(REPAYMENT_CATEGORY_ID, DomainText.creditRepayment, Bucket.DEBT, SankeyGraphBuilder.COLOR_DEBT, Int.MAX_VALUE)

    fun isRepayment(tx: Transaction, accounts: Map<String, Account>): Boolean =
        tx.type == TransactionType.TRANSFER &&
            accounts[tx.transferAccountId]?.isCredit == true &&
            accounts[tx.accountId]?.isCredit != true

    fun isCreditPurchase(tx: Transaction, accounts: Map<String, Account>): Boolean =
        tx.type == TransactionType.EXPENSE && accounts[tx.accountId]?.isCredit == true

    /** The records as statistics see them; a repayment becomes an expense in [repaymentCategory]. */
    fun forStatistics(transactions: List<Transaction>, accounts: List<Account>): List<Transaction> {
        val byId = accounts.associateBy { it.id }
        return transactions.mapNotNull { tx ->
            when {
                isRepayment(tx, byId) -> tx.copy(
                    type = TransactionType.EXPENSE,
                    categoryId = REPAYMENT_CATEGORY_ID,
                    isImpulse = false,
                    transferAccountId = null,
                )
                tx.type == TransactionType.TRANSFER -> null
                isCreditPurchase(tx, byId) -> null
                else -> tx
            }
        }
    }

    /** Categories with the repayment group added, for code that resolves [forStatistics] records. */
    fun withRepayment(categories: List<Category>): List<Category> = categories + repaymentCategory()

    /** Debt across all credit cards. */
    fun totalDebt(accounts: List<Account>): Long = accounts.sumOf { it.debtMinor }
}
