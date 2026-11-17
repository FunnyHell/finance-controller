package com.financecontroller.core.domain.model

enum class AccountType(val label: String) { CARD("Card"), CASH("Cash"), SAVINGS("Savings") }

enum class Bucket(val label: String) {
    FIXED("Fixed"), DEBT("Debt"), VARIABLE("Variable"), SAVINGS("Savings"),

    /** Income categories (salary, side jobs); never part of the spending split. */
    INCOME("Income"),
}

enum class TransactionType { INCOME, EXPENSE }

enum class TransactionSource { MANUAL, WIDGET, NOTIFICATION, BILL }

enum class Recurrence(val label: String) { NONE("Once"), WEEKLY("Weekly"), MONTHLY("Monthly") }

data class Account(
    val id: String,
    val name: String,
    val type: AccountType,
    val openingBalanceMinor: Long,
    val balanceMinor: Long = openingBalanceMinor,
    /** Last four digits of the cards booked on this account, e.g. "1234, 5678"; matched in bank notifications. */
    val cardDigits: String? = null,
    /** Banking app whose notifications go to this account when no card digits match. */
    val bankPackage: String? = null,
) {
    val isLiquid: Boolean get() = type != AccountType.SAVINGS

    /** Four-digit card endings listed in [cardDigits]. */
    val cardEndings: Set<String>
        get() = cardDigits.orEmpty().split(',', ' ', ';').map { it.trim() }.filter { it.length == 4 && it.all(Char::isDigit) }.toSet()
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
    /**
     * Day of the month a monthly bill belongs to (1..31). In a shorter month the due date falls on
     * the last day and returns to this day afterwards. Null means the day of [dueEpochDay].
     */
    val dayOfMonth: Int? = null,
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

enum class WidgetTheme(val label: String) { DARK("Dark"), LIGHT("Light"), SYSTEM("System") }

data class AppSettings(
    val safetyBufferMinor: Long = 0,
    val currencySymbol: String = "₽",
    /** Account used for expenses when none is chosen. */
    val defaultAccountId: String? = null,
    /** Account used for income when none is chosen; falls back to [defaultAccountId]. */
    val defaultIncomeAccountId: String? = null,
    val widgetTheme: WidgetTheme = WidgetTheme.DARK,
    /** Widget background opacity in percent, 20..100. */
    val widgetOpacityPercent: Int = 100,
)
