package com.chanuka.tally.domain

import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.abs

/**
 * Money that isn't spending: salary and other money received, and transfers between your own accounts
 * (for example from CBQ in Qatar to Nations Trust in Sri Lanka). Pure Kotlin so it can be tested.
 */
object Moves {
    /** Spending of one side of the app: personal or company. */
    fun spending(all: List<Purchase>, book: Book): List<Purchase> = all.filter { it.kind == MoveKind.Spend && it.book == book }

    /** How sure Tally is that received money is a salary set up in Accounts. */
    enum class Fit { Sure, Maybe, No }

    /**
     * Money received that is the same as an [Income] set up by hand: about the same amount (in the income's currency),
     * within 4 days of a pay day, and into the same account when both are known. Sure when the amount is within 2%
     * and the day within 4; Maybe when within 10% or 7 days, so Tally asks you.
     */
    fun incomeFit(received: Purchase, income: Income, rates: Map<String, Double>): Fit {
        if (received.kind != MoveKind.In) return Fit.No
        if (income.accountId != null && received.accountId != null && income.accountId != received.accountId) return Fit.No
        val amount = Money.convert(received.originalAmount, received.currency, income.currency, rates)
        val diff = abs(amount - income.amount) / income.amount.coerceAtLeast(0.01)
        val pay = nearestPayday(income, received.date)
        val days = abs(ChronoUnit.DAYS.between(pay, received.date))
        return when {
            diff <= 0.02 && days <= 4 -> Fit.Sure
            diff <= 0.10 && days <= 7 -> Fit.Maybe
            else -> Fit.No
        }
    }

    /** The pay day of [income] closest to [day], in that month or the ones beside it. */
    fun nearestPayday(income: Income, day: LocalDate): LocalDate {
        val m = java.time.YearMonth.from(day)
        return listOf(m.minusMonths(1), m, m.plusMonths(1))
            .map { it.atDay(minOf(income.payDay, it.lengthOfMonth())) }
            .minBy { abs(ChronoUnit.DAYS.between(it, day)) }
    }

    /** The best income for this received money, with how sure Tally is. */
    fun bestIncome(received: Purchase, incomes: List<Income>, rates: Map<String, Double>): Pair<Income, Fit>? =
        incomes.map { it to incomeFit(received, it, rates) }
            .filter { it.second != Fit.No }
            .minByOrNull { if (it.second == Fit.Sure) 0 else 1 }

    /** A transfer you sent and the money that arrived from it. The rate you actually got is worked out from the two amounts. */
    data class TransferPair(val out: Purchase, val inn: Purchase, val rate: Double)

    /** Wording that says money moved between your own accounts. */
    private val ownWords = Regex("(?i)own account|between (?:your|my) accounts|to your (?:own )?account|from your (?:own )?account|internal transfer|self[- ]transfer|account transfer|transfer to savings|fund(?:s)? transfer")

    /**
     * Joins a transfer between your own accounts: the email that money left one account, and the one that it arrived
     * in another, so neither is spending or income and the money moves from one balance to the other.
     * - In another currency (CBQ to a Sri Lankan account): the amount after a rate a little worse than the market, within 5 days.
     * - In the same currency: the same amount, or up to 2% less when the bank took a fee, within 3 days, between two
     *   different accounts, from two banks or with "own account" wording, so money from someone else is never mistaken for it.
     */
    fun pairTransfers(outs: List<Purchase>, ins: List<Purchase>, rates: Map<String, Double>, accounts: List<Account> = emptyList()): List<TransferPair> {
        val used = HashSet<Long>()
        val pairs = mutableListOf<TransferPair>()
        fun acc(p: Purchase) = Money.accountOf(p, accounts)?.id ?: p.accountId?.takeIf { it != NO_ACCOUNT }
        for (o in outs.filter { it.kind == MoveKind.Out && it.transferId == null }.sortedBy { it.date }) {
            val oAcc = acc(o)
            val best = ins.asSequence()
                .filter { it.kind == MoveKind.In && it.transferId == null && it.incomeId == null && it.id !in used }
                .filter { val d = ChronoUnit.DAYS.between(o.date, it.date); d in 0..(if (it.currency == o.currency) 3 else 5) }
                .filter { val i = acc(it); oAcc == null || i == null || oAcc != i }
                .mapNotNull { inn ->
                    if (inn.currency == o.currency) {
                        val gap = (inn.originalAmount - o.originalAmount) / o.originalAmount.coerceAtLeast(0.01)
                        val i = acc(inn)
                        val apart = (oAcc != null && i != null) || Duplicates.bankOf(o) != Duplicates.bankOf(inn) ||
                            ownWords.containsMatchIn(o.summary + " " + o.merchant) || ownWords.containsMatchIn(inn.summary + " " + inn.merchant)
                        if (apart && gap in -0.02..0.0001) inn to gap else null
                    } else {
                        val expected = Money.convert(o.originalAmount, o.currency, inn.currency, rates)
                        // A bank's rate is a little worse than the market, never much better.
                        val gap = (inn.originalAmount - expected) / expected.coerceAtLeast(0.01)
                        if (gap in -0.06..0.02) inn to gap else null
                    }
                }
                .minByOrNull { (inn, gap) -> abs(gap) + ChronoUnit.DAYS.between(o.date, inn.date) * 0.002 }
                ?: continue
            used += best.first.id
            pairs += TransferPair(o, best.first, best.first.originalAmount / o.originalAmount)
        }
        return pairs
    }

    /** Received money and transfers that Tally couldn't place, for you to check. */
    fun unsure(all: List<Purchase>): List<Purchase> = all.filter { it.kind != MoveKind.Spend && it.needsCheck }
}
