package com.financecontroller.core.domain.parser

import com.financecontroller.core.domain.model.Account
import com.financecontroller.core.domain.model.AppSettings

/** Picks the account a recognised bank notification belongs to, so the prompt needs no extra tap. */
object AccountMatcher {

    /**
     * In order: an account listing the card ending from the notification; the only account linked to
     * the banking app that posted it (or the default one among several); the default account for
     * income or expenses; any liquid account.
     */
    fun match(accounts: List<Account>, parsed: ParsedBankNotification, packageName: String?, settings: AppSettings): Account? {
        parsed.cardDigits?.let { digits ->
            accounts.firstOrNull { digits in it.cardEndings }?.let { return it }
        }
        val defaultId = if (parsed.isIncome) settings.defaultIncomeAccountId ?: settings.defaultAccountId else settings.defaultAccountId
        if (packageName != null) {
            val linked = accounts.filter { it.bankPackage == packageName }
            if (linked.size == 1) return linked.first()
            if (linked.size > 1) return linked.firstOrNull { it.id == defaultId } ?: linked.first()
        }
        return accounts.firstOrNull { it.id == defaultId }
            ?: accounts.firstOrNull { it.id == settings.defaultAccountId }
            ?: accounts.firstOrNull { it.isLiquid }
            ?: accounts.firstOrNull()
    }
}
