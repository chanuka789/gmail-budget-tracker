package com.chanuka.tally

import com.chanuka.tally.data.db.PurchaseEntity
import com.chanuka.tally.data.gmail.GmailPace
import com.chanuka.tally.data.gmail.GmailRefusedException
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

class GmailPaceTest {
    @Test fun quotaAnswerMeansSlowDown() {
        val body = """{"error":{"code":403,"message":"Quota exceeded for quota metric 'Total Query Cost' and limit 'Units per minute per user' of service 'gmail.googleapis.com' for consumer 'project_number:1'.","status":"RESOURCE_EXHAUSTED","errors":[{"reason":"rateLimitExceeded"}]}}"""
        assertEquals(GmailRefusedException.Kind.SlowDown, GmailRefusedException.from(body).kind)
    }

    @Test fun paceKeepsCallsApart() = runBlocking {
        var clock = 0L
        val waits = mutableListOf<Long>()
        val pace = GmailPace(baseGapMillis = 125, now = { clock }, sleep = { waits += it; clock += it })
        repeat(1000) { pace.call { } }
        // 1,000 reads take at least 1000 x 125 ms: about 8 a second, far under Gmail's 50 a second.
        assertTrue("took $clock ms", clock >= 999 * 125)
    }

    @Test fun retriesAfterPausesThenWorks() = runBlocking {
        var tries = 0
        val paused = mutableListOf<Long>()
        val result = withGmailRetry(onWait = { paused += it }, sleep = { }) {
            tries++
            if (tries < 3) throw GmailSlowDownException(null)
            "done"
        }
        assertEquals("done", result)
        assertEquals(listOf(5L, 10L), paused)
    }

    @Test fun usesRetryAfterWhenGiven() = runBlocking {
        val paused = mutableListOf<Long>()
        var first = true
        withGmailRetry(onWait = { paused += it }, sleep = { }) {
            if (first) { first = false; throw GmailSlowDownException(30) }
        }
        assertEquals(listOf(30L), paused)
    }

    /** After Gmail asks to slow down, the rest of the check goes slower, so it doesn't trip the limit again and again. */
    @Test fun slowDownStaysSlowerUntilTheNextCheck() {
        val pace = GmailPace(baseGapMillis = 250)
        pace.slowDown(); assertEquals(500L, pace.gapMillis)
        repeat(5) { pace.slowDown() }; assertEquals(2000L, pace.gapMillis)
        // The next check starts at the speed that worked, not at full speed again.
        assertEquals(2000L, pace.nextStart())
        pace.start(pace.nextStart()); assertEquals(2000L, pace.gapMillis)
        // A clean check speeds up a quarter for next time, never past normal.
        assertEquals(1500L, pace.nextStart())
        pace.start(100); assertEquals(250L, pace.gapMillis)
    }

    /** Normal speed is 4 requests a second: about 1,200 of Gmail's 15,000 units a minute. */
    @Test fun normalSpeedIsWellUnderGmailsLimit() = runBlocking {
        var clock = 0L
        val pace = GmailPace(now = { clock }, sleep = { clock += it })
        repeat(241) { pace.call { } }
        assertTrue("took $clock ms for 240 gaps", clock >= 60_000)
        assertEquals(241, pace.calls)
    }

    /** The "waiting" message is cleared as soon as reading carries on. */
    @Test fun waitingMessageClearsWhenReadingCarriesOn() = runBlocking {
        val events = mutableListOf<String>()
        var tries = 0
        withGmailRetry(onWait = { events += "wait $it" }, onResume = { events += "resume" }, sleep = { }) {
            tries++; if (tries < 2) throw GmailSlowDownException(null)
        }
        assertEquals(listOf("wait 5", "resume"), events)
    }

    /** Closing the app stops a check quietly; it is never turned into an error message. */
    @Test fun stoppingACheckIsNotAnError() = runBlocking {
        val mail = object : MailSource {
            override suspend fun search(query: String, max: Int) = listOf("a")
            override suspend fun fetch(id: String) = EmailIn("a", "Shop <x@shop.qa>", "Your receipt", "Total QAR 10.00", 0)
        }
        val ai = com.chanuka.tally.data.ai.Assistant { _, _ -> throw kotlinx.coroutines.CancellationException("closed") }
        val r = runCatching { GmailSync(mail, PurchaseStore { it.size }, assistant = ai).run(null) }
        assertTrue("stopped, not reported: $r", r.exceptionOrNull() is kotlinx.coroutines.CancellationException)
    }

    /** A slow connection (often a VPN) gets three more tries, quietly, before Tally shows a problem. */
    @Test fun slowConnectionIsTriedAgain() = runBlocking {
        var tries = 0
        val paused = mutableListOf<Long>()
        val result = withGmailRetry(onWait = { paused += it }, sleep = { }) {
            tries++
            if (tries < 3) throw java.net.SocketTimeoutException("timeout")
            "done"
        }
        assertEquals("done", result)
        assertEquals(listOf(3L, 8L), paused)
    }

    @Test fun refusedSignInIsNotRetried() = runBlocking {
        var tries = 0
        runCatching { withGmailRetry(sleep = { }) { tries++; throw GmailRefusedException(GmailRefusedException.Kind.NoPermission, "no") } }
        assertEquals(1, tries)
    }

    /** A big mailbox: 1,200 emails, Gmail refusing twice midway. Everything still arrives, saved in small groups, read once. */
    @Test fun bigMailboxSavesAsItGoes() = runBlocking {
        val fetched = mutableListOf<String>()
        var refusals = 0
        val mail = object : MailSource {
            override suspend fun search(query: String, max: Int) = (1..1200).map { "m$it" }.take(max)
            override suspend fun fetch(id: String): EmailIn = withGmailRetry(sleep = { }) {
                if (id == "m600" && refusals < 2) { refusals++; throw GmailSlowDownException(null) }
                fetched += id
                EmailIn(id, "Talabat <no-reply@talabat.com>", "Your Talabat order", "Total: QAR 25.00\nThanks for ordering", 1_700_000_000_000)
            }
        }
        val saves = mutableListOf<Int>()
        val store = PurchaseStore { items -> saves += items.size; items.size }
        val known = setOf("gmail:m1", "gmail:m2")
        val r = GmailSync(mail, store).run(null, max = 1200, isKnown = { it in known })
        assertEquals(1198, fetched.size)                // already-saved emails aren't read again
        assertEquals(1, fetched.count { it == "m600" }) // the refused one is read once it works
        assertTrue("saved in groups: $saves", saves.size > 10 && saves.all { it <= 20 })
        assertEquals(saves.sum(), r.added)
    }
}
