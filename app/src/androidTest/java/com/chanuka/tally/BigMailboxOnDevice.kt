package com.chanuka.tally

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.chanuka.tally.data.gmail.GmailPace
import com.chanuka.tally.data.gmail.GmailSlowDownException
import com.chanuka.tally.data.gmail.MailSource
import com.chanuka.tally.data.gmail.withGmailRetry
import com.chanuka.tally.data.sync.GmailSync
import com.chanuka.tally.data.sync.PurchaseStore
import com.chanuka.tally.domain.parse.EmailIn
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * A large made-up mailbox on a real Android system: 1,500 receipt emails, read with real waits
 * between calls, Gmail asking to slow down three times along the way. No real email is used.
 */
@RunWith(AndroidJUnit4::class)
class BigMailboxOnDevice {
    @Test fun largeMailboxFinishesCalmly() = runBlocking {
        val pace = GmailPace(baseGapMillis = 10)
        val pauses = mutableListOf<Long>()
        var refused = 0
        val fetched = HashSet<String>()
        val mail = object : MailSource {
            override suspend fun search(query: String, max: Int) = (1..1500).map { "m$it" }.take(max)
            override suspend fun fetch(id: String): EmailIn = withGmailRetry(onWait = { pauses += it }, sleep = { kotlinx.coroutines.delay(50) }) {
                pace.call {
                    if (id in setOf("m300", "m900", "m1400") && refused < 3 && id !in fetched) { refused++; throw GmailSlowDownException(1) }
                    fetched += id
                    EmailIn(id, "Talabat <no-reply@talabat.com>", "Your Talabat order", "Total: QAR 25.00\nThanks for ordering", 1_700_000_000_000)
                }
            }
        }
        var saved = 0
        val store = PurchaseStore { items -> saved += items.size; items.size }
        val started = System.currentTimeMillis()
        val r = GmailSync(mail, store).run(null, max = 1500)
        val took = System.currentTimeMillis() - started
        assertEquals(1500, fetched.size)
        assertEquals(3, pauses.size)
        assertEquals(1500, r.added)
        assertEquals(saved, r.added)
        // Real waits between calls: never faster than one call per 10 ms.
        assertTrue("took $took ms", took >= 1500 * 10)
    }
}
