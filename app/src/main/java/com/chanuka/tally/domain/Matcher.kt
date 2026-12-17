package com.chanuka.tally.domain

import java.time.Duration
import java.time.LocalDateTime
import kotlin.math.abs

/** Whether two records are one payment, e.g. a Google Wallet notification and the shop's email. */
enum class Match { Same, Maybe, Different }

object Matcher {
    private fun at(p: Purchase): LocalDateTime = p.date.atTime(p.time)

    /** Shops' names written differently: "UBER *TRIP" and "Uber" are alike. */
    fun similarMerchant(a: String, b: String): Boolean {
        val x = merchantKey(a); val y = merchantKey(b)
        if (x.isEmpty() || y.isEmpty()) return false
        return x == y || x.startsWith(y.take(5)) || y.startsWith(x.take(5)) || x.contains(y) || y.contains(x)
    }

    /**
     * Same: same amount within 10 minutes with the same card or a similar shop name,
     * or the same amount and shop within 3 days (the email came late).
     * Maybe: similar shop within 3 days and the email is up to 30% more (a tip or a fee was added).
     */
    fun compare(notification: Purchase, email: Purchase): Match {
        val minutes = abs(Duration.between(at(notification), at(email)).toMinutes())
        if (minutes > 72 * 60) return Match.Different
        val sameAmount = abs(notification.amount - email.amount) < 0.01
        val sameCard = notification.cardLast4 != null && notification.cardLast4 == email.cardLast4
        val alike = similarMerchant(notification.merchant, email.merchant)
        if (sameAmount && minutes <= 10 && (sameCard || alike)) return Match.Same
        if (sameAmount && alike) return Match.Same
        val extra = email.amount - notification.amount
        if (alike && extra > 0 && extra <= 0.3 * notification.amount) return Match.Maybe
        if (sameAmount && minutes <= 10) return Match.Maybe
        return Match.Different
    }

    /** Pairs of (notification-only, email-only) records that may be one payment, best first. */
    fun pairs(purchases: List<Purchase>, ignored: Set<String> = emptySet()): List<Triple<Purchase, Purchase, Match>> {
        val notes = purchases.filter { it.sources == listOf(Source.Notification) }
        val emails = purchases.filter { Source.Email in it.sources && Source.Notification !in it.sources }
        val used = mutableSetOf<Long>()
        return notes.mapNotNull { n ->
            emails.asSequence()
                .filter { it.id !in used && pairKey(n, it) !in ignored }
                .map { it to compare(n, it) }
                .filter { it.second != Match.Different }
                .minByOrNull { (e, m) -> (if (m == Match.Same) 0 else 1_000_000) + abs(Duration.between(at(n), at(e)).toMinutes()) }
                ?.let { (e, m) -> used += e.id; Triple(n, e, m) }
        }
    }

    fun pairKey(a: Purchase, b: Purchase) = "${minOf(a.id, b.id)}-${maxOf(a.id, b.id)}"
}
