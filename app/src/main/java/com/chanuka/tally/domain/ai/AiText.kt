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
    private val emails = Regex("""[\w.+-]+@([\w-]+\.[\w.]+)""")

    /** Card and account numbers and email addresses are hidden before anything is sent. */
    fun redact(text: String): String = text
        .replace(longDigits) { m -> "#".repeat(4) + m.value.filter(Char::isDigit).takeLast(4) }
        .replace(emails, "[email]")
        .take(4000)

    val receiptSystem get() = """
        You read one email and decide if it records money the user just spent, received or moved.
        Reply with JSON only: {"is_receipt": bool, "direction": "spent" | "received" | "sent" | "refund" | "none",
        "merchant": string, "amount": number, "fee": number or 0,
        "currency": ISO code like "QAR", "USD", "LKR", "AED", "EUR", "GBP", "SAR" or "INR",
        "category": one of ${Category.entries.joinToString("|") { it.label }},
        "is_subscription": bool, "is_atm_withdrawal": bool, "card_last4": string or "",
        "domain": the merchant's own website like "netflix.com", or ""}.
        Rules:
        - is_receipt is true only for money that left the user's account or card: a receipt, invoice that was paid,
          card alert, bill payment, or cash taken out at an ATM.
        - direction "refund" is money a shop or service gave back for an earlier payment (a refund or a reversal);
          then is_receipt is false, amount is the money given back and merchant is the shop it came from.
        - is_receipt is false for refunds, money received, promotions and discounts, one-time passwords,
          statements or amounts due, delivery or shipping updates, failed or declined payments, and quotes.
        - amount is the final total actually charged, including tips, delivery and fees, without the currency sign.
        - merchant is the shop or service the user knows, short and in normal capitals, like "Talabat", "Uber",
          "Netflix" or "Carrefour". For a card alert, use the place named in the alert.
        - category: food delivery and restaurants are Food; supermarkets are Groceries; taxis, rides, fuel and parking
          are Transport; phone, internet, electricity and water are Bills; streaming and app plans are Subscriptions;
          ATM cash is Other.
        - is_subscription is true for a plan that renews by itself (monthly or yearly).
        - domain is the merchant's website, not the bank's or the payment company's. Leave it "" if unsure.
        - direction "received" is money that came into the user's account (salary, a transfer arriving, a deposit);
          then is_receipt is false and merchant is who sent it, or "Salary".
        - direction "sent" is a bank transfer or remittance the user sent from their account; then is_receipt is false,
          merchant is the bank, and fee is any transfer charge the email names.
        - direction "none" is anything else, including offers, reminders of a payment still to come, and bills not yet paid.
        - A bank card alert like "was used for CAD 1.50 at PATREON ... Balance: QAR 962.04" is a payment of CAD 1.50.
          The "Balance", "Updated balance" or "Available balance" figure is what is left in the account; it is never the amount.
          Keep the currency the payment was made in.
        - Cash taken out at an ATM or at City Exchange is is_atm_withdrawal true.
        - A card payment at a money exchange or remittance company (like "Unimoni Exchange", "Al Zaman Exchange",
          "Lulu Exchange" or "Western Union") is money the user sent home to their own account: direction "sent",
          is_receipt false, is_atm_withdrawal false, merchant is the exchange company. City Exchange is cash, as above.
        - "Someone paid you" or "sent you" (for example Splitwise's "Hasitha paid you QAR23.77") is money the user got:
          direction "received", is_receipt false, merchant is the person who paid.
        - Only the newest message counts. Older alerts quoted below it are other payments.
        - One-time passwords, login codes, balance-only notices and statements are direction "none".
        Read the whole email carefully and think it through before you answer. Then reply with the JSON only.
        If you are not sure it is money spent, set is_receipt false.
    """.trimIndent()

    /** The sender's name and company domain stay (they name the shop and its website); every other address is hidden. */
    fun receiptUser(from: String, subject: String, body: String, learned: List<String> = emptyList()) =
        (if (learned.isEmpty()) "" else "What the user taught Tally about this sender:\n" + learned.take(5).joinToString("\n") { "- " + it.take(160) } + "\n\n") +
            "From: ${sender(from)}\nSubject: $subject\n\n${redact(body)}"

    private fun sender(from: String): String {
        val name = from.substringBefore("<").trim().trim('"')
        val domain = emails.find(from)?.groupValues?.get(1)
        return listOfNotNull(name.takeIf { it.isNotBlank() && !it.contains("@") }, domain?.let { "(sent from $it)" }).joinToString(" ").ifBlank { "unknown" }
    }

    data class AiReceipt(val receipt: ParsedReceipt, val isSubscription: Boolean, val domain: String?)

    fun readReceipt(answer: String): AiReceipt? {
        val o = obj(answer) ?: return null
        val refund = o.str("direction")?.lowercase() == "refund"
        val dir = when (o.str("direction")?.lowercase()) {
            "received" -> com.chanuka.tally.domain.parse.Direction.Received
            "sent" -> com.chanuka.tally.domain.parse.Direction.Sent
            else -> com.chanuka.tally.domain.parse.Direction.Spent
        }
        if (o.bool("is_receipt") != true && dir == com.chanuka.tally.domain.parse.Direction.Spent && !refund) return null
        val amount = o["amount"]?.jsonPrimitive?.let { it.doubleOrNull ?: it.contentOrNull?.let(::numberIn) } ?: return null
        if (amount <= 0 || amount > 1_000_000) return null
        val code = o.str("currency")?.trim().orEmpty()
        val currency = Currency.normalize(code.ifBlank { "QAR" })
        val category = Category.find(o.str("category")) ?: Category.Other
        val merchant = o.str("merchant")?.trim()?.take(40)?.ifBlank { null } ?: return null
        val withdrawal = o.bool("is_atm_withdrawal") == true
        val last4 = o.str("card_last4")?.filter(Char::isDigit)?.takeLast(4)?.takeIf { it.length == 4 }
        return AiReceipt(
            ParsedReceipt(
                merchant, amount, currency ?: "QAR", if (withdrawal) Category.Other else category,
                cardLast4 = last4, isWithdrawal = withdrawal && dir == com.chanuka.tally.domain.parse.Direction.Spent,
                // A currency Tally doesn't know is kept, but marked for you to check.
                confident = currency in Currency.supported,
                direction = dir,
                fee = o["fee"]?.jsonPrimitive?.doubleOrNull?.takeIf { it > 0 && it < amount },
                refund = refund,
            ),
            isSubscription = o.bool("is_subscription") == true,
            domain = o.str("domain")?.trim()?.lowercase()?.removePrefix("https://")?.removePrefix("http://")?.removePrefix("www.")
                ?.substringBefore('/')?.takeIf { it.matches(Regex("""[a-z0-9.-]+\.[a-z]{2,}""")) },
        )
    }

    /** True when DeepSeek clearly answered that the email isn't money spent. */
    fun saysNotSpending(answer: String): Boolean = obj(answer)?.let { o ->
        o.bool("is_receipt") == false && o.str("direction")?.lowercase().let { it == null || it == "none" || it == "spent" }
    } == true

    /** "QAR 1,250.50" or "1250.5" as a number. */
    private fun numberIn(s: String): Double? = Regex("""\d[\d,]*(?:\.\d+)?""").find(s)?.value?.replace(",", "")?.toDoubleOrNull()

    val matchSystem = """
        Two payment records may be the same payment, read from two different emails: for example a bank's card alert
        ("UBR* PENDING.UBER.COM") and the shop's own receipt ("Uber"), or the same order's confirmation and its receipt.
        They can arrive up to 3 days apart, and the receipt total can be higher because of a tip or a fee.
        Two separate purchases at the same shop for the same price on different days are NOT the same payment.
        Reply with JSON only: {"same": bool, "reason": short string}.
    """.trimIndent()

    fun matchUser(a: String, amountA: Double, b: String, amountB: Double, hoursApart: Double) =
        "First: $a, QAR %.2f\nSecond: $b, QAR %.2f\nHours apart: %.1f".format(amountA, amountB, hoursApart)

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
