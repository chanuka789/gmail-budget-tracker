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
        // Rough values for other currencies DeepSeek may find; such payments are marked for you to check.
        "EUR" to 3.95, "GBP" to 4.6, "SAR" to 0.97, "KWD" to 11.85, "OMR" to 9.45, "BHD" to 9.66,
        "INR" to 0.042, "EGP" to 0.074, "TRY" to 0.1, "JPY" to 0.024, "CNY" to 0.5, "SGD" to 2.7,
    )

    fun normalize(code: String): String? = when (code.trim().uppercase()) {
        "QAR", "QR", "QR." -> "QAR"
        "USD", "US$", "$" -> "USD"
        "AED", "DHS", "DH" -> "AED"
        "LKR", "RS", "RS." -> "LKR"
        "EUR", "€" -> "EUR"
        "GBP", "£" -> "GBP"
        "SAR", "SR" -> "SAR"
        "KWD", "OMR", "BHD", "INR", "EGP", "TRY", "JPY", "CNY", "SGD" -> code.trim().uppercase()
        else -> null
    }

    fun toQar(amount: Double, currency: String, rates: Map<String, Double> = fallbackToQar): Double =
        amount * (rates[currency] ?: fallbackToQar[currency] ?: 1.0)
}
