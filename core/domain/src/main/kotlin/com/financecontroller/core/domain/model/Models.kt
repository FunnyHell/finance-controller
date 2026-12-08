package com.financecontroller.core.domain.model

enum class AccountType(val label: String) {
    CARD("Card"), CASH("Cash"), SAVINGS("Savings"),

    /** A credit card: its balance below zero is debt to pay back; the limit tops it up to what can be spent. */
    CREDIT("Credit card"),
}

enum class Bucket(val label: String) {
    FIXED("Fixed"), DEBT("Debt"), VARIABLE("Variable"), SAVINGS("Savings"),

    /** Income categories (salary, side jobs); never part of the spending split. */
    INCOME("Income"),
}

enum class TransactionType {
    INCOME, EXPENSE,

    /** Money moved from [Transaction.accountId] to [Transaction.transferAccountId]; neither income nor spending. */
    TRANSFER,

    /** Money that came in through a loan: borrowed, or a lent sum paid back. Neither income nor spending. */
    LOAN_IN,

    /** Money that went out through a loan: lent, or a borrowed sum paid back. Neither income nor spending. */
    LOAN_OUT,
}

enum class LoanDirection {
    /** I lent the money: the person owes me. */
    LENT,

    /** I borrowed the money: I owe the person. */
    BORROWED,
}

/** A personal loan; [repaidMinor] is the sum of the recorded repayments. */
data class Loan(
    val id: String,
    val direction: LoanDirection,
    val person: String,
    val amountMinor: Long,
    val startEpochDay: Long,
    val dueEpochDay: Long? = null,
    val remind: Boolean = false,
    val note: String = "",
    val closed: Boolean = false,
    val repaidMinor: Long = 0,
) {
    val remainingMinor: Long get() = (amountMinor - repaidMinor).coerceAtLeast(0)
    val isSettled: Boolean get() = closed || remainingMinor == 0L
}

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
    /** Credit limit of a [AccountType.CREDIT] account. */
    val creditLimitMinor: Long? = null,
    /** Yearly interest of a credit card in basis points, for the debt planner. */
    val creditAprBps: Int? = null,
    /** Minimum monthly payment of a credit card, for the debt planner. */
    val creditMinPaymentMinor: Long? = null,
    /** An emoji, or "img:<file>" for a picture stored on this device. */
    val icon: String? = null,
    val colorArgb: Long? = null,
) {
    /** Own money that counts for daily spending. Credit card debt is reserved separately, see CreditCards. */
    val isLiquid: Boolean get() = type == AccountType.CARD || type == AccountType.CASH

    val isCredit: Boolean get() = type == AccountType.CREDIT

    /** What the bank app shows as available: the own balance plus the credit limit. */
    val availableMinor: Long get() = balanceMinor + if (isCredit) creditLimitMinor ?: 0 else 0

    /** Debt on a credit card: everything spent beyond its own money. */
    val debtMinor: Long get() = if (isCredit) (-balanceMinor).coerceAtLeast(0) else 0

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
    /** Receiving account of a [TransactionType.TRANSFER]. */
    val transferAccountId: String? = null,
    /** The loan a [TransactionType.LOAN_IN] or [TransactionType.LOAN_OUT] belongs to. */
    val loanId: String? = null,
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
