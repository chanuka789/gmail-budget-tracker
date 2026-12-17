package com.chanuka.tally.data

import com.chanuka.tally.domain.Category
import com.chanuka.tally.domain.Purchase
import java.time.LocalDate

/**
 * Made-up purchases used until Gmail reading is built (milestone 2).
 * Dates are relative to today so the Home screen always has this month and last month.
 */
object SampleData {
    val today: LocalDate = LocalDate.now()

    private fun day(monthsAgo: Long, dayOfMonth: Int): LocalDate {
        val month = today.minusMonths(monthsAgo).withDayOfMonth(1)
        return month.withDayOfMonth(minOf(dayOfMonth, month.lengthOfMonth()))
    }

    private val raw = listOf(
        // this month
        Triple("Talabat", Category.Food, 62.0) to day(0, 1),
        Triple("Uber", Category.Transport, 28.0) to day(0, 1),
        Triple("Lulu Hypermarket", Category.Groceries, 214.0) to day(0, 2),
        Triple("YouTube Premium", Category.Subscriptions, 25.0) to day(0, 3),
        Triple("Rent", Category.Rent, 1500.0) to day(0, 1),
        Triple("Ooredoo", Category.Bills, 180.0) to day(0, 4),
        Triple("Karwa", Category.Transport, 18.0) to day(0, 5),
        Triple("Talabat", Category.Food, 45.0) to day(0, 6),
        Triple("Google Play", Category.Subscriptions, 11.0) to day(0, 7),
        Triple("Carrefour", Category.Groceries, 138.0) to day(0, 9),
        Triple("Uber", Category.Transport, 34.0) to day(0, 10),
        Triple("Decathlon", Category.Shopping, 249.0) to day(0, 12),
        Triple("Snoonu", Category.Food, 39.0) to day(0, 14),
        Triple("Uber", Category.Transport, 22.0) to day(0, 15),
        // last month
        Triple("Rent", Category.Rent, 1500.0) to day(1, 1),
        Triple("Lulu Hypermarket", Category.Groceries, 260.0) to day(1, 3),
        Triple("Talabat", Category.Food, 140.0) to day(1, 5),
        Triple("Uber", Category.Transport, 96.0) to day(1, 8),
        Triple("Ooredoo", Category.Bills, 180.0) to day(1, 4),
        Triple("YouTube Premium", Category.Subscriptions, 25.0) to day(1, 3),
        Triple("H&M", Category.Shopping, 320.0) to day(1, 11),
        Triple("Talabat", Category.Food, 88.0) to day(1, 20),
    )

    val purchases: List<Purchase> = raw
        .filter { (_, date) -> !date.isAfter(today) }
        .mapIndexed { i, (t, date) -> Purchase(i.toLong(), t.first, t.second, t.third, date) }
        .sortedByDescending { it.date }

    val budgets: Map<Category, Double> = mapOf(
        Category.Food to 400.0,
        Category.Groceries to 600.0,
        Category.Transport to 250.0,
        Category.Shopping to 300.0,
        Category.Subscriptions to 60.0,
    )
}
