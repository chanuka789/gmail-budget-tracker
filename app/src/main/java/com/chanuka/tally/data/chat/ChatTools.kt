package com.chanuka.tally.data.chat

import com.chanuka.tally.domain.Book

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
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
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
    /** The side this chat is about: personal or company. */
    val book: Book get() = Book.Personal
    /** What the company side is called. */
    val companyName: String get() = "Company"
    fun today(): LocalDate
    /** The currency every amount is shown in. */
    val mainCurrency: String
    /** How many QAR one unit of [currency] is worth. */
    fun qarPer(currency: String): Double

    /** Spending of this chat's side. */
    suspend fun purchases(): List<Purchase>
    /** Spending of either side, for "both" questions. */
    suspend fun purchasesOf(b: Book): List<Purchase> = if (b == book) purchases() else emptyList()
    /** Money received and transfers of this side. */
    suspend fun moves(): List<Purchase> = emptyList()
    suspend fun bills(): List<com.chanuka.tally.domain.Bill> = emptyList()
    suspend fun budgets(): Map<Category, Double>
    suspend fun subscriptions(): List<Subscription>
    suspend fun accounts(): List<Pair<Account, Double>>
    suspend fun incomes(): List<Income>
    suspend fun goal(): SavingsGoal?
    /** Fixed deposits (personal side only). */
    suspend fun deposits(): List<com.chanuka.tally.domain.Deposit> = emptyList()
    suspend fun addDeposit(d: com.chanuka.tally.domain.Deposit) {}
    /** How much to save each month on this side, in QAR. */
    suspend fun monthlyGoal(): Double? = null
    suspend fun setMonthlyGoal(qar: Double?) {}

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
    suspend fun moveToBook(p: Purchase, company: Boolean, always: Boolean) {}
    suspend fun setNote(p: Purchase, note: String?) {}
    suspend fun addCategory(label: String): Category? = null
    suspend fun renameCategory(c: Category, label: String): Boolean = false
    suspend fun removeCategory(c: Category) {}
    /** Moves every payment from a merchant to a category, now and later. Returns how many moved. */
    suspend fun moveMerchant(merchant: String, to: Category): Int = 0
    suspend fun addBill(b: com.chanuka.tally.domain.Bill) {}
}

/** Which payments a number in an answer stands for, so tapping it shows them. */
data class PayFilter(
    val from: LocalDate, val to: LocalDate, val book: Book,
    val category: Category? = null, val merchant: String? = null, val ids: List<Long>? = null,
) {
    fun matches(p: Purchase): Boolean =
        if (ids != null) p.id in ids
        else !p.date.isBefore(from) && !p.date.isAfter(to) && p.book == book && !p.isWithdrawal &&
            (category == null || p.category == category) &&
            (merchant == null || com.chanuka.tally.domain.merchantKey(p.merchant) == com.chanuka.tally.domain.merchantKey(merchant))
}

/** An amount as it's written in an answer, and the payments behind it. */
data class AmountLink(val text: String, val filter: PayFilter)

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
    private val links = mutableListOf<AmountLink>()
    /** Amounts written by reading tools since the last call, each with the payments behind it. */
    fun takeLinks(): List<AmountLink> = links.toList().also { links.clear() }
    private fun link(qar: Double, f: PayFilter): String = money(qar).also { t -> if (qar > 0 && links.none { it.text == t }) links += AmountLink(t, f) }
    private val categories get() = Category.entries.map { it.label }

    // ---------- Definitions sent to DeepSeek ----------

    /** Built each time, so categories you add are offered to DeepSeek right away. */
    val definitions: JsonArray get() = buildJsonArray {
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
        val side = buildJsonObject {
            put("type", "string"); putJsonArray("enum") { listOf("personal", "company", "both").forEach { add(JsonPrimitive(it)) } }
            put("description", "Whose money: this chat's side by default; both only when the user asks about personal and company together")
        }

        tool("get_overview", "Total spending, spending by category and the biggest payments for a period.",
            buildJsonObject { put("period", period); put("side", side) })
        tool("list_payments", "Payments with their ids, newest first. Filter by period, category or merchant.",
            buildJsonObject {
                put("period", period); put("category", cat()); put("merchant", str("Part of the merchant's name"))
                put("limit", int("At most 40")); put("side", side)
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
        tool("can_i_afford", "Checks whether a purchase fits this month: budget left, spending pace and money in accounts. Use it for \"can I afford\" questions.",
            buildJsonObject { put("amount", num("Price in the main currency")); put("category", cat()); put("what", str("What it is, like a phone")) }, listOf("amount"))
        tool("get_money_in", "Money received (salary and other) and transfers between your own accounts, like CBQ to Sri Lanka, with the rate got.",
            buildJsonObject { put("period", period) })
        tool("get_top_places", "The shops and services where the most money went, with visits.",
            buildJsonObject { put("period", period); put("limit", int("At most 15")) })
        tool("get_year_summary", "The whole year: total, each month, categories, top places and the biggest payment.",
            buildJsonObject { put("year", int("Like 2026")) })
        tool("get_bills", "Bills with their due days and amounts.")
        tool("add_bill", "Adds a bill to be reminded about before it's due. The user confirms first.",
            buildJsonObject {
                put("name", str("Like Rent or Electricity")); put("amount", num("Amount")); put("currency", str("Three-letter code"))
                put("due", str("Next due day, YYYY-MM-DD"))
                put("repeat", buildJsonObject { put("type", "string"); putJsonArray("enum") { listOf("Monthly", "Yearly", "Once").forEach { add(JsonPrimitive(it)) } } })
                put("remind_days_before", int("Days before, default 3"))
            }, listOf("name", "amount", "due"))
        tool("move_to_company", "Moves payments to the company side, or back to personal. Give ids from list_payments. With always_for_merchant, future payments from the same merchant go there too. The user confirms first.",
            buildJsonObject {
                put("ids", buildJsonObject { put("type", "array"); putJsonObject("items") { put("type", "integer") } })
                put("to", buildJsonObject { put("type", "string"); putJsonArray("enum") { add(JsonPrimitive("company")); add(JsonPrimitive("personal")) } })
                put("always_for_merchant", buildJsonObject { put("type", "boolean") })
            }, listOf("ids", "to"))
        tool("set_note", "Writes a note on a payment, or removes it with an empty note. The user confirms first.",
            buildJsonObject { put("id", int("Payment id")); put("note", str("The note")) }, listOf("id", "note"))
        tool("add_category", "Creates a new spending category. The user confirms first.",
            buildJsonObject { put("name", str("Like Gifts or Gym")) }, listOf("name"))
        tool("rename_category", "Renames one of the user's own categories. The user confirms first.",
            buildJsonObject { put("category", cat()); put("new_name", str("New name")) }, listOf("category", "new_name"))
        tool("remove_category", "Removes one of the user's own categories; its payments move to Other. The user confirms first.",
            buildJsonObject { put("category", cat()) }, listOf("category"))
        tool("move_merchant_to_category", "Moves every payment from a merchant to a category, now and in future. The user confirms first.",
            buildJsonObject { put("merchant", str("Merchant name as in list_payments")); put("category", cat()) }, listOf("merchant", "category"))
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
        tool("get_fixed_deposits", "The user's fixed deposits: bank, amount, rate, start, maturity, what they pay at maturity and the account the money came from.")
        tool("add_fixed_deposit", "Adds a fixed deposit under Accounts (never as a payment), from the user's words or a screenshot of the deposit. " +
            "Before calling it, ask which of the user's accounts the money came from, so Tally takes it off that balance, or whether it was " +
            "already gone from their balances (an older deposit: from_account \"none\"), unless the user already said. The user confirms first.",
            buildJsonObject {
                put("bank", str("The bank or finance company, like Dialog Finance PLC")); put("amount", num("The amount deposited"))
                put("currency", str("ISO code like LKR or QAR")); put("rate_percent", num("Interest rate, % a year"))
                put("start", str("YYYY-MM-DD")); put("maturity", str("YYYY-MM-DD; or give months"))
                put("months", int("Term in months, when no maturity date is given"))
                put("interest", buildJsonObject { put("type", "string"); putJsonArray("enum") { listOf("at_maturity", "monthly", "compound").forEach { add(JsonPrimitive(it)) } } })
                put("from_account", str("Name of the account the money came from, exactly as get_accounts gives it, or none"))
            }, listOf("bank", "amount", "currency", "rate_percent", "start", "from_account"))
        tool("get_monthly_saving_goal", "How much the user wants to save each month and how this month is going: money in, spent, saved so far and on pace.")
        tool("set_monthly_saving_goal", "Sets how much to save every month, or removes it with 0. The user confirms first.",
            buildJsonObject { put("amount", num("Each month, in the main currency")) }, listOf("amount"))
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
                "get_fixed_deposits" -> depositsList()
                "add_fixed_deposit" -> addDeposit(a)
                "get_monthly_saving_goal" -> monthly()
                "set_monthly_saving_goal" -> setMonthly(a)
                "set_main_currency" -> setCurrency(a)
                "can_i_afford" -> afford(a)
                "get_money_in" -> moneyIn(a)
                "get_top_places" -> topPlaces(a)
                "get_year_summary" -> yearSummary(a)
                "get_bills" -> billsList()
                "add_bill" -> addBill(a)
                "move_to_company" -> moveToCompany(a)
                "set_note" -> setNote(a)
                "add_category" -> addCategory(a)
                "rename_category" -> renameCategory(a)
                "remove_category" -> removeCategory(a)
                "move_merchant_to_category" -> moveMerchant(a)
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

    /** Spending of the side asked for: this chat's own by default. */
    private suspend fun sideList(a: JsonObject): Pair<List<Purchase>, List<Book>> = when (a.s("side")?.lowercase()) {
        "both" -> (data.purchasesOf(Book.Personal) + data.purchasesOf(Book.Company)) to Book.entries
        "company" -> data.purchasesOf(Book.Company) to listOf(Book.Company)
        "personal" -> data.purchasesOf(Book.Personal) to listOf(Book.Personal)
        else -> data.purchases() to listOf(data.book)
    }
    private fun sideName(b: Book) = if (b == Book.Company) data.companyName else "Personal"

    private fun spends(all: List<Purchase>, r: Range) = all.filter { !it.isWithdrawal && !it.date.isBefore(r.from) && !it.date.isAfter(r.to) }

    private fun row(p: Purchase) = buildJsonObject {
        put("id", p.id); put("date", p.date.toString()); put("merchant", p.merchant); put("category", p.category.label)
        put("amount", link(p.amount, PayFilter(p.date, p.date, p.book, ids = listOf(p.id))))
        if (p.company != (data.book == Book.Company)) put("side", sideName(p.book))
        p.note?.let { put("note", it) }
        if (p.currency != cur) put("charged", "${p.currency} ${String.format(Locale.US, "%,.2f", p.originalAmount)}")
        if (p.isWithdrawal) put("atm_withdrawal", true)
        if (p.needsCheck) put("needs_check", true)
    }

    private suspend fun overview(a: JsonObject): ToolResult {
        val r = range(a.s("period"), data.today())
        val (all, books) = sideList(a)
        val list = spends(all, r)
        val byCat = list.groupBy { it.category }.mapValues { (_, v) -> v.sumOf { it.amount } }.entries.sortedByDescending { it.value }
        val one = books.singleOrNull()
        return ToolResult(buildJsonObject {
            put("period", r.label); put("from", r.from.toString()); put("to", r.to.toString())
            put("side", books.joinToString(" and ") { sideName(it) })
            put("total", if (one != null) link(list.sumOf { it.amount }, PayFilter(r.from, r.to, one)) else money(list.sumOf { it.amount })); put("payments", list.size)
            if (books.size > 1) books.forEach { b -> put("total_" + b.name.lowercase(), link(list.filter { it.book == b }.sumOf { it.amount }, PayFilter(r.from, r.to, b))) }
            putJsonArray("by_category") { byCat.forEach { (c, v) -> add(buildJsonObject { put("category", c.label); put("amount", if (one != null) link(v, PayFilter(r.from, r.to, one, category = c)) else money(v)); put("value", round(main(v))) }) } }
            putJsonArray("biggest") { list.sortedByDescending { it.amount }.take(5).forEach { add(row(it)) } }
            put("currency", cur)
        }.toString())
    }

    private suspend fun listPayments(a: JsonObject): ToolResult {
        val r = range(a.s("period"), data.today())
        val cat = Category.find(a.s("category"))
        val merchant = a.s("merchant")?.lowercase()
        val limit = (a["limit"]?.jsonPrimitive?.longOrNull?.toInt() ?: 20).coerceIn(1, 40)
        val list = sideList(a).first.filter { !it.date.isBefore(r.from) && !it.date.isAfter(r.to) }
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
                        put("category", x.category.label)
                        put("earlier", link(x.before, PayFilter(c.earlier.atDay(1), c.earlier.atEndOfMonth(), data.book, category = x.category)))
                        put("later", link(x.now, PayFilter(c.later.atDay(1), c.later.atEndOfMonth(), data.book, category = x.category)))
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
                        put("category", b.category.label); put("limit", money(b.limit))
                        put("spent", link(b.spent, PayFilter(month.atDay(1), today, data.book, category = b.category)))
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
                        put("name", s.name); put("category", s.category.label); put("cycle", s.cycle)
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

    private fun category(a: JsonObject, key: String = "category"): Category? = Category.find(a.s(key))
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

    private suspend fun depositsList(): ToolResult {
        val list = data.deposits()
        if (list.isEmpty()) return ToolResult("""{"note":"No fixed deposits are saved yet"}""")
        val accounts = data.accounts().map { it.first }
        return ToolResult(buildJsonObject {
            putJsonArray("deposits") {
                list.forEach { d ->
                    add(buildJsonObject {
                        put("bank", d.bank); put("amount", fmt(d.principal, d.currency)); put("rate_percent", d.ratePercent)
                        put("start", d.start.toString()); put("maturity", d.maturity.toString())
                        put("at_maturity", fmt(com.chanuka.tally.domain.Money.atMaturity(d), d.currency))
                        put("money_came_from", accounts.firstOrNull { it.id == d.fromAccountId }?.name ?: "no account (it was already gone from the balances)")
                    })
                }
            }
        }.toString())
    }

    private suspend fun addDeposit(a: JsonObject): ToolResult {
        val bank = a.s("bank")?.trim()?.take(60) ?: return err("bank is needed")
        val amount = a.d("amount")?.takeIf { it > 0 } ?: return err("amount must be above 0")
        val currency = code(a.s("currency")) ?: return err("currency must be a three-letter code")
        val rate = a.d("rate_percent")?.takeIf { it in 0.0..100.0 } ?: return err("rate_percent must be between 0 and 100")
        val start = date(a, "start") ?: return err("start must be a date like 2026-04-07")
        val months = (a["months"] as? JsonPrimitive)?.intOrNull
        val maturity = date(a, "maturity") ?: months?.takeIf { it > 0 }?.let { start.plusMonths(it.toLong()) } ?: return err("give maturity or months")
        if (!maturity.isAfter(start)) return err("maturity must be after start")
        val type = when (a.s("interest")?.lowercase()) { "monthly" -> com.chanuka.tally.domain.InterestType.Monthly; "compound" -> com.chanuka.tally.domain.InterestType.Compound; else -> com.chanuka.tally.domain.InterestType.AtMaturity }
        val fromName = a.s("from_account") ?: return err("Ask the user which account the money came from, or none, then call again")
        val accounts = data.accounts().map { it.first }
        val from = if (fromName.equals("none", true) || fromName.startsWith("no", true)) null
            else accounts.firstOrNull { it.name.equals(fromName.trim(), true) } ?: accounts.firstOrNull { it.name.contains(fromName.trim(), true) }
            ?: return err("There is no account called $fromName. These are the accounts: ${accounts.joinToString { it.name }}, or none")
        val d = com.chanuka.tally.domain.Deposit(0, bank, currency, amount, rate, start, maturity, type, from?.id)
        return ToolResult("""{"status":"waiting for the user to confirm"}""", proposal = Proposal(
            "Add this fixed deposit?",
            listOf(
                "Bank" to bank, "Amount" to fmt(amount, currency), "Rate" to "${String.format(Locale.US, "%.2f", rate)}% a year",
                "From" to day(start), "Matures" to day(maturity),
                "At maturity" to "about ${fmt(com.chanuka.tally.domain.Money.atMaturity(d), currency)}",
                "Money from" to (from?.name ?: "No account (already gone from your balances)"),
            ),
            danger = false,
        ) { data.addDeposit(d); "Added the fixed deposit at $bank under Accounts" + (from?.let { ", taken off ${it.name}" } ?: "") })
    }

    private suspend fun monthly(): ToolResult {
        val target = data.monthlyGoal() ?: return ToolResult("""{"note":"No monthly saving goal is set yet"}""")
        val m = com.chanuka.tally.domain.Savings.month(target, data.purchases(), data.moves(), data.incomes(), ratesMap(), data.today())
        return ToolResult(buildJsonObject {
            put("each_month", money(target)); put("money_in_this_month", money(m.moneyIn)); put("spent_this_month", money(m.spent))
            put("saved_so_far", money(m.saved)); put("should_have_by_now", money(m.expected)); put("on_pace", m.onPace)
            put("reached", m.reached); put("days_left", m.daysLeft); put("can_still_spend", money(m.canSpend))
            if (data.incomes().isEmpty()) put("note", "No income is set up in Accounts, so money in may be missing. Suggest adding the salary there.")
        }.toString())
    }

    private suspend fun setMonthly(a: JsonObject): ToolResult {
        val amount = a.d("amount") ?: return err("amount is needed")
        if (amount <= 0) {
            val now = data.monthlyGoal() ?: return err("There is no monthly saving goal")
            return ToolResult("""{"status":"waiting for the user to confirm"}""", proposal = Proposal(
                "Remove your monthly saving goal?", listOf("Each month" to money(now)), danger = true,
            ) { data.setMonthlyGoal(null); "Removed the monthly saving goal" })
        }
        return ToolResult("""{"status":"waiting for the user to confirm"}""", proposal = Proposal(
            "Save this much each month?", listOf("Each month" to fmt(amount, cur)), danger = false,
        ) { data.setMonthlyGoal(amount * data.qarPer(cur)); "Set the monthly saving goal to ${fmt(amount, cur)}" })
    }

    private fun setCurrency(a: JsonObject): ToolResult {
        val c = code(a.s("currency")) ?: return err("currency must be a three-letter code")
        if (c == cur) return err("Amounts are already shown in $c")
        return ToolResult("""{"status":"waiting for the user to confirm"}""", proposal = Proposal(
            "Show all amounts in $c?", listOf("Now" to cur, "New" to c), danger = false,
        ) { data.setMainCurrency(c); "All amounts now show in $c" })
    }

    // ---------- New in 1.4: affording, money in, places, year, bills, sides, notes, categories ----------

    private suspend fun afford(a: JsonObject): ToolResult {
        val amount = a.d("amount")?.takeIf { it > 0 } ?: return err("amount must be more than 0")
        val c = category(a)
        val today = data.today()
        val qar = amount * data.qarPer(cur)
        val x = com.chanuka.tally.domain.Insights.afford(data.purchases(), data.budgets(), qar, c, today)
        val balances = data.accounts()
        return ToolResult(buildJsonObject {
            a.s("what")?.let { put("what", it) }
            put("price", fmt(amount, cur)); c?.let { put("category", it.label) }
            put("spent_this_month", money(x.spentThisMonth)); put("on_pace_for_month", money(x.onPaceFor)); put("days_left", x.daysLeft)
            x.budgetLimit?.let { put(if (c != null) "category_budget" else "all_budgets", money(it)) }
            x.budgetLeft?.let { put("budget_left_now", money(it)) }
            x.fits?.let { put("fits_budget_at_this_pace", it) } ?: put("note", "No budget is set for this, so only the spending pace and balances can be compared")
            put("money_in_accounts", money(balances.sumOf { (acc, bal) -> bal * data.qarPer(acc.currency) }))
        }.toString())
    }

    private suspend fun moneyIn(a: JsonObject): ToolResult {
        val r = range(a.s("period") ?: "last_30_days", data.today())
        val list = data.moves().filter { !it.date.isBefore(r.from) && !it.date.isAfter(r.to) }
        val transfers = list.filter { it.transferId != null }.groupBy { it.transferId }
        return ToolResult(buildJsonObject {
            put("period", r.label)
            putJsonArray("received") {
                list.filter { it.kind == com.chanuka.tally.domain.MoveKind.In && it.transferId == null }.forEach { p ->
                    add(buildJsonObject {
                        put("date", p.date.toString()); put("from", p.merchant); put("amount", fmt(p.originalAmount, p.currency))
                        if (p.incomeId != null) put("is_salary_set_up_in_accounts", true)
                        if (p.needsCheck) put("waiting_for_user_to_say_what_it_is", true)
                    })
                }
            }
            putJsonArray("transfers_between_own_accounts") {
                transfers.values.forEach { pair ->
                    val out = pair.firstOrNull { it.kind == com.chanuka.tally.domain.MoveKind.Out } ?: return@forEach
                    val inn = pair.firstOrNull { it.kind == com.chanuka.tally.domain.MoveKind.In }
                    add(buildJsonObject {
                        put("sent", "${fmt(out.originalAmount, out.currency)} on ${out.date}"); put("name", out.merchant)
                        inn?.let { put("arrived", "${fmt(it.originalAmount, it.currency)} on ${it.date}"); put("rate", "1 ${out.currency} = ${String.format(Locale.US, "%.2f", it.originalAmount / out.originalAmount)} ${it.currency}") }
                    })
                }
            }
            val lonely = list.filter { it.kind == com.chanuka.tally.domain.MoveKind.Out && it.transferId == null }
            if (lonely.isNotEmpty()) putJsonArray("sent_without_arrival_found") { lonely.forEach { add(buildJsonObject { put("date", it.date.toString()); put("amount", fmt(it.originalAmount, it.currency)) }) } }
        }.toString())
    }

    private suspend fun topPlaces(a: JsonObject): ToolResult {
        val r = range(a.s("period") ?: "this_year", data.today())
        val limit = (a["limit"]?.jsonPrimitive?.longOrNull?.toInt() ?: 8).coerceIn(1, 15)
        val places = com.chanuka.tally.domain.Insights.places(data.purchases(), r.from, r.to).take(limit)
        return ToolResult(buildJsonObject {
            put("period", r.label)
            putJsonArray("places") {
                places.forEach { pl ->
                    add(buildJsonObject {
                        put("name", pl.name); put("spent", link(pl.total, PayFilter(r.from, r.to, data.book, merchant = pl.name)))
                        put("value", round(main(pl.total))); put("visits", pl.visits); put("last", pl.last.toString()); put("category", pl.category.label)
                    })
                }
            }
        }.toString())
    }

    private suspend fun yearSummary(a: JsonObject): ToolResult {
        val year = a["year"]?.jsonPrimitive?.longOrNull?.toInt() ?: data.today().year
        val y = com.chanuka.tally.domain.Insights.year(data.purchases(), year, data.today())
        return ToolResult(buildJsonObject {
            put("year", year); put("total", link(y.total, PayFilter(LocalDate.of(year, 1, 1), LocalDate.of(year, 12, 31), data.book)))
            put("payments", y.payments); put("average_per_month", money(y.perMonth))
            if (y.lastYearTotal > 0) put("last_year_total", money(y.lastYearTotal))
            putJsonArray("months") { y.byMonth.forEach { (m, v) -> add(buildJsonObject { put("month", m.toString()); put("amount", link(v, PayFilter(m.atDay(1), m.atEndOfMonth(), data.book))); put("value", round(main(v))) }) } }
            putJsonArray("by_category") { y.byCategory.forEach { c -> add(buildJsonObject { put("category", c.category.label); put("amount", money(c.amount)) }) } }
            putJsonArray("top_places") { y.topPlaces.forEach { pl -> add(buildJsonObject { put("name", pl.name); put("spent", money(pl.total)); put("visits", pl.visits) }) } }
            y.biggest?.let { put("biggest", row(it)) }
        }.toString())
    }

    private suspend fun billsList(): ToolResult {
      val bills = data.bills().sortedBy { it.due }
      return ToolResult(buildJsonObject {
        putJsonArray("bills") {
            bills.forEach { b ->
                add(buildJsonObject { put("name", b.name); put("amount", fmt(b.amount, b.currency)); put("due", b.due.toString()); put("repeat", b.repeat); put("remind_days_before", b.remindDaysBefore) })
            }
        }
        if (bills.isEmpty()) put("note", "No bills are set up yet")
      }.toString())
    }

    private fun addBill(a: JsonObject): ToolResult {
        val name = a.s("name")?.trim()?.take(40) ?: return err("name is needed")
        val amount = a.d("amount")?.takeIf { it > 0 } ?: return err("amount must be more than 0")
        val currency = code(a.s("currency")) ?: cur
        val due = date(a, "due") ?: return err("due must be a date like 2026-12-31")
        val repeat = a.s("repeat")?.takeIf { it in setOf("Monthly", "Yearly", "Once") } ?: "Monthly"
        val days = (a["remind_days_before"]?.jsonPrimitive?.longOrNull?.toInt() ?: 3).coerceIn(0, 30)
        return ToolResult("""{"status":"waiting for the user to confirm"}""", proposal = Proposal(
            "Add this bill?",
            listOf("Bill" to name, "Amount" to fmt(amount, currency), "Due" to day(due), "Repeats" to repeat, "Reminder" to "$days days before"),
            danger = false,
        ) { data.addBill(com.chanuka.tally.domain.Bill(0, name, amount, currency, due, repeat, days)); "Added the $name bill" })
    }

    private suspend fun moveToCompany(a: JsonObject): ToolResult {
        val ids = a["ids"]?.let { runCatching { it.jsonArray.mapNotNull { e -> e.jsonPrimitive.longOrNull } }.getOrNull() }.orEmpty()
        val toCompany = a.s("to")?.lowercase() != "personal"
        val always = (a["always_for_merchant"] as? JsonPrimitive)?.booleanOrNull == true
        val all = data.purchasesOf(Book.Personal) + data.purchasesOf(Book.Company)
        val list = all.filter { it.id in ids && it.company != toCompany }
        if (list.isEmpty()) return err("No payments with those ids need moving. Call list_payments with side both to find them.")
        val target = if (toCompany) data.companyName else "Personal"
        return ToolResult("""{"status":"waiting for the user to confirm"}""", proposal = Proposal(
            "Move ${if (list.size == 1) "this payment" else "${list.size} payments"} to $target?",
            list.take(5).map { it.merchant to "${fmt(it.originalAmount, it.currency)}, ${day(it.date)}" } +
                listOfNotNull(if (list.size > 5) "And" to "${list.size - 5} more" else null, if (always) "From now on" to "Future payments from the same ${if (list.size == 1) "merchant" else "merchants"} go to $target too" else null),
            danger = false,
        ) { list.forEach { data.moveToBook(it, toCompany, always) }; "Moved ${list.size} to $target" })
    }

    private suspend fun setNote(a: JsonObject): ToolResult {
        val id = a["id"]?.jsonPrimitive?.let { it.longOrNull ?: it.contentOrNull?.toLongOrNull() } ?: return err("id is needed")
        val p = (data.purchasesOf(Book.Personal) + data.purchasesOf(Book.Company)).firstOrNull { it.id == id } ?: return err("No payment has that id. Call list_payments to find it.")
        val note = a.s("note")?.trim()?.take(300)
        return ToolResult("""{"status":"waiting for the user to confirm"}""", proposal = Proposal(
            if (note == null) "Remove the note?" else "Add this note?",
            listOf("Payment" to "${p.merchant}, ${fmt(p.originalAmount, p.currency)}, ${day(p.date)}") + listOfNotNull(note?.let { "Note" to it }),
            danger = false,
        ) { data.setNote(p, note); if (note == null) "Removed the note" else "Saved the note" })
    }

    private fun addCategory(a: JsonObject): ToolResult {
        val name = a.s("name")?.trim()?.take(24)?.ifBlank { null } ?: return err("name is needed")
        if (Category.find(name) != null) return err("There is already a category called $name")
        return ToolResult("""{"status":"waiting for the user to confirm"}""", proposal = Proposal(
            "Add a $name category?", listOf("New category" to name), danger = false,
        ) { data.addCategory(name)?.let { "Added the ${it.label} category" } ?: throw IllegalStateException("couldn't add it") })
    }

    private fun renameCategory(a: JsonObject): ToolResult {
        val c = category(a) ?: return err("category is needed")
        if (!c.custom) return err("${c.label} is built in and can't be renamed")
        val name = a.s("new_name")?.trim()?.take(24)?.ifBlank { null } ?: return err("new_name is needed")
        return ToolResult("""{"status":"waiting for the user to confirm"}""", proposal = Proposal(
            "Rename ${c.label}?", listOf("Now" to c.label, "New name" to name), danger = false,
        ) { if (data.renameCategory(c, name)) "Renamed it to $name" else throw IllegalStateException("couldn't rename it") })
    }

    private fun removeCategory(a: JsonObject): ToolResult {
        val c = category(a) ?: return err("category is needed")
        if (!c.custom) return err("${c.label} is built in and can't be removed")
        return ToolResult("""{"status":"waiting for the user to confirm"}""", proposal = Proposal(
            "Remove the ${c.label} category?", listOf("Its payments" to "Move to Other"), danger = true,
        ) { data.removeCategory(c); "Removed ${c.label}" })
    }

    private suspend fun moveMerchant(a: JsonObject): ToolResult {
        val merchant = a.s("merchant")?.trim() ?: return err("merchant is needed")
        val c = category(a) ?: return err("category is needed")
        val n = data.purchases().count { com.chanuka.tally.domain.merchantKey(it.merchant) == com.chanuka.tally.domain.merchantKey(merchant) }
        if (n == 0) return err("No payments from $merchant. Call list_payments to check the name.")
        return ToolResult("""{"status":"waiting for the user to confirm"}""", proposal = Proposal(
            "Move $merchant to ${c.label}?", listOf("Payments" to "$n now, and every new one"), danger = false,
        ) { data.moveMerchant(merchant, c); "Moved $merchant to ${c.label}" })
    }

    private fun JsonObject.s(k: String): String? = (this[k] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() && it != "null" }
    private fun JsonObject.d(k: String): Double? = (this[k] as? JsonPrimitive)?.let { it.doubleOrNull ?: it.contentOrNull?.replace(",", "")?.toDoubleOrNull() }

    companion object {
        /** Tools that change something: they always wait for the user's OK. */
        val changes = setOf(
            "add_payment", "edit_payment", "delete_payment", "split_payment", "set_budget", "set_savings_goal", "set_main_currency",
            "add_bill", "move_to_company", "set_note", "add_category", "rename_category", "remove_category", "move_merchant_to_category",
        )
    }
}
