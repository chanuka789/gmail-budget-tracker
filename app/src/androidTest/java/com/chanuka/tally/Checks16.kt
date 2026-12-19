package com.chanuka.tally

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.chanuka.tally.data.TallyRepository
import com.chanuka.tally.data.db.AccountEntity
import com.chanuka.tally.data.db.PurchaseEntity
import com.chanuka.tally.data.db.TallyDatabase
import com.chanuka.tally.data.toDomain
import com.chanuka.tally.domain.Book
import com.chanuka.tally.domain.Category
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

/**
 * New in 1.6 on the emulator: fixed deposits that take money off an account, split ATM cash, amounts made minus or
 * plus, "paid you" as money in, money sent home through an exchange, subscriptions from their category, and the
 * monthly saving goal. Made-up data only.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class Checks16 {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val repo get() = TallyRepository.get(context)
    private val db get() = TallyDatabase.get(context)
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
        repo.setMonthlyGoal(Book.Personal, null)
        Unit
    }

    @After fun clean() {
        db.clearAllTables()
        repo.setMonthlyGoal(Book.Personal, null)
    }

    private fun row(key: String, merchant: String, amount: Double, sender: String, subject: String, card: String? = null, day: LocalDate = today) = PurchaseEntity(
        sourceKey = "gmail:$key", merchant = merchant, category = "Other", amount = amount, currency = "QAR", amountQar = amount,
        epochDay = day.toEpochDay(), minuteOfDay = 600, sources = "Email", sender = sender, summary = subject, cardLast4 = card,
        isWithdrawal = false, needsCheck = false,
    )
    private suspend fun one(key: String) = db.purchases().all().first { it.sourceKey == "gmail:$key" }
    private suspend fun bank(name: String, currency: String, balance: Double, card: String? = null): Long =
        db.money().saveAccount(AccountEntity(name = name, kind = "Bank", currency = currency, openingBalance = balance, openingEpochDay = today.minusDays(400).toEpochDay(), cardLast4 = card))

    private fun screenText(): String = runCatching {
        rule.onAllNodes(isRoot(), useUnmergedTree = true).fetchSemanticsNodes().flatMap { root ->
            val out = mutableListOf<String>()
            fun walk(n: androidx.compose.ui.semantics.SemanticsNode) {
                n.config.getOrElseNullable(SemanticsProperties.Text) { null }?.forEach { out += it.text }
                n.config.getOrElseNullable(SemanticsProperties.ContentDescription) { null }?.forEach { out += "[$it]" }
                n.children.forEach { walk(it) }
            }
            walk(root); out
        }.distinct().take(80).joinToString(" | ")
    }.getOrDefault("?")
    private fun waitFor(m: SemanticsMatcher, ms: Long = 15_000) {
        try { rule.waitUntil(ms) { rule.onAllNodes(m, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() } }
        catch (e: androidx.compose.ui.test.ComposeTimeoutException) { throw AssertionError("Never saw ${m.description}. Screen: ${screenText()}", e) }
    }
    private fun tap(m: SemanticsMatcher) {
        waitFor(m)
        rule.onAllNodes(m and hasClickAction()).onFirst().apply { runCatching { performScrollTo() } }.performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
    }
    /** The newest of several matches: in a sheet over a screen, the sheet's own one. */
    private fun tapLast(m: SemanticsMatcher) {
        waitFor(m)
        rule.onAllNodes(m and hasClickAction()).onLast().apply { runCatching { performScrollTo() } }.performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
    }
    private fun tab(label: String) = tapLast(hasText(label))
    private fun type(box: String, text: String) {
        waitFor(hasContentDescription(box))
        rule.onAllNodes(hasContentDescription(box)).onFirst().apply { runCatching { performScrollTo() } }.performTextInput(text)
    }
    private fun until(ms: Long = 10_000, what: String, check: suspend () -> Boolean) {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) { if (runBlocking { check() }) return; Thread.sleep(200) }
        throw AssertionError("$what didn't happen. Screen: ${screenText()}")
    }

    // ---- Fixed deposits ----

    @Test fun aDepositAddedInTheFormComesOffTheAccountYouPick(): Unit = runBlocking {
        val ntb = bank("Test NTB", "LKR", 1_000_000.0)
        tap(hasContentDescription("Accounts"))
        rule.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasText("Add a fixed deposit"))
        tap(hasText("Add a fixed deposit"))
        type("Bank", "Test Finance PLC")
        tapLast(hasText("LKR"))
        type("Amount deposited", "777000")
        type("Interest rate, % a year", "11.18")
        // Save says what's missing until you say where the money came from.
        tapLast(hasText("Save"))
        waitFor(hasText("Pick where the money came from."))
        tapLast(hasText("Test NTB"))
        tapLast(hasText("Save"))
        // The sheet closes at once; the save still finishes.
        until(what = "Saving the deposit") { db.money().deposits().any { it.bank == "Test Finance PLC" && it.fromAccountId == ntb } }
        until(what = "The balance going down") { kotlin.math.abs((repo.balanceOf(ntb) ?: 0.0) - 223_000.0) < 0.01 }
        waitFor(hasText("from Test NTB", substring = true))
    }

    @Test fun anOlderDepositWithNoDeductionLeavesBalancesAlone(): Unit = runBlocking {
        val ntb = bank("Test NTB", "LKR", 500_000.0)
        repo.saveDeposit(com.chanuka.tally.domain.Deposit(0, "Old FD", "LKR", 100_000.0, 10.0, today.minusMonths(8), today.plusMonths(4)))
        assertEquals(500_000.0, repo.balanceOf(ntb)!!, 0.01)
    }

    // ---- Split ATM cash ----

    @Test fun splitCashShowsOnlyItsPartsAndCanBeUndone(): Unit = runBlocking {
        db.purchases().insertAll(listOf(row("w1", "ATM withdrawal", 2050.0, "CBQ", "Commercialbank SMS Service").copy(isWithdrawal = true)))
        val w = one("w1").toDomain()
        repo.splitWithdrawal(w, listOf(Category.Rent to 1600.0, Category.Other to 450.0))
        val parts = db.purchases().all().map { it.toDomain() }.filter { it.splitFrom == w.id }
        assertEquals(2, parts.size)
        // Activity shows the parts, not the withdrawal.
        tab("Activity")
        waitFor(hasText("Rent"))
        until(what = "The withdrawal leaving the list") { rule.onAllNodes(hasText("ATM withdrawal"), useUnmergedTree = true).fetchSemanticsNodes().isEmpty() }
        // The cash wallet still nets out: 2,050 in, 2,050 spent.
        val cash = repo.cashWalletId()
        assertEquals(0.0, repo.balanceOf(cash)!!, 0.01)
        repo.unsplitCash(w.id)
        assertTrue(db.purchases().all().none { it.sourceKey.startsWith("split:${w.id}:") })
        assertEquals(2050.0, repo.balanceOf(cash)!!, 0.01)
    }

    // ---- Minus and plus ----

    @Test fun aPaymentMadePlusIsMoneyInAndBackAgain(): Unit = runBlocking {
        db.purchases().insertAll(listOf(row("p1", "Asha", 23.77, "Splitwise", "Splitwise reminder")))
        repo.editPayment(one("p1").toDomain(), "Asha", 23.77, "QAR", today, moneyIn = true)
        assertEquals("in", one("p1").kind)
        repo.editPayment(one("p1").toDomain(), "Asha", 30.0, "QAR", today, moneyIn = false)
        val back = one("p1")
        assertEquals("spend", back.kind)
        assertEquals(30.0, back.amount, 0.001)
    }

    @Test fun theEditSheetChangesTheAmount(): Unit = runBlocking {
        db.purchases().insertAll(listOf(row("e1", "Test Cafe", 12.0, "Cafe", "Receipt")))
        tab("Activity")
        tap(hasText("Test Cafe"))
        tapLast(hasText("Edit amount and name"))
        waitFor(hasContentDescription("Amount"))
        rule.onAllNodes(hasContentDescription("Amount")).onLast().performSemanticsAction(SemanticsActions.SetText) { it(androidx.compose.ui.text.AnnotatedString("+15.50")) }
        tapLast(hasText("Save"))
        until(what = "Saving the amount") { one("e1").kind == "in" && kotlin.math.abs(one("e1").amount - 15.5) < 0.001 }
    }

    // ---- Reading the right way round ----

    @Test fun paidYouSavedAsSpendingBecomesMoneyIn(): Unit = runBlocking {
        db.purchases().insertAll(listOf(row("s1", "Hasitha Waruna", 23.77, "Splitwise", "Asha Perera paid you QAR23.77 on Splitwise")))
        repo.afterNewPurchases()
        val e = one("s1")
        assertEquals("in", e.kind)
        assertEquals("Asha Perera", e.merchant)
        // Undo keeps it as you put it back.
        repo.restore(db.purchases().snapshotOf(e.id, "kind")!!.id)
        repo.afterNewPurchases()
        assertEquals("spend", one("s1").kind)
    }

    @Test fun exchangeSavedAsSpendingIsMoneySentHome(): Unit = runBlocking {
        val cbq = bank("Test CBQ", "QAR", 10_000.0, card = "4821")
        val ntb = bank("Test NTB", "LKR", 0.0)
        db.purchases().insertAll(listOf(row("x1", "Unimoni Exchange LLC", 4070.0, "CBQ", "Commercialbank SMS Service", card = "4821")))
        repo.afterNewPurchases()
        assertEquals("out", one("x1").kind)
        assertEquals(5_930.0, repo.balanceOf(cbq)!!, 0.01)
        // You say where it went: it arrives in that account and isn't spending.
        repo.sentTo(one("x1").toDomain(), com.chanuka.tally.domain.Account(ntb, "Test NTB", com.chanuka.tally.domain.AccountKind.Bank, "LKR", 0.0, today.minusDays(400)))
        assertNotNull(one("x1").transferId)
        assertTrue((repo.balanceOf(ntb) ?: 0.0) > 0)
        assertTrue(com.chanuka.tally.domain.Moves.spending(db.purchases().all().map { it.toDomain() }, Book.Personal).isEmpty())
    }

    // ---- Subscriptions ----

    @Test fun aPaymentInSubscriptionsIsOnTheSubsScreen(): Unit = runBlocking {
        db.purchases().insertAll(listOf(row("n1", "Test Stream Plus", 39.0, "Stream", "Your receipt")))
        repo.setCategory(one("n1").toDomain(), Category.Subscriptions, rememberMerchant = false)
        until(what = "The subscription appearing") { repo.subscriptions.first().any { it.name == "Test Stream Plus" } }
        tab("Subs")
        waitFor(hasText("Test Stream Plus", substring = true))
    }

    // ---- Monthly saving goal ----

    @Test fun theMonthlyGoalIsSetOnHome(): Unit = runBlocking {
        // Home's own list is the one that scrolls to an item (other rows only scroll sideways).
        waitFor(androidx.compose.ui.test.hasScrollToIndexAction())
        rule.onAllNodes(androidx.compose.ui.test.hasScrollToIndexAction()).onFirst().performScrollToNode(hasText("Save each month"))
        waitFor(hasText("Save each month"))
        repo.setMonthlyGoal(Book.Personal, 2000.0)
        assertEquals(2000.0, repo.monthlyGoals.value[Book.Personal]!!, 0.001)
        waitFor(hasText("this month", substring = true))
        repo.setMonthlyGoal(Book.Personal, null)
        assertNull(repo.monthlyGoals.value[Book.Personal])
    }
}
