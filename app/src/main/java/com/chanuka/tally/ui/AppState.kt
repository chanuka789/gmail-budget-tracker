package com.chanuka.tally.ui

import androidx.compose.runtime.staticCompositionLocalOf
import com.chanuka.tally.data.GmailState
import com.chanuka.tally.data.SampleData
import com.chanuka.tally.domain.Purchase

/** What every screen needs: the purchases to show and Gmail's state. */
data class TallyState(
    val purchases: List<Purchase> = SampleData.purchases,
    /** True until real receipts have been saved; screens then show sample data. */
    val isSample: Boolean = true,
    val gmail: GmailState = GmailState.NotConnected,
    val connectGmail: () -> Unit = {},
    val checkNow: () -> Unit = {},
)

val LocalTally = staticCompositionLocalOf { TallyState() }
