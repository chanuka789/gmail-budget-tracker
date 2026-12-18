package com.chanuka.tally.domain

import java.text.NumberFormat
import java.util.Locale

private val qarFormat: NumberFormat = NumberFormat.getNumberInstance(Locale.US).apply {
    maximumFractionDigits = 0
    minimumFractionDigits = 0
}

/**
 * The currency every amount is shown in. Tally keeps amounts in QAR and changes them to this
 * currency only when it shows them. Set from Settings, or by asking in the chat.
 */
object Display {
    @Volatile var currency: String = "QAR"
        private set
    /** How many QAR one unit of [currency] is worth. */
    @Volatile var qarPer: Double = 1.0
        private set

    fun set(code: String, rates: Map<String, Double>) {
        val c = code.trim().uppercase().ifBlank { "QAR" }
        currency = c
        qarPer = if (c == "QAR") 1.0 else Currency.toQar(1.0, c, rates).takeIf { it > 0 } ?: 1.0
    }

    /** A QAR amount in the shown currency. */
    fun of(qar: Double): Double = qar / qarPer
}

/** A QAR amount as shown: "QAR 1,240", or in the currency chosen in Settings. */
fun formatQar(amount: Double): String = Display.currency + " " + qarFormat.format(Display.of(amount))
