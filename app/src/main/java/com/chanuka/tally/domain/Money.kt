package com.chanuka.tally.domain

import java.text.NumberFormat
import java.util.Locale

private val qarFormat: NumberFormat = NumberFormat.getNumberInstance(Locale.US).apply {
    maximumFractionDigits = 0
    minimumFractionDigits = 0
}

fun formatQar(amount: Double): String = "QAR " + qarFormat.format(amount)
