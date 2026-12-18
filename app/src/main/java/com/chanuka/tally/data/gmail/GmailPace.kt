package com.chanuka.tally.data.gmail

import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Keeps Tally well inside Gmail's per-user speed limit (15,000 "units" a minute; reading one
 * email costs 5). Every Gmail call in the app waits its turn here: at most one call every
 * [gapMillis]: 4 a second at first (about 1,200 units a minute), slower after Gmail asks.
 */
class GmailPace(
    private val baseGapMillis: Long = 250,
    private val now: () -> Long = { System.currentTimeMillis() },
    private val sleep: suspend (Long) -> Unit = { delay(it) },
) {
    private val lock = Mutex()
    private var last = 0L

    /** Current gap between calls. It grows when Gmail asks Tally to slow down, so the next calls don't trip it again. */
    @Volatile var gapMillis: Long = baseGapMillis
        private set

    /** Calls made and slow-down answers in the current check, for Settings > Gmail. */
    @Volatile var calls = 0
        private set
    @Volatile var slowDowns = 0
        private set

    /** Gmail asked Tally to slow down: go at half the speed from now on, down to one call every 2 seconds. */
    fun slowDown() { slowDowns++; gapMillis = (gapMillis * 2).coerceAtMost(MAX_GAP) }

    /**
     * Start of a new check at the speed that worked last time ([learned]), never faster than normal.
     * So a phone whose Gmail limit is low stays slow instead of tripping it again on every check.
     */
    fun start(learned: Long = baseGapMillis) { gapMillis = learned.coerceIn(baseGapMillis, MAX_GAP); calls = 0; slowDowns = 0 }

    /** The speed to start with next time: a quarter faster after a clean check, the same after a slow-down. */
    fun nextStart(): Long = if (slowDowns == 0) (gapMillis * 3 / 4).coerceAtLeast(baseGapMillis) else gapMillis

    /** Back to the normal speed. */
    fun reset() = start(baseGapMillis)

    suspend fun <T> call(block: suspend () -> T): T {
        lock.withLock {
            val wait = last + gapMillis - now()
            if (wait > 0) sleep(wait)
            last = now()
            calls++
        }
        return block()
    }

    companion object {
        const val MAX_GAP = 2_000L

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
    onResume: () -> Unit = {},
    sleep: suspend (Long) -> Unit = { delay(it) },
    block: suspend () -> T,
): T {
    val pauses = longArrayOf(5, 10, 20, 40, 60)
    // A slow or dropped connection (often a VPN) gets three more tries before Tally reports it.
    val netPauses = longArrayOf(3, 8, 15)
    var attempt = 0
    var netAttempt = 0
    while (true) {
        try {
            return block()
        } catch (e: GmailSlowDownException) {
            if (attempt >= pauses.size) throw e
            val secs = (e.retryAfterSeconds ?: pauses[attempt]).coerceIn(1, 120)
            onWait(secs)
            sleep(secs * 1000)
            onResume()
            attempt++
        } catch (e: java.io.IOException) {
            if (!isNetworkHiccup(e) || netAttempt >= netPauses.size) throw e
            val secs = netPauses[netAttempt++]
            onWait(secs)
            sleep(secs * 1000)
            onResume()
        }
    }
}

/** Timeouts and dropped connections that usually work on a second try. */
fun isNetworkHiccup(e: Throwable): Boolean =
    e is java.net.SocketTimeoutException || e is java.net.ConnectException || e is java.net.NoRouteToHostException ||
        e is java.net.UnknownHostException || e is javax.net.ssl.SSLHandshakeException ||
        (e is java.io.InterruptedIOException && e.message?.contains("timeout", ignoreCase = true) == true) ||
        e is java.net.SocketException
