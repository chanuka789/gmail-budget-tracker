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
        "CAD" to 2.65, "AUD" to 2.4, "NZD" to 2.15, "CHF" to 4.15, "HKD" to 0.47, "MYR" to 0.8, "THB" to 0.1,
        "PHP" to 0.063, "PKR" to 0.013, "BDT" to 0.03, "NPR" to 0.027, "ZAR" to 0.2, "IDR" to 0.00023, "KRW" to 0.0026,
        "SEK" to 0.35, "NOK" to 0.34, "DKK" to 0.53, "PLN" to 0.92, "JOD" to 5.13, "MAD" to 0.37,
    )

    /** Every currency code Tally can read in an email. */
    val known: Set<String> get() = fallbackToQar.keys

    fun normalize(code: String): String? = when (code.trim().uppercase()) {
        "QAR", "QR", "QR." -> "QAR"
        "USD", "US$", "$" -> "USD"
        "AED", "DHS", "DH" -> "AED"
        "LKR", "RS", "RS." -> "LKR"
        "EUR", "€" -> "EUR"
        "GBP", "£" -> "GBP"
        "SAR", "SR" -> "SAR"
        else -> code.trim().uppercase().takeIf { it in fallbackToQar }
    }

    fun toQar(amount: Double, currency: String, rates: Map<String, Double> = fallbackToQar): Double =
        amount * (rates[currency] ?: fallbackToQar[currency] ?: 1.0)
}
