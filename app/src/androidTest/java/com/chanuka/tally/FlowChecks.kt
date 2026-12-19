package com.chanuka.tally

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.chanuka.tally.data.db.TallyDatabase
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Uses Tally like a person would, on the emulator: adds and deletes a spend, saves a bank account,
 * adds and removes a subscription, and opens every sheet in Settings. Made-up data only.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class FlowChecks {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Before fun noLock() {
        androidx.test.uiautomator.UiDevice.getInstance(InstrumentationRegistry.getInstrumentation()).apply {
            executeShellCommand("locksettings clear --old 1111")
            executeShellCommand("input keyevent KEYCODE_WAKEUP")
            executeShellCommand("wm dismiss-keyguard")
        }
        com.chanuka.tally.data.TallyRepository.get(context).prefsStore.update { it.copy(lock = false) }
    }

    @After fun clean() { TallyDatabase.get(context).clearAllTables() }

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


    private fun waitGone(m: SemanticsMatcher, ms: Long = 15_000) =
        rule.waitUntil(ms) { rule.onAllNodes(m, useUnmergedTree = true).fetchSemanticsNodes().isEmpty() }

    private fun tap(m: SemanticsMatcher) {
        waitFor(m)
        // Press it through its click action: a row scrolled just into view can sit under the floating dock,
        // where a tap at its centre would land on a tab instead.
        rule.onAllNodes(m and hasClickAction()).onFirst().performScrollToIfNeeded()
            .performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        rule.waitForIdle()
    }

    private fun androidx.compose.ui.test.SemanticsNodeInteraction.performScrollToIfNeeded() = apply { runCatching { performScrollTo() } }

    private fun tapText(t: String) = tap(hasText(t))
    private fun tapIcon(d: String) = tap(hasContentDescription(d))

    private fun type(box: String, text: String) {
        waitFor(hasContentDescription(box))
        rule.onAllNodes(hasContentDescription(box)).onFirst().performScrollToIfNeeded().performTextInput(text)
    }

    private fun tab(label: String) {
        waitFor(hasText(label))
        // The dock's tab is the last node with this name on screen.
        rule.onAllNodes(hasText(label) and hasClickAction()).onLast().performClick()
        rule.waitForIdle()
    }

    @Test fun addSpendThenDelete() {
        tab("Activity")
        tapIcon("Add a cash spend")
        type("Amount", "12.50")
        tapText("Foods & groceries")
        type("Where (optional)", "Karak test")
        tap(hasText("Add QAR", substring = true))
        waitFor(hasText("Karak test"))

        tapText("Karak test")
        waitFor(hasText("Payment details"))
        tapText("Delete")
        waitFor(hasText("Delete this payment?"))
        rule.onAllNodesWithText("Delete").onLast().performClick()
        waitGone(hasText("Karak test"))
    }

    @Test fun bankAccountWithSpacedAmountSaves() {
        tapIcon("Accounts")
        tapIcon("Add a bank account")
        type("Name", "Test bank")
        type("Balance", "258. 67")
        tapText("Save")
        waitFor(hasText("Test bank"))
        waitFor(hasText("258.67", substring = true))
    }

    @Test fun subscriptionAddThenRemove() {
        tab("Subs")
        tapIcon("Add a subscription")
        type("Name", "Test stream")
        type("Price", "39")
        tapText("Save")
        waitFor(hasText("Test stream"))
        tapText("Test stream")
        tapText("Remove from Tally")
        waitGone(hasText("Test stream"))
    }

    @Test fun everySettingsSheetOpensAndCloses() {
        tab("Settings")
        for (row in listOf("DeepSeek key", "Scan older emails", "Budgets", "Currencies", "Google Drive backup", "What Tally learned", "Removed payments")) {
            rule.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasText(row))
            tapText(row)
            waitFor(hasContentDescription("Close"))
            rule.onAllNodes(hasContentDescription("Close") and hasClickAction()).onLast().performClick()
            waitGone(hasContentDescription("Close"))
        }
    }

    /** Test DeepSeek only reads its made-up emails: it never adds a payment. */
    @Test fun testDeepSeekSavesNothing() = kotlinx.coroutines.runBlocking {
        val repo = com.chanuka.tally.data.TallyRepository.get(context)
        val before = TallyDatabase.get(context).purchases().all().size
        var results = 0
        val fake = com.chanuka.tally.data.ai.ChatApi { _, _ ->
            """{"is_receipt": true, "merchant": "Carrefour", "amount": 245.75, "currency": "QAR", "category": "Groceries", "is_subscription": false, "is_atm_withdrawal": false, "card_last4": "", "domain": ""}"""
        }
        repo.testDeepSeek(fake) { results++ }
        org.junit.Assert.assertEquals(com.chanuka.tally.domain.ai.SampleReceipts.all.size, results)
        org.junit.Assert.assertEquals(before, TallyDatabase.get(context).purchases().all().size)
    }

    @Test fun homePeriodAndYearView() {
        tapText("Year")
        tapText("Month")
        tab("Activity")
        tab("Home")
        waitFor(hasText("Connect your Gmail"))
    }
}
