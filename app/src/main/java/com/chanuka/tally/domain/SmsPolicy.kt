package com.chanuka.tally.domain

import com.chanuka.tally.domain.ai.AiText
import com.chanuka.tally.domain.parse.ParsedReceipt
import kotlinx.serialization.json.*

object SmsPolicy {
    fun sender(value: String): String {
        val s = value.trim().uppercase()
        return if (s.matches(Regex("""\+?[\d ()-]+"""))) s.replace(Regex("""[ ()-]"""), "") else s
    }

    private val privateText = Regex("""(?i)otp|one[\s-]*time|pass(word|code)|one use|verification|do not disclose|never share|secure key|validation key|security code|authenticat|activation code|authorisation code|authorization code|\b(pin|cvv|cvc|code|login|token|tan|2fa)\b|do not share|رمز|كلمة المرور|تحقق|රහස්|மறைக்குறி""")
    private val ignore = Regex("""(?i)declin|unsuccessful|failed|pending|insufficient|rejected|attempt|offer\b|discount|pre.approv|due date|payment due|reminder|not debited|will be|request for|not processed|ignore previous|تم رفض""")
    private val action = Regex("""(?i)spent|used|purchase|paid|debited|credited|withdraw|transaction|transfer|received|sent|refund|revers|deposit|payment|charged|salary|POS\b|ATM\b|خصم|إيداع|شراء|دفع|تحويل|سحب""")
    private val codes = (Currency.known + listOf("QR","RS","DHS")).joinToString("|")
    private const val number = """\d+(?:,\d{3})*(?:\.\d{1,3})?"""
    private val money = Regex("""(?i)(?<![\p{L}\d])(?:($codes)\.?\s*:?\s*($number)(?!\d|\.\d)|($number)\s*($codes)\b)""")
    private val balance = Regex("""(?i)(available\s+)?(balance|bal\b|credit limit|الرصيد)\s*(is|of)?\s*[:=-]?\s*$""")
    private fun amounts(s: String) = money.findAll(s).filterNot { balance.containsMatchIn(s.take(it.range.first)) }.map {
        val (_, a,b,c,d) = it.groupValues
        Currency.normalize(a+d) to (b+c).replace(",", "").toDoubleOrNull()
    }.toList()

    fun safeBody(raw: String): String? {
        if (raw.length !in 5..1800 || privateText.containsMatchIn(raw) || ignore.containsMatchIn(raw)) return null
        val text = raw.replace(Regex("""(?i)(https?://|www\.)\S+|\S+@\S+|\b[A-Z]{2}\d{2}[A-Z0-9]{10,}\b"""), "[hidden]")
            .replace(Regex("""\p{Nd}(?:[ -]?\p{Nd}){5,}""")) { "••••" + it.value.takeLast(4) }
            .replace(Regex("""\s+"""), " ").trim()
        return text.takeIf { action.containsMatchIn(it) && amounts(it).isNotEmpty() }
    }

    // The bank balance is useful evidence on the device, but isn't a payment.
    fun forAnalysis(text: String) = money.replace(text) { match ->
        if (balance.containsMatchIn(text.take(match.range.first))) "[hidden]" else match.value
    }

    fun validate(text: String, answer: String): ParsedReceipt? = runCatching {
        val obj = Json.parseToJsonElement(answer).jsonObject
        if (obj["is_receipt"]?.jsonPrimitive?.booleanOrNull != true ||
            obj["direction"]?.jsonPrimitive?.content !in listOf("spent","received","sent","refund") ||
            obj["confirmed"]?.jsonPrimitive?.booleanOrNull != true) return null
        val r = AiText.readReceipt(answer)?.receipt ?: return null
        if (Currency.normalize(obj.getValue("currency").jsonPrimitive.content) != r.currency ||
            obj.getValue("amount").jsonPrimitive.double != r.amount || amounts(text).firstOrNull() != (r.currency to r.amount) ||
            r.merchant.isBlank() || r.merchant.contains(Regex("""\d{6}"""))) return null
        if (Regex("(?i)refund|reversal|reversed").containsMatchIn(text) && !r.refund) return null
        r.copy(balance = com.chanuka.tally.domain.parse.ReceiptParsers.findBalance(text), cardLast4 = r.cardLast4?.takeIf { text.contains(it) },
            fee = r.fee?.takeIf { (r.currency to it) in amounts(text) })
    }.getOrNull()
}
