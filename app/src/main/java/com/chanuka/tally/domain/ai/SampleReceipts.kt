package com.chanuka.tally.domain.ai

import com.chanuka.tally.domain.Category
import com.chanuka.tally.domain.parse.EmailIn

/**
 * Made-up emails for checking how DeepSeek reads receipts, in tests and from Settings > Test DeepSeek.
 * None of them comes from a real inbox. Each says what a correct reading looks like.
 */
object SampleReceipts {
    data class Expect(
        val isReceipt: Boolean,
        val amount: Double = 0.0,
        val currency: String = "QAR",
        val categories: Set<Category> = emptySet(),
        /** Any of these words in the merchant's name counts as right. */
        val merchantAny: List<String> = emptyList(),
        val subscription: Boolean? = null,
        val withdrawal: Boolean = false,
        val domain: String? = null,
        val cardLast4: String? = null,
        /** Money back for an earlier payment: saved as a refund, not as spending. */
        val refund: Boolean = false,
    )

    data class Sample(val title: String, val email: EmailIn, val expect: Expect)

    private const val DAY = 1_765_000_000_000L
    private fun mail(id: String, from: String, subject: String, text: String, daysAgo: Int = 0) =
        EmailIn(id, from, subject, text.trimIndent(), DAY - daysAgo * 86_400_000L)

    val all: List<Sample> = listOf(
        Sample("Talabat order", mail("s1", "Talabat <no-reply@talabat.com>", "Your order from Burger Lab is confirmed", """
            Thanks for ordering with Talabat!
            Order #QA-48213
            1x Classic Smash Burger   QAR 32.00
            1x Fries                  QAR 12.00
            Delivery fee              QAR 9.50
            Service fee               QAR 5.00
            Total paid                QAR 58.50
            Paid with Visa ending 4821
        """), Expect(true, 58.50, "QAR", setOf(Category.Food), listOf("talabat", "burger"), subscription = false, domain = "talabat.com", cardLast4 = "4821")),

        Sample("Uber trip with a tip", mail("s2", "Uber Receipts <noreply@uber.com>", "Your Wednesday evening trip with Uber", """
            Total QAR 29.00
            Trip fare        QAR 24.00
            Tip              QAR 5.00
            Thanks for tipping your driver.
            Pickup: Lusail Marina  Drop-off: Doha Festival City
            Charged to Mastercard •••• 7730
        """), Expect(true, 29.00, "QAR", setOf(Category.Transport), listOf("uber"), subscription = false, domain = "uber.com", cardLast4 = "7730")),

        Sample("Netflix plan", mail("s3", "Netflix <info@account.netflix.com>", "Your Netflix membership has been renewed", """
            Hi,
            We've charged QAR 39.00 for your Standard plan.
            Your next billing date is 18 January 2027.
            Questions? Visit help.netflix.com
        """), Expect(true, 39.00, "QAR", setOf(Category.Subscriptions), listOf("netflix"), subscription = true, domain = "netflix.com")),

        Sample("Spotify in US dollars", mail("s4", "Spotify <no-reply@spotify.com>", "Your Spotify Premium receipt", """
            Spotify Premium Individual
            Period: 12 Dec 2026 – 11 Jan 2027
            Total: $10.99 USD
            Payment method: Visa •••• 4821
            Your plan renews automatically every month.
        """), Expect(true, 10.99, "USD", setOf(Category.Subscriptions), listOf("spotify"), subscription = true, domain = "spotify.com")),

        Sample("Ooredoo bill paid", mail("s5", "Ooredoo <ebill@ooredoo.qa>", "Payment received for your Shahry bill", """
            Dear customer,
            We have received your payment of QR 180.00 for account 8840-XXXX.
            Plan: Shahry 180
            Thank you for choosing Ooredoo.
        """), Expect(true, 180.00, "QAR", setOf(Category.Bills, Category.Subscriptions), listOf("ooredoo"), domain = "ooredoo.qa")),

        Sample("Bank card alert at a supermarket", mail("s6", "CBQ Alerts <alerts@cbq.qa>", "Card transaction alert", """
            Dear Customer, your Credit Card ending 4821 was used for QAR 245.75 at CARREFOUR CITY CENTER DOHA on 18/12/2026 19:42.
            Available limit QAR 12,400.00. If this wasn't you, call 4449 0000.
        """), Expect(true, 245.75, "QAR", setOf(Category.Groceries), listOf("carrefour"), subscription = false, cardLast4 = "4821")),

        Sample("Cash from an ATM", mail("s7", "CBQ Alerts <alerts@cbq.qa>", "ATM cash withdrawal", """
            Dear Customer, QAR 500.00 was withdrawn from your account ending 0193 at ATM CBQ WEST BAY on 17/12/2026 13:05.
        """), Expect(true, 500.00, "QAR", setOf(Category.Other), withdrawal = true)),

        Sample("Amazon order in dirhams", mail("s8", "Amazon.ae <order-update@amazon.ae>", "Your Amazon.ae order of \"Running shoes\"", """
            Order #407-1192837
            Running shoes, size 42   AED 129.00
            Shipping                 AED 0.00
            Order total              AED 129.00
            Charged to card ending 4821.
        """), Expect(true, 129.00, "AED", setOf(Category.Shopping), listOf("amazon"), domain = "amazon.ae")),

        Sample("Food order in Sri Lanka", mail("s9", "PickMe Food <receipts@pickme.lk>", "Your PickMe Food receipt", """
            Order from Perera & Sons, Colombo 03
            Items     LKR 2,050.00
            Delivery  LKR 300.00
            Total     LKR 2,350.00
        """), Expect(true, 2350.00, "LKR", setOf(Category.Food), listOf("pickme", "perera"), domain = "pickme.lk")),

        Sample("A refund (money back)", mail("s10", "Talabat <no-reply@talabat.com>", "Your refund is on its way", """
            We've refunded QAR 22.00 to your Visa ending 4821 for order #QA-47710.
            It can take 5-7 working days to show.
        """), Expect(false, amount = 22.0, refund = true)),

        Sample("A promotion (not spending)", mail("s11", "Snoonu <hello@snoonu.com>", "50% off your next 3 orders!", """
            This weekend only: 50% off your next 3 orders, up to QAR 30 per order.
            Use code TALLY50 at checkout.
        """), Expect(false)),

        Sample("A one-time password (not spending)", mail("s12", "CBQ <otp@cbq.qa>", "Your one-time password", """
            Your OTP for the purchase of QAR 120.00 at LULU HYPERMARKET is 482913. Do not share it with anyone.
        """), Expect(false)),

        Sample("A card statement (not spending)", mail("s13", "CBQ <estatements@cbq.qa>", "Your credit card statement is ready", """
            Your December statement is ready.
            Total amount due: QAR 3,200.00
            Minimum payment due: QAR 160.00 by 10 January 2027.
        """), Expect(false)),

        Sample("A declined payment (not spending)", mail("s14", "Uber <noreply@uber.com>", "Payment failed", """
            We couldn't charge QAR 31.00 to your card ending 4821. Please update your payment method.
        """), Expect(false)),
    )

    /** What differs between DeepSeek's reading and the right one; empty when it read the email correctly. */
    fun differences(s: Sample, got: AiText.AiReceipt?): List<String> {
        val e = s.expect
        if (e.refund) return when {
            got == null -> listOf("didn't see the refund")
            !got.receipt.refund -> listOf("counted the refund as spending")
            kotlin.math.abs(got.receipt.amount - e.amount) > 0.005 -> listOf("refund ${got.receipt.amount}, should be ${e.amount}")
            else -> emptyList()
        }
        if (!e.isReceipt) return if (got == null) emptyList() else listOf("counted it as spending (${got.receipt.currency} ${got.receipt.amount})")
        if (got == null) return listOf("didn't count it as spending")
        val r = got.receipt
        val out = mutableListOf<String>()
        if (kotlin.math.abs(r.amount - e.amount) > 0.005) out += "amount ${r.amount}, should be ${e.amount}"
        if (r.currency != e.currency) out += "currency ${r.currency}, should be ${e.currency}"
        if (e.categories.isNotEmpty() && r.category !in e.categories) out += "category ${r.category.label}, should be ${e.categories.joinToString(" or ") { it.label }}"
        if (e.merchantAny.isNotEmpty() && e.merchantAny.none { r.merchant.contains(it, ignoreCase = true) }) out += "merchant \"${r.merchant}\""
        if (e.subscription != null && got.isSubscription != e.subscription) out += if (e.subscription) "missed that it renews" else "called it a subscription"
        if (r.isWithdrawal != e.withdrawal) out += if (e.withdrawal) "missed the ATM withdrawal" else "called it an ATM withdrawal"
        if (e.domain != null && got.domain != null && !got.domain.endsWith(e.domain.substringAfter("account."))) out += "website ${got.domain}, should be ${e.domain}"
        if (e.cardLast4 != null && r.cardLast4 != null && r.cardLast4 != e.cardLast4) out += "card ${r.cardLast4}, should be ${e.cardLast4}"
        return out
    }
}
