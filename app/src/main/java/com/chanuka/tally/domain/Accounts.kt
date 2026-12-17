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
)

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
     * Balance today: the opening balance, plus salary that landed here, minus what was spent from it.
     * A bank account's spending is matched by account or by the card's last 4 digits.
     * The cash wallet gains every ATM withdrawal and loses each cash spend.
     */
    fun balance(
        account: Account,
        purchases: List<Purchase>,
        incomes: List<Income>,
        rates: Map<String, Double>,
        today: LocalDate = LocalDate.now(),
    ): Double {
        val since = purchases.filter { !it.date.isBefore(account.openingDate) && !it.date.isAfter(today) }
        val incomeIn = incomes.filter { it.accountId == account.id }
            .sumOf { i -> paydays(i, today).count { !it.isBefore(account.openingDate) } * convert(i.amount, i.currency, account.currency, rates) }
        val fromHere = since.filter { p ->
            p.accountId == account.id ||
                (p.accountId == null && account.kind == AccountKind.Bank && account.cardLast4 != null && p.cardLast4 == account.cardLast4)
        }
        val out = fromHere.sumOf { convert(it.amount, "QAR", account.currency, rates) }
        val cashIn = if (account.kind == AccountKind.Cash) {
            since.filter { it.isWithdrawal }.sumOf { convert(it.amount, "QAR", account.currency, rates) }
        } else 0.0
        return account.openingBalance + incomeIn + cashIn - out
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
