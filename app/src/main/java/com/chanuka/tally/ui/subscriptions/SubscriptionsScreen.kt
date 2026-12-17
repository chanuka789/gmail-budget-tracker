package com.chanuka.tally.ui.subscriptions

import androidx.compose.runtime.Composable
import com.chanuka.tally.ui.components.ComingSoonScreen

@Composable
fun SubscriptionsScreen() = ComingSoonScreen(
    "Subscriptions",
    listOf("Each subscription with its logo, price and next renewal date", "Monthly and yearly total", "Warnings 3 days before a renewal"),
)
