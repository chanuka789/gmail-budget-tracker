package com.chanuka.tally.ui

import androidx.compose.runtime.staticCompositionLocalOf
import com.chanuka.tally.data.AiState
import com.chanuka.tally.data.GmailState
import com.chanuka.tally.data.Prefs
import com.chanuka.tally.data.TallyRepository
import com.chanuka.tally.domain.Account
import com.chanuka.tally.domain.Category
import com.chanuka.tally.domain.Deposit
import com.chanuka.tally.domain.Income
import com.chanuka.tally.domain.Money
import com.chanuka.tally.domain.Purchase
import com.chanuka.tally.domain.Subscription
import java.time.LocalDate

/** What every screen needs. Only your own data: empty until Gmail or you add something. */
data class TallyState(
    val purchases: List<Purchase> = emptyList(),
    /** Only true in design tests. The app always shows your own data. */
    val isSample: Boolean = false,
    val gmail: GmailState = GmailState.NotConnected,
    val ai: AiState = AiState.NoKey,
    val prefs: Prefs = Prefs(),
    val budgets: Map<Category, Double> = emptyMap(),
    val accounts: List<Account> = emptyList(),
    val deposits: List<Deposit> = emptyList(),
    val incomes: List<Income> = emptyList(),
    val subscriptions: List<Subscription> = emptyList(),
    val goal: com.chanuka.tally.domain.SavingsGoal? = null,
    /** Your own categories; read by screens so they redraw when one is added. */
    val categories: List<Category> = emptyList(),
    val rates: Map<String, Double> = emptyMap(),
    /** A notification and an email that may be one payment, waiting for "Same payment?". */
    val duplicates: List<Pair<Purchase, Purchase>> = emptyList(),
    val connectGmail: () -> Unit = {},
    val checkNow: () -> Unit = {},
    /** Null in previews and screenshot tests, where buttons do nothing. */
    val repo: TallyRepository? = null,
) {
    val today: LocalDate get() = LocalDate.now()
    val unsure: List<Purchase> by lazy { if (isSample) emptyList() else purchases.filter { it.needsCheck } }

    private val balances = HashMap<Account, Double>()
    /** Worked out once per account for this state, not on every redraw. */
    fun balance(a: Account): Double = synchronized(balances) { balances.getOrPut(a) { Money.balance(a, purchases, incomes, rates, today) } }
    fun inQar(amount: Double, currency: String): Double = com.chanuka.tally.domain.Currency.toQar(amount, currency, rates)

    /** Everything you have: accounts plus deposits, in QAR. */
    val netWorthQar: Double by lazy { accounts.sumOf { inQar(balance(it), it.currency) } + deposits.sumOf { inQar(it.principal + Money.interestTo(it, today), it.currency) } }
}

/** Only the parts of the screen that read it redraw when it changes. */
val LocalTally = androidx.compose.runtime.compositionLocalOf { TallyState() }
