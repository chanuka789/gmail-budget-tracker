package com.chanuka.tally.domain

import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit

/** Saving [target] (in QAR) by [by], counted from [start]. [startSaved] is what was already put aside then. */
data class SavingsGoal(
    val name: String,
    val target: Double,
    val start: LocalDate,
    val by: LocalDate,
    val startSaved: Double = 0.0,
)

/**
 * Where a goal stands today. [saved] is what was already put aside plus the income paid since the
 * goal began, minus what was spent since then. [expected] is where an even pace would be by today.
 */
data class GoalProgress(
    val saved: Double,
    val expected: Double,
    val onPace: Boolean,
    val perMonthNeeded: Double,
    val monthsLeft: Int,
    val fraction: Float,
    /** No income is set up in Accounts, so Tally can't see money coming in. */
    val noIncome: Boolean,
)

object Savings {
    fun progress(goal: SavingsGoal, purchases: List<Purchase>, incomes: List<Income>, rates: Map<String, Double>, today: LocalDate): GoalProgress {
        val end = if (today.isAfter(goal.by)) goal.by else today
        val incomeIn = incomes.sumOf { i ->
            Money.paydays(i, end).count { !it.isBefore(goal.start) } * Currency.toQar(i.amount, i.currency, rates)
        }
        val spent = purchases.filter { !it.isWithdrawal && !it.date.isBefore(goal.start) && !it.date.isAfter(end) }.sumOf { it.amount }
        val saved = goal.startSaved + incomeIn - spent
        val totalDays = ChronoUnit.DAYS.between(goal.start, goal.by).coerceAtLeast(1)
        val gone = ChronoUnit.DAYS.between(goal.start, end).coerceIn(0, totalDays)
        val expected = goal.target * gone / totalDays
        val monthsLeft = ChronoUnit.MONTHS.between(YearMonth.from(end), YearMonth.from(goal.by)).toInt().coerceAtLeast(0) + 1
        val left = (goal.target - saved).coerceAtLeast(0.0)
        return GoalProgress(
            saved = saved,
            expected = expected,
            onPace = saved >= expected * 0.95,
            perMonthNeeded = left / monthsLeft,
            monthsLeft = monthsLeft,
            fraction = (saved / goal.target).toFloat().coerceIn(0f, 1f),
            noIncome = incomes.isEmpty(),
        )
    }
}

/** One category's spending in two months. */
data class CategoryChange(val category: Category, val before: Double, val now: Double) {
    val change: Double get() = now - before
}

data class MonthComparison(
    val earlier: YearMonth,
    val later: YearMonth,
    val earlierTotal: Double,
    val laterTotal: Double,
    /** Biggest changes first. */
    val byCategory: List<CategoryChange>,
    /** The later month is the current one, so only the same days of the earlier month are counted. */
    val sameDaysOnly: Boolean,
) {
    val percent: Int? get() = if (earlierTotal <= 0) null else (((laterTotal - earlierTotal) / earlierTotal) * 100).toInt()
}

object Compare {
    /** Compares two months. When [later] is this month, the earlier month counts only its first days up to today. */
    fun months(purchases: List<Purchase>, earlier: YearMonth, later: YearMonth, today: LocalDate): MonthComparison {
        val partial = later == YearMonth.from(today)
        val cut = if (partial) today.dayOfMonth else 31
        fun total(m: YearMonth, limit: Int) = purchases.filter { !it.isWithdrawal && YearMonth.from(it.date) == m && it.date.dayOfMonth <= limit }
        val a = total(earlier, if (partial) minOf(cut, earlier.lengthOfMonth()) else 31)
        val b = total(later, 31)
        val cats = (a.map { it.category } + b.map { it.category }).distinct().map { c ->
            CategoryChange(c, a.filter { it.category == c }.sumOf { it.amount }, b.filter { it.category == c }.sumOf { it.amount })
        }.sortedByDescending { kotlin.math.abs(it.change) }
        return MonthComparison(earlier, later, a.sumOf { it.amount }, b.sumOf { it.amount }, cats, partial)
    }
}
