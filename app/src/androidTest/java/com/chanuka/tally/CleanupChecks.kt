package com.chanuka.tally

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.chanuka.tally.data.TallyRepository
import com.chanuka.tally.data.toDomain
import com.chanuka.tally.data.db.AccountEntity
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
 * New in 1.5 on the emulator: duplicates joined and restored, Find duplicates, "Never count emails like this",
 * making a payment a subscription, main accounts, choosing a payment's account, and the bank's balance check.
 * Made-up data only.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class CleanupChecks {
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
        Unit
    }

    @After fun clean() {
        db.clearAllTables()
    }

    private fun row(
        key: String, merchant: String, amount: Double, sender: String, subject: String, minute: Int = 600, card: String? = null,
        day: LocalDate = today, from: String? = null, balance: Double? = null, domain: String? = null,
    ) = PurchaseEntity(
        sourceKey = "gmail:$key", merchant = merchant, category = "Other", amount = amount, currency = "QAR", amountQar = amount,
        epochDay = day.toEpochDay(), minuteOfDay = minute, sources = "Email", sender = sender, summary = subject, cardLast4 = card,
        isWithdrawal = false, needsCheck = false, fromAddress = from, balanceAfter = balance, domain = domain,
    )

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
    private fun tap(m: SemanticsMatcher, last: Boolean = false) {
        waitFor(m)
        val nodes = rule.onAllNodes(m and hasClickAction())
        (if (last) nodes.onLast() else nodes.onFirst()).apply { runCatching { performScrollTo() } }.performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
    }
    private fun tab(label: String) {
        waitFor(hasText(label))
        rule.onAllNodes(hasText(label) and hasClickAction()).onLast().performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
    }
    private fun scrollTo(m: SemanticsMatcher) {
        waitFor(hasScrollToIndexAction())
        rule.onAllNodes(hasScrollToIndexAction()).onFirst().performScrollToNode(m)
        rule.waitForIdle()
    }
    private fun rows() = runBlocking { db.purchases().all() }

    @Test fun uberTwiceBecomesOneAndComesBackWithRestore(): Unit = runBlocking {
        db.purchases().insertAll(listOf(
            row("u1", "Ubr* Pending.Uber.Com", 8.95, "CBQ", "Card transaction alert", minute = 600, card = "4821"),
            row("u2", "Uber", 8.95, "Uber Receipts", "Your Thursday evening trip with Uber", minute = 598, domain = "uber.com"),
        ))
        repo.dedupe()
        val left = rows()
        assertEquals(1, left.size)
        assertEquals("Uber", left[0].merchant)
        // The bank's card digits stay with the ride, so the account still pays it.
        assertEquals("4821", left[0].cardLast4)
        // Its email is never read again.
        assertTrue(db.purchases().isKnown("gmail:u1"))
        tab("Activity")
        tap(hasContentDescription("Find duplicates"))
        waitFor(hasText("Joined by Tally"))
        tap(hasText("Restore"))
        rule.waitUntil(10_000) { rows().size == 2 }
        // And Tally doesn't join those two again.
        repo.dedupe()
        assertEquals(2, rows().size)
    }

    @Test fun realRepeatRidesStayApart(): Unit = runBlocking {
        db.purchases().insertAll(listOf(
            row("r1", "Uber", 5.93, "Uber Receipts", "Your Monday morning trip with Uber", day = today.minusDays(2), domain = "uber.com"),
            row("r2", "Uber", 5.93, "Uber Receipts", "Your Tuesday morning trip with Uber", day = today.minusDays(1), domain = "uber.com"),
        ))
        repo.dedupe()
        assertEquals(2, rows().size)
        assertTrue(repo.possibleDuplicates().isEmpty())
    }

    @Test fun unsureCopiesAreAskedAndMergedOnYourWord(): Unit = runBlocking {
        db.purchases().insertAll(listOf(
            row("b1", "Baby Shop WLL", 280.0, "CBQ", "Card transaction alert", minute = 1200, card = "4821"),
            row("c1", "Centrepoint", 280.0, "Centrepoint", "Your order 70012345 is confirmed", minute = 1199),
        ))
        repo.dedupe()
        assertEquals(2, rows().size)
        tab("Home")
        waitFor(hasText("1 possible duplicate"), 20_000)
        tab("Activity")
        waitFor(hasText("1 to check"))
        tap(hasContentDescription("Find duplicates"))
        waitFor(hasText("To check"))
        tap(hasText("Merge"))
        rule.waitUntil(10_000) { rows().size == 1 }
        assertEquals("Centrepoint", rows()[0].merchant)
    }

    @Test fun neverCountEmailsLikeThisAndUndo(): Unit = runBlocking {
        db.purchases().insertAll(listOf(
            row("p1", "Deals Hub", 99.0, "Deals Hub", "Your weekly picks for 12 Dec", from = "news@dealshub.example"),
            row("p2", "Deals Hub", 49.0, "Deals Hub", "Your weekly picks for 5 Dec", day = today.minusDays(7), from = "news@dealshub.example"),
            row("k1", "Carrefour", 45.0, "CBQ", "Card transaction alert", card = "4821"),
        ))
        tab("Activity")
        tap(hasText("Deals Hub"))
        waitFor(hasText("Payment details"))
        tap(hasText("Delete"))
        waitFor(hasText("Never count emails like this"))
        tap(hasText("Never count emails like this"))
        tap(hasText("Delete and never count these"))
        rule.waitUntil(10_000) { rows().size == 1 }
        assertEquals("Carrefour", rows()[0].merchant)
        assertEquals(1, db.purchases().blocks().size)
        // A new email of that kind is left out; others still come in.
        assertTrue(repo.isBlocked("Deals Hub", "news@dealshub.example", "Your weekly picks for 19 Dec"))
        assertTrue(!repo.isBlocked("Deals Hub", "news@dealshub.example", "Your order is confirmed"))
        // Undo in Settings brings both back.
        tab("Settings")
        waitFor(hasText("Removed payments"))
        tap(hasText("Removed payments"))
        tap(hasText("Undo"))
        rule.waitUntil(10_000) { rows().size == 3 }
        assertTrue(db.purchases().blocks().isEmpty())
    }

    @Test fun deletedPaymentStaysGoneAndCanBeRestored(): Unit = runBlocking {
        db.purchases().insertAll(listOf(row("d1", "Talabat", 39.0, "Talabat", "Your talabat order receipt")))
        tab("Activity")
        tap(hasText("Talabat"))
        waitFor(hasText("Payment details"))
        tap(hasText("Delete"))
        waitFor(hasText("Delete this payment?"))
        tap(hasText("Delete"), last = true)
        rule.waitUntil(10_000) { rows().isEmpty() }
        // Its email isn't read again on the next Gmail check.
        assertTrue(db.purchases().isKnown("gmail:d1"))
        tab("Settings")
        tap(hasText("Removed payments"))
        tap(hasText("Restore"))
        rule.waitUntil(10_000) { rows().size == 1 }
    }

    @Test fun aPaymentBecomesASubscription(): Unit = runBlocking {
        db.purchases().insertAll(listOf(row("s1", "Spotify", 23.0, "Spotify", "Your receipt from Spotify")))
        tab("Activity")
        tap(hasText("Spotify"))
        waitFor(hasText("Payment details"))
        tap(hasText("Make it a subscription"))
        tap(hasText("Add to Subscriptions"))
        rule.waitUntil(10_000) { runBlocking { db.money().subscriptions().any { it.name == "Spotify" && it.cycle == "Monthly" } } }
        assertEquals("Subscriptions", rows().first { it.merchant == "Spotify" }.category)
        tab("Subs")
        waitFor(hasText("Spotify"))
    }

    @Test fun mainAccountsAndChoosingAnAccountByHand(): Unit = runBlocking {
        val start = today.minusDays(10).toEpochDay()
        val cbq = db.money().saveAccount(AccountEntity(name = "CBQ salary", kind = "Bank", currency = "QAR", openingBalance = 1000.0, openingEpochDay = start, primaryAccount = true))
        val savings = db.money().saveAccount(AccountEntity(name = "CBQ savings", kind = "Bank", currency = "QAR", openingBalance = 500.0, openingEpochDay = start))
        val ntb = db.money().saveAccount(AccountEntity(name = "Nations Trust", kind = "Bank", currency = "LKR", openingBalance = 10_000.0, openingEpochDay = start, primaryAccount = true))
        db.purchases().insertAll(listOf(
            row("m1", "Uber", 22.0, "Uber Receipts", "Your trip"),
            row("m2", "Keells", 2000.0 * 0.0121, "Nations Trust", "Card transaction").copy(currency = "LKR", amount = 2000.0),
        ))
        // No card digits: the QAR ride comes off the main CBQ account, the rupee payment off the main LKR account.
        assertEquals(1000.0 - 22.0, repo.balanceOf(cbq)!!, 0.01)
        assertEquals(10_000.0 - 2000.0, repo.balanceOf(ntb)!!, 0.01)
        assertEquals(500.0, repo.balanceOf(savings)!!, 0.01)
        // Choosing another account by hand moves it.
        tab("Activity")
        tap(hasText("Uber"))
        waitFor(hasText("Payment details"))
        tap(hasText("Paid from CBQ salary"))
        waitFor(hasText("Which account paid?"))
        tap(hasText("CBQ savings"), last = true)
        rule.waitUntil(10_000) { rows().first { it.merchant == "Uber" }.accountId == savings }
        assertEquals(1000.0, repo.balanceOf(cbq)!!, 0.01)
        assertEquals(500.0 - 22.0, repo.balanceOf(savings)!!, 0.01)
    }

    @Test fun theBankBalanceCheckAndFix(): Unit = runBlocking {
        val start = today.minusDays(10).toEpochDay()
        val cbq = db.money().saveAccount(AccountEntity(name = "CBQ salary", kind = "Bank", currency = "QAR", openingBalance = 1000.0, openingEpochDay = start, cardLast4 = "4821"))
        // The bank says 855 after this payment; Tally has 1000 - 45 = 955, so 100 is unaccounted for.
        db.purchases().insertAll(listOf(row("x1", "Carrefour", 45.0, "CBQ", "Card transaction alert", card = "4821", balance = 855.0)))
        tab("Home")
        tap(hasContentDescription("Accounts"))
        waitFor(hasText("CBQ salary doesn't match your bank"), 20_000)
        tap(hasText("Use the bank's balance"))
        rule.waitUntil(10_000) { runBlocking { kotlin.math.abs((repo.balanceOf(cbq) ?: 0.0) - 855.0) < 0.01 } }
    }

    @Test fun theChosenCategoryChipIsMarked() {
        runBlocking { db.purchases().insertAll(listOf(row("f1", "Snoonu", 39.0, "Snoonu", "Your Snoonu receipt").copy(category = "Food"))) }
        tab("Activity")
        waitFor(hasText("Food"))
        tap(hasText("Food"))
        rule.waitUntil(5_000) {
            rule.onAllNodes(hasText("Food") and SemanticsMatcher.expectValue(SemanticsProperties.Selected, true), useUnmergedTree = true)
                .fetchSemanticsNodes().isNotEmpty()
        }
    }

    // ---- Split, learning, refunds and cash ----

    private suspend fun one(key: String) = db.purchases().all().first { it.sourceKey == "gmail:$key" }.toDomain()

    @Test fun splitIntoPartsWithSidesAndUndo(): Unit = runBlocking {
        db.purchases().insertAll(listOf(row("l1", "LuLu Hypermarket", 300.0, "LuLu", "Your LuLu receipt")))
        val p = one("l1")
        repo.splitInto(p, listOf(
            Triple(com.chanuka.tally.domain.Category.Groceries, 210.0, false),
            Triple(com.chanuka.tally.domain.Category.Shopping, 90.0, true),
        ))
        val parts = rows()
        assertEquals(2, parts.size)
        assertEquals(300.0, parts.sumOf { it.amount }, 0.001)
        assertTrue(parts.any { it.company && it.amount == 90.0 })
        // The split is kept as a lesson for LuLu, and Undo puts the payment back as one.
        assertTrue(db.purchases().lessons().any { it.split != null })
        val snap = db.purchases().snapshotOf(p.id, "split")!!
        repo.restore(snap.id)
        val back = rows()
        assertEquals(1, back.size)
        assertEquals(300.0, back[0].amount, 0.001)
    }

    @Test fun anEditIsLearnedAndUsedOnTheNextPayment(): Unit = runBlocking {
        db.purchases().insertAll(listOf(row("k1", "KEO CANTEEN DOHA", 18.0, "CBQ", "Card alert", day = today.minusDays(3))))
        val p = one("k1")
        repo.updatePurchase(p, "Office canteen", 18.0, "QAR", com.chanuka.tally.domain.Category.Food, p.date)
        repo.moveToBook(one("k1"), company = true)
        repo.insertNew(listOf(row("k2", "KEO CANTEEN DOHA", 22.0, "CBQ", "Card alert")))
        val next = one("k2")
        assertEquals("Office canteen", next.merchant)
        assertEquals(com.chanuka.tally.domain.Category.Food, next.category)
        assertTrue(next.company)
        // Undo puts the new payment back as it was found.
        val snap = db.purchases().snapshotOf(next.id, "learned")!!
        repo.restore(snap.id)
        assertEquals("KEO CANTEEN DOHA", one("k2").merchant)
        // The lesson can be forgotten in Settings.
        repo.forgetLesson(db.purchases().lessons().first().key)
    }

    @Test fun aLearnedSplitOnAVeryDifferentBillIsAskedAbout(): Unit = runBlocking {
        db.purchases().insertAll(listOf(row("m1", "Carrefour", 200.0, "Carrefour", "Receipt")))
        repo.splitInto(one("m1"), listOf(
            Triple(com.chanuka.tally.domain.Category.Groceries, 150.0, false), Triple(com.chanuka.tally.domain.Category.Shopping, 50.0, false),
        ))
        repo.insertNew(listOf(row("m2", "Carrefour", 210.0, "Carrefour", "Receipt"), row("m3", "Carrefour", 900.0, "Carrefour", "Receipt", minute = 900)))
        // Close to the taught bill: split the same way.
        assertEquals(2, rows().count { it.sourceKey == "gmail:m2" || it.sourceKey.startsWith("split:${one("m2").id}:") })
        // Far from it: left whole, for you to check.
        val far = one("m3")
        assertTrue(far.needsCheck)
        assertEquals(900.0, far.originalAmount, 0.001)
    }

    @Test fun aRefundGoesBackToItsPayment(): Unit = runBlocking {
        db.purchases().insertAll(listOf(
            row("t1", "Uber", 8.95, "Uber Receipts", "Your trip", day = today.minusDays(2)).copy(category = "Transport"),
            row("t2", "Uber", -8.95, "Uber Receipts", "Your refund from Uber"),
        ))
        repo.afterNewPurchases()
        val refund = one("t2")
        assertEquals(com.chanuka.tally.domain.Category.Transport, refund.category)
        assertTrue(refund.note!!.contains("Refund for"))
        // Spending on Transport is now zero.
        val transport = com.chanuka.tally.domain.Moves.spending(rows().map { it.toDomain() }, Book.Personal)
            .filter { it.category == com.chanuka.tally.domain.Category.Transport }.sumOf { it.amount }
        assertEquals(0.0, transport, 0.001)
        tab("Activity")
        waitFor(hasText("+QAR 8.95"))
        waitFor(hasText("-QAR 8.95"))
    }

    @Test fun cashFromCityExchangeIsNotSpending(): Unit = runBlocking {
        db.purchases().insertAll(listOf(row("c1", "City Exchange Najma", 2050.0, "CBQ", "Commercialbank SMS Service", card = "4821")))
        repo.afterNewPurchases()
        val cash = one("c1")
        assertTrue(cash.isWithdrawal)
        assertTrue(com.chanuka.tally.domain.Moves.spending(rows().map { it.toDomain() }, Book.Personal).none { !it.isWithdrawal })
        // Undo keeps it as a payment, and Tally doesn't change it again.
        repo.restore(db.purchases().snapshotOf(cash.id, "cash")!!.id)
        repo.afterNewPurchases()
        assertTrue(!one("c1").isWithdrawal)
    }

    // ---- Backup and restore ----

    @Test fun aBackupBringsBackEverything(): Unit = runBlocking {
        db.purchases().insertAll(listOf(row("b1", "LuLu Hypermarket", 300.0, "LuLu", "Receipt"), row("b2", "Snoonu", 39.0, "Snoonu", "Receipt")))
        repo.deletePurchase(one("b2"))
        repo.neverCount(one("b1"))
        db.purchases().insertAll(listOf(row("b3", "KEO CANTEEN", 18.0, "CBQ", "Card alert")))
        repo.moveToBook(one("b3"), company = true)
        context.getSharedPreferences("tally", android.content.Context.MODE_PRIVATE).edit().putString("company_name", "QSGS").commit()
        val data = com.chanuka.tally.data.backup.DriveBackup.snapshot(context)
        val sealed = com.chanuka.tally.data.backup.DriveBackup.seal(data, "test phrase 123")
        // A wrong phrase says so in plain words.
        val wrong = runCatching { com.chanuka.tally.data.backup.DriveBackup.open(sealed, "not the phrase") }.exceptionOrNull()
        assertTrue(wrong is com.chanuka.tally.data.backup.WrongPhraseException)
        // Onto an empty app.
        db.clearAllTables()
        context.getSharedPreferences("tally", android.content.Context.MODE_PRIVATE).edit().remove("company_name").commit()
        assertTrue(!db.purchases().isKnown("gmail:b2"))
        com.chanuka.tally.data.backup.DriveBackup.apply(context, com.chanuka.tally.data.backup.DriveBackup.open(sealed, "test phrase 123"))
        assertEquals(data.purchases.size, rows().size)
        assertEquals(data.setAside.size, db.purchases().allSetAside().size)
        assertTrue(db.purchases().blocks().isNotEmpty())
        assertTrue(db.purchases().lessons().any { it.company == true })
        // A deleted payment stays deleted: its email is still known, so it isn't read again.
        assertTrue(db.purchases().isKnown("gmail:b2"))
        assertEquals("QSGS", context.getSharedPreferences("tally", android.content.Context.MODE_PRIVATE).getString("company_name", null))
        // Over existing data: replaced, not added twice.
        com.chanuka.tally.data.backup.DriveBackup.apply(context, com.chanuka.tally.data.backup.DriveBackup.open(sealed, "test phrase 123"))
        assertEquals(data.purchases.size, rows().size)
        assertEquals(data.purchases.count { it.kind == "spend" }, com.chanuka.tally.data.backup.DriveBackup.preview(data, 0).payments)
    }
}
