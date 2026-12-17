package com.chanuka.tally.ui

import androidx.compose.runtime.staticCompositionLocalOf
import com.chanuka.tally.data.AiState
import com.chanuka.tally.data.GmailState
import com.chanuka.tally.data.Prefs
import com.chanuka.tally.data.SampleData
import com.chanuka.tally.data.TallyRepository
import com.chanuka.tally.domain.Account
import com.chanuka.tally.domain.Category
import com.chanuka.tally.domain.Deposit
import com.chanuka.tally.domain.Income
import com.chanuka.tally.domain.Money
import com.chanuka.tally.domain.Purchase
import com.chanuka.tally.domain.Subscription
import java.time.LocalDate

/** What every screen needs. Until real data exists, screens show sample data so the design can be seen. */
data class TallyState(
    val purchases: List<Purchase> = SampleData.purchases,
    /** True until real purchases are saved and Gmail is connected; screens then show sample data. */
    val isSample: Boolean = true,
    val gmail: GmailState = GmailState.NotConnected,
    val ai: AiState = AiState.NoKey,
    val prefs: Prefs = Prefs(),
    val budgets: Map<Category, Double> = SampleData.budgets,
    val accounts: List<Account> = SampleData.accounts,
    val deposits: List<Deposit> = SampleData.deposits,
    val incomes: List<Income> = SampleData.incomes,
    val subscriptions: List<Subscription> = SampleData.subscriptions,
    val rates: Map<String, Double> = emptyMap(),
    /** A notification and an email that may be one payment, waiting for "Same payment?". */
    val duplicates: List<Pair<Purchase, Purchase>> = emptyList(),
    val connectGmail: () -> Unit = {},
    val checkNow: () -> Unit = {},
    /** Null in previews and screenshot tests, where buttons do nothing. */
    val repo: TallyRepository? = null,
) {
    val today: LocalDate get() = LocalDate.now()
    val unsure: List<Purchase> get() = if (isSample) emptyList() else purchases.filter { it.needsCheck }

    fun balance(a: Account): Double = Money.balance(a, purchases, incomes, rates, today)
    fun inQar(amount: Double, currency: String): Double = com.chanuka.tally.domain.Currency.toQar(amount, currency, rates)

    /** Everything you have: accounts plus deposits, in QAR. */
    val netWorthQar: Double
        get() = accounts.sumOf { inQar(balance(it), it.currency) } + deposits.sumOf { inQar(it.principal + Money.interestTo(it, today), it.currency) }
}

val LocalTally = staticCompositionLocalOf { TallyState() }
