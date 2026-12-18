package com.chanuka.tally

import com.chanuka.tally.data.db.PurchaseEntity
import com.chanuka.tally.data.gmail.MailSource
import com.chanuka.tally.data.sync.GmailSync
import com.chanuka.tally.data.sync.PurchaseStore
import com.chanuka.tally.domain.parse.EmailIn
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset

class GmailSyncTest {
    private class FakeMail(val emails: List<EmailIn>) : MailSource {
        var lastQuery = ""
        override suspend fun search(query: String, max: Int): List<String> { lastQuery = query; return emails.map { it.id } }
        val fetched = mutableListOf<String>()
        override suspend fun fetch(id: String) = emails.first { it.id == id }.also { fetched += id }
        override suspend fun attachment(messageId: String, attachmentId: String) = "PDF-$messageId".toByteArray()
    }

    private class FakeStore : PurchaseStore {
        val saved = linkedMapOf<String, PurchaseEntity>()
        override suspend fun insert(items: List<PurchaseEntity>): Int =
            items.count { saved.putIfAbsent(it.sourceKey, it) == null }
    }

    private val emails = listOf(
        EmailIn("a", "noreply@uber.com", "Your trip", "Total QAR 34.00", 1_765_900_000_000),
        EmailIn("b", "news@shop.com", "Winter sale", "50% off", 1_765_900_000_000),
        EmailIn("c", "alerts@cbq.qa", "Card", "card ending 4821 used for USD 10.00 at AMAZON on 1 Dec.", 1_765_900_000_000),
    )

    @Test fun savesReceiptsAndSkipsOtherMail() = runTest {
        val store = FakeStore()
        val r = GmailSync(FakeMail(emails), store, ZoneOffset.ofHours(3)).run(null)
        assertEquals(3, r.checked)
        // Uber's own email isn't counted: Uber payments come from the bank's card alert.
        assertEquals(1, r.added)
        assertEquals(null, store.saved["gmail:a"])
        val usd = store.saved.getValue("gmail:c")
        assertEquals("USD", usd.currency)
        assertEquals(36.4, usd.amountQar, 0.001)
    }

    @Test fun sameEmailIsNotAddedTwice() = runTest {
        val store = FakeStore()
        val sync = GmailSync(FakeMail(emails), store)
        sync.run(null)
        assertEquals(0, sync.run(null).added)
    }

    @Test fun laterRunsLookBackThreeDaysForLateEmails() {
        val q = GmailSync.query(1_000_000_000_000)
        assertTrue(q.startsWith("after:${1_000_000_000 - 259_200}"))
        assertTrue(GmailSync.query(null).startsWith("newer_than:2d"))
        for (q2 in listOf(GmailSync.query(null), GmailSync.query(1_000_000_000_000),
                GmailSync.rangeQuery(java.time.LocalDate.of(2026, 1, 1), java.time.LocalDate.of(2026, 2, 1)))) {
            assertTrue(q2, q2.contains("-category:promotions") && q2.contains("-category:social"))
            assertTrue(q2, q2.contains("-in:spam") && q2.contains("-in:trash"))
        }
    }

    @Test fun aStoppedScanCarriesOnWhereItWas() = runTest {
        val store = FakeStore()
        val mail = FakeMail(emails)
        // The first scan got as far as email "a" before it stopped.
        store.insert(listOf(PurchaseEntity(sourceKey = "gmail:a", merchant = "Uber", category = "Transport", amount = 34.0,
            currency = "QAR", amountQar = 34.0, epochDay = 0, minuteOfDay = 0, sources = "Email", sender = "Uber", summary = "",
            cardLast4 = null, isWithdrawal = false, needsCheck = false)))
        val seen = mutableListOf<Pair<Int, Int>>()
        val r = GmailSync(mail, store).runRange(java.time.LocalDate.of(2026, 1, 1), java.time.LocalDate.of(2026, 2, 1),
            isKnown = { store.saved.containsKey(it) }, progress = { d, t -> seen += d to t })
        assertEquals(1, r.alreadyRead)
        assertEquals(2, r.checked)
        assertEquals(listOf("b", "c"), mail.fetched)
        // The count starts at the emails still to read, not at every email again.
        assertEquals(0 to 2, seen.first())
        assertEquals(2 to 2, seen.last())
    }

    @Test fun aReceiptThatIsOnlyInAPdfIsRead() = runTest {
        val store = FakeStore()
        val pdfMail = EmailIn("p", "billing@hostco.example", "Your invoice", "Please find your invoice attached.", 1_765_900_000_000,
            pdfs = listOf(com.chanuka.tally.domain.parse.PdfRef("att1", "Invoice-1042.pdf", 20_000)))
        val pagesSeen = mutableListOf<String>()
        val api = object : com.chanuka.tally.data.ai.ChatApi, com.chanuka.tally.data.ai.VisionApi {
            override suspend fun ask(system: String, user: String) = """{"is_receipt": false, "reason": "no amount in the email text"}"""
            override suspend fun askWithImages(system: String, user: String, jpegs: List<ByteArray>): String {
                pagesSeen += jpegs.map { String(it) }
                return """{"is_receipt": true, "merchant": "HostCo", "amount": 42.5, "currency": "USD", "category": "Bills", "confident": true, "domain": "hostco.example"}"""
            }
        }
        val r = GmailSync(FakeMail(listOf(pdfMail)), store, assistant = com.chanuka.tally.data.ai.Assistant(api),
            pdfPages = { bytes -> listOf(bytes, "page2".toByteArray()) }).run(null)
        assertEquals(1, r.added)
        assertEquals(listOf("PDF-p", "page2"), pagesSeen)
        val saved = store.saved.getValue("gmail:p")
        assertEquals("HostCo", saved.merchant)
        assertEquals(42.5, saved.amount, 0.001)
        assertEquals("USD", saved.currency)
    }
}
