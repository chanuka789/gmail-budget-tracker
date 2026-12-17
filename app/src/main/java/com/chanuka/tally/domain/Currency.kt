package com.chanuka.tally.domain

/**
 * Converts to QAR, the main currency.
 * QAR and AED are both fixed to the US dollar, so those rates barely move.
 * The LKR rate is a rough fallback until daily rates arrive (milestone 5).
 */
object Currency {
    val supported = listOf("QAR", "USD", "LKR", "AED")

    private val fallbackToQar = mapOf(
        "QAR" to 1.0,
        "USD" to 3.64,
        "AED" to 3.64 / 3.6725,
        "LKR" to 0.0121,
    )

    fun normalize(code: String): String? = when (code.trim().uppercase()) {
        "QAR", "QR", "QR." -> "QAR"
        "USD", "US$", "$" -> "USD"
        "AED", "DHS", "DH" -> "AED"
        "LKR", "RS", "RS." -> "LKR"
        else -> null
    }

    fun toQar(amount: Double, currency: String, rates: Map<String, Double> = fallbackToQar): Double =
        amount * (rates[currency] ?: fallbackToQar[currency] ?: 1.0)
}
