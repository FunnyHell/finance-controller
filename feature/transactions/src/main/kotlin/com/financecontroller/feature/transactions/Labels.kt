package com.financecontroller.feature.transactions

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.financecontroller.core.domain.model.AccountType
import com.financecontroller.core.domain.model.Bucket
import com.financecontroller.core.domain.model.Recurrence
import com.financecontroller.core.domain.model.WidgetTheme
import com.financecontroller.core.domain.util.DomainText
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale
import com.financecontroller.core.designsystem.R as Res

fun Bucket.titleRes(): Int = when (this) {
    Bucket.FIXED -> Res.string.bucket_fixed
    Bucket.DEBT -> Res.string.bucket_debt
    Bucket.VARIABLE -> Res.string.bucket_variable
    Bucket.SAVINGS -> Res.string.bucket_savings
    Bucket.INCOME -> Res.string.bucket_income
}

@Composable
fun Bucket.title(): String = stringResource(titleRes())

@Composable
fun Recurrence.title(): String = stringResource(
    when (this) {
        Recurrence.NONE -> Res.string.recurrence_once
        Recurrence.WEEKLY -> Res.string.recurrence_weekly
        Recurrence.MONTHLY -> Res.string.recurrence_monthly
    },
)

@Composable
fun AccountType.title(): String = stringResource(
    when (this) {
        AccountType.CARD -> Res.string.account_card
        AccountType.CASH -> Res.string.account_cash
        AccountType.SAVINGS -> Res.string.account_savings
        AccountType.CREDIT -> Res.string.account_credit
    },
)

@Composable
fun WidgetTheme.title(): String = stringResource(
    when (this) {
        WidgetTheme.DARK -> Res.string.widget_theme_dark
        WidgetTheme.LIGHT -> Res.string.widget_theme_light
        WidgetTheme.SYSTEM -> Res.string.widget_theme_system
    },
)

@Composable
fun LedgerFilter.title(): String = stringResource(
    when (this) {
        LedgerFilter.ALL -> Res.string.filter_all
        LedgerFilter.FIXED -> Res.string.bucket_fixed
        LedgerFilter.DEBT -> Res.string.bucket_debt
        LedgerFilter.LIVING -> Res.string.filter_living
        LedgerFilter.IMPULSE -> Res.string.filter_impulse
        LedgerFilter.INCOME -> Res.string.bucket_income
    },
)

/** Puts the words the domain layer writes into labels into the language of [context]. */
fun installDomainText(context: Context) {
    DomainText.impulse = context.getString(Res.string.filter_impulse)
    DomainText.uncategorized = context.getString(Res.string.uncategorized)
    DomainText.otherIncome = context.getString(Res.string.other_income)
    DomainText.account = context.getString(Res.string.field_account)
    DomainText.income = context.getString(Res.string.type_income)
    DomainText.autoTag = context.getString(Res.string.auto_tag)
    DomainText.creditRepayment = context.getString(Res.string.credit_repayment)
    DomainText.transfer = context.getString(Res.string.type_transfer)
    DomainText.onCredit = context.getString(Res.string.on_credit)
    DomainText.loan = context.getString(Res.string.loan)
    DomainText.buckets = Bucket.entries.associateWith { context.getString(it.titleRes()) }
}

/** "November 2026" / "ноябрь 2026" in the current language. */
fun monthTitle(month: YearMonth): String =
    month.format(DateTimeFormatter.ofPattern("LLLL yyyy", Locale.getDefault()))
        .replaceFirstChar { it.titlecase(Locale.getDefault()) }

/** "today", "tomorrow", "in 5 d", "overdue 2 d". */
fun countdownText(context: Context, daysLeft: Int, overdue: Boolean): String = when {
    overdue -> context.getString(Res.string.countdown_overdue, -daysLeft)
    daysLeft == 0 -> context.getString(Res.string.countdown_today)
    daysLeft == 1 -> context.getString(Res.string.countdown_tomorrow)
    else -> context.getString(Res.string.countdown_in_days, daysLeft)
}
