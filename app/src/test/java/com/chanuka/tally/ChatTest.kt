package com.chanuka.tally

import com.chanuka.tally.data.ai.ChatTurn
import com.chanuka.tally.data.ai.DeepSeekApi
import com.chanuka.tally.data.ai.ToolChatApi
import com.chanuka.tally.data.chat.ChartSpec
import com.chanuka.tally.data.chat.ChatData
import com.chanuka.tally.data.chat.ChatEngine
import com.chanuka.tally.data.chat.ChatItem
import com.chanuka.tally.domain.Account
import com.chanuka.tally.domain.AccountKind
import com.chanuka.tally.domain.Category
import com.chanuka.tally.domain.Income
import com.chanuka.tally.domain.Purchase
import com.chanuka.tally.domain.SavingsGoal
import com.chanuka.tally.domain.Subscription
import com.chanuka.tally.domain.chat.ChatText
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** The chat end to end, with DeepSeek's answers played back in its real format. */
class ChatTest {
    private val today = LocalDate.of(2026, 12, 18)

    companion object {
        fun anyData(): ChatData = FakeData(LocalDate.of(2026, 12, 18))
    }

    class FakeData(val today: LocalDate) : ChatData {
        val list = mutableListOf(
            Purchase(1, "Talabat", Category.Food, 45.0, LocalDate.of(2026, 12, 15)),
            Purchase(2, "Carrefour", Category.Groceries, 230.5, LocalDate.of(2026, 12, 10)),
            Purchase(3, "Uber", Category.Transport, 34.0, LocalDate.of(2026, 12, 2)),
            Purchase(4, "Talabat", Category.Food, 60.0, LocalDate.of(2026, 11, 14)),
            Purchase(5, "Netflix", Category.Subscriptions, 39.0, LocalDate.of(2026, 11, 5)),
            Purchase(6, "Netflix", Category.Subscriptions, 39.0, LocalDate.of(2026, 12, 5)),
            Purchase(7, "Amazon", Category.Shopping, 120.0, LocalDate.of(2026, 12, 12), currency = "USD", originalAmount = 32.97),
        )
        val budgets = mutableMapOf(Category.Food to 200.0)
        var goalNow: SavingsGoal? = null
        override var mainCurrency = "QAR"
        var checked = 0
        override fun today() = today
        override fun qarPer(currency: String) = when (currency) { "USD" -> 3.64; "LKR" -> 0.0121; else -> 1.0 }
        override suspend fun purchases() = list.toList()
        override suspend fun budgets() = budgets.toMap()
        override suspend fun subscriptions() = listOf(Subscription("Netflix", Category.Subscriptions, 39.0, LocalDate.of(2027, 1, 5), autoDetected = true))
        override suspend fun accounts() = listOf(Account(1, "CBQ", AccountKind.Bank, "QAR", 5000.0, LocalDate.of(2026, 1, 1)) to 4200.0)
        override suspend fun incomes() = listOf(Income(1, "Salary", 12000.0, "QAR", 25, 1, LocalDate.of(2026, 1, 1)))
        override suspend fun goal() = goalNow
        override suspend fun addPayment(merchant: String, amount: Double, currency: String, category: Category, date: LocalDate, note: String?) {
            list += Purchase(100, merchant, category, amount * qarPer(currency), date, currency = currency, originalAmount = amount)
        }
        override suspend fun updatePayment(p: Purchase, merchant: String, amount: Double, currency: String, category: Category, date: LocalDate) {
            list.replaceAll { if (it.id == p.id) it.copy(merchant = merchant, amount = amount * qarPer(currency), originalAmount = amount, currency = currency, category = category, date = date) else it }
        }
        override suspend fun deletePayment(p: Purchase) { list.removeAll { it.id == p.id } }
        override suspend fun splitPayment(p: Purchase, parts: List<Pair<Category, Double>>) {
            list.removeAll { it.id == p.id }
            parts.forEachIndexed { i, (c, v) -> list += Purchase(200L + i, p.merchant, c, v, p.date) }
        }
        override suspend fun setBudget(category: Category, limitQar: Double?) { if (limitQar == null) budgets.remove(category) else budgets[category] = limitQar }
        override suspend fun setGoal(goal: SavingsGoal?) { goalNow = goal }
        override suspend fun setMainCurrency(code: String) { mainCurrency = code }
        override suspend fun checkEmail(): String { checked++; return "Checked 12 new emails and added 2 payments" }
        override suspend fun scanOlder(from: LocalDate, to: LocalDate) = "Started reading emails from $from to $to"
    }

    /** Plays back DeepSeek's answers, and keeps what Tally sent. */
    private class Script(vararg replies: String) : ToolChatApi {
        val queue = ArrayDeque(replies.toList())
        val sent = mutableListOf<JsonArray>()
        override suspend fun turn(messages: JsonArray, tools: JsonArray): ChatTurn {
            sent += messages
            val raw = queue.removeFirst()
            if (raw == "FAIL") throw java.io.IOException("DeepSeek is busy right now, even after a few tries. Try again in a minute.")
            val body = Json.parseToJsonElement(raw).jsonObject
            return DeepSeekApi.readTurn(DeepSeekApi.firstMessage(body))
        }
    }

    private fun words(text: String) = """{"choices":[{"index":0,"message":{"role":"assistant","content":${Json.encodeToString(kotlinx.serialization.json.JsonPrimitive.serializer(), kotlinx.serialization.json.JsonPrimitive(text))}},"finish_reason":"stop"}]}"""
    private fun calls(vararg c: Pair<String, String>) = """{"choices":[{"index":0,"message":{"role":"assistant","content":"","tool_calls":[${
        c.mapIndexed { i, (name, args) -> """{"index":$i,"id":"call_$i","type":"function","function":{"name":"$name","arguments":${Json.encodeToString(kotlinx.serialization.json.JsonPrimitive.serializer(), kotlinx.serialization.json.JsonPrimitive(args))}}}""" }.joinToString(",")
    }]},"finish_reason":"tool_calls"}]}"""

    private fun lastToolResult(s: Script) = s.sent.last().last().jsonObject["content"]!!.jsonPrimitive.content

    @Test fun answersFromRealNumbersWithAChart() = runTest {
        val data = FakeData(today)
        val s = Script(
            calls("get_overview" to """{"period":"this_month"}"""),
            calls("show_chart" to """{"title":"December","kind":"bar","labels":["Groceries","Shopping"],"values":[230.5,120]}"""),
            words("You spent **QAR 468.50** this month. Groceries was the biggest part."),
        )
        val chat = ChatEngine({ s }, data)
        chat.send("How much did I spend this month?")
        val overview = Json.parseToJsonElement(s.sent[1].last().jsonObject["content"]!!.jsonPrimitive.content).jsonObject
        // Every payment this month except the earlier months: 45 + 230.5 + 34 + 39 + 120.
        assertEquals("QAR 468.50", overview["total"]!!.jsonPrimitive.content)
        val items = chat.items.value
        assertTrue(items[0] is ChatItem.You)
        val chart = items.filterIsInstance<ChatItem.Chart>().single().spec
        assertEquals(ChartSpec.Kind.Bar, chart.kind)
        assertEquals(listOf("Groceries", "Shopping"), chart.labels)
        assertEquals("QAR", chart.currency)
        assertEquals("You spent **QAR 468.50** this month. Groceries was the biggest part.", items.filterIsInstance<ChatItem.Answer>().single().text)
        assertFalse(chat.busy.value)
    }

    @Test fun nothingChangesUntilTheUserSaysYes() = runTest {
        val data = FakeData(today)
        val s = Script(
            calls("add_payment" to """{"merchant":"Snoonu","amount":27.5,"currency":"QAR","category":"Food","date":"2026-12-18"}"""),
            words("Added **QAR 27.50** at Snoonu."),
        )
        val chat = ChatEngine({ s }, data)
        val job = async { chat.send("Add 27.5 at Snoonu for food") }
        while (chat.items.value.none { it is ChatItem.Confirm }) delay(1)
        val card = chat.items.value.filterIsInstance<ChatItem.Confirm>().single()
        assertEquals("Add this payment?", card.title)
        assertEquals("QAR 27.50", card.lines.first { it.first == "Amount" }.second)
        assertEquals(7, data.list.size)
        chat.answer(card.id, yes = true)
        job.await()
        assertEquals(8, data.list.size)
        assertEquals(ChatItem.Confirm.State.Done, chat.items.value.filterIsInstance<ChatItem.Confirm>().single().state)
        assertTrue(lastToolResult(s).contains("done"))
    }

    @Test fun sayingNoLeavesEverythingAsItWas() = runTest {
        val data = FakeData(today)
        val s = Script(
            calls("delete_payment" to """{"id":3}"""),
            words("Okay, I left the Uber payment as it was."),
        )
        val chat = ChatEngine({ s }, data)
        val job = async { chat.send("Delete the Uber ride") }
        while (chat.items.value.none { it is ChatItem.Confirm }) delay(1)
        val card = chat.items.value.filterIsInstance<ChatItem.Confirm>().single()
        assertTrue(card.danger)
        chat.answer(card.id, yes = false)
        job.await()
        assertEquals(7, data.list.size)
        assertTrue(lastToolResult(s).contains("nothing was changed"))
        assertEquals(ChatItem.Confirm.State.Cancelled, chat.items.value.filterIsInstance<ChatItem.Confirm>().single().state)
    }

    @Test fun splitsAPaymentOnlyWhenThePartsAddUp() = runTest {
        val data = FakeData(today)
        val s = Script(
            calls("split_payment" to """{"id":2,"parts":[{"category":"Groceries","amount":200},{"category":"Shopping","amount":20}]}"""),
            calls("split_payment" to """{"id":2,"parts":[{"category":"Groceries","amount":200},{"category":"Shopping","amount":30.5}]}"""),
            words("Split it."),
        )
        val chat = ChatEngine({ s }, data)
        val job = async { chat.send("Split Carrefour: 30.5 was shopping") }
        while (chat.items.value.none { it is ChatItem.Confirm }) delay(1)
        // The first try didn't add up and was refused before any card showed.
        assertTrue(s.sent[1].last().jsonObject["content"]!!.jsonPrimitive.content.contains("add up to QAR 220.00"))
        chat.answer(chat.items.value.filterIsInstance<ChatItem.Confirm>().single().id, true)
        job.await()
        assertEquals(listOf(Category.Groceries, Category.Shopping), data.list.filter { it.merchant == "Carrefour" }.map { it.category })
    }

    @Test fun checksGmailWhenAsked() = runTest {
        val data = FakeData(today)
        val s = Script(calls("check_email_now" to "{}"), words("I found 2 new payments in your Gmail."))
        val chat = ChatEngine({ s }, data)
        chat.send("Check my email")
        assertEquals(1, data.checked)
        assertTrue(chat.items.value.any { it is ChatItem.Note && it.text == "Checked your Gmail" })
    }

    @Test fun comparesMonthsAndBudgetsAndGoals() = runTest {
        val data = FakeData(today)
        val s = Script(
            calls("compare_months" to """{"earlier":"2026-11","later":"2026-12"}""", "get_budgets" to "{}", "get_savings_goal" to "{}"),
            words("Done."),
        )
        ChatEngine({ s }, data).send("How am I doing?")
        val results = s.sent[1].takeLast(3).map { Json.parseToJsonElement(it.jsonObject["content"]!!.jsonPrimitive.content).jsonObject }
        // December so far (to the 18th) against 1 to 18 November.
        assertEquals("QAR 99.00", results[0]["earlier_total"]!!.jsonPrimitive.content)
        assertTrue(results[0]["note"]!!.jsonPrimitive.content.contains("first 18 days"))
        val food = results[1]["budgets"]!!.jsonArray.single().jsonObject
        assertEquals("QAR 275.50", food["spent"]!!.jsonPrimitive.content)
        assertEquals(137, food["used_percent"]!!.jsonPrimitive.content.toInt())
        assertEquals("No savings goal is set yet", results[2]["note"]!!.jsonPrimitive.content)
    }

    @Test fun showsEverythingInTheChosenCurrency() = runTest {
        val data = FakeData(today).apply { mainCurrency = "USD" }
        val s = Script(calls("get_overview" to """{"period":"2026-11"}"""), words("ok"))
        ChatEngine({ s }, data).send("November?")
        val o = Json.parseToJsonElement(lastToolResult(s).ifEmpty { s.sent[1].last().jsonObject["content"]!!.jsonPrimitive.content }).jsonObject
        assertEquals("USD 27.20", o["total"]!!.jsonPrimitive.content) // (60 + 39) / 3.64
    }

    @Test fun receiptPicturesGoInOnceAndAreThenDropped() = runTest {
        val data = FakeData(today)
        val s = Script(
            calls("add_payment" to """{"merchant":"Lulu","amount":88,"currency":"QAR","category":"Groceries","date":"2026-12-17"}"""),
            words("Added."),
            words("Anything else?"),
        )
        val chat = ChatEngine({ s }, data)
        val job = async { chat.send("", jpegs = listOf(byteArrayOf(1, 2, 3)), files = listOf("receipt.jpg")) }
        while (chat.items.value.none { it is ChatItem.Confirm }) delay(1)
        val firstUser = s.sent[0][1].jsonObject["content"]!!
        assertTrue(firstUser is JsonArray)
        chat.answer(chat.items.value.filterIsInstance<ChatItem.Confirm>().single().id, true)
        job.await()
        chat.send("Thanks")
        // The picture isn't sent again with later questions.
        assertFalse(s.sent.last().any { it.jsonObject["content"] is JsonArray })
        assertEquals(listOf("receipt.jpg"), chat.items.value.filterIsInstance<ChatItem.You>().first().files)
    }

    @Test fun aProblemCanBeTriedAgain() = runTest {
        val data = FakeData(today)
        val s = Script("FAIL", words("Here you go."))
        val chat = ChatEngine({ s }, data)
        chat.send("Hi")
        val problem = chat.items.value.filterIsInstance<ChatItem.Problem>().single()
        assertTrue(problem.canRetry)
        assertTrue(problem.text.startsWith("DeepSeek is busy"))
        chat.retry()
        assertTrue(chat.items.value.none { it is ChatItem.Problem })
        assertEquals("Here you go.", chat.items.value.filterIsInstance<ChatItem.Answer>().single().text)
        // The question was asked once, not twice.
        assertEquals(1, s.sent.last().count { it.jsonObject["role"]!!.jsonPrimitive.content == "user" })
    }

    @Test fun withoutAKeyTheChatSaysWhatToDo() = runTest {
        val chat = ChatEngine({ null }, FakeData(today))
        chat.send("Hi")
        assertEquals("Add your DeepSeek key in Settings to use the chat.", chat.items.value.filterIsInstance<ChatItem.Problem>().single().text)
    }

    @Test fun answersShowCleanTextOnly() {
        val blocks = ChatText.parse("""
            ## This month
            You spent **QAR 468.50**, which is `fine`.

            | Category | Amount |
            |---|---|
            | Food | QAR 45.00 |
            - Groceries: **QAR 230.50**
            1. Cut [takeaways](https://x.example)

            ```json
            {"total": 1}
            ```
        """.trimIndent())
        val plain = ChatText.plainText(blocks.let { """
            ## This month
            You spent **QAR 468.50**, which is `fine`.
        """.trimIndent() })
        assertFalse(plain.contains("#") || plain.contains("*") || plain.contains("`"))
        assertTrue(blocks[0] is ChatText.Block.Para && (blocks[0] as ChatText.Block.Para).spans.single().bold)
        val p = blocks[1] as ChatText.Block.Para
        assertEquals(listOf("You spent ", "QAR 468.50", ", which is fine."), p.spans.map { it.text })
        assertTrue(p.spans[1].bold)
        val all = ChatText.plainText(blocks.joinToString("\n") { "" }.let { "" }) + blocks.joinToString("|") { b ->
            when (b) { is ChatText.Block.Para -> b.spans.joinToString("") { it.text }; is ChatText.Block.Bullet -> b.spans.joinToString("") { it.text } }
        }
        assertFalse(all.contains("{\"total\""))
        assertFalse(all.contains("https://"))
        assertTrue(all.contains("Food · QAR 45.00"))
        assertTrue(all.contains("Cut takeaways"))
        assertFalse(all.contains("---"))
    }
}
