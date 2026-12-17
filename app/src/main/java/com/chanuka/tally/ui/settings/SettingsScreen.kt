package com.chanuka.tally.ui.settings

import androidx.compose.runtime.Composable
import com.chanuka.tally.ui.components.ComingSoonScreen

@Composable
fun SettingsScreen() = ComingSoonScreen(
    "Settings",
    listOf("Google account sign-in for Gmail", "DeepSeek key, stored encrypted on this phone", "Budgets, currency, notifications, backup and fingerprint lock"),
)
