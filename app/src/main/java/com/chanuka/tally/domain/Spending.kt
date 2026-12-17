package com.chanuka.tally.domain

import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.roundToInt

/** Totals for one month, categories sorted from biggest to smallest. */
fun summarize(purchases: List<Purchase>, month: YearMonth): MonthSummary =
    summarizeWhere(purchases, month) { YearMonth.from(it.date) == month }

/** Totals for a whole year. [MonthSummary.month] is January of that year. */
fun summarizeYear(purchases: List<Purchase>, year: Int): MonthSummary =
    summarizeWhere(purchases, YearMonth.of(year, 1)) { it.date.year == year }

private fun summarizeWhere(purchases: List<Purchase>, label: YearMonth, keep: (Purchase) -> Boolean): MonthSummary {
    val inPeriod = purchases.filter { !it.isWithdrawal && keep(it) }
    val byCategory = inPeriod
        .groupBy { it.category }
        .map { (category, items) -> CategoryTotal(category, items.sumOf { it.amount }) }
        .sortedByDescending { it.amount }
    return MonthSummary(label, inPeriod.sumOf { it.amount }, byCategory)
}

/** Total for each month of [year], January first. */
fun monthlyTotals(purchases: List<Purchase>, year: Int): List<Double> =
    (1..12).map { m -> purchases.filter { !it.isWithdrawal && it.date.year == year && it.date.monthValue == m }.sumOf { it.amount } }

/**
 * Spending this month up to [today] compared with the same days of last month.
 * Returns the change in percent, or null when last month had no spending yet.
 */
fun changeVsLastMonth(purchases: List<Purchase>, today: LocalDate): Int? {
    val thisMonth = YearMonth.from(today)
    val lastMonth = thisMonth.minusMonths(1)
    val dayCut = minOf(today.dayOfMonth, lastMonth.lengthOfMonth())
    val spends = purchases.filter { !it.isWithdrawal }
    val now = spends
        .filter { YearMonth.from(it.date) == thisMonth && it.date.dayOfMonth <= today.dayOfMonth }
        .sumOf { it.amount }
    val before = spends
        .filter { YearMonth.from(it.date) == lastMonth && it.date.dayOfMonth <= dayCut }
        .sumOf { it.amount }
    return percentChange(now, before)
}

/**
 * Change for any month: the current month compares the same days of last month,
 * a past month compares the whole previous month.
 */
fun changeForMonth(purchases: List<Purchase>, month: YearMonth, today: LocalDate): Int? {
    if (month == YearMonth.from(today)) return changeVsLastMonth(purchases, today)
    return percentChange(summarize(purchases, month).total, summarize(purchases, month.minusMonths(1)).total)
}

private fun percentChange(now: Double, before: Double): Int? =
    if (before <= 0.0) null else (((now - before) / before) * 100).roundToInt()

fun budgetUse(summary: MonthSummary, limits: Map<Category, Double>): List<BudgetUse> =
    limits.map { (category, limit) ->
        BudgetUse(category, summary.byCategory.firstOrNull { it.category == category }?.amount ?: 0.0, limit)
    }.sortedByDescending { it.fraction }
