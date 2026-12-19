package com.chanuka.tally.domain

import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import kotlin.math.pow

enum class AccountKind { Bank, Cash }

data class Account(
    val id: Long,
    val name: String,
    val kind: AccountKind,
    val currency: String,
    val openingBalance: Double,
    val openingDate: LocalDate,
    val cardLast4: String? = null,
    /** A company bank account: its money and spending belong to the company side. */
    val company: Boolean = false,
    /**
     * The main account for its money: for an LKR account, every LKR payment with no card number;
     * for any other account (CBQ in QAR), every QAR or USD payment with no card number.
     */
    val primary: Boolean = false,
) {
    /** "LKR" for Sri Lankan rupee accounts, "QA" for the rest (QAR, and USD charged to the CBQ card). */
    val zone get() = if (currency == "LKR") "LKR" else "QA"
}

/** A payment you said came from no account (cash from someone else, a gift card): Tally leaves it off every balance. */
const val NO_ACCOUNT = -1L

enum class InterestType(val label: String) { AtMaturity("Paid at maturity"), Monthly("Paid monthly"), Compound("Compounded monthly") }

data class Deposit(
    val id: Long,
    val bank: String,
    val currency: String,
    val principal: Double,
    val ratePercent: Double,
    val start: LocalDate,
    val maturity: LocalDate,
    val interestType: InterestType = InterestType.AtMaturity,
    /**
     * The account the money came out of on the start date, or null when it was already gone from your balances
     * (an older deposit). A deposit is never a payment: it moves money from that account into the deposit.
     */
    val fromAccountId: Long? = null,
)

data class Income(
    val id: Long,
    val name: String,
    val amount: Double,
    val currency: String,
    val payDay: Int,
    val accountId: Long?,
    val start: LocalDate,
    val repeatsMonthly: Boolean = true,
    val company: Boolean = false,
)

object Money {
    /** Paydays of [income] from its start up to and including [today]. A pay day past the month's end falls on its last day. */
    fun paydays(income: Income, today: LocalDate): List<LocalDate> {
        val out = mutableListOf<LocalDate>()
        var m = YearMonth.from(income.start)
        while (!m.isAfter(YearMonth.from(today))) {
            val d = m.atDay(minOf(income.payDay, m.lengthOfMonth()))
            if (!d.isBefore(income.start) && !d.isAfter(today)) out += d
            if (!income.repeatsMonthly && out.isNotEmpty()) break
            m = m.plusMonths(1)
        }
        return out
    }

    /** Converts [amount] in [from] to [to] using QAR rates (how many QAR one unit is worth). */
    fun convert(amount: Double, from: String, to: String, rates: Map<String, Double>): Double {
        if (from == to) return amount
        val qar = Currency.toQar(amount, from, rates)
        return qar / Currency.toQar(1.0, to, rates)
    }

    /**
     * Balance today: the opening balance, plus salary and other money that landed here, minus what was spent or sent from it.
     * A bank account's spending is matched by account or by the card's last 4 digits.
     * The cash wallet gains every ATM withdrawal and loses each cash spend.
     */
    /** Which of your two kinds of money a payment is: "LKR" (rupees, or a Sri Lankan bank's email) or "QA" (everything else). */
    fun zoneOf(p: Purchase): String =
        if (p.currency == "LKR" || Duplicates.bankOf(p).let { it == "Commercial Bank" || it == "Nations Trust" }) "LKR" else "QA"

    /** The main account for a zone, the one on the payment's own side first. */
    fun primaryFor(zone: String, company: Boolean, accounts: List<Account>): Account? {
        val main = accounts.filter { it.primary && it.kind == AccountKind.Bank && it.zone == zone }
        return main.firstOrNull { it.company == company } ?: main.firstOrNull()
    }

    /**
     * The account a payment or money move is on, the first that applies:
     * 1. the one chosen by hand (or none, when you said so), like a cash spend's Cash wallet;
     * 2. the account whose card's last 4 digits the email shows;
     * 3. the main account for its money (LKR or QAR/USD).
     * Null means it comes off no account, and Tally lists it for you to place.
     */
    fun accountOf(p: Purchase, accounts: List<Account>): Account? {
        p.accountId?.let { id -> if (id == NO_ACCOUNT) return null; accounts.firstOrNull { it.id == id }?.let { return it } }
        p.cardLast4?.let { l4 -> accounts.firstOrNull { it.kind == AccountKind.Bank && it.cardLast4 == l4 }?.let { return it } }
        return primaryFor(zoneOf(p), p.company, accounts)
    }

    /** The amount as it left or reached [account]: its own amount when in the account's currency, else the QAR value then, converted. */
    fun inAccount(p: Purchase, account: Account, rates: Map<String, Double>): Double =
        if (p.currency == account.currency) p.originalAmount else convert(p.amount, "QAR", account.currency, rates)

    /**
     * Balance on [today]: the opening balance, plus salaries from Accounts on their paydays, plus money received here
     * (except a salary already counted that way), minus what was spent or sent from here. The cash wallet also gains
     * every ATM withdrawal. Only rows up to [until] count, to compare with a balance the bank gave at that moment.
     */
    fun balance(
        account: Account,
        purchases: List<Purchase>,
        incomes: List<Income>,
        rates: Map<String, Double>,
        today: LocalDate = LocalDate.now(),
        accounts: List<Account> = listOf(account),
        until: java.time.LocalDateTime? = null,
        deposits: List<Deposit> = emptyList(),
    ): Double {
        val since = purchases.filter { !it.date.isBefore(account.openingDate) && !it.date.isAfter(today) &&
            (until == null || !it.date.atTime(it.time).isAfter(until)) }
        val incomeIn = incomes.filter { it.accountId == account.id }
            .sumOf { i -> paydays(i, today).count { !it.isBefore(account.openingDate) } * convert(i.amount, i.currency, account.currency, rates) }
        val here = since.filter { accountOf(it, accounts)?.id == account.id }
        val out = here.filter { it.kind != MoveKind.In }.sumOf { inAccount(it, account, rates) }
        val received = here.filter { it.kind == MoveKind.In && it.incomeId == null }.sumOf { inAccount(it, account, rates) }
        val cashIn = if (account.kind == AccountKind.Cash) {
            since.filter { it.isWithdrawal && it.kind == MoveKind.Spend && it.currency != "LKR" }.sumOf { convert(it.amount, "QAR", account.currency, rates) }
        } else 0.0
        // A fixed deposit takes its money off the account it came from on its start date.
        val toDeposits = deposits.filter { d -> d.fromAccountId == account.id && !d.start.isBefore(account.openingDate) &&
            !d.start.isAfter(today) && (until == null || !d.start.atStartOfDay().isAfter(until)) }
            .sumOf { convert(it.principal, it.currency, account.currency, rates) }
        return account.openingBalance + incomeIn + received + cashIn - out - toDeposits
    }

    /** Payments that came from an email but land on no account, for you to place. */
    fun offAccount(purchases: List<Purchase>, accounts: List<Account>): List<Purchase> =
        purchases.filter { p -> p.accountId != NO_ACCOUNT && Source.Manual !in p.sources && p.transferId == null && accountOf(p, accounts) == null }

    /** What a bank said the balance was, and what Tally had at that moment. */
    data class Check(val account: Account, val bankSaid: Double, val tallyHas: Double, val on: java.time.LocalDateTime) {
        val gap get() = bankSaid - tallyHas
        val off get() = kotlin.math.abs(gap) > maxOf(1.0, 0.005 * kotlin.math.abs(bankSaid))
    }

    /** For each account, the newest balance a bank email gave, beside Tally's own at that moment. */
    fun checks(accounts: List<Account>, purchases: List<Purchase>, incomes: List<Income>, rates: Map<String, Double>, deposits: List<Deposit> = emptyList()): List<Check> =
        accounts.filter { it.kind == AccountKind.Bank }.mapNotNull { a ->
            val last = purchases.filter { it.balanceAfter != null && accountOf(it, accounts)?.id == a.id && !it.date.isBefore(a.openingDate) }
                .maxByOrNull { it.date.atTime(it.time) } ?: return@mapNotNull null
            val at = last.date.atTime(last.time)
            Check(a, last.balanceAfter!!, balance(a, purchases, incomes, rates, last.date, accounts, until = at, deposits = deposits), at)
        }

    /** Interest earned from start to [on] (capped at maturity), in the deposit's currency. */
    fun interestTo(d: Deposit, on: LocalDate): Double {
        val end = if (on.isAfter(d.maturity)) d.maturity else on
        if (!end.isAfter(d.start)) return 0.0
        val r = d.ratePercent / 100
        return when (d.interestType) {
            InterestType.Compound -> {
                val months = ChronoUnit.DAYS.between(d.start, end) / 30.4375
                d.principal * ((1 + r / 12).pow(months) - 1)
            }
            else -> d.principal * r * ChronoUnit.DAYS.between(d.start, end) / 365.0
        }
    }

    fun atMaturity(d: Deposit): Double = d.principal + interestTo(d, d.maturity)

    /** Share of the term that has passed, 0 to 1. */
    fun progress(d: Deposit, today: LocalDate = LocalDate.now()): Float {
        val total = ChronoUnit.DAYS.between(d.start, d.maturity).coerceAtLeast(1)
        return (ChronoUnit.DAYS.between(d.start, today).toFloat() / total).coerceIn(0f, 1f)
    }
}
