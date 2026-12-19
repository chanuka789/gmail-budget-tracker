package com.chanuka.tally.domain

import java.time.Duration
import kotlin.math.abs
import kotlin.math.max

/**
 * Finds one purchase that Tally saved more than once, from any source: the bank's card alert and the shop's
 * receipt ("Ubr* Pending" from CBQ and the Uber receipt), or the same order's emails (confirmed, then delivered).
 *
 * It is careful in both directions:
 * - [Sure] pairs are joined at once, and can be split again in one tap.
 * - [Maybe] pairs are only shown to you, side by side, to merge or keep both.
 * - Real repeats stay apart: two Uber rides at the same price are two receipts from Uber with the same kind of
 *   subject, so they are never joined; two card alerts from the bank are two charges, so they are never joined either.
 */
object Duplicates {
    enum class Level { Sure, Maybe }

    /** Two records that may be one purchase. [keep] is the one to keep when they're joined. */
    data class Pair(val keep: Purchase, val drop: Purchase, val level: Level, val why: String) {
        val key get() = Matcher.pairKey(keep, drop)
    }

    private const val DAY = 24 * 60L

    /** Every pair worth joining or asking about. Pairs in [ignored] (you said "keep both") are left out. */
    fun find(all: List<Purchase>, ignored: Set<String> = emptySet()): List<Pair> {
        val rows = all.filter { eligible(it) }.sortedWith(compareBy({ it.date }, { it.time }))
        val edges = mutableListOf<Edge>()
        for (i in rows.indices) for (j in i + 1 until rows.size) {
            val a = rows[i]; val b = rows[j]
            if (Duration.between(at(a), at(b)).toMinutes() > 3 * DAY + 60) break
            if (Matcher.pairKey(a, b) in ignored) continue
            judge(a, b)?.let { edges += it }
        }
        // Closest first, so the bank alert pairs with the ride it was for, not the next day's ride at the same price.
        edges.sortWith(compareBy({ it.level.ordinal }, { it.minutes }))
        val group = HashMap<Long, MutableSet<Purchase>>()
        fun groupOf(p: Purchase) = group.getOrPut(p.id) { mutableSetOf(p) }
        val out = mutableListOf<Pair>()
        val asked = mutableSetOf<Long>()
        for (e in edges) {
            val ga = groupOf(e.a); val gb = groupOf(e.b)
            if (ga === gb) continue
            if (e.level == Level.Sure) {
                val joined = ga + gb
                if (!canBeOne(joined, e)) continue
                val all2 = HashSet(joined)
                all2.forEach { group[it.id] = all2 }
                val (keep, drop) = order(e.a, e.b)
                out += Pair(keep, drop, Level.Sure, e.why)
            } else if (e.a.id !in asked && e.b.id !in asked) {
                // One question per record at a time, so the list stays short and clear.
                asked += e.a.id; asked += e.b.id
                val (keep, drop) = order(e.a, e.b)
                out += Pair(keep, drop, Level.Maybe, e.why)
            }
        }
        // A Sure join can point at a record that another Sure join already dropped: keep each pair's survivor current.
        return settle(out)
    }

    private data class Edge(val a: Purchase, val b: Purchase, val level: Level, val minutes: Long, val why: String, val lifecycle: Boolean)

    private fun eligible(p: Purchase) = p.kind == MoveKind.Spend && !p.isWithdrawal && p.amount > 0 && Source.Manual !in p.sources.takeIf { it.size == 1 }.orEmpty() &&
        p.merchant != "Transfer charge" && p.note?.contains("Part of a split payment") != true

    private fun at(p: Purchase) = p.date.atTime(p.time)

    /** Which bank wrote it: "CBQ", "Commercial Bank", "Nations Trust", or null for a shop or service. */
    fun bankOf(p: Purchase): String? = bankName(p.sender) ?: bankName(p.fromAddress.orEmpty())

    fun bankName(s: String): String? = when {
        Regex("(?i)\\bcbq\\b|cbq\\.(qa|com)|commercial bank of qatar|commercialbank sms").containsMatchIn(s) -> "CBQ"
        Regex("(?i)nations ?trust|nationstrust\\.com|ntb\\.lk|\\bNTB\\b").containsMatchIn(s) -> "Nations Trust"
        Regex("(?i)combank|commercial bank").containsMatchIn(s) -> "Commercial Bank"
        else -> null
    }

    /** Card and bank wording around a shop's name: "UBR* PENDING.UBER.COM", "BABY SHOP WLL", "LULU HYPERMARKET DOHA QA". */
    private val noise = setOf(
        "pending", "wll", "llc", "spc", "qpsc", "wl", "co", "company", "trading", "qa", "qat", "qatar", "doha", "lk", "com", "www",
        "the", "store", "stores", "branch", "mall", "pos", "ecom", "online", "payment", "purchase", "card", "help", "ltd", "inc", "pvt",
    )
    private val aliases = mapOf("ubr" to "uber", "amzn" to "amazon", "amz" to "amazon", "goog" to "google", "aplc" to "apple", "msft" to "microsoft", "nflx" to "netflix")

    /** The words that name the shop, without card and bank wording. */
    fun nameWords(merchant: String): List<String> =
        merchant.lowercase().split(Regex("[^a-z0-9]+")).filter { it.isNotBlank() }
            .map { aliases[it] ?: it }.filter { it !in noise && it.length >= 2 && !it.all(Char::isDigit) }

    /** "Ubr* Pending" and "Uber", "LuLu Hypermarket" and "LULU HYPERMARKET DOHA" name the same shop. */
    fun sameShop(a: Purchase, b: Purchase): Boolean {
        if (a.domain != null && a.domain == b.domain) return true
        val x = nameWords(a.merchant); val y = nameWords(b.merchant)
        if (x.isEmpty() || y.isEmpty()) return false
        if (x.first() == y.first() && x.first().length >= 3) return true
        val sx = x.joinToString(""); val sy = y.joinToString("")
        if (sx.length >= 4 && sy.length >= 4 && (sx.startsWith(sy.take(5)) || sy.startsWith(sx.take(5)))) return true
        return x.any { w -> w.length >= 4 && w in y }
    }

    /** Subject words that belong to one order's emails: confirmed, placed, delivered, invoice for an order. */
    private val orderStage = Regex("(?i)\\b(order|ordered|confirmed|confirmation|placed|delivered|invoice|dispatched|shipped|purchase|receipt|e-receipt)\\b")

    /** A subject with its numbers, dates and amounts taken out, so "Trip on 9 Nov" and "Trip on 10 Nov" read the same. */
    fun subjectShape(subject: String): String = subject.lowercase()
        .replace(Regex("\\b(monday|mon|tuesday|tues|tue|wednesday|wed|thursday|thurs|thu|friday|fri|saturday|sat|sunday|sun)\\b"), "~")
        .replace(Regex("\\b(january|jan|february|feb|march|mar|april|apr|may|june|jun|july|jul|august|aug|september|sept|sep|october|oct|november|nov|december|dec)\\b"), "~")
        .replace(Regex("\\b(morning|afternoon|evening|night)\\b"), "~")
        .replace(Regex("[0-9][0-9.,:/]*"), "#")
        .replace(Regex("[^a-z#~]+"), " ").replace(Regex("\\s+"), " ").trim()

    /** An order or reference number in the subject or summary (5 or more digits, or letters and digits like "QA12345"). */
    fun reference(p: Purchase): String? =
        Regex("(?i)(?:#|no\\.?|number|order|ref(?:erence)?|id)\\s*:?\\s*([A-Z0-9-]{5,})").find(p.summary)?.groupValues?.get(1)
            ?.takeIf { r -> r.any(Char::isDigit) }?.uppercase()

    private fun sameMoney(a: Purchase, b: Purchase): Boolean =
        if (a.currency == b.currency) abs(a.originalAmount - b.originalAmount) < 0.011
        else abs(a.amount - b.amount) <= max(0.011, 0.005 * max(a.amount, b.amount))

    private fun closeMoney(a: Purchase, b: Purchase) = abs(a.amount - b.amount) <= 0.03 * max(a.amount, b.amount)

    private fun judge(a: Purchase, b: Purchase): Edge? {
        val minutes = abs(Duration.between(at(a), at(b)).toMinutes())
        val days = abs(a.date.toEpochDay() - b.date.toEpochDay())
        if (days > 3) return null
        if (Source.SMS in a.sources || Source.SMS in b.sources) {
            if (a.cardLast4 != null && b.cardLast4 != null && a.cardLast4 != b.cardLast4) return null
            return if (minutes <= 30 && sameMoney(a, b) && sameShop(a, b))
                Edge(a, b, Level.Maybe, minutes, "Similar payments close together, including a bank SMS", false)
            else null
        }
        val bankA = bankOf(a); val bankB = bankOf(b)
        val shop = sameShop(a, b)
        val money = sameMoney(a, b)
        val refA = reference(a); val refB = reference(b)
        if (refA != null && refB != null && refA != refB) return null
        val sameRef = refA != null && refA == refB
        return when {
            // The bank's card alert and the shop's own receipt for one purchase.
            (bankA == null) != (bankB == null) -> when {
                money && shop && days <= 2 -> Edge(a, b, Level.Sure, minutes, "The bank's card alert and the shop's receipt", false)
                money && days <= 1 -> Edge(a, b, Level.Maybe, minutes, "Same amount from the bank and from a shop, close together", false)
                !money && shop && closeMoney(a, b) && a.currency != b.currency && days <= 2 ->
                    Edge(a, b, Level.Maybe, minutes, "The bank charged it in another currency", false)
                else -> null
            }
            // Two bank alerts: two charges, unless one is the same charge "pending" and then "posted".
            bankA != null && bankB != null -> {
                val pend = listOf(a, b).count { Regex("(?i)pending|authori[sz]").containsMatchIn(it.merchant + " " + it.summary) } == 1
                if (bankA == bankB && money && shop && pend && minutes <= 3 * DAY && (a.cardLast4 == b.cardLast4))
                    Edge(a, b, Level.Maybe, minutes, "The same card charge, first pending and then final", false)
                else null
            }
            // Two emails from shops or services.
            else -> {
                val sameSender = a.sender.equals(b.sender, true) || (a.domain != null && a.domain == b.domain)
                val shapeA = subjectShape(a.summary); val shapeB = subjectShape(b.summary)
                when {
                    !money -> null
                    sameRef && shop -> Edge(a, b, Level.Sure, minutes, "Two emails about the same order number", true)
                    sameSender && shop && shapeA != shapeB && orderStage.containsMatchIn(a.summary) && orderStage.containsMatchIn(b.summary) && minutes <= 36 * 60 ->
                        Edge(a, b, Level.Sure, minutes, "The same order's emails (placed, then delivered)", true)
                    // The same kind of email twice close together: maybe sent twice, maybe two real purchases, so ask.
                    sameSender && shop && minutes <= 15 -> Edge(a, b, Level.Maybe, minutes, "Two emails from the same shop within minutes", false)
                    !sameSender && shop && days <= 1 -> Edge(a, b, Level.Maybe, minutes, "Same shop and amount from two different emails", false)
                    !sameSender && !shop && days <= 1 && a.amount >= 20 -> Edge(a, b, Level.Maybe, minutes, "Same amount on the same day from two different emails", false)
                    else -> null
                }
            }
        }
    }

    /** One purchase holds at most one card alert per bank, and two receipts from one shop only when they're one order's emails. */
    private fun canBeOne(members: Collection<Purchase>, e: Edge): Boolean {
        val banks = members.mapNotNull { bankOf(it) }
        if (banks.size != banks.distinct().size) return false
        val shops = members.filter { bankOf(it) == null }
        val bySender = shops.groupBy { it.sender.lowercase() }
        if (bySender.values.any { it.size > 1 } && !e.lifecycle) {
            // Allowed only when the earlier joins of that sender were one order's emails too.
            val repeated = bySender.values.filter { it.size > 1 }.flatten()
            if (repeated.map { subjectShape(it.summary) }.distinct().size != repeated.size) return false
            if (!repeated.all { orderStage.containsMatchIn(it.summary) }) return false
        }
        return true
    }

    /** Which record stays: the shop's own email (its name and items) over the bank alert, then the earliest. */
    private fun order(a: Purchase, b: Purchase): kotlin.Pair<Purchase, Purchase> {
        // Uber's own email never wins: Uber payments count from the bank's card alert.
        val score = { p: Purchase ->
            if (Regex("(?i)uber\\.com").containsMatchIn(p.fromAddress.orEmpty())) -10
            else (if (bankOf(p) == null) 4 else 0) + (if (p.domain != null) 2 else 0) + (if (p.note != null) 1 else 0)
        }
        return when {
            score(a) > score(b) -> a to b
            score(b) > score(a) -> b to a
            at(a) <= at(b) -> a to b
            else -> b to a
        }
    }

    private fun settle(pairs: List<Pair>): List<Pair> {
        val dropped = HashMap<Long, Purchase>()
        val out = mutableListOf<Pair>()
        for (p in pairs) {
            if (p.level != Level.Sure) { out += p; continue }
            var keep = p.keep
            while (keep.id in dropped) keep = dropped.getValue(keep.id)
            var drop = p.drop
            while (drop.id in dropped) drop = dropped.getValue(drop.id)
            if (keep.id == drop.id) continue
            dropped[drop.id] = keep
            out += p.copy(keep = keep, drop = drop)
        }
        // A question about a record that was just joined into another one asks about the one that stays.
        return out.mapNotNull { p ->
            if (p.level == Level.Sure) p else {
                val k = generateSequence(p.keep) { dropped[it.id] }.last()
                val d = generateSequence(p.drop) { dropped[it.id] }.last()
                if (k.id == d.id) null else p.copy(keep = k, drop = d)
            }
        }
    }
}
