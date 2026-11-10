package com.financecontroller.core.domain.model

enum class AccountType(val label: String) { CARD("Card"), CASH("Cash"), SAVINGS("Savings") }

enum class Bucket(val label: String) { FIXED("Fixed"), DEBT("Debt"), VARIABLE("Variable"), SAVINGS("Savings") }

enum class TransactionType { INCOME, EXPENSE }

enum class TransactionSource { MANUAL, WIDGET, NOTIFICATION, BILL, LESSON }

enum class Recurrence(val label: String) { NONE("Once"), WEEKLY("Weekly"), MONTHLY("Monthly") }

data class Account(
    val id: String,
    val name: String,
    val type: AccountType,
    val openingBalanceMinor: Long,
    val balanceMinor: Long = openingBalanceMinor,
) {
    val isLiquid: Boolean get() = type != AccountType.SAVINGS
}

data class Category(
    val id: String,
    val name: String,
    val bucket: Bucket,
    val colorArgb: Long,
    val sortOrder: Int,
)

data class Transaction(
    val id: String,
    val type: TransactionType,
    val amountMinor: Long,
    val accountId: String,
    val categoryId: String? = null,
    val note: String = "",
    val merchant: String = "",
    val timestamp: Long,
    val isImpulse: Boolean = false,
    val source: TransactionSource = TransactionSource.MANUAL,
    val incomeSource: String? = null,
    val obligationId: String? = null,
)

data class Obligation(
    val id: String,
    val name: String,
    val amountMinor: Long,
    val bucket: Bucket,
    val categoryId: String? = null,
    val accountId: String? = null,
    val debtId: String? = null,
    val dueEpochDay: Long,
    val recurrence: Recurrence,
    val isPaid: Boolean = false,
)

data class IncomeSchedule(
    val id: String,
    val name: String,
    val amountMinor: Long,
    val accountId: String? = null,
    val nextEpochDay: Long,
    val recurrence: Recurrence,
)

data class Debt(
    val id: String,
    val name: String,
    val balanceMinor: Long,
    val aprBps: Int,
    val minPaymentMinor: Long,
)

data class Student(
    val id: String,
    val name: String,
    val packageSize: Int,
    val lessonsRemaining: Int,
    val packagePriceMinor: Long,
    val lessonsPerWeek: Int = 1,
)

enum class WidgetTheme(val label: String) { DARK("Dark"), LIGHT("Light"), SYSTEM("System") }

data class AppSettings(
    val safetyBufferMinor: Long = 0,
    val currencySymbol: String = "₽",
    val defaultAccountId: String? = null,
    val widgetTheme: WidgetTheme = WidgetTheme.DARK,
    /** Widget background opacity in percent, 20..100. */
    val widgetOpacityPercent: Int = 100,
)
