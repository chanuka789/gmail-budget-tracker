package com.chanuka.tally

import com.chanuka.tally.data.ai.Assistant
import com.chanuka.tally.data.ai.ChatApi
import com.chanuka.tally.data.db.PurchaseEntity
import com.chanuka.tally.data.gmail.MailSource
import com.chanuka.tally.data.sync.GmailSync
import com.chanuka.tally.data.sync.PurchaseStore
import com.chanuka.tally.domain.Category
import com.chanuka.tally.domain.ai.AiText
import com.chanuka.tally.domain.parse.EmailIn
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

class AiTextTest {
    @Test fun hidesCardNumbersAndEmails() {
        val r = AiText.redact("Card 4111 1111 1111 4821 used by me@example.com")
        assertFalse(r.contains("4111"))
        assertTrue(r.contains("4821"))
        assertFalse(r.contains("example.com"))
    }

    @Test fun readsReceiptAnswer() {
        val a = AiText.readReceipt("""Here: {"is_receipt": true, "merchant": "Snoonu", "amount": 42.5, "currency": "QR", "category": "food", "is_subscription": false, "domain": "snoonu.com"}""")!!
        assertEquals("Snoonu", a.receipt.merchant)
        assertEquals(42.5, a.receipt.amount, 0.001)
        assertEquals("QAR", a.receipt.currency)
        assertEquals(Category.Food, a.receipt.category)
        assertEquals("snoonu.com", a.domain)
    }

    @Test fun ignoresNonReceiptsAndBadAmounts() {
        assertNull(AiText.readReceipt("""{"is_receipt": false}"""))
        assertNull(AiText.readReceipt("""{"is_receipt": true, "merchant": "X", "amount": -3}"""))
        assertNull(AiText.readReceipt("not json"))
    }

    @Test fun summaryOnlySendsTotals() {
        val u = AiText.summaryUser("2026-11", 3200.0, 2900.0, listOf("Food" to 800.0))
        assertTrue(u.contains("Food 800"))
    }

    /** DeepSeek reads every payment email; Uber's own emails are skipped before it (Uber counts from the CBQ alert). */
    @Test fun syncAsksDeepSeekForEveryPaymentEmailButNotUbers() = runTest {
        var asked = 0
        val api = ChatApi { _, _ -> asked++; """{"is_receipt":true,"merchant":"Mystery Shop","amount":75,"currency":"QAR","category":"Shopping","domain":"mystery.qa"}""" }
        val mail = object : MailSource {
            override suspend fun search(query: String, max: Int) = listOf("a", "b")
            override suspend fun fetch(id: String) = if (id == "a") {
                EmailIn("a", "Uber Receipts <noreply@uber.com>", "Your Tuesday trip", "Total QAR 23.50", 1_765_000_000_000)
            } else {
                EmailIn("b", "Shop <hello@mystery.qa>", "Your order receipt", "You paid QAR 75.00 today", 1_765_000_000_000)
            }
        }
        val saved = mutableListOf<PurchaseEntity>()
        val r = GmailSync(mail, PurchaseStore { saved += it; it.size }, ZoneId.of("Asia/Qatar"), Assistant(api),
            rules = mapOf("mysteryshop" to Category.Groceries)).run(null)
        assertEquals(1, asked)
        assertEquals(1, r.added)
        val b = saved.first { it.sourceKey == "gmail:b" }
        assertEquals("Groceries", b.category)
        assertEquals("mystery.qa", b.domain)
        assertFalse(b.needsCheck)
    }
}

class RangeScanTest {
    @Test fun rangeScanSkipsKnownEmailsAndLetsDeepSeekReadTheRest() = kotlinx.coroutines.test.runTest {
        var asked = 0
        val api = com.chanuka.tally.data.ai.ChatApi { _, _ -> asked++; """{"is_receipt":true,"merchant":"Careem","amount":30,"currency":"QAR","category":"Transport","domain":"careem.com"}""" }
        val mail = object : com.chanuka.tally.data.gmail.MailSource {
            var q = ""
            override suspend fun search(query: String, max: Int): List<String> { q = query; return listOf("old", "new") }
            override suspend fun fetch(id: String) = com.chanuka.tally.domain.parse.EmailIn(id, "Careem <receipts@careem.com>", "Your ride receipt", "Total paid QAR 30.00", 1_765_000_000_000)
        }
        val saved = mutableListOf<com.chanuka.tally.data.db.PurchaseEntity>()
        val r = com.chanuka.tally.data.sync.GmailSync(mail, com.chanuka.tally.data.sync.PurchaseStore { saved += it; it.size },
            java.time.ZoneId.of("Asia/Qatar"), com.chanuka.tally.data.ai.Assistant(api))
            .runRange(java.time.LocalDate.of(2026, 9, 1), java.time.LocalDate.of(2026, 9, 30), isKnown = { it == "gmail:old" }, progress = { _, _ -> })
        org.junit.Assert.assertEquals(1, asked)
        org.junit.Assert.assertEquals(1, r.added)
        org.junit.Assert.assertEquals(30.0, saved.single().amount, 0.001)
        org.junit.Assert.assertTrue(mail.q.startsWith("after:2026/09/01 before:2026/10/01"))
    }
}
