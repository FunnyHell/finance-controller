package com.financecontroller.core.domain.util

import kotlin.math.abs

object Money {
    /** Formats minor units as "12 345.67 ₽"; the fraction is dropped when it is zero. */
    fun format(minor: Long, symbol: String = "", withFraction: Boolean = true): String {
        val negative = minor < 0
        val absolute = abs(minor)
        val whole = absolute / 100
        val fraction = (absolute % 100).toInt()
        val grouped = StringBuilder()
        val digits = whole.toString()
        digits.forEachIndexed { index, c ->
            if (index > 0 && (digits.length - index) % 3 == 0) grouped.append(' ')
            grouped.append(c)
        }
        val sb = StringBuilder()
        if (negative) sb.append('−')
        sb.append(grouped)
        if (withFraction && fraction != 0) {
            sb.append('.')
            sb.append(fraction.toString().padStart(2, '0'))
        }
        if (symbol.isNotEmpty()) sb.append(' ').append(symbol)
        return sb.toString()
    }

    fun formatCompact(minor: Long, symbol: String = ""): String = format(minor, symbol, withFraction = false)

    /** Plain decimal number for machine-readable output (YAML, tables). */
    fun plain(minor: Long): String {
        val negative = minor < 0
        val absolute = abs(minor)
        return (if (negative) "-" else "") + (absolute / 100) + "." + (absolute % 100).toString().padStart(2, '0')
    }
}
