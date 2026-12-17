package com.chanuka.tally.domain.ai

import com.chanuka.tally.domain.Category
import com.chanuka.tally.domain.Currency
import com.chanuka.tally.domain.parse.ParsedReceipt
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Prompts sent to DeepSeek and the readers for its answers. Pure Kotlin so it can be tested. */
object AiText {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val longDigits = Regex("""\d[\d \-]{7,}\d""")
    private val emails = Regex("""[\w.+-]+@[\w-]+\.[\w.]+""")

    /** Card and account numbers and email addresses are hidden before anything is sent. */
    fun redact(text: String): String = text
        .replace(longDigits) { m -> "#".repeat(4) + m.value.filter(Char::isDigit).takeLast(4) }
        .replace(emails, "[email]")
        .take(4000)

    val receiptSystem = """
        You read one email and decide if it is a receipt for money the user spent.
        Reply with JSON only: {"is_receipt": bool, "merchant": string, "amount": number,
        "currency": "QAR"|"USD"|"LKR"|"AED", "category": one of ${Category.entries.joinToString("|") { it.name }},
        "is_subscription": bool, "is_atm_withdrawal": bool, "domain": the merchant's website like "netflix.com" or ""}.
        Use the final total actually charged, including tips. If unsure it is a receipt, set is_receipt false.
    """.trimIndent()

    fun receiptUser(from: String, subject: String, body: String) = "From: ${redact(from)}\nSubject: $subject\n\n${redact(body)}"

    data class AiReceipt(val receipt: ParsedReceipt, val isSubscription: Boolean, val domain: String?)

    fun readReceipt(answer: String): AiReceipt? {
        val o = obj(answer) ?: return null
        if (o.bool("is_receipt") != true) return null
        val amount = o["amount"]?.jsonPrimitive?.doubleOrNull ?: return null
        if (amount <= 0 || amount > 1_000_000) return null
        val currency = Currency.normalize(o.str("currency") ?: "QAR") ?: "QAR"
        val category = Category.entries.firstOrNull { it.name.equals(o.str("category"), true) } ?: Category.Other
        val merchant = o.str("merchant")?.trim()?.take(40)?.ifBlank { null } ?: return null
        val withdrawal = o.bool("is_atm_withdrawal") == true
        return AiReceipt(
            ParsedReceipt(merchant, amount, currency, if (withdrawal) Category.Other else category, isWithdrawal = withdrawal, confident = true),
            isSubscription = o.bool("is_subscription") == true,
            domain = o.str("domain")?.trim()?.lowercase()?.takeIf { it.matches(Regex("""[a-z0-9.-]+\.[a-z]{2,}""")) },
        )
    }

    val matchSystem = """
        Two payment records may be the same payment: one from a phone notification, one from an email
        that can arrive up to 3 days later. The email total can be higher because of a tip or a fee.
        Reply with JSON only: {"same": bool, "reason": short string}.
    """.trimIndent()

    fun matchUser(a: String, amountA: Double, b: String, amountB: Double, hoursApart: Double) =
        "Notification: $a, QAR %.2f\nEmail: $b, QAR %.2f\nHours apart: %.1f".format(amountA, amountB, hoursApart)

    fun readMatch(answer: String): Boolean? = obj(answer)?.bool("same")

    val summarySystem = """
        Write a short, friendly summary of someone's spending for one month, in plain English at a B2 level.
        Two or three sentences, no lists, no advice about investing. Amounts are in QAR.
        Reply with JSON only: {"summary": string}.
    """.trimIndent()

    /** Only totals go to DeepSeek for the summary, never single purchases or merchants. */
    fun summaryUser(month: String, total: Double, lastMonth: Double, byCategory: List<Pair<String, Double>>) =
        "Month: $month\nTotal: %.0f\nLast month: %.0f\nBy category: ".format(total, lastMonth) +
            byCategory.joinToString { (c, v) -> "$c %.0f".format(v) }

    fun readSummary(answer: String): String? = obj(answer)?.str("summary")?.trim()?.take(600)?.ifBlank { null }

    private fun obj(answer: String): JsonObject? {
        val start = answer.indexOf('{'); val end = answer.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        return runCatching { json.parseToJsonElement(answer.substring(start, end + 1)).jsonObject }.getOrNull()
    }
    private fun JsonObject.str(k: String) = this[k]?.jsonPrimitive?.contentOrNull
    private fun JsonObject.bool(k: String) = this[k]?.jsonPrimitive?.booleanOrNull
}
