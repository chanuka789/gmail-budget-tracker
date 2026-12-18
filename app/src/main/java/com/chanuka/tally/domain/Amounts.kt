package com.chanuka.tally.domain

/**
 * Reads an amount the way people type it on a phone keyboard:
 * "258.67", "258. 67", "258,67", "1,250.50", "1.250,50", "1 250", "QAR 74", Arabic-Indic digits.
 * Returns null when it isn't a number. Zero and negative only when allowed.
 */
object Amounts {
    fun read(text: String, allowZero: Boolean = false, allowNegative: Boolean = false): Double? {
        var s = text.trim()
            .map { ch ->
                when (ch) {
                    in '\u0660'..'\u0669' -> '0' + (ch - '\u0660')   // Arabic-Indic
                    in '\u06F0'..'\u06F9' -> '0' + (ch - '\u06F0')   // Eastern Arabic-Indic
                    '\u066B' -> '.'                                    // Arabic decimal point
                    '\u066C', '\u2019', '\'' -> ','                    // Arabic thousands, apostrophes
                    '\u2212' -> '-'                                    // proper minus sign
                    else -> ch
                }
            }.joinToString("")
        s = s.replace(Regex("(?i)(qar|qr|usd|lkr|aed|rs\\.?|\\$)"), "")
        s = s.filterNot { it.isWhitespace() || it == '\u00A0' || it == '\u202F' }
        if (s.isEmpty()) return null
        val negative = s.startsWith("-")
        s = s.removePrefix("-").removePrefix("+")
        if (s.isEmpty() || s.any { !it.isDigit() && it != '.' && it != ',' }) return null
        val lastDot = s.lastIndexOf('.')
        val lastComma = s.lastIndexOf(',')
        val normal = when {
            lastDot >= 0 && lastComma >= 0 ->
                // Whichever comes last is the decimal mark; the other one separates thousands.
                if (lastDot > lastComma) s.replace(",", "") else s.replace(".", "").replace(',', '.')
            lastComma >= 0 -> {
                val after = s.length - lastComma - 1
                // One comma with one or two digits after it is a decimal comma ("258,67"); otherwise thousands.
                if (s.count { it == ',' } == 1 && after in 1..2) s.replace(',', '.') else s.replace(",", "")
            }
            lastDot >= 0 && s.count { it == '.' } > 1 -> {
                // "1.250.000" is thousands; "1.250.50" keeps only the last dot as decimal.
                val after = s.length - lastDot - 1
                if (after == 3) s.replace(".", "") else s.substring(0, lastDot).replace(".", "") + s.substring(lastDot)
            }
            else -> s
        }
        val v = normal.toDoubleOrNull() ?: return null
        val signed = if (negative) -v else v
        if (signed.isNaN() || signed.isInfinite() || kotlin.math.abs(signed) >= 100_000_000_000.0) return null
        if (signed < 0 && !allowNegative) return null
        if (signed == 0.0 && !allowZero) return null
        return signed
    }
}
