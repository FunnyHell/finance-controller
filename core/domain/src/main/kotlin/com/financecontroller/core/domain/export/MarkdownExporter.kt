package com.financecontroller.core.domain.export

import com.financecontroller.core.domain.model.TransactionType
import com.financecontroller.core.domain.usecase.MonthlySummary
import com.financecontroller.core.domain.util.Money
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Renders a month as an Obsidian note. The YAML frontmatter holds plain numbers so the
 * Dataview and Tracker plugins can query and chart them; tables stay regular Markdown.
 */
object MarkdownExporter {

    private val dateFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd")

    fun fileName(summary: MonthlySummary): String = "finance-${summary.month}.md"

    fun export(summary: MonthlySummary, zone: ZoneId, generatedOn: String): String {
        val sb = StringBuilder()
        val debtTotal = summary.debts.sumOf { it.balanceMinor }
        val debtPaid = summary.allocation.debtMinor
        val debtProgress = if (debtTotal + debtPaid > 0) debtPaid * 100.0 / (debtTotal + debtPaid) else 100.0

        sb.appendLine("---")
        sb.appendLine("type: finance-month")
        sb.appendLine("month: ${summary.month}")
        sb.appendLine("date: ${summary.month.atDay(1).format(dateFormat)}")
        sb.appendLine("total_income: ${Money.plain(summary.incomeMinor)}")
        sb.appendLine("total_expenses: ${Money.plain(summary.expenseMinor)}")
        sb.appendLine("delta: ${Money.plain(summary.deltaMinor)}")
        sb.appendLine("fixed: ${Money.plain(summary.allocation.fixedMinor)}")
        sb.appendLine("debt_service: ${Money.plain(summary.allocation.debtMinor)}")
        sb.appendLine("living: ${Money.plain(summary.allocation.livingMinor)}")
        sb.appendLine("impulse: ${Money.plain(summary.allocation.impulseMinor)}")
        sb.appendLine("savings: ${Money.plain(summary.allocation.savingsMinor)}")
        sb.appendLine("debt_remaining: ${Money.plain(debtTotal)}")
        sb.appendLine("debt_paid: ${Money.plain(debtPaid)}")
        sb.appendLine("debt_progress: ${"%.1f".format(java.util.Locale.ROOT, debtProgress)}")
        sb.appendLine("generated: $generatedOn")
        sb.appendLine("tags: [finance, monthly]")
        sb.appendLine("---")
        sb.appendLine()
        sb.appendLine("# Finance · ${summary.month}")
        sb.appendLine()
        sb.appendLine("| Metric | Amount |")
        sb.appendLine("| --- | ---: |")
        sb.appendLine("| Income | ${Money.plain(summary.incomeMinor)} |")
        sb.appendLine("| Expenses | ${Money.plain(summary.expenseMinor)} |")
        sb.appendLine("| Delta | ${Money.plain(summary.deltaMinor)} |")
        sb.appendLine()
        sb.appendLine("## Spending by category")
        sb.appendLine()
        sb.appendLine("| Category | Bucket | Amount | Count |")
        sb.appendLine("| --- | --- | ---: | ---: |")
        summary.categoryTotals.forEach { total ->
            sb.appendLine("| ${cell(total.name)} | ${total.bucket.label} | ${Money.plain(total.amountMinor)} | ${total.count} |")
        }
        sb.appendLine()
        sb.appendLine("## Debts")
        sb.appendLine()
        sb.appendLine("| Debt | Remaining | APR % | Min payment |")
        sb.appendLine("| --- | ---: | ---: | ---: |")
        summary.debts.forEach { debt ->
            sb.appendLine("| ${cell(debt.name)} | ${Money.plain(debt.balanceMinor)} | ${"%.2f".format(java.util.Locale.ROOT, debt.aprBps / 100.0)} | ${Money.plain(debt.minPaymentMinor)} |")
        }
        sb.appendLine()
        sb.appendLine("## Transactions")
        sb.appendLine()
        sb.appendLine("| Date | Type | Amount | Category | Account | Impulse | Note |")
        sb.appendLine("| --- | --- | ---: | --- | --- | :---: | --- |")
        val categoryById = summary.categories.associateBy { it.id }
        val accountById = summary.accounts.associateBy { it.id }
        summary.transactions.sortedBy { it.timestamp }.forEach { tx ->
            val date = Instant.ofEpochMilli(tx.timestamp).atZone(zone).toLocalDate().format(dateFormat)
            val type = when (tx.type) {
                TransactionType.INCOME -> "income"
                TransactionType.EXPENSE -> "expense"
                TransactionType.TRANSFER -> "transfer"
                TransactionType.LOAN_IN -> "loan in"
                TransactionType.LOAN_OUT -> "loan out"
            }
            val category = tx.categoryId?.let { categoryById[it]?.name } ?: tx.incomeSource ?: ""
            val account = accountById[tx.accountId]?.name.orEmpty() +
                (tx.transferAccountId?.let { " → " + accountById[it]?.name.orEmpty() } ?: "")
            val note = listOf(tx.merchant, tx.note).filter { it.isNotBlank() }.joinToString(" · ")
            sb.appendLine("| $date | $type | ${Money.plain(tx.amountMinor)} | ${cell(category)} | ${cell(account)} | ${if (tx.isImpulse) "x" else ""} | ${cell(note)} |")
        }
        return sb.toString()
    }

    private fun cell(text: String): String = text.replace("|", "\\|").replace("\n", " ")
}
