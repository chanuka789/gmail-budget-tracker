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

    private fun shot(name: String, dark: Boolean, sheet: Boolean = false, state: TallyState = sample, content: @Composable () -> Unit) {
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
        val file = "build/outputs/roborazzi/${name}_${if (dark) "dark" else "light"}.png"
        if (sheet) captureScreenRoboImage(file) else compose.onRoot().captureRoboImage(file)
    }

    private val period = Period(YearMonth.now())

    @Test fun homeLight() = shot("1_home", false) { HomeScreen(period, {}, {}, {}) }
    @Test fun homeDark() = shot("1_home", true) { HomeScreen(period, {}, {}, {}) }
    @Test fun homeYear() = shot("1b_home_year", false) { HomeScreen(Period(YearMonth.now(), wholeYear = true), {}, {}, {}) }
    @Test fun activityLight() = shot("2_activity", false) { TransactionsScreen(period) {} }
    @Test fun activityDark() = shot("2_activity", true) { TransactionsScreen(period) {} }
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
