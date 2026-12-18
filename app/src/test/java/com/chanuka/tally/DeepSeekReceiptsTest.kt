package com.chanuka.tally

import com.chanuka.tally.data.ai.Assistant
import com.chanuka.tally.data.ai.ChatApi
import com.chanuka.tally.data.ai.DeepSeekApi
import com.chanuka.tally.data.db.PurchaseEntity
import com.chanuka.tally.data.gmail.MailSource
import com.chanuka.tally.data.sync.GmailSync
import com.chanuka.tally.data.sync.PurchaseStore
import com.chanuka.tally.data.toDomain
import com.chanuka.tally.domain.Category
import com.chanuka.tally.domain.Match
import com.chanuka.tally.domain.Matcher
import com.chanuka.tally.domain.Purchase
import com.chanuka.tally.domain.Source
import com.chanuka.tally.domain.SubscriptionFinder
import com.chanuka.tally.domain.ai.AiText
import com.chanuka.tally.domain.ai.SampleReceipts
import com.chanuka.tally.domain.parse.EmailIn
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/**
 * Checks the whole DeepSeek path with made-up emails (SampleReceipts): the prompt, what is sent,
 * how answers are read, what gets saved, subscriptions found, and duplicates joined.
 * The recorded answers below are written the way DeepSeek answers. With DEEPSEEK_API_KEY set,
 * [liveDeepSeekReadsEverySampleRight] asks the real DeepSeek too.
 */
class DeepSeekReceiptsTest {
    private val zone = ZoneId.of("Asia/Qatar")

    /** DeepSeek-style answers for each sample email, by id. */
    private val recorded = mapOf(
        "s1" to """{"is_receipt": true, "merchant": "Talabat", "amount": 58.5, "currency": "QAR", "category": "Food", "is_subscription": false, "is_atm_withdrawal": false, "card_last4": "4821", "domain": "talabat.com"}""",
        "s2" to """{"is_receipt": true, "merchant": "Uber", "amount": 29.00, "currency": "QAR", "category": "Transport", "is_subscription": false, "is_atm_withdrawal": false, "card_last4": "7730", "domain": "uber.com"}""",
        "s3" to """{"is_receipt": true, "merchant": "Netflix", "amount": 39, "currency": "QAR", "category": "Subscriptions", "is_subscription": true, "is_atm_withdrawal": false, "card_last4": "", "domain": "netflix.com"}""",
        "s4" to """```json
{"is_receipt": true, "merchant": "Spotify", "amount": "10.99", "currency": "USD", "category": "Subscriptions", "is_subscription": true, "is_atm_withdrawal": false, "card_last4": "4821", "domain": "https://www.spotify.com/"}
```""",
        "s5" to """{"is_receipt": true, "merchant": "Ooredoo", "amount": 180.0, "currency": "QR", "category": "Bills", "is_subscription": true, "is_atm_withdrawal": false, "card_last4": "", "domain": "ooredoo.qa"}""",
        "s6" to """{"is_receipt": true, "merchant": "Carrefour", "amount": 245.75, "currency": "QAR", "category": "Groceries", "is_subscription": false, "is_atm_withdrawal": false, "card_last4": "4821", "domain": "carrefour.com"}""",
        "s7" to """{"is_receipt": true, "merchant": "CBQ ATM West Bay", "amount": 500, "currency": "QAR", "category": "Other", "is_subscription": false, "is_atm_withdrawal": true, "card_last4": "0193", "domain": ""}""",
        "s8" to """{"is_receipt": true, "merchant": "Amazon", "amount": 129.00, "currency": "AED", "category": "Shopping", "is_subscription": false, "is_atm_withdrawal": false, "card_last4": "4821", "domain": "amazon.ae"}""",
        "s9" to """{"is_receipt": true, "merchant": "PickMe Food", "amount": 2350.00, "currency": "LKR", "category": "Food", "is_subscription": false, "is_atm_withdrawal": false, "card_last4": "", "domain": "pickme.lk"}""",
        "s10" to """{"is_receipt": false, "direction": "refund", "merchant": "Talabat", "amount": 22.0, "currency": "QAR", "category": "Food", "is_subscription": false, "is_atm_withdrawal": false, "card_last4": "4821", "domain": "talabat.com"}""",
        "s11" to """{"is_receipt": false, "merchant": "Snoonu", "amount": 0, "currency": "QAR", "category": "Food", "is_subscription": false, "is_atm_withdrawal": false, "card_last4": "", "domain": "snoonu.com"}""",
        "s12" to """{"is_receipt": false, "merchant": "Lulu Hypermarket", "amount": 120, "currency": "QAR", "category": "Groceries", "is_subscription": false, "is_atm_withdrawal": false, "card_last4": "", "domain": ""}""",
        "s13" to """{"is_receipt": false, "merchant": "CBQ", "amount": 3200, "currency": "QAR", "category": "Other", "is_subscription": false, "is_atm_withdrawal": false, "card_last4": "", "domain": "cbq.qa"}""",
        "s14" to """{"is_receipt": false, "merchant": "Uber", "amount": 31, "currency": "QAR", "category": "Transport", "is_subscription": false, "is_atm_withdrawal": false, "card_last4": "4821", "domain": "uber.com"}""",
    )

    private fun mailOf(emails: List<EmailIn>) = object : MailSource {
        override suspend fun search(query: String, max: Int) = emails.map { it.id }.take(max)
        override suspend fun fetch(id: String) = emails.first { it.id == id }
    }

    /** Answers by the email id found in what Tally sends, so each email gets its own recorded answer. */
    private val sent = mutableListOf<String>()
    private val fakeDeepSeek = ChatApi { system, user ->
        sent += user
        assertEquals(AiText.receiptSystem, system)
        val s = SampleReceipts.all.first { user.contains("Subject: ${it.email.subject}") }
        recorded.getValue(s.email.id)
    }

    @Test fun everyRecordedAnswerIsReadCorrectly() {
        for (s in SampleReceipts.all) {
            val got = AiText.readReceipt(recorded.getValue(s.email.id))
            assertEquals("${s.title}: ${SampleReceipts.differences(s, got)}", emptyList<String>(), SampleReceipts.differences(s, got))
        }
    }

    @Test fun promptCoversWhatIsNotSpending() {
        for (word in listOf("refunds", "promotions", "one-time passwords", "statements", "failed or declined", "tips")) {
            assertTrue(word, AiText.receiptSystem.contains(word))
        }
    }

    @Test fun deepSeekSeesTheShopsDomainButNotPersonalAddresses() {
        val u = AiText.receiptUser("Talabat <no-reply@talabat.com>", "Your order", "Sent to chanuka.test@example.com, card 4111 1111 1111 4821")
        assertTrue(u.contains("talabat.com"))
        assertFalse(u.contains("no-reply"))
        assertFalse(u.contains("example.com"))
        assertFalse(u.contains("4111"))
    }

    @Test fun scanSavesOnlySpendingWithRightDetails() = runBlocking {
        val saved = mutableListOf<PurchaseEntity>()
        val store = PurchaseStore { saved += it; it.size }
        val sync = GmailSync(mailOf(SampleReceipts.all.map { it.email }), store, zone, Assistant(fakeDeepSeek))
        val r = sync.runRange(LocalDate.now().minusYears(1), LocalDate.now(), isKnown = { false }, progress = { _, _ -> })

        // Uber's own emails are never counted (Uber comes from the CBQ card alert).
        val receipts = SampleReceipts.all.filter { it.expect.isReceipt && !GmailSync.fromUber(it.email.from) }
        val refunds = SampleReceipts.all.filter { it.expect.refund }
        assertEquals(null, r.aiProblem)
        assertEquals((receipts + refunds).map { "gmail:${it.email.id}" }.toSet(), saved.map { it.sourceKey }.toSet())
        // A refund is money back: saved as a negative payment, so its category's total goes down.
        for (s in refunds) assertEquals(s.title, -s.expect.amount, saved.first { it.sourceKey == "gmail:${s.email.id}" }.amount, 0.001)
        for (s in receipts) {
            val e = saved.first { it.sourceKey == "gmail:${s.email.id}" }
            assertEquals(s.title, s.expect.amount, e.amount, 0.001)
            assertEquals(s.title, s.expect.currency, e.currency)
            assertTrue(s.title, Category.valueOf(e.category) in s.expect.categories)
            assertEquals(s.title, s.expect.withdrawal, e.isWithdrawal)
            assertFalse(s.title + " needs no check", e.needsCheck)
            // The date is the day the email arrived, in Qatar time.
            assertEquals(s.title, Instant.ofEpochMilli(s.email.receivedAtMillis).atZone(zone).toLocalDate().toEpochDay(), e.epochDay)
            s.expect.domain?.let { assertTrue("${s.title} website ${e.domain}", e.domain?.endsWith(it.removePrefix("account.")) == true) }
        }
        // Spotify's 10.99 USD is about 40 QAR, not 10.99.
        assertEquals(40.0, saved.first { it.sourceKey == "gmail:s4" }.amountQar, 1.5)
        // Card numbers never leave the phone whole.
        assertFalse(sent.any { it.contains(Regex("""\d{4} \d{4} \d{4}""")) })
    }

    @Test fun withoutDeepSeekNothingThatIsntSpendingIsSaved() = runBlocking {
        val saved = mutableListOf<PurchaseEntity>()
        GmailSync(mailOf(SampleReceipts.all.map { it.email }), { saved += it; it.size }, zone).runRange(
            LocalDate.now().minusYears(1), LocalDate.now(), isKnown = { false }, progress = { _, _ -> },
        )
        val notSpending = SampleReceipts.all.filter { !it.expect.isReceipt && !it.expect.refund }.map { "gmail:${it.email.id}" }.toSet()
        val wrong = saved.filter { it.sourceKey in notSpending && !it.needsCheck } +
            // A refund is never saved as money spent.
            saved.filter { s -> SampleReceipts.all.any { it.expect.refund && "gmail:${it.email.id}" == s.sourceKey } && s.amount > 0 }
        assertEquals("saved as spending: ${wrong.map { it.summary }}", emptyList<PurchaseEntity>(), wrong)
    }

    @Test fun monthlyPlanIsFoundAsSubscription() = runBlocking {
        val base = SampleReceipts.all.first { it.email.id == "s3" }.email
        val months = (0..2).map { m -> base.copy(id = "n$m", receivedAtMillis = base.receivedAtMillis - m * 30L * 86_400_000) }
        val saved = mutableListOf<PurchaseEntity>()
        val ds = ChatApi { _, _ -> recorded.getValue("s3") }
        GmailSync(mailOf(months), { saved += it; it.size }, zone, Assistant(ds)).runRange(
            LocalDate.now().minusYears(1), LocalDate.now(), isKnown = { false }, progress = { _, _ -> },
        )
        val purchases = saved.mapIndexed { i, e -> e.copy(id = i + 1L).toDomain() }
        val found = SubscriptionFinder.find(purchases, LocalDate.ofEpochDay(saved.maxOf { it.epochDay }))
        assertTrue("found: $found", found.any { it.merchant.contains("Netflix") && it.cycle == "Monthly" })
    }

    @Test fun notificationAndEmailForOnePaymentAreJoined() {
        val day = LocalDate.of(2026, 12, 18)
        val note = Purchase(1, "CARREFOUR CITY CENTER", Category.Groceries, 245.75, day, LocalTime.of(19, 42), listOf(Source.Notification), cardLast4 = "4821")
        val mail = Purchase(2, "Carrefour", Category.Groceries, 245.75, day, LocalTime.of(19, 44), listOf(Source.Email), cardLast4 = "4821")
        assertEquals(Match.Same, Matcher.pairs(listOf(note, mail)).single().third)
    }

    @Test fun liveDeepSeekReadsEverySampleRight() = runBlocking {
        val key = System.getenv("DEEPSEEK_API_KEY")
        assumeTrue("No DEEPSEEK_API_KEY: the recorded answers above were used instead", !key.isNullOrBlank())
        val a = Assistant(DeepSeekApi(key!!, okhttp3.OkHttpClient.Builder().callTimeout(60, java.util.concurrent.TimeUnit.SECONDS).build()))
        val wrong = SampleReceipts.all.mapNotNull { s ->
            val d = SampleReceipts.differences(s, a.readReceipt(s.email))
            if (d.isEmpty()) null else "${s.title}: ${d.joinToString()}"
        }
        println("DeepSeek live check: ${SampleReceipts.all.size - wrong.size} of ${SampleReceipts.all.size} right")
        wrong.forEach { println("  $it") }
        assertEquals(emptyList<String>(), wrong)
    }

    @Test fun emailsDeepSeekCouldNotReadWaitForTheNextCheck(): Unit = runBlocking {
        val saved = mutableListOf<com.chanuka.tally.data.db.PurchaseEntity>()
        val offline = ChatApi { _, _ -> throw java.io.IOException("No connection") }
        val emails = SampleReceipts.all.map { it.email }
        val r = GmailSync(mailOf(emails), { saved += it; it.size }, zone, Assistant(offline)).run(null)
        assertTrue("nothing is added unchecked", saved.isEmpty())
        assertTrue("the emails are kept to read again", r.retry.isNotEmpty())
        // Next time, with DeepSeek back, the same emails are read and saved.
        val again = GmailSync(object : MailSource {
            override suspend fun search(query: String, max: Int) = emptyList<String>()
            override suspend fun fetch(id: String) = emails.first { it.id == id }
        }, { saved += it; it.size }, zone, Assistant(fakeDeepSeek)).run(null, retry = r.retry)
        assertTrue(again.added > 0)
        assertTrue(again.retry.isEmpty())
    }
}
