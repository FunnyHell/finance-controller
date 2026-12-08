package com.financecontroller.core.domain.sankey

import com.financecontroller.core.domain.model.Account
import com.financecontroller.core.domain.model.Bucket
import com.financecontroller.core.domain.util.DomainText
import com.financecontroller.core.domain.model.Category
import com.financecontroller.core.domain.model.Transaction
import com.financecontroller.core.domain.model.TransactionType

data class SankeyNode(val id: String, val label: String, val rank: Int, val colorArgb: Long)

data class SankeyLink(val sourceId: String, val targetId: String, val valueMinor: Long)

data class SankeyGraph(val nodes: List<SankeyNode>, val links: List<SankeyLink>) {
    val isEmpty: Boolean get() = links.isEmpty()

    companion object {
        const val RANK_COUNT = 4
        val EMPTY = SankeyGraph(emptyList(), emptyList())
    }
}

/**
 * Builds the 4-rank DAG: L0 incomes → L1 accounts → L2 buckets → L3 categories.
 */
object SankeyGraphBuilder {

    const val COLOR_INCOME = 0xFF36C28BL
    const val COLOR_ACCOUNT = 0xFF2D7BFFL
    const val COLOR_FIXED = 0xFF8E7CFFL
    const val COLOR_DEBT = 0xFFFF6B6BL
    const val COLOR_VARIABLE = 0xFFFFB547L
    const val COLOR_SAVINGS = 0xFF35C9D6L
    const val COLOR_IMPULSE = 0xFFFF4F9AL
    const val COLOR_NEUTRAL = 0xFF8A8F98L

    fun bucketColor(bucket: Bucket): Long = when (bucket) {
        Bucket.FIXED -> COLOR_FIXED
        Bucket.DEBT -> COLOR_DEBT
        Bucket.VARIABLE -> COLOR_VARIABLE
        Bucket.SAVINGS -> COLOR_SAVINGS
        Bucket.INCOME -> COLOR_INCOME
    }

    fun build(transactions: List<Transaction>, accounts: List<Account>, categories: List<Category>): SankeyGraph {
        val accountById = accounts.associateBy { it.id }
        val categoryById = categories.associateBy { it.id }
        val nodes = LinkedHashMap<String, SankeyNode>()
        val flows = LinkedHashMap<Pair<String, String>, Long>()

        fun node(id: String, label: String, rank: Int, color: Long): String {
            nodes.getOrPut(id) { SankeyNode(id, label, rank, color) }
            return id
        }

        fun flow(source: String, target: String, value: Long) {
            if (value <= 0) return
            val key = source to target
            flows[key] = (flows[key] ?: 0) + value
        }

        // Transfers move money between own accounts and are neither income nor spending.
        transactions.filter { it.type != TransactionType.TRANSFER }.forEach { tx ->
            val accountLabel = accountById[tx.accountId]?.name ?: DomainText.account
            val accountNode = node("acc:${tx.accountId}", accountLabel, 1, COLOR_ACCOUNT)
            if (tx.type == TransactionType.INCOME) {
                val sourceLabel = tx.incomeSource?.takeIf { it.isNotBlank() }
                    ?: tx.categoryId?.let { categoryById[it]?.name }
                    ?: DomainText.otherIncome
                val incomeNode = node("in:$sourceLabel", sourceLabel, 0, COLOR_INCOME)
                flow(incomeNode, accountNode, tx.amountMinor)
            } else {
                val category = tx.categoryId?.let { categoryById[it] }
                val bucket = if (tx.isImpulse) Bucket.VARIABLE else category?.bucket ?: Bucket.VARIABLE
                val bucketNode = node("bucket:${bucket.name}", DomainText.bucket(bucket), 2, bucketColor(bucket))
                val leafNode = when {
                    tx.isImpulse -> node("leaf:impulse", DomainText.impulse, 3, COLOR_IMPULSE)
                    category != null -> node("leaf:${category.id}", category.name, 3, category.colorArgb)
                    else -> node("leaf:uncategorized", DomainText.uncategorized, 3, COLOR_NEUTRAL)
                }
                flow(accountNode, bucketNode, tx.amountMinor)
                flow(bucketNode, leafNode, tx.amountMinor)
            }
        }

        val links = flows.map { (key, value) -> SankeyLink(key.first, key.second, value) }
        val used = links.flatMap { listOf(it.sourceId, it.targetId) }.toSet()
        return SankeyGraph(nodes.values.filter { it.id in used }, links)
    }
}
