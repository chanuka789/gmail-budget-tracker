package com.chanuka.tally.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performSemanticsAction
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RobolectricDeviceQualifiers
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import com.chanuka.tally.ui.LocalTally
import com.chanuka.tally.ui.LockScreen
import com.chanuka.tally.ui.TallyApp
import com.chanuka.tally.ui.TallyState
import com.chanuka.tally.ui.accounts.AccountsScreen
import com.chanuka.tally.ui.components.GlassBackground
import com.chanuka.tally.ui.components.Period
import com.chanuka.tally.ui.home.HomeScreen
import com.chanuka.tally.ui.settings.DesignPreviewScreen
import com.chanuka.tally.ui.settings.SettingsScreen
import com.chanuka.tally.ui.sheets.AccountSheet
import com.chanuka.tally.ui.sheets.AddSpendSheet
import com.chanuka.tally.ui.sheets.BudgetsSheet
import com.chanuka.tally.ui.subscriptions.SubscriptionsScreen
import com.chanuka.tally.ui.theme.TallyTheme
import com.chanuka.tally.ui.transactions.TransactionsScreen
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.YearMonth
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp

/**
 * Renders every screen with sample data (tests only, never the app) and empty states, in light and dark, so the design can be checked
 * without a phone. Run with: ./gradlew recordRoborazziDebug -Pscreenshots
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = RobolectricDeviceQualifiers.Pixel7, application = android.app.Application::class)
@OptIn(ExperimentalRoborazziApi::class)
class ScreenPictures {
    @get:Rule val compose = createComposeRule()

    private val sample = TallyState(
        purchases = com.chanuka.tally.data.SampleData.purchases, isSample = true,
        budgets = com.chanuka.tally.data.SampleData.budgets, accounts = com.chanuka.tally.data.SampleData.accounts,
        deposits = com.chanuka.tally.data.SampleData.deposits, incomes = com.chanuka.tally.data.SampleData.incomes,
        subscriptions = com.chanuka.tally.data.SampleData.subscriptions,
    )

    private fun shot(name: String, dark: Boolean, sheet: Boolean = false, state: TallyState = sample, before: (() -> Unit)? = null, content: @Composable () -> Unit) {
        if (dark) RuntimeEnvironment.setQualifiers("+night")
        compose.setContent {
            TallyTheme {
                CompositionLocalProvider(LocalTally provides state) {
                    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                        GlassBackground()
                        content()
                    }
                }
            }
        }
        compose.mainClock.advanceTimeBy(1500)
        before?.let { it(); compose.mainClock.advanceTimeBy(800) }
        val file = "build/outputs/roborazzi/${name}_${if (dark) "dark" else "light"}.png"
        if (sheet) captureScreenRoboImage(file) else compose.onRoot().captureRoboImage(file)
    }

    private val period = Period(YearMonth.now())

    private val chatTalk = listOf(
        com.chanuka.tally.data.chat.ChatItem.You(1, "How much did I spend this month, and on what?"),
        com.chanuka.tally.data.chat.ChatItem.Chart(2, com.chanuka.tally.data.chat.ChartSpec("December by category", com.chanuka.tally.data.chat.ChartSpec.Kind.Donut,
            listOf("Rent", "Groceries", "Food", "Transport"), listOf(4500.0, 812.5, 436.0, 214.0), "QAR")),
        com.chanuka.tally.data.chat.ChatItem.Answer(3, "You spent **QAR 5,962.50** this month, 8% less than the same days of November.\n\n- Rent: **QAR 4,500.00**\n- Groceries: **QAR 812.50**\n- Food is the one to watch: **QAR 436.00** of your QAR 500 budget."),
        com.chanuka.tally.data.chat.ChatItem.You(4, "Add 27.5 at Snoonu for food", files = listOf("receipt.jpg")),
        com.chanuka.tally.data.chat.ChatItem.Confirm(5, "Add this payment?", listOf("Merchant" to "Snoonu", "Amount" to "QAR 27.50", "Category" to "Food", "Date" to "18 Dec 2026"), false,
            com.chanuka.tally.data.chat.ChatItem.Confirm.State.Waiting),
    )
    private val chatDone = listOf(
        com.chanuka.tally.data.chat.ChatItem.You(1, "Compare this month with last month."),
        com.chanuka.tally.data.chat.ChatItem.Chart(2, com.chanuka.tally.data.chat.ChartSpec("November vs December", com.chanuka.tally.data.chat.ChartSpec.Kind.Bar,
            listOf("Groceries Nov", "Groceries Dec", "Food Nov", "Food Dec"), listOf(902.0, 812.5, 520.0, 436.0), "QAR")),
        com.chanuka.tally.data.chat.ChatItem.Answer(3, "You're spending less on both. Groceries is down **QAR 89.50** and food is down **QAR 84.00**."),
        com.chanuka.tally.data.chat.ChatItem.Note(4, "Checked your Gmail", true),
        com.chanuka.tally.data.chat.ChatItem.Confirm(5, "Add this payment?", listOf("Merchant" to "Snoonu", "Amount" to "QAR 27.50", "Category" to "Food"), false,
            com.chanuka.tally.data.chat.ChatItem.Confirm.State.Done, "Added QAR 27.50 at Snoonu"),
        com.chanuka.tally.data.chat.ChatItem.Problem(6, "DeepSeek is busy right now, even after a few tries. Try again in a minute.", true),
    )
    private val withKey get() = sample.copy(ai = com.chanuka.tally.data.AiState.Ready)

    @Test fun chatWelcomeLight() = shot("9_chat_welcome", false, state = withKey) { com.chanuka.tally.ui.chat.ChatScreen({}) }
    @Test fun chatWelcomeDark() = shot("9_chat_welcome", true, state = withKey) { com.chanuka.tally.ui.chat.ChatScreen({}) }
    @Test fun chatTalkLight() = shot("9b_chat_talk", false, state = withKey) { com.chanuka.tally.ui.chat.ChatScreen({}, chatTalk) }
    @Test fun chatTalkDark() = shot("9b_chat_talk", true, state = withKey) { com.chanuka.tally.ui.chat.ChatScreen({}, chatTalk) }
    @Test fun chatDoneLight() = shot("9c_chat_done", false, state = withKey) { com.chanuka.tally.ui.chat.ChatScreen({}, chatDone) }
    @Test fun chatNoKey() = shot("9d_chat_nokey", false) { com.chanuka.tally.ui.chat.ChatScreen({}) }
    @Test fun goalSet() = shot("1c_home_goal", false, state = sample.copy(goal = com.chanuka.tally.domain.SavingsGoal("Trip home", 12000.0,
        java.time.LocalDate.now().minusMonths(3), java.time.LocalDate.now().plusMonths(6), 1500.0))) { HomeScreen(period, {}, {}, {}) }

    @Test fun importOptions() {
        val repo = com.chanuka.tally.data.TallyRepository.get(RuntimeEnvironment.getApplication())
        shot("sources", false, state = TallyState(repo = repo)) {
            com.chanuka.tally.ui.settings.ImportScreen({}, {})
        }
    }

    @Test fun sourceHistory() {
        val row = com.chanuka.tally.domain.Purchase(
            id = 1, merchant = "Market", category = com.chanuka.tally.domain.Category.Food,
            amount = 25.0, date = java.time.LocalDate.now(), sender = "Example Bank",
            sources = listOf(com.chanuka.tally.domain.Source.SMS),
            smsEvidence = "Example Bank · 10:30\nCard ••••1234 used for QAR 25 at Market."
        )
        shot("messages", false, state = TallyState(purchases = listOf(row))) {
            com.chanuka.tally.ui.settings.MessagesScreen {}
        }
    }

    @Test fun homeLight() = shot("1_home", false) { HomeScreen(period, {}, {}, {}) }
    @Test fun homeDark() = shot("1_home", true) { HomeScreen(period, {}, {}, {}) }
    @Test fun homeYear() = shot("1b_home_year", false) { HomeScreen(Period(YearMonth.now(), wholeYear = true), {}, {}, {}) }
    @Test fun activityLight() = shot("2_activity", false) { TransactionsScreen(period) {} }
    @Test fun activityDark() = shot("2_activity", true) { TransactionsScreen(period) {} }
    // A chosen category chip, which once showed white on white.
    @Test fun activityChipLight() = shot("2b_activity_chip", false, before = { pickChip("Transport") }) { TransactionsScreen(period) {} }
    @Test fun activityChipDark() = shot("2b_activity_chip", true, before = { pickChip("Groceries") }) { TransactionsScreen(period) {} }
    @Test fun duplicatesLight() = shot("2c_duplicates", false, state = withDuplicates) { com.chanuka.tally.ui.transactions.DuplicatesScreen {} }
    @Test fun duplicatesDark() = shot("2c_duplicates", true, state = withDuplicates) { com.chanuka.tally.ui.transactions.DuplicatesScreen {} }

    private fun pickChip(label: String) {
        compose.onAllNodes(androidx.compose.ui.test.hasText(label) and androidx.compose.ui.test.hasClickAction()).onFirst()
            .performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
    }

    @Test fun reviewLight() = shot("2d_review", false, state = withReview) { com.chanuka.tally.ui.transactions.ReviewScreen({}, {}, {}) }
    @Test fun reviewDark() = shot("2d_review", true, state = withReview) { com.chanuka.tally.ui.transactions.ReviewScreen({}, {}, {}) }
    @Test fun splitSheet() = shot("2e_split", false, state = sample) {
        com.chanuka.tally.ui.transactions.SplitSheet(com.chanuka.tally.domain.Purchase(9100, "LuLu Hypermarket", com.chanuka.tally.domain.Category.Groceries, 300.0,
            java.time.LocalDate.now().minusDays(1), java.time.LocalTime.of(19, 30), sender = "LuLu", summary = "Your receipt")) {}
    }

    private val withReview get() = sample.let { s ->
        val unsure = com.chanuka.tally.domain.Purchase(9010, "Patreon", com.chanuka.tally.domain.Category.Subscriptions, 3.98, java.time.LocalDate.now().minusDays(1),
            java.time.LocalTime.of(3, 18), sender = "Commercialbank SMS Service", summary = "Debit Card was used for CAD 1.50 at Patreon",
            needsCheck = true, checkReason = "The amounts didn't match", currency = "CAD", originalAmount = 1.50, domain = "patreon.com")
        val refund = com.chanuka.tally.domain.Purchase(9011, "Uber", com.chanuka.tally.domain.Category.Transport, -8.95, java.time.LocalDate.now().minusDays(1),
            java.time.LocalTime.of(11, 2), sender = "CBQ", summary = "Refund", domain = "uber.com", needsCheck = true, checkReason = "Tally's AI wasn't sure this is a payment")
        s.copy(isSample = false, purchases = s.purchases + unsure + refund, allPurchases = s.allPurchases + unsure + refund)
    }

    private val withDuplicates get() = sample.let { s ->
        val ride = com.chanuka.tally.domain.Purchase(9001, "Uber", com.chanuka.tally.domain.Category.Transport, 8.95, java.time.LocalDate.now().minusDays(1),
            java.time.LocalTime.of(21, 2), sender = "Uber Receipts", summary = "Your Wednesday evening trip with Uber", domain = "uber.com")
        val alert = com.chanuka.tally.domain.Purchase(9002, "Ubr* Pending.Uber.Com", com.chanuka.tally.domain.Category.Other, 8.95, java.time.LocalDate.now().minusDays(1),
            java.time.LocalTime.of(21, 4), sender = "CBQ", summary = "Card transaction alert", cardLast4 = "4821")
        val shop = com.chanuka.tally.domain.Purchase(9003, "Centrepoint", com.chanuka.tally.domain.Category.Shopping, 280.0, java.time.LocalDate.now().minusDays(2),
            java.time.LocalTime.of(20, 0), sender = "Centrepoint", summary = "Your order 70012345 is confirmed")
        val bank = com.chanuka.tally.domain.Purchase(9004, "Baby Shop WLL", com.chanuka.tally.domain.Category.Other, 280.0, java.time.LocalDate.now().minusDays(2),
            java.time.LocalTime.of(20, 1), sender = "CBQ", summary = "Card transaction alert", cardLast4 = "4821")
        s.copy(
            duplicates = com.chanuka.tally.domain.Duplicates.find(listOf(shop, bank)),
            setAside = listOf(com.chanuka.tally.data.SetAside(1, "merged", 9001, alert, "The bank's card alert and the shop's receipt", System.currentTimeMillis())),
            purchases = s.purchases + ride, allPurchases = s.allPurchases + ride,
        )
    }
    @Test fun subscriptionsLight() = shot("3_subscriptions", false) { SubscriptionsScreen() }
    @Test fun subscriptionsDark() = shot("3_subscriptions", true) { SubscriptionsScreen() }
    @Test fun settingsLight() = shot("4_settings", false) { SettingsScreen {} }
    @Test fun settingsDark() = shot("4_settings", true) { SettingsScreen {} }
    @Test fun accountsLight() = shot("5_accounts", false) { AccountsScreen {} }
    @Test fun accountsDark() = shot("5_accounts", true) { AccountsScreen {} }
    @Test fun designLight() = shot("6_design", false) { DesignPreviewScreen {} }
    @Test fun lockDark() = shot("7_lock", true) { LockScreen {} }
    @Test fun addSpendSheet() = shot("8_sheet_add_spend", false, sheet = true) { AddSpendSheet {} }
    @Test fun budgetsSheet() = shot("8_sheet_budgets", true, sheet = true) { BudgetsSheet {} }
    @Test fun accountSheet() = shot("8_sheet_account", false, sheet = true) { AccountSheet(null) {} }
    @Test fun depositSheet() = shot("8_sheet_deposit", false, sheet = true) { com.chanuka.tally.ui.sheets.DepositSheet(null) {} }
    @Test fun editPaymentSheet() = shot("8_sheet_edit_payment", true, sheet = true) {
        com.chanuka.tally.ui.transactions.EditPaymentSheet(sample.purchases.first()) {}
    }
    @Test fun monthlyCards() = shot("1d_monthly_goal", false, state = sample.copy(monthlyGoal = 2000.0)) {
        androidx.compose.foundation.layout.Column(Modifier.padding(16.dp)) {
            com.chanuka.tally.ui.home.MonthlySavingCard {}
        }
    }
    @Test fun wholeAppLight() = shot("0_app", false) { TallyApp() }
    @Test fun homeEmpty() = shot("9_home_empty", false, state = TallyState()) { HomeScreen(period, {}, {}, {}) }
    @Test fun homeEmptyConnected() = shot("9_home_empty_connected", true, state = TallyState(gmail = com.chanuka.tally.data.GmailState.Connected(System.currentTimeMillis(), 0))) { HomeScreen(period, {}, {}, {}) }
    @Test fun activityEmpty() = shot("9_activity_empty", false, state = TallyState()) { TransactionsScreen(period) {} }
    @Test fun subscriptionsEmpty() = shot("9_subscriptions_empty", false, state = TallyState()) { SubscriptionsScreen() }
    @Test fun accountsEmpty() = shot("9_accounts_empty", false, state = TallyState()) { AccountsScreen {} }
    @Test fun gmailErrorBanner() = shot("9_home_gmail_error", false, state = TallyState(gmail = com.chanuka.tally.data.GmailState.Error(com.chanuka.tally.data.net.Net.friendly(java.net.UnknownHostException("x"), "Gmail")))) { HomeScreen(period, {}, {}, {}) }
    @Test fun scanSheet() = shot("8_sheet_scan", false, sheet = true) { com.chanuka.tally.ui.sheets.ScanSheet {} }
    @Test fun wholeAppDark() = shot("0_app", true) { TallyApp() }
}
