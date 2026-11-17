package com.financecontroller.core.domain.parser

import java.util.regex.Pattern
import javax.inject.Inject
import javax.inject.Singleton

data class ParsedBankNotification(
    val amountMinor: Long,
    val merchant: String?,
    val balanceMinor: Long?,
    val isIncome: Boolean,
    val template: String,
    /** Last four digits of the card the notification mentions, when it names one. */
    val cardDigits: String? = null,
)

/**
 * Offline regex templates for bank push notifications. Everything runs on-device;
 * the notification text never leaves the process.
 */
@Singleton
class BankNotificationParser @Inject constructor() {

    private class Template(
        val name: String,
        val isIncome: Boolean,
        /** Must expose the named group "amount" and may expose "merchant". */
        val main: Pattern,
    )

    private val templates: List<Template> = listOf(
        Template(
            name = "ru-purchase",
            isIncome = false,
            main = compile(
                "(?:Покупка|Оплата|Оплачено|Списание|Списано|Платеж|Платёж|Перевод|Снятие|Расход|Транзакция|Вы\\s+заплатили|Вы\\s+потратили)(?!\\s+от\\b)$CARD_MASK[^\\d\\n]{0,40}?(?<amount>$AMOUNT)\\s*(?:$CURRENCY)?" +
                    "(?:[\\s,.]+(?!$BALANCE_WORD)(?<merchant>[^\\n.]{2,48}?))?(?=\\s*(?:[.\\n]|$|$BALANCE_WORD))",
            ),
        ),
        Template(
            name = "ru-income",
            isIncome = true,
            main = compile(
                "(?:Зачисление|Зачислено|Пополнение|Поступление|Поступило|Поступили|Начисление|Выплата|Зарплата|Кэшбэк|Кешбэк|Вам\\s+перевели|Вам\\s+пришл[оиа]|Входящий\\s+перевод|Перевод\\s+от|Возврат)$CARD_MASK[^\\d\\n]{0,40}?(?<amount>$AMOUNT)\\s*(?:$CURRENCY)?" +
                    "(?:[\\s,.]+(?:от\\s+)?(?!$BALANCE_WORD)(?<merchant>[^\\n.]{2,48}?))?(?=\\s*(?:[.\\n]|$|$BALANCE_WORD))",
            ),
        ),
        Template(
            name = "en-purchase",
            isIncome = false,
            main = compile(
                "(?:Purchase|Payment|Spent|Paid|Debit|Charged|Withdrawal)[^\\d\\n]{0,40}?(?:$CURRENCY)?\\s*(?<amount>$AMOUNT)\\s*(?:$CURRENCY)?" +
                    "(?:\\s+(?:at|to|in)\\s+(?<merchant>[^\\n.]{2,48}?))?(?=\\s*(?:[.\\n]|$|$BALANCE_WORD))",
            ),
        ),
        Template(
            name = "en-income",
            isIncome = true,
            main = compile(
                "(?:Received|Deposit|Credited|Refund|Incoming transfer)[^\\d\\n]{0,40}?(?:$CURRENCY)?\\s*(?<amount>$AMOUNT)\\s*(?:$CURRENCY)?" +
                    "(?:\\s+from\\s+(?<merchant>[^\\n.]{2,48}?))?(?=\\s*(?:[.\\n]|$|$BALANCE_WORD))",
            ),
        ),
        Template(
            name = "generic-plus",
            isIncome = true,
            main = compile("(?:^|[\\s(])\\+\\s?(?<amount>$AMOUNT)\\s*(?:$CURRENCY)(?:[\\s,.]+(?:от\\s+)?(?!$BALANCE_WORD)(?<merchant>[^\\n.]{2,48}?))?(?=\\s*(?:[.\\n]|$|$BALANCE_WORD))"),
        ),
        Template(
            name = "generic-signed",
            isIncome = false,
            main = compile("(?:^|\\s)[-−–]\\s?(?<amount>$AMOUNT)\\s*(?:$CURRENCY)(?:[\\s,.]+(?!$BALANCE_WORD)(?<merchant>[^\\n.]{2,48}?))?(?=\\s*(?:[.\\n]|$|$BALANCE_WORD))"),
        ),
    )

    /** "*1234", "••1234", "..1234", "MIR-1234", "VISA1234", "карта 1234", "card ending 1234". */
    private val cardPattern: Pattern = compile(
        "(?:\\*|•+|·+|\\.\\.|MIR-?|VISA|ECMC|MC|Maestro|карт[аеуыо]?\\s*(?:№\\s*)?|card(?:\\s+ending(?:\\s+in)?)?\\s*)\\s?(?<card>\\d{4})(?!\\d)",
    )

    private val balancePattern: Pattern = compile("(?:$BALANCE_WORD)[^\\d\\n]{0,16}(?<balance>$AMOUNT)")

    fun parse(title: String?, text: String?): ParsedBankNotification? {
        val body = listOfNotNull(title?.trim()?.takeIf { it.isNotEmpty() }, text?.trim()?.takeIf { it.isNotEmpty() })
            .joinToString(". ")
            .replace(' ', ' ')
            .replace(' ', ' ')
        if (body.isEmpty()) return null
        for (template in templates) {
            val matcher = template.main.matcher(body)
            if (!matcher.find()) continue
            val amount = parseAmount(matcher.group("amount")) ?: continue
            if (amount <= 0) continue
            val merchant = matcher.group("merchant")?.trim()?.trim(',', ';', ':', '-')?.trim()?.takeIf { it.length >= 2 }
            val balanceMatcher = balancePattern.matcher(body)
            val balance = if (balanceMatcher.find()) parseAmount(balanceMatcher.group("balance")) else null
            val card = cardPattern.matcher(body).let { if (it.find()) it.group("card") else null }
            return ParsedBankNotification(amount, merchant, balance, template.isIncome, template.name, card)
        }
        return null
    }

    companion object {
        private const val AMOUNT = "\\d(?:[\\d ,.]*\\d)?"
        private const val CARD_MASK = "(?:[^\\d\\n]{0,30}\\*\\d{4})?"
        private const val CURRENCY = "₽|руб\\.?|р\\.|р(?![\\p{L}])|RUB|RUR|USD|EUR|KZT|BYN|UAH|₸|₴|тг\\.?|\\$|€|£"
        private const val BALANCE_WORD = "Баланс|Доступно|Остаток|Balance|Available|Avail\\.?"

        private fun compile(pattern: String): Pattern =
            Pattern.compile(pattern, Pattern.CASE_INSENSITIVE or Pattern.UNICODE_CASE)

        /** Accepts "1 234,56", "1,234.56", "450", "450.5" and returns minor units. */
        fun parseAmount(raw: String?): Long? {
            if (raw == null) return null
            val compact = raw.filter { !it.isWhitespace() }.trimEnd('.', ',')
            if (compact.isEmpty()) return null
            val lastSeparator = compact.indexOfLast { it == '.' || it == ',' }
            val wholePart: String
            val fractionPart: String
            if (lastSeparator < 0) {
                wholePart = compact
                fractionPart = ""
            } else {
                val tail = compact.substring(lastSeparator + 1)
                val separatorCount = compact.count { it == '.' || it == ',' }
                val distinctSeparators = compact.filter { it == '.' || it == ',' }.toSet().size
                val isDecimal = tail.length in 1..2 || (tail.length != 3 && separatorCount == 1 && distinctSeparators == 1)
                if (isDecimal) {
                    wholePart = compact.substring(0, lastSeparator).filter { it.isDigit() }
                    fractionPart = tail.take(2)
                } else {
                    wholePart = compact.filter { it.isDigit() }
                    fractionPart = ""
                }
            }
            val whole = wholePart.ifEmpty { "0" }.toLongOrNull() ?: return null
            val fraction = fractionPart.padEnd(2, '0').toLongOrNull() ?: return null
            return whole * 100 + fraction
        }
    }
}
