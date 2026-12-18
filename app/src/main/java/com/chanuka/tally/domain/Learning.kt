package com.chanuka.tally.domain

import kotlin.math.abs
import kotlin.math.round

/**
 * How Tally learns from your edits. When you rename a shop, change a category, move a payment to the
 * company side, put it on an account, add a note or split it, Tally keeps that for the shop and does
 * the same on new payments from there. Each change it makes can be undone in one tap.
 */
object Learning {
    /** One part of a taught split: its category, its share of the total (0 to 1) and its side. */
    data class Part(val category: String, val share: Double, val company: Boolean)

    fun keyOf(merchant: String): String = merchantKey(merchant)

    fun encode(parts: List<Part>): String = parts.joinToString(";") { "${it.category}|${"%.6f".format(java.util.Locale.ROOT, it.share)}|${if (it.company) 1 else 0}" }

    fun decode(s: String?): List<Part> = s.orEmpty().split(";").mapNotNull { p ->
        val f = p.split("|")
        if (f.size != 3) return@mapNotNull null
        val share = f[1].toDoubleOrNull() ?: return@mapNotNull null
        if (f[0].isBlank() || share <= 0) null else Part(f[0], share, f[2] == "1")
    }.takeIf { l -> l.size >= 2 && abs(l.sumOf { it.share } - 1.0) < 0.001 }.orEmpty()

    /** Shares from the amounts you split a payment into. */
    fun shares(parts: List<Triple<String, Double, Boolean>>): List<Part> {
        val total = parts.sumOf { it.second }
        if (total <= 0) return emptyList()
        return parts.filter { it.second > 0 }.map { (c, v, co) -> Part(c, v / total, co) }
    }

    /** Amounts for a new total, rounded to cents, adding up to the total exactly. */
    fun amountsFor(total: Double, parts: List<Part>): List<Double> {
        if (parts.isEmpty()) return emptyList()
        val cents = round(total * 100).toLong()
        val each = parts.dropLast(1).map { round(it.share * cents).toLong() }
        return (each + (cents - each.sum())).map { it / 100.0 }
    }

    /**
     * A split is used again only on a payment close to the one it was taught on (within a quarter), so a very
     * different bill from the same shop is left for you to check instead.
     */
    fun splitFits(taughtOn: Double?, now: Double): Boolean = taughtOn == null || (taughtOn > 0 && abs(now - taughtOn) <= 0.25 * taughtOn)
}
