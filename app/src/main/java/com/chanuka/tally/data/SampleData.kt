package com.chanuka.tally.data

import com.chanuka.tally.domain.Category
import com.chanuka.tally.domain.Purchase
import com.chanuka.tally.domain.Source
import com.chanuka.tally.domain.Subscription
import com.chanuka.tally.domain.Account
import com.chanuka.tally.domain.AccountKind
import com.chanuka.tally.domain.Deposit
import com.chanuka.tally.domain.Income
import java.time.LocalDate
import java.time.LocalTime
import kotlin.random.Random

/**
 * Made-up data used until Gmail reading is built (milestone 2).
 * Dates are relative to today so Home always has this month and last month.
 */
object SampleData {
    val today: LocalDate = LocalDate.now()

    private fun day(monthsAgo: Long, dayOfMonth: Int): LocalDate {
        val month = today.minusMonths(monthsAgo).withDayOfMonth(1)
        return month.withDayOfMonth(minOf(dayOfMonth, month.lengthOfMonth()))
    }

    private data class Row(
        val merchant: String, val category: Category, val amount: Double,
        val monthsAgo: Long, val day: Int, val time: String,
        val sources: List<Source>, val sender: String, val summary: String,
    )

    private val wallet = listOf(Source.Notification, Source.Email)
    private val email = listOf(Source.Email)
    private val manual = listOf(Source.Manual)

    // Hand-written detail for the current month.
    private val rows = listOf(
        Row("Rent", Category.Rent, 3500.0, 0, 1, "09:00", manual, "", "Part of your ATM withdrawal, marked as rent."),
        Row("Talabat", Category.Food, 62.5, 0, 1, "20:41", wallet, "Talabat", "Order from Shake Shack, 2 items, delivered to Al Sadd."),
        Row("Uber", Category.Transport, 28.0, 0, 2, "08:12", wallet, "Uber Receipts", "Trip from Al Sadd to West Bay, 9.4 km, 17 min."),
        Row("Lulu Hypermarket", Category.Groceries, 214.75, 0, 2, "18:30", wallet, "CBQ Card Alerts", "Card ending 4821 used at Lulu Hypermarket, Gharrafa."),
        Row("YouTube Premium", Category.Subscriptions, 25.0, 0, 3, "06:00", email, "Google Payments", "Monthly YouTube Premium membership renewed."),
        Row("Ooredoo", Category.Bills, 180.0, 0, 4, "10:15", email, "Ooredoo", "Shahry postpaid bill for last month, paid in full."),
        Row("Karwa Taxi", Category.Transport, 18.0, 0, 5, "22:05", wallet, "CBQ Card Alerts", "Card ending 4821 used at Karwa Taxi."),
        Row("Talabat", Category.Food, 45.0, 0, 6, "13:20", wallet, "Talabat", "Order from Zaatar w Zeit, 1 item."),
        Row("Google One", Category.Subscriptions, 11.0, 0, 7, "06:00", email, "Google Payments", "Google One 100 GB plan renewed."),
        Row("Carrefour", Category.Groceries, 138.2, 0, 9, "19:02", wallet, "CBQ Card Alerts", "Card ending 4821 used at Carrefour, Villaggio."),
        Row("Uber", Category.Transport, 34.0, 0, 10, "23:48", wallet, "Uber Receipts", "Trip from Lusail Marina to Al Sadd, includes QAR 5 tip."),
        Row("Decathlon", Category.Shopping, 249.0, 0, 12, "17:10", wallet, "Decathlon Qatar", "Order: running shoes and a gym bag."),
        Row("% Arabica", Category.Food, 26.0, 0, 13, "09:35", wallet, "CBQ Card Alerts", "Card ending 4821 used at % Arabica, Msheireb."),
        Row("Snoonu", Category.Food, 39.0, 0, 14, "21:16", wallet, "Snoonu", "Order from Jollibee, delivered."),
        Row("Uber", Category.Transport, 22.0, 0, 15, "07:58", wallet, "Uber Receipts", "Trip from Al Sadd to West Bay, 8.9 km."),
        Row("Monoprix", Category.Groceries, 64.5, 0, 16, "20:03", wallet, "CBQ Card Alerts", "Card ending 4821 used at Monoprix, The Pearl."),
    )

    // Generated history for the 14 months before this one, so month and year views can be tested.
    private fun history(): List<Row> {
        val rnd = Random(42)
        fun amt(base: Double, spread: Double) = Math.round((base + rnd.nextDouble() * spread) * 4) / 4.0
        val out = mutableListOf<Row>()
        for (m in 1L..14L) {
            out += Row("Rent", Category.Rent, 3500.0, m, 1, "09:00", manual, "", "Part of your ATM withdrawal, marked as rent.")
            out += Row("Ooredoo", Category.Bills, 180.0, m, 4, "10:15", email, "Ooredoo", "Shahry postpaid bill, paid in full.")
            out += Row("Kahramaa", Category.Bills, amt(90.0, 160.0), m, 8, "11:00", email, "Kahramaa", "Electricity and water bill.")
            out += Row("YouTube Premium", Category.Subscriptions, 25.0, m, 3, "06:00", email, "Google Payments", "Monthly YouTube Premium membership renewed.")
            out += Row("Google One", Category.Subscriptions, 11.0, m, 7, "06:00", email, "Google Payments", "Google One 100 GB plan renewed.")
            val shops = listOf("Lulu Hypermarket", "Carrefour", "Monoprix", "Al Meera")
            repeat(3 + rnd.nextInt(3)) {
                val shop = shops[rnd.nextInt(shops.size)]
                out += Row(shop, Category.Groceries, amt(60.0, 190.0), m, 2 + rnd.nextInt(26), "19:00", wallet, "CBQ Card Alerts", "Card ending 4821 used at $shop.")
            }
            val food = listOf("Talabat", "Snoonu", "% Arabica", "Rasoi Vilas")
            repeat(5 + rnd.nextInt(5)) {
                val f = food[rnd.nextInt(food.size)]
                out += Row(f, Category.Food, amt(22.0, 90.0), m, 1 + rnd.nextInt(28), "20:30", wallet, f, "Order from $f.")
            }
            repeat(4 + rnd.nextInt(6)) {
                out += Row("Uber", Category.Transport, amt(15.0, 45.0), m, 1 + rnd.nextInt(28), "08:15", wallet, "Uber Receipts", "Uber trip in Doha.")
            }
            if (rnd.nextInt(3) > 0) {
                val s = listOf("H&M", "Decathlon", "IKEA", "Virgin Megastore")[rnd.nextInt(4)]
                out += Row(s, Category.Shopping, amt(80.0, 420.0), m, 5 + rnd.nextInt(20), "17:00", wallet, s, "Order at $s.")
            }
        }
        return out
    }

    val purchases: List<Purchase> = (rows + history())
        .map { it to day(it.monthsAgo, it.day) }
        .filter { (_, date) -> !date.isAfter(today) }
        .mapIndexed { i, (r, date) ->
            Purchase(
                id = i.toLong(), merchant = r.merchant, category = r.category, amount = r.amount,
                date = date, time = LocalTime.parse(r.time), sources = r.sources,
                sender = r.sender, summary = r.summary,
                cardLast4 = if (Source.Notification in r.sources) "4821" else null,
            )
        }
        .sortedWith(compareByDescending<Purchase> { it.date }.thenByDescending { it.time })

    val budgets: Map<Category, Double> = mapOf(
        Category.Food to 350.0,
        Category.Groceries to 600.0,
        Category.Transport to 150.0,
        Category.Shopping to 400.0,
        Category.Subscriptions to 60.0,
    )

    val subscriptions: List<Subscription> = listOf(
        Subscription("YouTube Premium", Category.Subscriptions, 25.0, today.plusDays(3)),
        Subscription("Google One", Category.Subscriptions, 11.0, today.plusDays(9)),
        Subscription("Ooredoo Shahry", Category.Bills, 180.0, today.plusDays(14)),
        Subscription("Netflix", Category.Subscriptions, 39.0, today.plusDays(21)),
        Subscription("Gym membership", Category.Other, 250.0, today.plusDays(27)),
    ).sortedBy { it.nextRenewal }

    val accounts = listOf(
        Account(-1, "CBQ salary account", AccountKind.Bank, "QAR", 12_480.0, today, "4821"),
        Account(-2, "CBQ savings", AccountKind.Bank, "QAR", 25_000.0, today),
        Account(-3, "Commercial Bank (Sri Lanka)", AccountKind.Bank, "LKR", 640_000.0, today),
        Account(-4, "Cash wallet", AccountKind.Cash, "QAR", 420.0, today),
    )

    val deposits = listOf(
        Deposit(-1, "CBQ", "QAR", 20_000.0, 4.25, today.minusMonths(5), today.plusMonths(7)),
        Deposit(-2, "Commercial Bank (Sri Lanka)", "LKR", 1_000_000.0, 9.5, today.minusMonths(10), today.plusDays(42)),
    )

    val incomes = listOf(Income(-1, "Salary", 15_000.0, "QAR", 25, -1, today.minusYears(1)))
}
