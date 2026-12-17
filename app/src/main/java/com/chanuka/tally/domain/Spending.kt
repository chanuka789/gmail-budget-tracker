package com.chanuka.tally.domain

import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.roundToInt

/** Totals for one month, categories sorted from biggest to smallest. */
fun summarize(purchases: List<Purchase>, month: YearMonth): MonthSummary {
    val inMonth = purchases.filter { YearMonth.from(it.date) == month }
    val byCategory = inMonth
        .groupBy { it.category }
        .map { (category, items) -> CategoryTotal(category, items.sumOf { it.amount }) }
        .sortedByDescending { it.amount }
    return MonthSummary(month, inMonth.sumOf { it.amount }, byCategory)
}

/**
 * Spending this month up to [today] compared with the same days of last month.
 * Returns the change in percent, or null when last month had no spending yet.
 */
fun changeVsLastMonth(purchases: List<Purchase>, today: LocalDate): Int? {
    val thisMonth = YearMonth.from(today)
    val lastMonth = thisMonth.minusMonths(1)
    val dayCut = minOf(today.dayOfMonth, lastMonth.lengthOfMonth())
    val now = purchases
        .filter { YearMonth.from(it.date) == thisMonth && it.date.dayOfMonth <= today.dayOfMonth }
        .sumOf { it.amount }
    val before = purchases
        .filter { YearMonth.from(it.date) == lastMonth && it.date.dayOfMonth <= dayCut }
        .sumOf { it.amount }
    if (before <= 0.0) return null
    return (((now - before) / before) * 100).roundToInt()
}

fun budgetUse(summary: MonthSummary, limits: Map<Category, Double>): List<BudgetUse> =
    limits.map { (category, limit) ->
        BudgetUse(category, summary.byCategory.firstOrNull { it.category == category }?.amount ?: 0.0, limit)
    }.sortedByDescending { it.fraction }
