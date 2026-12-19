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
    /** Spending of the side the app shows (personal or company). */
    val purchases: List<Purchase> = emptyList(),
    /** Every row of both sides, spending and money in or sent: account balances need them all. */
    val allPurchases: List<Purchase> = purchases,
    /** Money received and transfers of the side the app shows. */
    val moves: List<Purchase> = emptyList(),
    val book: com.chanuka.tally.domain.Book = com.chanuka.tally.domain.Book.Personal,
    val company: com.chanuka.tally.data.TallyRepository.CompanyInfo = com.chanuka.tally.data.TallyRepository.CompanyInfo("", "QAR", "", emptySet()),
    val bills: List<com.chanuka.tally.domain.Bill> = emptyList(),
    /** Only true in design tests. The app always shows your own data. */
    val isSample: Boolean = false,
    val gmail: GmailState = GmailState.NotConnected,
    val ai: AiState = AiState.NoKey,
    val prefs: Prefs = Prefs(),
    val budgets: Map<Category, Double> = emptyMap(),
    val accounts: List<Account> = emptyList(),
    val deposits: List<Deposit> = emptyList(),
    /** Every fixed deposit, for the balances of the accounts their money came from. */
    val depositsAll: List<Deposit> = emptyList(),
    /** How much to save each month on this side, in QAR, if set. */
    val monthlyGoal: Double? = null,
    val incomes: List<Income> = emptyList(),
    val subscriptions: List<Subscription> = emptyList(),
    val goal: com.chanuka.tally.domain.SavingsGoal? = null,
    /** Your own categories; read by screens so they redraw when one is added. */
    val categories: List<Category> = emptyList(),
    val rates: Map<String, Double> = emptyMap(),
    /** A notification and an email that may be one payment, waiting for "Same payment?". */
    /** Payments that may be one purchase saved twice, for you to merge or keep both. */
    val duplicates: List<com.chanuka.tally.domain.Duplicates.Pair> = emptyList(),
    val connectGmail: () -> Unit = {},
    val checkNow: () -> Unit = {},
    /** Null in previews and screenshot tests, where buttons do nothing. */
    val repo: TallyRepository? = null,
    val incomesAll: List<Income>? = null,
    /** Accounts of both sides: a payment can be on any of them. */
    val accountsAll: List<Account>? = null,
    /** Payments joined into another one, deleted, or removed by a "Never count" rule, that can come back. */
    val setAside: List<com.chanuka.tally.data.SetAside> = emptyList(),
    /** "Never count emails like this" rules. */
    val blocks: List<com.chanuka.tally.data.db.EmailBlockEntity> = emptyList(),
    /** What Tally learned from your edits, newest first. */
    val lessons: List<com.chanuka.tally.data.db.LessonEntity> = emptyList(),
) {
    val today: LocalDate get() = LocalDate.now()
    val unsure: List<Purchase> by lazy { if (isSample) emptyList() else purchases.filter { it.needsCheck } }

    private val balances = HashMap<Account, Double>()
    /** Worked out once per account for this state, not on every redraw. */
    fun balance(a: Account): Double = synchronized(balances) { balances.getOrPut(a) { Money.balance(a, allPurchases, allIncomes, rates, today, allAccounts, deposits = depositsAll) } }
    /** Incomes of both sides, for balances. */
    val allIncomes: List<Income> get() = incomesAll ?: incomes
    val allAccounts: List<Account> get() = accountsAll ?: accounts
    val isCompany: Boolean get() = book == com.chanuka.tally.domain.Book.Company
    /** Money received or sent that Tally needs you to say what it is. */
    val movesToCheck: List<Purchase> by lazy { moves.filter { it.needsCheck } }
    fun inQar(amount: Double, currency: String): Double = com.chanuka.tally.domain.Currency.toQar(amount, currency, rates)

    /** Everything you have: accounts plus deposits, in QAR. */
    val netWorthQar: Double by lazy { accounts.sumOf { inQar(balance(it), it.currency) } + deposits.sumOf { inQar(it.principal + Money.interestTo(it, today), it.currency) } }
}

/** Only the parts of the screen that read it redraw when it changes. */
val LocalTally = androidx.compose.runtime.compositionLocalOf { TallyState() }
