package com.chanuka.tally.data.export

import com.chanuka.tally.domain.CategoryTotal
import com.chanuka.tally.domain.Insights
import com.chanuka.tally.domain.Purchase
import com.chanuka.tally.domain.summarize
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * One month's report for one side (personal or the company): totals, categories against budgets,
 * top places, every payment and money received. Amounts are in [currency]; [per] is how many QAR one unit is.
 */
class MonthReport(
    val title: String,
    val month: YearMonth,
    val spending: List<Purchase>,
    val moves: List<Purchase>,
    val budgets: Map<com.chanuka.tally.domain.Category, Double>,
    val currency: String,
    val per: Double,
    val subtitle: String = "",
) {
    private val inMonth = spending.filter { YearMonth.from(it.date) == month && !it.isWithdrawal }.sortedBy { it.date }
    val total: Double = inMonth.sumOf { it.amount }
    val lastMonth: Double = spending.filter { YearMonth.from(it.date) == month.minusMonths(1) && !it.isWithdrawal }.sumOf { it.amount }
    val byCategory: List<CategoryTotal> = summarize(inMonth, month).byCategory
    val places = Insights.places(inMonth).take(8)
    val payments: List<Purchase> = inMonth
    val received = moves.filter { YearMonth.from(it.date) == month && it.kind == com.chanuka.tally.domain.MoveKind.In }.sortedBy { it.date }
    val sent = moves.filter { YearMonth.from(it.date) == month && it.kind == com.chanuka.tally.domain.MoveKind.Out }.sortedBy { it.date }

    fun v(qar: Double) = Math.round(qar / per * 100) / 100.0
    fun money(qar: Double) = currency + " " + String.format(Locale.US, "%,.2f", qar / per)
    val monthName: String get() = month.format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH))

    fun xlsx(): ByteArray {
        val T = { s: String -> XlsxWriter.Txt(s) }
        val N = { d: Double -> XlsxWriter.Num(d) }
        val summary = buildList {
            add(listOf(T(title), T(monthName)))
            if (subtitle.isNotBlank()) add(listOf(T(subtitle)))
            add(emptyList())
            add(listOf(T("Total spent ($currency)"), N(v(total))))
            add(listOf(T("Last month ($currency)"), N(v(lastMonth))))
            add(listOf(T("Payments"), N(payments.size.toDouble())))
            add(emptyList())
            add(listOf(T("Category"), T("Spent ($currency)"), T("Budget ($currency)"), T("Share")))
            byCategory.forEach { c ->
                add(listOf(T(c.category.label), N(v(c.amount)), budgets[c.category]?.let { N(v(it)) } ?: T(""), T(if (total > 0) "${(c.amount / total * 100).toInt()}%" else "")))
            }
            add(emptyList())
            add(listOf(T("Top places"), T("Spent ($currency)"), T("Times")))
            places.forEach { p -> add(listOf(T(p.name), N(v(p.total)), N(p.visits.toDouble()))) }
        }
        val list = listOf(listOf("Date", "Shop", "Category", "Amount ($currency)", "Charged", "Currency", "Note").map(T)) +
            // Money out is negative and refunds positive, so the column adds up to what left your accounts.
            payments.map { p -> listOf(T(p.date.toString()), T(p.merchant), T(p.category.label), N(-v(p.amount)), N(-p.originalAmount), T(p.currency), T(p.note ?: "")) }
        val money = listOf(listOf("Date", "What", "Amount", "Currency", "Kind").map(T)) +
            (received + sent).sortedBy { it.date }.map { p ->
                listOf(T(p.date.toString()), T(p.merchant), N(if (p.kind == com.chanuka.tally.domain.MoveKind.In) p.originalAmount else -p.originalAmount), T(p.currency),
                    T(when { p.transferId != null -> "Own transfer"; p.kind == com.chanuka.tally.domain.MoveKind.In -> "Received"; else -> "Sent" }))
            }
        return XlsxWriter.write(listOf(XlsxWriter.Sheet("Summary", summary), XlsxWriter.Sheet("Payments", list), XlsxWriter.Sheet("Money in and sent", money)))
    }
}
