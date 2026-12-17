package com.chanuka.tally.domain

import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.abs

/** A repeating payment found in the purchases. */
data class FoundSubscription(
    val merchant: String,
    val category: Category,
    val amount: Double,
    val cycle: String,
    val lastPaid: LocalDate,
    val nextRenewal: LocalDate,
)

object SubscriptionFinder {
    /**
     * A merchant counts as a subscription when it charged a similar amount (within 10%)
     * at least twice, about a week, a month or a year apart. Groceries and food are left out.
     */
    fun find(purchases: List<Purchase>, today: LocalDate = LocalDate.now()): List<FoundSubscription> =
        purchases.filter { it.category !in setOf(Category.Food, Category.Groceries) }
            .groupBy { merchantKey(it.merchant) }
            .mapNotNull { (_, list) ->
                val sorted = list.sortedBy { it.date }
                if (sorted.size < 2) return@mapNotNull null
                val last = sorted.last(); val prev = sorted[sorted.size - 2]
                if (abs(last.amount - prev.amount) > 0.1 * last.amount) return@mapNotNull null
                val gap = ChronoUnit.DAYS.between(prev.date, last.date)
                val (cycle, next) = when (gap) {
                    in 6L..8L -> "Weekly" to last.date.plusWeeks(1)
                    in 27L..33L -> "Monthly" to last.date.plusMonths(1)
                    in 360L..370L -> "Yearly" to last.date.plusYears(1)
                    else -> return@mapNotNull null
                }
                // A subscription that missed two renewals has probably ended.
                val overdue = when (cycle) { "Weekly" -> 15L; "Monthly" -> 62L; else -> 400L }
                if (ChronoUnit.DAYS.between(last.date, today) > overdue) return@mapNotNull null
                var renew = next
                while (renew.isBefore(today)) renew = when (cycle) {
                    "Weekly" -> renew.plusWeeks(1); "Monthly" -> renew.plusMonths(1); else -> renew.plusYears(1)
                }
                FoundSubscription(last.merchant, last.category, last.amount, cycle, last.date, renew)
            }
            .sortedBy { it.nextRenewal }

    fun monthlyCost(amount: Double, cycle: String) = when (cycle) {
        "Weekly" -> amount * 52 / 12
        "Yearly" -> amount / 12
        else -> amount
    }
}
