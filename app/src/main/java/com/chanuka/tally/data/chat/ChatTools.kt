package com.chanuka.tally.data.chat

import com.chanuka.tally.data.ai.ToolCall
import com.chanuka.tally.domain.Account
import com.chanuka.tally.domain.Alerts
import com.chanuka.tally.domain.Category
import com.chanuka.tally.domain.Compare
import com.chanuka.tally.domain.Income
import com.chanuka.tally.domain.Purchase
import com.chanuka.tally.domain.Savings
import com.chanuka.tally.domain.SavingsGoal
import com.chanuka.tally.domain.Subscription
import com.chanuka.tally.domain.SubscriptionFinder
import com.chanuka.tally.domain.budgetUse
import com.chanuka.tally.domain.summarize
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import java.util.Locale

/** What the chat can read and change. The app's data in Tally, a fake in tests. */
interface ChatData {
    fun today(): LocalDate
    /** The currency every amount is shown in. */
    val mainCurrency: String
    /** How many QAR one unit of [currency] is worth. */
    fun qarPer(currency: String): Double

    suspend fun purchases(): List<Purchase>
    suspend fun budgets(): Map<Category, Double>
    suspend fun subscriptions(): List<Subscription>
    suspend fun accounts(): List<Pair<Account, Double>>
    suspend fun incomes(): List<Income>
    suspend fun goal(): SavingsGoal?

    suspend fun addPayment(merchant: String, amount: Double, currency: String, category: Category, date: LocalDate, note: String?)
    suspend fun updatePayment(p: Purchase, merchant: String, amount: Double, currency: String, category: Category, date: LocalDate)
    suspend fun deletePayment(p: Purchase)
    /** Parts are in the payment's own currency. */
    suspend fun splitPayment(p: Purchase, parts: List<Pair<Category, Double>>)
    suspend fun setBudget(category: Category, limitQar: Double?)
    suspend fun setGoal(goal: SavingsGoal?)
    suspend fun setMainCurrency(code: String)
    /** Reads new emails now. Returns what happened, in a sentence. */
    suspend fun checkEmail(): String
    /** Starts reading older emails between two dates. Returns what happened, in a sentence. */
    suspend fun scanOlder(from: LocalDate, to: LocalDate): String
}

/** A small chart for an answer. Values are in [currency]. */
data class ChartSpec(val title: String, val kind: Kind, val labels: List<String>, val values: List<Double>, val currency: String) {
    enum class Kind { Bar, Donut, Line }
}

/** A change the chat wants to make, shown to the user before anything happens. */
data class Proposal(val title: String, val lines: List<Pair<String, String>>, val danger: Boolean, val run: suspend () -> String)

/** What running a tool gave: words for DeepSeek, and maybe a chart, a proposal or a note for the screen. */
data class ToolResult(
    val forModel: String,
    val chart: ChartSpec? = null,
    val proposal: Proposal? = null,
    val activity: String? = null,
)

/** The tools DeepSeek can use in the chat. Reading tools run at once; changes wait for the user's OK. */
class ChatTools(private val data: ChatData) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val categories = Category.entries.map { it.name }

    // ---------- Definitions sent to DeepSeek ----------

    val definitions: JsonArray = buildJsonArray {
        fun tool(name: String, description: String, props: JsonObject = buildJsonObject { }, required: List<String> = emptyList()) =
            add(buildJsonObject {
                put("type", "function")
                putJsonObject("function") {
                    put("name", name); put("description", description)
                    putJsonObject("parameters") {
                        put("type", "object")
                        put("properties", props)
                        putJsonArray("required") { required.forEach { add(JsonPrimitive(it)) } }
                    }
                }
            })
        fun str(d: String) = buildJsonObject { put("type", "string"); put("description", d) }
        fun num(d: String) = buildJsonObject { put("type", "number"); put("description", d) }
        fun int(d: String) = buildJsonObject { put("type", "integer"); put("description", d) }
        fun cat() = buildJsonObject { put("type", "string"); putJsonArray("enum") { categories.forEach { add(JsonPrimitive(it)) } } }
        val period = str("this_month, last_month, this_year, last_7_days, last_30_days, a month like 2026-11, or a year like 2026")

        tool("get_overview", "Total spending, spending by category and the biggest payments for a period.",
            buildJsonObject { put("period", period) })
        tool("list_payments", "Payments with their ids, newest first. Filter by period, category or merchant.",
            buildJsonObject {
                put("period", period); put("category", cat()); put("merchant", str("Part of the merchant's name"))
                put("limit", int("At most 40"))
            })
        tool("compare_months", "Compares spending in two months, overall and by category.",
            buildJsonObject { put("earlier", str("Month like 2026-11")); put("later", str("Month like 2026-12")) }, listOf("earlier", "later"))
        tool("get_budgets", "Monthly budgets and how much of each is used this month.")
        tool("get_subscriptions", "Repeating payments with their cost per year, months paid and price changes, to spot ones the user may have forgotten.")
        tool("get_accounts", "Accounts and their balances today.")
        tool("get_savings_goal", "The savings goal and whether the user is on pace.")
        tool("check_email_now", "Reads new receipt emails from the user's Gmail now.")
        tool("scan_older_emails", "Reads older receipt emails between two dates (only when the user asks for older emails).",
            buildJsonObject { put("from", str("YYYY-MM-DD")); put("to", str("YYYY-MM-DD")) }, listOf("from", "to"))
        tool("show_chart", "Shows a small chart in the answer. Use it when comparing a few amounts.",
            buildJsonObject {
                put("title", str("Short title"))
                put("kind", buildJsonObject { put("type", "string"); putJsonArray("enum") { listOf("bar", "donut", "line").forEach { add(JsonPrimitive(it)) } } })
                put("labels", buildJsonObject { put("type", "array"); putJsonObject("items") { put("type", "string") } })
                put("values", buildJsonObject { put("type", "array"); putJsonObject("items") { put("type", "number") }; put("description", "Amounts in the main currency, same order as labels") })
            }, listOf("title", "kind", "labels", "values"))
        tool("add_payment", "Adds a payment (also from a receipt picture). The user confirms first.",
            buildJsonObject {
                put("merchant", str("Shop or service")); put("amount", num("Total paid")); put("currency", str("Three-letter code, like QAR"))
                put("category", cat()); put("date", str("YYYY-MM-DD, default today")); put("note", str("Optional"))
            }, listOf("merchant", "amount", "currency", "category"))
        tool("edit_payment", "Changes a payment. Get its id from list_payments first. The user confirms first.",
            buildJsonObject {
                put("id", int("Payment id")); put("merchant", str("New name")); put("amount", num("New amount"))
                put("currency", str("New currency")); put("category", cat()); put("date", str("YYYY-MM-DD"))
            }, listOf("id"))
        tool("delete_payment", "Deletes a payment. Get its id from list_payments first. The user confirms first.",
            buildJsonObject { put("id", int("Payment id")) }, listOf("id"))
        tool("split_payment", "Splits one payment into parts in different categories. Parts must add up to the payment's amount, in its own currency. The user confirms first.",
            buildJsonObject {
                put("id", int("Payment id"))
                put("parts", buildJsonObject {
                    put("type", "array")
                    putJsonObject("items") {
                        put("type", "object")
                        putJsonObject("properties") { put("category", cat()); put("amount", num("Amount of this part")) }
                        putJsonArray("required") { add(JsonPrimitive("category")); add(JsonPrimitive("amount")) }
                    }
                })
            }, listOf("id", "parts"))
        tool("set_budget", "Sets a monthly budget for a category, or removes it with 0. The user confirms first.",
            buildJsonObject { put("category", cat()); put("monthly_limit", num("In the main currency; 0 removes it")) }, listOf("category", "monthly_limit"))
        tool("set_savings_goal", "Sets the savings goal, or removes it with target 0. The user confirms first.",
            buildJsonObject {
                put("name", str("Like Trip to Sri Lanka")); put("target", num("In the main currency"))
                put("by", str("YYYY-MM-DD")); put("already_saved", num("Saved so far, optional"))
            }, listOf("target"))
        tool("set_main_currency", "Changes the currency all amounts are shown in. The user confirms first.",
            buildJsonObject { put("currency", str("QAR, USD, LKR, AED, EUR, GBP, SAR, INR and others")) }, listOf("currency"))
    }

    // ---------- Running a tool ----------

    suspend fun run(call: ToolCall): ToolResult {
        val a = runCatching { json.parseToJsonElement(call.arguments.ifBlank { "{}" }).jsonObject }.getOrElse { JsonObject(emptyMap()) }
        return try {
            when (call.name) {
                "get_overview" -> overview(a)
                "list_payments" -> listPayments(a)
                "compare_months" -> compare(a)
                "get_budgets" -> budgets()
                "get_subscriptions" -> subscriptions()
                "get_accounts" -> accounts()
                "get_savings_goal" -> goal()
                "check_email_now" -> ToolResult(data.checkEmail(), activity = "Checked your Gmail")
                "scan_older_emails" -> {
                    val from = date(a, "from") ?: return err("from must be a date like 2026-01-31")
                    val to = date(a, "to") ?: return err("to must be a date like 2026-02-28")
                    ToolResult(data.scanOlder(minOf(from, to), maxOf(from, to)), activity = "Reading older emails")
                }
                "show_chart" -> chart(a)
                "add_payment" -> addPayment(a)
                "edit_payment" -> editPayment(a)
                "delete_payment" -> deletePayment(a)
                "split_payment" -> splitPayment(a)
                "set_budget" -> setBudget(a)
                "set_savings_goal" -> setGoal(a)
                "set_main_currency" -> setCurrency(a)
                else -> err("There is no tool called ${call.name}")
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            err(e.message ?: "That didn't work")
        }
    }

    private fun err(message: String) = ToolResult(buildJsonObject { put("error", message) }.toString())

    // ---------- Reading ----------

    private val cur get() = data.mainCurrency
    private fun main(qar: Double) = qar / data.qarPer(cur)
    private fun round(v: Double) = Math.round(v * 100) / 100.0
    fun money(qar: Double) = cur + " " + String.format(Locale.US, "%,.2f", main(qar))

    data class Range(val from: LocalDate, val to: LocalDate, val label: String)

    fun range(period: String?, today: LocalDate): Range {
        val p = period?.trim()?.lowercase().orEmpty()
        val m = YearMonth.from(today)
        return when {
            p == "last_month" -> m.minusMonths(1).let { Range(it.atDay(1), it.atEndOfMonth(), it.toString()) }
            p == "this_year" -> Range(LocalDate.of(today.year, 1, 1), today, today.year.toString())
            p == "last_7_days" -> Range(today.minusDays(6), today, "the last 7 days")
            p == "last_30_days" -> Range(today.minusDays(29), today, "the last 30 days")
            p.matches(Regex("\\d{4}-\\d{2}")) -> YearMonth.parse(p).let { Range(it.atDay(1), it.atEndOfMonth(), it.toString()) }
            p.matches(Regex("\\d{4}")) -> Range(LocalDate.of(p.toInt(), 1, 1), LocalDate.of(p.toInt(), 12, 31), p)
            else -> Range(m.atDay(1), today, m.toString())
        }
    }

    private fun spends(all: List<Purchase>, r: Range) = all.filter { !it.isWithdrawal && !it.date.isBefore(r.from) && !it.date.isAfter(r.to) }

    private fun row(p: Purchase) = buildJsonObject {
        put("id", p.id); put("date", p.date.toString()); put("merchant", p.merchant); put("category", p.category.name)
        put("amount", money(p.amount))
        if (p.currency != cur) put("charged", "${p.currency} ${String.format(Locale.US, "%,.2f", p.originalAmount)}")
        if (p.isWithdrawal) put("atm_withdrawal", true)
        if (p.needsCheck) put("needs_check", true)
    }

    private suspend fun overview(a: JsonObject): ToolResult {
        val r = range(a.s("period"), data.today())
        val list = spends(data.purchases(), r)
        val byCat = list.groupBy { it.category }.mapValues { (_, v) -> v.sumOf { it.amount } }.entries.sortedByDescending { it.value }
        return ToolResult(buildJsonObject {
            put("period", r.label); put("from", r.from.toString()); put("to", r.to.toString())
            put("total", money(list.sumOf { it.amount })); put("payments", list.size)
            putJsonArray("by_category") { byCat.forEach { (c, v) -> add(buildJsonObject { put("category", c.name); put("amount", money(v)); put("value", round(main(v))) }) } }
            putJsonArray("biggest") { list.sortedByDescending { it.amount }.take(5).forEach { add(row(it)) } }
            put("currency", cur)
        }.toString())
    }

    private suspend fun listPayments(a: JsonObject): ToolResult {
        val r = range(a.s("period"), data.today())
        val cat = a.s("category")?.let { c -> Category.entries.firstOrNull { it.name.equals(c, true) } }
        val merchant = a.s("merchant")?.lowercase()
        val limit = (a["limit"]?.jsonPrimitive?.longOrNull?.toInt() ?: 20).coerceIn(1, 40)
        val list = data.purchases().filter { !it.date.isBefore(r.from) && !it.date.isAfter(r.to) }
            .filter { cat == null || it.category == cat }
            .filter { merchant == null || it.merchant.lowercase().contains(merchant) }
            .sortedWith(compareByDescending<Purchase> { it.date }.thenByDescending { it.time })
        return ToolResult(buildJsonObject {
            put("period", r.label); put("count", list.size)
            putJsonArray("payments") { list.take(limit).forEach { add(row(it)) } }
            if (list.size > limit) put("more", list.size - limit)
        }.toString())
    }

    private suspend fun compare(a: JsonObject): ToolResult {
        val today = data.today()
        val e = a.s("earlier")?.let { runCatching { YearMonth.parse(it) }.getOrNull() } ?: YearMonth.from(today).minusMonths(1)
        val l = a.s("later")?.let { runCatching { YearMonth.parse(it) }.getOrNull() } ?: YearMonth.from(today)
        val c = Compare.months(data.purchases(), minOf(e, l), maxOf(e, l), today)
        return ToolResult(buildJsonObject {
            put("earlier", c.earlier.toString()); put("later", c.later.toString())
            put("earlier_total", money(c.earlierTotal)); put("later_total", money(c.laterTotal))
            c.percent?.let { put("change_percent", it) }
            if (c.sameDaysOnly) put("note", "${c.later} is still going, so only its first ${today.dayOfMonth} days are compared with the same days of ${c.earlier}")
            putJsonArray("by_category") {
                c.byCategory.forEach { x ->
                    add(buildJsonObject {
                        put("category", x.category.name); put("earlier", money(x.before)); put("later", money(x.now))
                        put("earlier_value", round(main(x.before))); put("later_value", round(main(x.now)))
                    })
                }
            }
        }.toString())
    }

    private suspend fun budgets(): ToolResult {
        val today = data.today()
        val month = YearMonth.from(today)
        val use = budgetUse(summarize(data.purchases(), month), data.budgets())
        val daysLeft = month.lengthOfMonth() - today.dayOfMonth
        return ToolResult(buildJsonObject {
            put("month", month.toString()); put("days_left", daysLeft)
            putJsonArray("budgets") {
                use.forEach { b ->
                    add(buildJsonObject {
                        put("category", b.category.name); put("limit", money(b.limit)); put("spent", money(b.spent))
                        put("left", money(b.limit - b.spent)); put("used_percent", (b.fraction * 100).toInt())
                        // Spending at this rate, where the month would end.
                        put("on_track_for", money(b.spent / today.dayOfMonth * month.lengthOfMonth()))
                    })
                }
            }
            if (use.isEmpty()) put("note", "No budgets are set yet")
        }.toString())
    }

    private suspend fun subscriptions(): ToolResult {
        val today = data.today()
        val all = data.purchases()
        val subs = data.subscriptions().filter { it.active }
        return ToolResult(buildJsonObject {
            putJsonArray("subscriptions") {
                subs.forEach { s ->
                    val paid = all.filter { com.chanuka.tally.domain.merchantKey(it.merchant) == com.chanuka.tally.domain.merchantKey(s.name) }.sortedBy { it.date }
                    val first = paid.firstOrNull()?.date
                    val change = if (paid.size >= 2) paid.last().amount - paid[paid.size - 2].amount else 0.0
                    add(buildJsonObject {
                        put("name", s.name); put("category", s.category.name); put("cycle", s.cycle)
                        put("per_month", money(s.monthlyAmount)); put("per_year", money(s.monthlyAmount * 12))
                        put("next_renewal", s.nextRenewal.toString())
                        put("times_paid", paid.size)
                        first?.let { put("paying_since", it.toString()); put("months_paying", ChronoUnit.MONTHS.between(it, today)) }
                        if (kotlin.math.abs(change) >= 0.5) put("last_price_change", money(change))
                        if (s.autoDetected) put("found_by_tally", true)
                        val same = subs.count { it.category == s.category } - 1
                        if (same > 0) put("other_subscriptions_in_same_category", same)
                    })
                }
            }
            put("total_per_month", money(subs.sumOf { it.monthlyAmount }))
            put("total_per_year", money(subs.sumOf { it.monthlyAmount } * 12))
            val found = SubscriptionFinder.find(all, today).filter { f -> subs.none { com.chanuka.tally.domain.merchantKey(it.name) == com.chanuka.tally.domain.merchantKey(f.merchant) } }
            if (found.isNotEmpty()) putJsonArray("repeating_payments_not_listed") {
                found.forEach { f -> add(buildJsonObject { put("merchant", f.merchant); put("amount", money(f.amount)); put("cycle", f.cycle); put("last_paid", f.lastPaid.toString()) }) }
            }
        }.toString())
    }

    private suspend fun accounts(): ToolResult {
      val list = data.accounts()
      return ToolResult(buildJsonObject {
        putJsonArray("accounts") {
            list.forEach { (acc, bal) ->
                add(buildJsonObject {
                    put("name", acc.name); put("kind", acc.kind.name)
                    put("balance", "${acc.currency} ${String.format(Locale.US, "%,.2f", bal)}")
                    if (acc.currency != cur) put("balance_in_main", money(bal * data.qarPer(acc.currency)))
                })
            }
        }
      }.toString())
    }

    private suspend fun goal(): ToolResult {
        val g = data.goal() ?: return ToolResult("""{"note":"No savings goal is set yet"}""")
        val p = Savings.progress(g, data.purchases(), data.incomes(), ratesMap(), data.today())
        return ToolResult(buildJsonObject {
            put("name", g.name); put("target", money(g.target)); put("by", g.by.toString()); put("started", g.start.toString())
            put("saved_so_far", money(p.saved)); put("should_have_by_now", money(p.expected))
            put("on_pace", p.onPace); put("needed_per_month", money(p.perMonthNeeded)); put("months_left", p.monthsLeft)
            if (p.noIncome) put("note", "No income is set up in Accounts, so savings can't be worked out properly. Suggest adding the salary there.")
        }.toString())
    }

    private fun ratesMap(): Map<String, Double> = com.chanuka.tally.domain.Currency.supported.associateWith { data.qarPer(it) }

    private fun chart(a: JsonObject): ToolResult {
        val labels = a["labels"]?.let { runCatching { it.jsonArray.map { e -> e.jsonPrimitive.content.take(18) } }.getOrNull() }.orEmpty()
        val values = a["values"]?.let { runCatching { it.jsonArray.map { e -> e.jsonPrimitive.doubleOrNull ?: 0.0 } }.getOrNull() }.orEmpty()
        val n = minOf(labels.size, values.size, 12)
        if (n == 0) return err("labels and values must have the same number of items")
        val kind = when (a.s("kind")?.lowercase()) { "donut", "pie" -> ChartSpec.Kind.Donut; "line" -> ChartSpec.Kind.Line; else -> ChartSpec.Kind.Bar }
        val spec = ChartSpec(a.s("title")?.take(40) ?: "Spending", kind, labels.take(n), values.take(n).map { if (it.isFinite() && it >= 0) it else 0.0 }, cur)
        return ToolResult("""{"shown":true}""", chart = spec)
    }

    // ---------- Changes: each waits for the user's OK ----------

    private fun category(a: JsonObject, key: String = "category"): Category? = a.s(key)?.let { c -> Category.entries.firstOrNull { it.name.equals(c, true) || it.label.equals(c, true) } }
    private fun date(a: JsonObject, key: String): LocalDate? = a.s(key)?.let { runCatching { LocalDate.parse(it.take(10)) }.getOrNull() }
    private fun code(s: String?): String? = s?.let { com.chanuka.tally.domain.Currency.normalize(it) ?: it.trim().uppercase().takeIf { c -> c.matches(Regex("[A-Z]{3}")) } }
    private fun fmt(amount: Double, currency: String) = currency + " " + String.format(Locale.US, "%,.2f", amount)
    private fun day(d: LocalDate) = "${d.dayOfMonth} ${d.month.name.lowercase().replaceFirstChar { it.uppercase() }.take(3)} ${d.year}"

    private suspend fun payment(a: JsonObject): Purchase? {
        val id = a["id"]?.jsonPrimitive?.let { it.longOrNull ?: it.contentOrNull?.toLongOrNull() } ?: return null
        return data.purchases().firstOrNull { it.id == id }
    }

    private suspend fun addPayment(a: JsonObject): ToolResult {
        val merchant = a.s("merchant")?.trim()?.take(40)?.ifBlank { null } ?: return err("merchant is needed")
        val amount = a.d("amount")?.takeIf { it > 0 && it < 10_000_000 } ?: return err("amount must be more than 0")
        val currency = code(a.s("currency")) ?: cur
        val cat = category(a) ?: Category.Other
        val date = date(a, "date") ?: data.today()
        if (date.isAfter(data.today().plusDays(1))) return err("the date can't be in the future")
        val note = a.s("note")?.take(140)
        return ToolResult(
            """{"status":"waiting for the user to confirm"}""",
            proposal = Proposal(
                "Add this payment?",
                listOf("Merchant" to merchant, "Amount" to fmt(amount, currency), "Category" to cat.label, "Date" to day(date)) +
                    listOfNotNull(note?.let { "Note" to it }),
                danger = false,
            ) { data.addPayment(merchant, amount, currency, cat, date, note); "Added ${fmt(amount, currency)} at $merchant" },
        )
    }

    private suspend fun editPayment(a: JsonObject): ToolResult {
        val p = payment(a) ?: return err("No payment has that id. Call list_payments to find it.")
        val merchant = a.s("merchant")?.trim()?.take(40)?.ifBlank { null } ?: p.merchant
        val amount = a.d("amount")?.takeIf { it > 0 } ?: p.originalAmount
        val currency = code(a.s("currency")) ?: p.currency
        val cat = category(a) ?: p.category
        val date = date(a, "date") ?: p.date
        val lines = buildList {
            add("Payment" to "${p.merchant}, ${fmt(p.originalAmount, p.currency)}, ${day(p.date)}")
            if (merchant != p.merchant) add("New name" to merchant)
            if (amount != p.originalAmount || currency != p.currency) add("New amount" to fmt(amount, currency))
            if (cat != p.category) add("New category" to cat.label)
            if (date != p.date) add("New date" to day(date))
        }
        if (lines.size == 1) return err("Nothing would change")
        return ToolResult("""{"status":"waiting for the user to confirm"}""", proposal = Proposal("Change this payment?", lines, danger = false) {
            data.updatePayment(p, merchant, amount, currency, cat, date); "Changed the ${p.merchant} payment"
        })
    }

    private suspend fun deletePayment(a: JsonObject): ToolResult {
        val p = payment(a) ?: return err("No payment has that id. Call list_payments to find it.")
        return ToolResult("""{"status":"waiting for the user to confirm"}""", proposal = Proposal(
            "Delete this payment?",
            listOf("Merchant" to p.merchant, "Amount" to fmt(p.originalAmount, p.currency), "Date" to day(p.date)),
            danger = true,
        ) { data.deletePayment(p); "Deleted the ${p.merchant} payment" })
    }

    private suspend fun splitPayment(a: JsonObject): ToolResult {
        val p = payment(a) ?: return err("No payment has that id. Call list_payments to find it.")
        val parts = a["parts"]?.let { runCatching { it.jsonArray }.getOrNull() }.orEmpty().mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            val c = category(o) ?: return@mapNotNull null
            val v = o.d("amount")?.takeIf { it > 0 } ?: return@mapNotNull null
            c to v
        }
        if (parts.size < 2) return err("A split needs at least two parts")
        val sum = parts.sumOf { it.second }
        if (kotlin.math.abs(sum - p.originalAmount) > 0.01) return err("The parts add up to ${fmt(sum, p.currency)}, but the payment is ${fmt(p.originalAmount, p.currency)}")
        return ToolResult("""{"status":"waiting for the user to confirm"}""", proposal = Proposal(
            "Split this payment?",
            listOf("Payment" to "${p.merchant}, ${fmt(p.originalAmount, p.currency)}") + parts.map { (c, v) -> c.label to fmt(v, p.currency) },
            danger = false,
        ) { data.splitPayment(p, parts); "Split the ${p.merchant} payment into ${parts.size} parts" })
    }

    private suspend fun setBudget(a: JsonObject): ToolResult {
        val c = category(a) ?: return err("category is needed")
        val limit = a.d("monthly_limit") ?: return err("monthly_limit is needed")
        val now = data.budgets()[c]
        if (limit <= 0) {
            if (now == null) return err("${c.label} has no budget")
            return ToolResult("""{"status":"waiting for the user to confirm"}""", proposal = Proposal(
                "Remove the ${c.label} budget?", listOf("Budget now" to money(now)), danger = true,
            ) { data.setBudget(c, null); "Removed the ${c.label} budget" })
        }
        val qar = limit * data.qarPer(cur)
        return ToolResult("""{"status":"waiting for the user to confirm"}""", proposal = Proposal(
            "Set the ${c.label} budget?",
            listOfNotNull(now?.let { "Now" to money(it) }, "New budget" to "${fmt(limit, cur)} a month"),
            danger = false,
        ) { data.setBudget(c, qar); "Set the ${c.label} budget to ${fmt(limit, cur)} a month" })
    }

    private suspend fun setGoal(a: JsonObject): ToolResult {
        val target = a.d("target") ?: return err("target is needed")
        val today = data.today()
        if (target <= 0) {
            val g = data.goal() ?: return err("There is no savings goal")
            return ToolResult("""{"status":"waiting for the user to confirm"}""", proposal = Proposal(
                "Remove your savings goal?", listOf("Goal" to "${g.name}, ${money(g.target)}"), danger = true,
            ) { data.setGoal(null); "Removed the savings goal" })
        }
        val by = date(a, "by")?.takeIf { it.isAfter(today) } ?: today.plusMonths(12)
        val name = a.s("name")?.trim()?.take(40)?.ifBlank { null } ?: "Savings"
        val already = (a.d("already_saved") ?: 0.0).coerceAtLeast(0.0)
        val rate = data.qarPer(cur)
        val goal = SavingsGoal(name, target * rate, today, by, already * rate)
        val months = ChronoUnit.MONTHS.between(YearMonth.from(today), YearMonth.from(by)).coerceAtLeast(1)
        return ToolResult("""{"status":"waiting for the user to confirm"}""", proposal = Proposal(
            "Set this savings goal?",
            listOfNotNull("Goal" to name, "Amount" to fmt(target, cur), "By" to day(by),
                already.takeIf { it > 0 }?.let { "Saved already" to fmt(it, cur) },
                "About" to "${fmt((target - already).coerceAtLeast(0.0) / months, cur)} a month"),
            danger = false,
        ) { data.setGoal(goal); "Set the goal: $name, ${fmt(target, cur)} by ${day(by)}" })
    }

    private fun setCurrency(a: JsonObject): ToolResult {
        val c = code(a.s("currency")) ?: return err("currency must be a three-letter code")
        if (c == cur) return err("Amounts are already shown in $c")
        return ToolResult("""{"status":"waiting for the user to confirm"}""", proposal = Proposal(
            "Show all amounts in $c?", listOf("Now" to cur, "New" to c), danger = false,
        ) { data.setMainCurrency(c); "All amounts now show in $c" })
    }

    private fun JsonObject.s(k: String): String? = (this[k] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() && it != "null" }
    private fun JsonObject.d(k: String): Double? = (this[k] as? JsonPrimitive)?.let { it.doubleOrNull ?: it.contentOrNull?.replace(",", "")?.toDoubleOrNull() }

    companion object {
        /** Tools that change something: they always wait for the user's OK. */
        val changes = setOf("add_payment", "edit_payment", "delete_payment", "split_payment", "set_budget", "set_savings_goal", "set_main_currency")
    }
}
