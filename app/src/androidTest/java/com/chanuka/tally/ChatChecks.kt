package com.chanuka.tally

import android.graphics.BitmapFactory
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.chanuka.tally.data.TallyRepository
import com.chanuka.tally.data.ai.ChatTurn
import com.chanuka.tally.data.ai.DeepSeekApi
import com.chanuka.tally.data.ai.ToolChatApi
import com.chanuka.tally.data.db.PurchaseEntity
import com.chanuka.tally.data.db.TallyDatabase
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

/**
 * The chat on the emulator, end to end: quick asks, answers with charts, adding and deleting a
 * payment through the confirm card, and PDF receipts. DeepSeek's answers are played back in its
 * real format, so no key or internet is needed. Made-up data only.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class ChatChecks {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val repo get() = TallyRepository.get(context)

    /** Answers like DeepSeek would: asks Tally for data first, then writes the answer. */
    private class FakeDeepSeek : ToolChatApi {
        override suspend fun turn(messages: JsonArray, tools: JsonArray): ChatTurn {
            val last = messages.last().jsonObject
            val role = last["role"]!!.jsonPrimitive.content
            val ask = messages.last { it.jsonObject["role"]!!.jsonPrimitive.content == "user" }.jsonObject["content"]
                .let { (it as? JsonPrimitive)?.content ?: "receipt" }.lowercase()
            val reply = when {
                role == "user" && ask.contains("spend this month") -> calls("get_overview" to """{"period":"this_month"}""")
                role == "tool" && last["content"]!!.jsonPrimitive.content.contains("\"by_category\"") && messages.none { (it.jsonObject["content"] as? JsonPrimitive)?.content == """{"shown":true}""" } ->
                    calls("show_chart" to """{"title":"This month by category","kind":"donut","labels":["Groceries","Food"],"values":[230.5,45]}""")
                role == "tool" && ask.contains("spend this month") -> words("You spent **QAR 275.50** this month.\n\n- Groceries: **QAR 230.50**\n- Food: **QAR 45.00**")
                role == "user" && ask.contains("snoonu") -> calls("add_payment" to """{"merchant":"Snoonu","amount":27.5,"currency":"QAR","category":"Food"}""")
                role == "user" && ask.contains("delete") -> calls("list_payments" to """{"merchant":"Carrefour"}""")
                role == "tool" && ask.contains("delete") && last["content"]!!.jsonPrimitive.content.contains("\"payments\"") -> {
                    val id = Regex("\"id\":(\\d+)").find(last["content"]!!.jsonPrimitive.content)!!.groupValues[1]
                    calls("delete_payment" to """{"id":$id}""")
                }
                role == "tool" && last["content"]!!.jsonPrimitive.content.contains("said no") -> words("Okay, nothing changed.")
                role == "tool" -> words("Done.")
                else -> words("Hello.")
            }
            return DeepSeekApi.readTurn(DeepSeekApi.firstMessage(Json.parseToJsonElement(reply).jsonObject))
        }

        private fun q(s: String) = Json.encodeToString(JsonPrimitive.serializer(), JsonPrimitive(s))
        private fun words(t: String) = """{"choices":[{"index":0,"message":{"role":"assistant","content":${q(t)}},"finish_reason":"stop"}]}"""
        private fun calls(c: Pair<String, String>) = """{"choices":[{"index":0,"message":{"role":"assistant","content":"","tool_calls":[{"index":0,"id":"call_${c.first}_${System.nanoTime()}","type":"function","function":{"name":"${c.first}","arguments":${q(c.second)}}}]},"finish_reason":"tool_calls"}]}"""
    }

    @Before fun setUp(): Unit = runBlocking {
        androidx.test.uiautomator.UiDevice.getInstance(InstrumentationRegistry.getInstrumentation()).apply {
            executeShellCommand("locksettings clear --old 1111")
            executeShellCommand("input keyevent KEYCODE_WAKEUP")
            executeShellCommand("wm dismiss-keyguard")
        }
        repo.prefsStore.update { it.copy(lock = false, mainCurrency = "QAR") }
        com.chanuka.tally.domain.Display.set("QAR", emptyMap())
        repo.setBook(com.chanuka.tally.domain.Book.Personal)
        repo.chatApiForTests = FakeDeepSeek()
        repo.aiReadyForTests()
        repo.chat.clear()
        val today = LocalDate.now()
        TallyDatabase.get(context).purchases().insertAll(listOf(
            row("t1", "Carrefour", "Groceries", 230.5, today),
            row("t2", "Talabat", "Food", 45.0, today),
            row("t3", "Talabat", "Food", 80.0, today.minusMonths(1)),
        ))
        Unit
    }

    @After fun clean() {
        repo.chatApiForTests = null
        repo.chat.clear()
        repo.setGoal(null)
        runBlocking { repo.customCategories.value.forEach { repo.removeCategory(it) } }
        TallyDatabase.get(context).clearAllTables()
    }

    private fun row(key: String, merchant: String, cat: String, amount: Double, day: LocalDate) = PurchaseEntity(
        sourceKey = "test:$key", merchant = merchant, category = cat, amount = amount, currency = "QAR", amountQar = amount,
        epochDay = day.toEpochDay(), minuteOfDay = 600, sources = "Manual", sender = "Test", summary = "", cardLast4 = null,
        isWithdrawal = false, needsCheck = false,
    )

    private fun waitFor(m: SemanticsMatcher, ms: Long = 15_000) {
        try { rule.waitUntil(ms) { rule.onAllNodes(m, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() } }
        catch (e: androidx.compose.ui.test.ComposeTimeoutException) { throw AssertionError("Never saw ${m.description}. Screen: ${screenText()}", e) }
    }

    /** Which dock tab is marked as open, with the screen's text when it isn't the one expected. */
    private fun assertSelected(label: String) {
        val sel = androidx.compose.ui.test.SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.Selected, true)
        try { rule.waitUntil(5_000) { rule.onAllNodes(hasText(label) and sel).fetchSemanticsNodes().isNotEmpty() } }
        catch (e: androidx.compose.ui.test.ComposeTimeoutException) {
            val open = rule.onAllNodes(sel).fetchSemanticsNodes().flatMap { n -> n.config.getOrElseNullable(androidx.compose.ui.semantics.SemanticsProperties.Text) { null }.orEmpty().map { it.text } }
            throw AssertionError("Expected the $label tab, but the open tab is $open. Screen: ${screenText()}", e)
        }
    }

    private fun screenText(): String = runCatching {
        rule.onAllNodes(androidx.compose.ui.test.isRoot(), useUnmergedTree = true).fetchSemanticsNodes().flatMap { root ->
            val out = mutableListOf<String>()
            fun walk(n: androidx.compose.ui.semantics.SemanticsNode) {
                n.config.getOrElseNullable(androidx.compose.ui.semantics.SemanticsProperties.Text) { null }?.forEach { out += it.text }
                n.children.forEach { walk(it) }
            }
            walk(root); out
        }.distinct().take(60).joinToString(" | ")
    }.getOrDefault("?")

    private fun tap(m: SemanticsMatcher) {
        waitFor(m)
        // Buttons low in a pop-up can sit under the keyboard: scroll them into view first, as a person would.
        // The node's own click, not a touch: a row scrolled to the bottom edge sits under the floating dock, so a touch there
        // would press a dock tab instead.
        rule.onAllNodes(m and hasClickAction()).onFirst().apply { runCatching { performScrollTo() } }
            .performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        rule.waitForIdle()
    }

    private fun tab(label: String) {
        waitFor(hasText(label))
        // The tab's own click, not a touch at its centre: a snackbar or a closing sheet can sit over the dock for a moment.
        rule.onAllNodes(hasText(label) and hasClickAction()).onLast()
            .performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        rule.waitForIdle()
    }

    private fun send(text: String) {
        waitFor(hasContentDescription("Message"))
        rule.onAllNodes(hasContentDescription("Message")).onFirst().performTextInput(text)
        tap(hasContentDescription("Send"))
    }

    @Test fun quickAskAnswersWithCleanTextAndAChart() {
        tab("Chat")
        waitFor(hasText("What would you like to know?"))
        tap(hasText("This month's spending"))
        waitFor(hasText("You spent ", substring = true), 20_000)
        // The chart shows with its title, and its numbers are read out.
        waitFor(hasContentDescription("This month by category", substring = true))
        waitFor(hasText("Groceries", substring = true))
        // No markdown marks are left on screen.
        val texts = rule.onAllNodes(hasText("QAR 275.50", substring = true), useUnmergedTree = true).fetchSemanticsNodes()
        assertTrue(texts.isNotEmpty())
        assertTrue(rule.onAllNodes(hasText("**", substring = true), useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
    }

    @Test fun addingAPaymentWaitsForYes() {
        tab("Chat")
        send("Add 27.5 at Snoonu for food")
        waitFor(hasText("Add this payment?"), 20_000)
        waitFor(hasText("QAR 27.50"))
        assertFalse(runBlocking { TallyDatabase.get(context).purchases().all().any { it.merchant == "Snoonu" } })
        tap(hasText("Yes, do it"))
        waitFor(hasText("Added QAR 27.50 at Snoonu"), 20_000)
        val saved = runBlocking { TallyDatabase.get(context).purchases().all().first { it.merchant == "Snoonu" } }
        assertEquals(27.5, saved.amount, 0.001)
        assertEquals("Food", saved.category)
    }

    @Test fun sayingNoKeepsThePayment() {
        tab("Chat")
        send("Delete the Carrefour payment")
        waitFor(hasText("Delete this payment?"), 20_000)
        tap(hasText("No"))
        waitFor(hasText("Left as it was"), 20_000)
        waitFor(hasText("Okay, nothing changed."), 20_000)
        assertTrue(runBlocking { TallyDatabase.get(context).purchases().all().any { it.merchant == "Carrefour" } })
    }

    @Test fun pdfReceiptsTurnIntoPictures(): Unit = runBlocking {
        val doc = PdfDocument()
        val page = doc.startPage(PdfDocument.PageInfo.Builder(595, 842, 1).create())
        page.canvas.drawText("HostCo invoice 1042 - TOTAL QAR 88.00", 40f, 80f, Paint().apply { textSize = 18f })
        doc.finishPage(page)
        val bytes = java.io.ByteArrayOutputStream().also { doc.writeTo(it); doc.close() }.toByteArray()
        val pages = com.chanuka.tally.data.pdf.PdfPages.render(context, bytes)
        assertEquals(1, pages.size)
        val bmp = BitmapFactory.decodeByteArray(pages[0], 0, pages[0].size)
        // Drawn 1240 wide, then kept at most 1600 on its long side for DeepSeek: an A4 page ends up 1131 x 1600.
        assertEquals(1600, bmp.height)
        assertTrue(bmp.width in 1100..1240)
    }

    private fun scrollTo(m: SemanticsMatcher) {
        waitFor(androidx.compose.ui.test.hasScrollAction())
        rule.onAllNodes(androidx.compose.ui.test.hasScrollAction()).onFirst().performScrollToNode(m)
        rule.waitForIdle()
    }

    @Test fun homeShowsTheComparisonAndASavingsGoal() {
        tab("Home")
        waitFor(hasText("Total spent"), 20_000)
        scrollTo(hasText(" vs ", substring = true))
        waitFor(hasText(" vs ", substring = true))
        scrollTo(hasText("Pick an amount and a date", substring = true))
        // The goal card's own "Set up" is the last one on Home (Budgets has one too).
        rule.onAllNodes(hasText("Set up") and hasClickAction()).onLast().performClick()
        waitFor(hasContentDescription("What it's for"))
        rule.onAllNodes(hasContentDescription("Amount (QAR)")).onFirst().performTextInput("6000")
        tap(hasText("Save goal"))
        rule.waitUntil(10_000) { repo.goal.value != null }
        assertEquals(6000.0, repo.goal.value!!.target, 0.001)
        // Wait for the sheet to close, so the scroll happens on Home and not inside the sheet.
        rule.waitUntil(10_000) { rule.onAllNodes(hasText("Save goal"), useUnmergedTree = true).fetchSemanticsNodes().isEmpty() }
        scrollTo(hasText("of QAR 6,000", substring = true))
        waitFor(hasText("of QAR 6,000", substring = true))
    }

    @Test fun ownCategoriesCanBeAddedUsedAndRemoved() {
        tab("Settings")
        scrollTo(hasText("Categories"))
        tap(hasText("Categories"))
        tap(hasText("Add a category"))
        rule.onAllNodes(hasContentDescription("Name")).onFirst().performTextInput("Gym")
        tap(hasText("Add category"))
        waitFor(hasText("Gym"))
        assertTrue(repo.customCategories.value.any { it.label == "Gym" })
        // The chat offers it to DeepSeek too.
        assertTrue(com.chanuka.tally.data.chat.ChatTools(object : com.chanuka.tally.data.chat.ChatData {
            override fun today() = LocalDate.now(); override val mainCurrency = "QAR"; override fun qarPer(currency: String) = 1.0
            override suspend fun purchases() = emptyList<com.chanuka.tally.domain.Purchase>(); override suspend fun budgets() = emptyMap<com.chanuka.tally.domain.Category, Double>()
            override suspend fun subscriptions() = emptyList<com.chanuka.tally.domain.Subscription>(); override suspend fun accounts() = emptyList<Pair<com.chanuka.tally.domain.Account, Double>>()
            override suspend fun incomes() = emptyList<com.chanuka.tally.domain.Income>(); override suspend fun goal() = null
            override suspend fun addPayment(merchant: String, amount: Double, currency: String, category: com.chanuka.tally.domain.Category, date: LocalDate, note: String?) {}
            override suspend fun updatePayment(p: com.chanuka.tally.domain.Purchase, merchant: String, amount: Double, currency: String, category: com.chanuka.tally.domain.Category, date: LocalDate) {}
            override suspend fun deletePayment(p: com.chanuka.tally.domain.Purchase) {}
            override suspend fun splitPayment(p: com.chanuka.tally.domain.Purchase, parts: List<Pair<com.chanuka.tally.domain.Category, Double>>) {}
            override suspend fun setBudget(category: com.chanuka.tally.domain.Category, limitQar: Double?) {}
            override suspend fun setGoal(goal: com.chanuka.tally.domain.SavingsGoal?) {}
            override suspend fun setMainCurrency(code: String) {}
            override suspend fun checkEmail() = ""; override suspend fun scanOlder(from: LocalDate, to: LocalDate) = ""
        }).definitions.toString().contains("\"Gym\""))
        // Rename isn't needed here; remove it again, and its payments would move to Other.
        tap(hasContentDescription("Edit Gym"))
        tap(hasText("Remove category"))
        tap(hasText("Remove"))
        rule.waitUntil(10_000) { repo.customCategories.value.none { it.label == "Gym" } }
    }

    @Test fun amountsCanBeShownInAnotherCurrency() {
        tab("Settings")
        waitFor(hasText("Settings"))
        scrollTo(hasText("Show amounts in"))
        tap(hasText("Show amounts in"))
        tap(hasText("USD"))
        waitFor(hasText("Show amounts in"))
        assertSelected("Settings")
        tab("Home")
        assertSelected("Home")
        waitFor(hasText("USD", substring = true), 20_000)
    }
}
