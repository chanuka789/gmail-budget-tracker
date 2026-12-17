package com.chanuka.tally.domain.parse

import com.chanuka.tally.domain.Category

/** A payment notification as the phone shows it. */
data class PaymentNote(val app: String, val title: String, val text: String, val postedAtMillis: Long)

/**
 * Reads Google Wallet and CBQ payment notifications. Only these apps are read, and only
 * when "Read payment notifications" is on. Nothing else on the phone is looked at.
 */
object NotificationParser {
    const val WALLET = "com.google.android.apps.walletnfcrel"

    fun isAllowed(packageName: String) = packageName == WALLET || packageName.lowercase().contains("cbq")

    private val skip = Regex("""(?i)\b(declined|failed|refund|reversed|otp|one-time|password|verification code|added to wallet|received)\b""")

    fun parse(n: PaymentNote): ParsedReceipt? {
        if (!isAllowed(n.app)) return null
        val all = n.title + "\n" + n.text
        if (skip.containsMatchIn(all)) return null
        val (amount, currency) = ReceiptParsers.findAmount(all) ?: return null
        val card = ReceiptParsers.findCard(all)
        val merchant = if (n.app == WALLET) {
            // Wallet shows the shop as the title, e.g. "Talabat" / "QAR 45.00 with Visa ••4821".
            n.title.trim().takeIf { it.isNotBlank() && ReceiptParsers.findAmount(it) == null }
        } else {
            Regex("""(?i)\bat\s+([A-Za-z0-9][A-Za-z0-9 &'.*\-/]{1,40}?)(?=\s+on\b|\s*[.,;]|$)""").find(n.text)?.groupValues?.get(1)?.trim()
        } ?: return null
        val atm = Regex("""(?i)\b(atm|cash withdrawal)\b""").containsMatchIn(all)
        return ParsedReceipt(merchant, amount, currency, Category.Other, card, isWithdrawal = atm, confident = false)
    }
}
