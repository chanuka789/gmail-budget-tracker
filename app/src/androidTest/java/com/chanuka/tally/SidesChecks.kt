package com.chanuka.tally

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.chanuka.tally.data.TallyRepository
import com.chanuka.tally.data.db.PurchaseEntity
import com.chanuka.tally.data.db.TallyDatabase
import com.chanuka.tally.domain.Book
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

/**
 * New in 1.4 on the emulator: Personal and Company, money received and transfers, notes, bills,
 * the year and places pages, the Home tab, and the chat above the keyboard. Made-up data only.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class SidesChecks {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val repo get() = TallyRepository.get(context)
    private val today = LocalDate.now()

    @Before fun setUp(): Unit = runBlocking {
        androidx.test.uiautomator.UiDevice.getInstance(InstrumentationRegistry.getInstrumentation()).apply {
            executeShellCommand("locksettings clear --old 1111")
            executeShellCommand("input keyevent KEYCODE_WAKEUP")
            executeShellCommand("wm dismiss-keyguard")
        }
        repo.prefsStore.update { it.copy(lock = false, mainCurrency = "QAR") }
        com.chanuka.tally.domain.Display.set("QAR", emptyMap())
        repo.setBook(Book.Personal)
        repo.setCompanyInfo("Acme Trading", "QAR", "")
        TallyDatabase.get(context).purchases().insertAll(listOf(
            row("p1", "Talabat", "Food", 45.0),
            row("c1", "AWS", "Subscriptions", 300.0, company = true),
        ))
        Unit
    }

    @After fun clean() {
        repo.setBook(Book.Personal)
        repo.setCompanyInfo("", "QAR", "")
        TallyDatabase.get(context).clearAllTables()
    }

    private fun row(key: String, merchant: String, cat: String, amount: Double, company: Boolean = false, kind: String = "spend",
                    currency: String = "QAR", day: LocalDate = today, needsCheck: Boolean = false) = PurchaseEntity(
        sourceKey = "test:$key", merchant = merchant, category = cat, amount = amount, currency = currency,
        amountQar = if (currency == "LKR") amount * 0.0121 else amount,
        epochDay = day.toEpochDay(), minuteOfDay = 600, sources = "Email", sender = "Test", summary = "", cardLast4 = null,
        isWithdrawal = false, needsCheck = needsCheck, company = company, kind = kind,
    )

    private fun waitFor(m: SemanticsMatcher, ms: Long = 15_000) {
        try { rule.waitUntil(ms) { rule.onAllNodes(m, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() } }
        catch (e: androidx.compose.ui.test.ComposeTimeoutException) { throw AssertionError("Never saw ${m.description}. Screen: ${screenText()}", e) }
    }
    /** What the screen shows, so a failed wait says where it got stuck. */
    private fun screenText(): String = runCatching {
        rule.onAllNodes(androidx.compose.ui.test.isRoot(), useUnmergedTree = true).fetchSemanticsNodes().flatMap { root ->
            val out = mutableListOf<String>()
            fun walk(n: androidx.compose.ui.semantics.SemanticsNode) {
                n.config.getOrElseNullable(androidx.compose.ui.semantics.SemanticsProperties.Text) { null }?.forEach { out += it.text }
                n.config.getOrElseNullable(androidx.compose.ui.semantics.SemanticsProperties.ContentDescription) { null }?.forEach { out += "[$it]" }
                n.children.forEach { walk(it) }
            }
            walk(root); out
        }.distinct().take(80).joinToString(" | ")
    }.getOrDefault("?")

    private fun gone(m: SemanticsMatcher, ms: Long = 15_000) =
        rule.waitUntil(ms) { rule.onAllNodes(m, useUnmergedTree = true).fetchSemanticsNodes().isEmpty() }
    private fun tap(m: SemanticsMatcher) {
        waitFor(m)
        // Through its click action, as a row just scrolled into view can sit under the floating dock.
        rule.onAllNodes(m and hasClickAction()).onFirst().apply { runCatching { performScrollTo() } }
            .performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        rule.waitForIdle()
    }
    private fun tab(label: String) {
        waitFor(hasText(label))
        rule.onAllNodes(hasText(label) and hasClickAction()).onLast().performClick()
        rule.waitForIdle()
    }
    private fun scrollTo(m: SemanticsMatcher) {
        waitFor(androidx.compose.ui.test.hasScrollToIndexAction())
        rule.onAllNodes(androidx.compose.ui.test.hasScrollToIndexAction()).onFirst().performScrollToNode(m)
        rule.waitForIdle()
    }

    @Test fun tappingCompanyShowsOnlyCompanyMoneyEverywhere() {
        tab("Home")
        waitFor(hasText("QAR 45", substring = true), 20_000)
        tap(hasContentDescription("Company"))
        rule.waitUntil(10_000) { repo.book.value == Book.Company }
        waitFor(hasText("QAR 300", substring = true))
        tab("Activity")
        waitFor(hasText("AWS"))
        gone(hasText("Talabat"))
        // The pill in Activity's title flips back to Personal.
        tap(hasContentDescription("Showing Acme Trading. Tap to change."))
        rule.waitUntil(10_000) { repo.book.value == Book.Personal }
        waitFor(hasText("Talabat"))
        gone(hasText("AWS"))
    }

    @Test fun slidingTheSwitchChangesSide() {
        tab("Home")
        waitFor(hasContentDescription("Company"))
        rule.onAllNodes(hasContentDescription("Personal")).onFirst().performTouchInput { swipeRight(startX = centerX, endX = centerX + width * 1.2f) }
        rule.waitUntil(10_000) { repo.book.value == Book.Company }
        rule.onAllNodes(hasContentDescription("Company")).onFirst().performTouchInput { swipeLeft(startX = centerX, endX = centerX - width * 1.2f) }
        rule.waitUntil(10_000) { repo.book.value == Book.Personal }
    }

    @Test fun homeTabAlwaysGoesHome() {
        tab("Home")
        waitFor(hasText("Total spent"), 20_000)
        scrollTo(hasText("Latest payments"))
        tap(hasText("See all"))
        waitFor(hasText("Activity"))
        tab("Subs")
        tab("Activity")
        tab("Home")
        waitFor(hasText("Total spent") or hasText("Latest payments"))
        tab("Settings")
        tab("Home")
        // Home comes back where you left it, so either end of it counts.
        waitFor(hasText("Total spent") or hasText("Latest payments"))
    }

    @Test fun noteAndMoveToCompanyFromAPayment() {
        tab("Activity")
        tap(hasText("Talabat"))
        waitFor(hasText("Payment details"))
        rule.onAllNodes(hasContentDescription("Note on this payment")).onFirst().apply { runCatching { performScrollTo() } }.performTextInput("Lunch with the team")
        tap(hasText("Save"))
        rule.waitUntil(10_000) { runBlocking { TallyDatabase.get(context).purchases().all().first { it.merchant == "Talabat" }.note } == "Lunch with the team" }
        tap(hasText("Move to Acme Trading"))
        waitFor(hasText("Move to Acme Trading?"))
        // The sheet's button is the newest one with that name.
        rule.onAllNodes(hasText("Move to Acme Trading") and hasClickAction()).onLast().performClick()
        rule.waitUntil(10_000) { runBlocking { TallyDatabase.get(context).purchases().all().first { it.merchant == "Talabat" }.company } }
    }

    @Test fun moneyToCheckIsAnsweredOnAccounts(): Unit = runBlocking {
        TallyDatabase.get(context).purchases().insertAll(listOf(
            row("o1", "Transfer from CBQ", "Other", 2000.0, kind = "out", day = today.minusDays(8), needsCheck = true),
        ))
        tab("Home")
        tap(hasContentDescription("Accounts"))
        waitFor(hasText("To check"), 20_000)
        waitFor(hasText("Money sent"))
        tap(hasText("To my own account"))
        rule.waitUntil(10_000) { runBlocking { TallyDatabase.get(context).purchases().all().first { it.kind == "out" }.needsCheck.not() } }
        gone(hasText("To check"))
        // Sent money isn't spending: Home still shows only the 45.
        assertEquals(45.0, repo.spendsOf(Book.Personal).sumOf { it.amount }, 0.01)
    }

    @Test fun billsAreAddedAndListed() {
        tab("Home")
        tap(hasContentDescription("Accounts"))
        scrollTo(hasText("Add a bill"))
        tap(hasText("Add a bill"))
        rule.onAllNodes(hasContentDescription("Name")).onFirst().performTextInput("Rent")
        rule.onAllNodes(hasContentDescription("Amount")).onFirst().performTextInput("4500")
        tap(hasText("Save"))
        rule.waitUntil(10_000) { runBlocking { TallyDatabase.get(context).money().bills().any { it.name == "Rent" } } }
        scrollTo(hasText("Rent"))
        waitFor(hasText("Rent"))
    }

    @Test fun yearAndPlacesPagesOpen() {
        tab("Home")
        waitFor(hasText("Total spent"), 20_000)
        scrollTo(hasText("Your year"))
        tap(hasText("Your year"))
        waitFor(hasText("Month by month"))
        tap(hasContentDescription("Back"))
        scrollTo(hasText("Top places"))
        tap(hasText("Top places"))
        waitFor(hasText("Where your money goes"))
        waitFor(hasText("Talabat"))
    }

    @Test fun chatBoxStaysAboveTheKeyboard() {
        tab("Chat")
        waitFor(hasContentDescription("Message"))
        rule.onAllNodes(hasContentDescription("Message")).onFirst().performClick()
        // Wait for the keyboard, then check the box you type in is fully above it.
        val view = rule.activity.window.decorView
        rule.waitUntil(10_000) {
            androidx.core.view.ViewCompat.getRootWindowInsets(view)?.isVisible(androidx.core.view.WindowInsetsCompat.Type.ime()) == true
        }
        rule.waitForIdle()
        Thread.sleep(800)
        val ime = androidx.core.view.ViewCompat.getRootWindowInsets(view)!!.getInsets(androidx.core.view.WindowInsetsCompat.Type.ime()).bottom
        val box = rule.onAllNodes(hasContentDescription("Message")).onFirst().fetchSemanticsNode().boundsInWindow
        assertTrue("box bottom ${box.bottom}, keyboard top ${view.height - ime}", box.bottom <= view.height - ime + 1)
    }
}
