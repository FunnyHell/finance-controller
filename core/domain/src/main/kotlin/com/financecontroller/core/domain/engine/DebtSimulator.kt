package com.financecontroller.core.domain.engine

import com.financecontroller.core.domain.model.Debt
import kotlin.math.roundToLong

enum class DebtStrategy(val label: String) { AVALANCHE("Avalanche"), SNOWBALL("Snowball") }

data class DebtPayoffResult(
    val months: Int,
    val totalInterestMinor: Long,
    val payoffOrder: List<String>,
    /** Total outstanding balance at the end of each simulated month. */
    val balanceTimeline: List<Long>,
    /** False when the payments never outrun the interest within the simulation limit. */
    val feasible: Boolean,
)

data class WhatIfResult(
    val baseline: DebtPayoffResult,
    val withExtra: DebtPayoffResult,
    val monthsSaved: Int,
    val interestSavedMinor: Long,
)

object DebtSimulator {

    const val MAX_MONTHS = 600
    private const val RUNAWAY_FACTOR = 4

    fun simulate(debts: List<Debt>, strategy: DebtStrategy, extraMonthlyMinor: Long): DebtPayoffResult {
        val active = debts.filter { it.balanceMinor > 0 }
        if (active.isEmpty()) return DebtPayoffResult(0, 0, emptyList(), emptyList(), true)

        val balances = active.associate { it.id to it.balanceMinor }.toMutableMap()
        // The monthly budget stays constant: minimums freed by a paid-off debt roll into the next target.
        val budget = active.sumOf { it.minPaymentMinor } + extraMonthlyMinor.coerceAtLeast(0)
        val initialTotal = active.sumOf { it.balanceMinor }
        val order = ArrayList<String>()
        val timeline = ArrayList<Long>()
        var totalInterest = 0L
        var months = 0

        while (balances.values.any { it > 0 } && months < MAX_MONTHS) {
            months++
            active.forEach { debt ->
                val balance = balances.getValue(debt.id)
                if (balance > 0) {
                    val interest = (balance * (debt.aprBps / 10_000.0) / 12.0).roundToLong()
                    totalInterest += interest
                    balances[debt.id] = balance + interest
                }
            }
            var available = budget
            active.forEach { debt ->
                val balance = balances.getValue(debt.id)
                if (balance > 0) {
                    val payment = minOf(debt.minPaymentMinor, balance, available)
                    balances[debt.id] = balance - payment
                    available -= payment
                }
            }
            val targets = active.filter { balances.getValue(it.id) > 0 }.let { open ->
                when (strategy) {
                    DebtStrategy.AVALANCHE -> open.sortedWith(compareByDescending<Debt> { it.aprBps }.thenBy { balances.getValue(it.id) })
                    DebtStrategy.SNOWBALL -> open.sortedWith(compareBy<Debt> { balances.getValue(it.id) }.thenByDescending { it.aprBps })
                }
            }
            for (debt in targets) {
                if (available <= 0) break
                val balance = balances.getValue(debt.id)
                val payment = minOf(balance, available)
                balances[debt.id] = balance - payment
                available -= payment
            }
            active.forEach { debt ->
                if (balances.getValue(debt.id) <= 0 && debt.id !in order) order.add(debt.id)
            }
            val outstanding = balances.values.sum()
            timeline.add(outstanding)
            // Interest is outrunning the payments; simulating further only inflates the numbers.
            if (outstanding > initialTotal * RUNAWAY_FACTOR) break
        }
        return DebtPayoffResult(months, totalInterest, order, timeline, balances.values.all { it <= 0 })
    }

    fun whatIf(debts: List<Debt>, strategy: DebtStrategy, extraMonthlyMinor: Long): WhatIfResult {
        val baseline = simulate(debts, strategy, 0)
        val withExtra = simulate(debts, strategy, extraMonthlyMinor)
        return WhatIfResult(
            baseline = baseline,
            withExtra = withExtra,
            monthsSaved = (baseline.months - withExtra.months).coerceAtLeast(0),
            interestSavedMinor = (baseline.totalInterestMinor - withExtra.totalInterestMinor).coerceAtLeast(0),
        )
    }
}
