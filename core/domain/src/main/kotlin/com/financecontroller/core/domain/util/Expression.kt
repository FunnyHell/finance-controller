package com.financecontroller.core.domain.util

import java.math.BigDecimal
import java.math.RoundingMode

/**
 * Evaluates keypad input such as "120+35.5*2-10" into minor units.
 * Supports +, - and * with the usual precedence. Returns null for malformed input.
 */
object ExpressionEvaluator {

    fun evaluateToMinor(expression: String): Long? {
        val value = evaluate(expression) ?: return null
        return value.multiply(BigDecimal(100)).setScale(0, RoundingMode.HALF_UP).toLong()
    }

    fun evaluate(expression: String): BigDecimal? {
        val tokens = tokenize(expression.replace(',', '.').replace('×', '*').replace('−', '-')) ?: return null
        if (tokens.isEmpty()) return null
        var index = 0

        fun number(): BigDecimal? {
            val token = tokens.getOrNull(index) ?: return null
            if (token is Token.Num) {
                index++
                return token.value
            }
            return null
        }

        fun term(): BigDecimal? {
            var left = number() ?: return null
            while ((tokens.getOrNull(index) as? Token.Op)?.symbol == '*') {
                index++
                val right = number() ?: return null
                left = left.multiply(right)
            }
            return left
        }

        var result = term() ?: return null
        while (index < tokens.size) {
            val op = tokens[index] as? Token.Op ?: return null
            index++
            val right = term() ?: return null
            result = if (op.symbol == '+') result.add(right) else result.subtract(right)
        }
        return result
    }

    /** True when the text ends with an operator and therefore cannot be evaluated yet. */
    fun endsWithOperator(expression: String): Boolean = expression.lastOrNull()?.let { it in "+-*" } ?: false

    fun hasOperator(expression: String): Boolean = expression.any { it in "+-*" }

    private sealed interface Token {
        data class Num(val value: BigDecimal) : Token
        data class Op(val symbol: Char) : Token
    }

    private fun tokenize(text: String): List<Token>? {
        val tokens = ArrayList<Token>()
        val current = StringBuilder()
        fun flush(): Boolean {
            if (current.isEmpty()) return true
            val parsed = current.toString().toBigDecimalOrNull() ?: return false
            tokens.add(Token.Num(parsed))
            current.clear()
            return true
        }
        for (c in text) {
            when {
                c.isDigit() || c == '.' -> current.append(c)
                c == '+' || c == '-' || c == '*' -> {
                    if (!flush()) return null
                    if (tokens.lastOrNull() !is Token.Num) return null
                    tokens.add(Token.Op(c))
                }
                c.isWhitespace() -> Unit
                else -> return null
            }
        }
        if (!flush()) return null
        if (tokens.lastOrNull() is Token.Op) return null
        return tokens
    }
}
