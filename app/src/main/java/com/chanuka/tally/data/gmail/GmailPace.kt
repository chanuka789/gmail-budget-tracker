package com.chanuka.tally.data.gmail

import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Keeps Tally well inside Gmail's per-user speed limit (15,000 "units" a minute; reading one
 * email costs 5). Every Gmail call in the app waits its turn here: at most one call every
 * [gapMillis], so about 8 a second, or about 2,400 units a minute.
 */
class GmailPace(
    private val gapMillis: Long = 125,
    private val now: () -> Long = { System.currentTimeMillis() },
    private val sleep: suspend (Long) -> Unit = { delay(it) },
) {
    private val lock = Mutex()
    private var last = 0L

    suspend fun <T> call(block: suspend () -> T): T {
        lock.withLock {
            val wait = last + gapMillis - now()
            if (wait > 0) sleep(wait)
            last = now()
        }
        return block()
    }

    companion object {
        /** One pace for the whole app, so two jobs can't add up past the limit. */
        val shared = GmailPace()
    }
}

/** Gmail asked Tally to slow down (HTTP 429, or 403 with a rate or quota reason). */
class GmailSlowDownException(val retryAfterSeconds: Long?) : java.io.IOException("Gmail asked Tally to slow down")

/**
 * Runs [block] again after a pause when Gmail asks Tally to slow down: 5, 10, 20, 40 and 60 seconds,
 * or what Gmail's Retry-After says. [onWait] tells the screen that Tally is pausing, not failing.
 */
suspend fun <T> withGmailRetry(
    onWait: (seconds: Long) -> Unit = {},
    sleep: suspend (Long) -> Unit = { delay(it) },
    block: suspend () -> T,
): T {
    val pauses = longArrayOf(5, 10, 20, 40, 60)
    var attempt = 0
    while (true) {
        try {
            return block()
        } catch (e: GmailSlowDownException) {
            if (attempt >= pauses.size) throw e
            val secs = (e.retryAfterSeconds ?: pauses[attempt]).coerceIn(1, 120)
            onWait(secs)
            sleep(secs * 1000)
            attempt++
        }
    }
}
