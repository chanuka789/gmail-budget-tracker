package com.chanuka.tally.domain

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

/** Spending looked at in other ways: by day, by year and by place. Pure Kotlin so it can be tested. */
object Insights {
    private fun spends(all: List<Purchase>) = all.filter { it.kind == MoveKind.Spend && !it.isWithdrawal }

    /** One day of the heatmap: what was spent, and how dark it shows (0 none, 1 to 4 lighter to darker). */
    data class Day(val date: LocalDate, val amount: Double, val level: Int)

    /**
     * Every day of [month] with its spending. Levels follow the month's own days, so a heavy day stands out
     * whatever your usual spending is: the top quarter of spending days is level 4.
     */
    fun heatmap(all: List<Purchase>, month: YearMonth): List<Day> {
        val byDay = spends(all).filter { YearMonth.from(it.date) == month }.groupBy { it.date }.mapValues { (_, v) -> v.sumOf { it.amount } }
        val spent = byDay.values.filter { it > 0 }.sorted()
        fun cut(q: Double) = if (spent.isEmpty()) 0.0 else spent[((spent.size - 1) * q).toInt()]
        val q1 = cut(0.25); val q2 = cut(0.5); val q3 = cut(0.75)
        return (1..month.lengthOfMonth()).map { d ->
            val date = month.atDay(d)
            val a = byDay[date] ?: 0.0
            val level = when { a <= 0 -> 0; a <= q1 -> 1; a <= q2 -> 2; a <= q3 -> 3; else -> 4 }
            Day(date, a, level)
        }
    }

    data class YearSummary(
        val year: Int,
        val total: Double,
        val byMonth: List<Pair<YearMonth, Double>>,
        val byCategory: List<CategoryTotal>,
        val topPlaces: List<Place>,
        val biggest: Purchase?,
        val payments: Int,
        /** Average per month, over the months so far. */
        val perMonth: Double,
        val lastYearTotal: Double,
    )

    fun year(all: List<Purchase>, year: Int, today: LocalDate = LocalDate.now()): YearSummary {
        val s = spends(all)
        val inYear = s.filter { it.date.year == year }
        val months = (1..12).map { YearMonth.of(year, it) }.filter { !it.isAfter(YearMonth.from(today)) }
        val byMonth = months.map { m -> m to inYear.filter { YearMonth.from(it.date) == m }.sumOf { it.amount } }
        val byCat = inYear.groupBy { it.category }.map { (c, v) -> CategoryTotal(c, v.sumOf { it.amount }) }.sortedByDescending { it.amount }
        return YearSummary(
            year, inYear.sumOf { it.amount }, byMonth, byCat, places(inYear).take(5), inYear.maxByOrNull { it.amount },
            inYear.size, if (months.isEmpty()) 0.0 else inYear.sumOf { it.amount } / months.size,
            s.filter { it.date.year == year - 1 }.sumOf { it.amount },
        )
    }

    /** A shop or service, with what you spent there, how often, and when you last went. */
    data class Place(val name: String, val total: Double, val visits: Int, val last: LocalDate, val category: Category, val domain: String?)

    /** Where your money goes most, the most spent first. */
    fun places(all: List<Purchase>, from: LocalDate? = null, to: LocalDate? = null): List<Place> =
        spends(all)
            .filter { (from == null || !it.date.isBefore(from)) && (to == null || !it.date.isAfter(to)) }
            .filter { it.merchant.isNotBlank() }
            .groupBy { merchantKey(it.merchant) }
            .map { (_, v) ->
                val newest = v.maxBy { it.date }
                Place(newest.merchant, v.sumOf { it.amount }, v.size, newest.date,
                    v.groupBy { it.category }.maxBy { it.value.size }.key, v.firstNotNullOfOrNull { it.domain })
            }
            .sortedByDescending { it.total }

    /**
     * Whether a purchase of [amountQar] fits this month: what's left in the category's budget (or all budgets),
     * what spending at this pace would reach by month end, and the money in your accounts.
     */
    data class Afford(
        val amount: Double,
        val category: Category?,
        val budgetLeft: Double?,
        val budgetLimit: Double?,
        val spentThisMonth: Double,
        val onPaceFor: Double,
        val daysLeft: Int,
        /** Yes when it fits in what's left of the budget at the current pace; null when there's no budget to check. */
        val fits: Boolean?,
    )

    fun afford(all: List<Purchase>, budgets: Map<Category, Double>, amountQar: Double, category: Category?, today: LocalDate): Afford {
        val month = YearMonth.from(today)
        val s = spends(all).filter { YearMonth.from(it.date) == month && !it.date.isAfter(today) }
        val spentCat = if (category != null) s.filter { it.category == category }.sumOf { it.amount } else s.sumOf { it.amount }
        val limit = if (category != null) budgets[category] else budgets.values.sum().takeIf { budgets.isNotEmpty() }
        val pace = spentCat / today.dayOfMonth * month.lengthOfMonth()
        val left = limit?.let { it - spentCat }
        // It fits when the purchase plus the spending still expected this month stays within the budget.
        val stillExpected = (pace - spentCat).coerceAtLeast(0.0)
        val fits = limit?.let { spentCat + stillExpected + amountQar <= it }
        return Afford(amountQar, category, left, limit, spentCat, pace, month.lengthOfMonth() - today.dayOfMonth, fits)
    }

    /** One side's week for the Sunday summary. */
    data class Week(val from: LocalDate, val to: LocalDate, val total: Double, val lastWeek: Double, val top: List<CategoryTotal>, val biggest: Purchase?, val payments: Int)

    /** The week that ends on [sunday] (Monday to Sunday), compared with the week before. */
    fun week(all: List<Purchase>, sunday: LocalDate): Week {
        val end = sunday.with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY))
        val start = end.minusDays(6)
        val s = spends(all)
        fun between(a: LocalDate, b: LocalDate) = s.filter { !it.date.isBefore(a) && !it.date.isAfter(b) }
        val now = between(start, end)
        val before = between(start.minusDays(7), start.minusDays(1))
        val top = now.groupBy { it.category }.map { (c, v) -> CategoryTotal(c, v.sumOf { it.amount }) }.sortedByDescending { it.amount }.take(3)
        return Week(start, end, now.sumOf { it.amount }, before.sumOf { it.amount }, top, now.maxByOrNull { it.amount }, now.size)
    }

    /** The Sunday summary in plain words, both sides apart. [company] is null when you keep no company money. */
    fun weekText(personal: Week, company: Week?, companyName: String, money: (Double) -> String): String = buildString {
        fun line(w: Week): String {
            val change = when {
                w.lastWeek <= 0 -> ""
                w.total > w.lastWeek -> ", ${money(w.total - w.lastWeek)} more than the week before"
                w.total < w.lastWeek -> ", ${money(w.lastWeek - w.total)} less than the week before"
                else -> ", the same as the week before"
            }
            return "**${money(w.total)}** over ${w.payments} payment${if (w.payments == 1) "" else "s"}$change."
        }
        append("Your week, ${short(personal.from)} to ${short(personal.to)}.\n")
        append("- Personal: ").append(line(personal)).append('\n')
        if (personal.top.isNotEmpty()) append("- Most went on ").append(personal.top.joinToString(", ") { "${it.category.label} (${money(it.amount)})" }).append(".\n")
        personal.biggest?.let { append("- Biggest payment: ${it.merchant}, ${money(it.amount)}.\n") }
        if (company != null) append("- $companyName: ").append(line(company)).append('\n')
    }.trimEnd()

    fun short(d: LocalDate) = "${d.dayOfMonth} ${d.month.name.lowercase().replaceFirstChar { it.uppercase() }.take(3)}"

    /** Days between two dates, both included. */
    fun days(a: LocalDate, b: LocalDate) = ChronoUnit.DAYS.between(a, b) + 1
}
