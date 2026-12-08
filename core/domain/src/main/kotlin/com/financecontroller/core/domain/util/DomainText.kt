package com.financecontroller.core.domain.util

import com.financecontroller.core.domain.model.Bucket

/**
 * Words the domain layer writes into generated labels (report rows, flow diagram nodes).
 * The app replaces the English defaults with the user's language at startup.
 */
object DomainText {
    @Volatile var impulse: String = "Impulse"
    @Volatile var uncategorized: String = "Uncategorized"
    @Volatile var otherIncome: String = "Other income"
    @Volatile var account: String = "Account"
    @Volatile var income: String = "Income"
    @Volatile var autoTag: String = "auto"
    @Volatile var creditRepayment: String = "Credit card repayment"
    @Volatile var transfer: String = "Transfer"
    @Volatile var onCredit: String = "on credit"
    @Volatile var loan: String = "Loan"
    @Volatile var buckets: Map<Bucket, String> = Bucket.entries.associateWith { it.label }

    fun bucket(bucket: Bucket): String = buckets[bucket] ?: bucket.label
}
