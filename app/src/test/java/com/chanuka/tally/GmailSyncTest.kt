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
        override suspend fun fetch(id: String) = emails.first { it.id == id }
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
        assertEquals(2, r.added)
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
        assertTrue(GmailSync.query(null).startsWith("newer_than:180d"))
        for (q2 in listOf(GmailSync.query(null), GmailSync.query(1_000_000_000_000),
                GmailSync.rangeQuery(java.time.LocalDate.of(2026, 1, 1), java.time.LocalDate.of(2026, 2, 1)))) {
            assertTrue(q2, q2.contains("-category:promotions") && q2.contains("-category:social"))
            assertTrue(q2, q2.contains("-in:spam") && q2.contains("-in:trash"))
        }
    }
}
