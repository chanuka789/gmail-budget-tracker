package com.chanuka.tally

import com.chanuka.tally.data.rates.RatesClient
import com.chanuka.tally.domain.Account
import com.chanuka.tally.domain.AccountKind
import com.chanuka.tally.domain.Category
import com.chanuka.tally.domain.Deposit
import com.chanuka.tally.domain.Income
import com.chanuka.tally.domain.InterestType
import com.chanuka.tally.domain.Money
import com.chanuka.tally.domain.Purchase
import com.chanuka.tally.domain.SubscriptionFinder
import com.chanuka.tally.domain.merchantKey
import com.chanuka.tally.domain.summarize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

class MoneyTest {
    private val start = LocalDate.of(2026, 10, 1)
    private val today = LocalDate.of(2026, 12, 17)

    @Test fun salaryLandsOnEachPayDayAndShortMonthsUseLastDay() {
        val i = Income(1, "Salary", 10_000.0, "QAR", 31, 1, start)
        val days = Money.paydays(i, today)
        assertEquals(listOf(LocalDate.of(2026, 10, 31), LocalDate.of(2026, 11, 30)), days)
    }

    @Test fun bankBalanceAddsSalaryAndTakesCardSpends() {
        val bank = Account(1, "CBQ", AccountKind.Bank, "QAR", 5_000.0, start, "4821")
        val purchases = listOf(
            Purchase(1, "Talabat", Category.Food, 100.0, LocalDate.of(2026, 11, 2), cardLast4 = "4821"),
            Purchase(2, "Other card", Category.Food, 999.0, LocalDate.of(2026, 11, 2), cardLast4 = "1111"),
            Purchase(3, "Before opening", Category.Food, 50.0, LocalDate.of(2026, 9, 2), cardLast4 = "4821"),
        )
        val salary = listOf(Income(1, "Salary", 10_000.0, "QAR", 25, 1, start))
        assertEquals(5_000.0 + 20_000.0 - 100.0, Money.balance(bank, purchases, salary, emptyMap(), today), 0.001)
    }

    @Test fun cashWalletGainsWithdrawalsAndLosesCashSpends() {
        val cash = Account(9, "Cash wallet", AccountKind.Cash, "QAR", 50.0, start)
        val purchases = listOf(
            Purchase(1, "CBQ ATM", Category.Other, 500.0, LocalDate.of(2026, 11, 2), isWithdrawal = true),
            Purchase(2, "Karak", Category.Food, 20.0, LocalDate.of(2026, 11, 3), accountId = 9),
        )
        assertEquals(530.0, Money.balance(cash, purchases, emptyList(), emptyMap(), today), 0.001)
    }

    @Test fun withdrawalsAreNotSpending() {
        val purchases = listOf(
            Purchase(1, "CBQ ATM", Category.Other, 500.0, LocalDate.of(2026, 11, 2), isWithdrawal = true),
            Purchase(2, "Karak", Category.Food, 20.0, LocalDate.of(2026, 11, 3)),
        )
        assertEquals(20.0, summarize(purchases, YearMonth.of(2026, 11)).total, 0.001)
    }

    @Test fun simpleInterestAtMaturity() {
        val d = Deposit(1, "CBQ", "QAR", 10_000.0, 5.0, LocalDate.of(2026, 1, 1), LocalDate.of(2027, 1, 1))
        assertEquals(10_500.0, Money.atMaturity(d), 0.5)
        assertEquals(0.0, Money.interestTo(d, LocalDate.of(2025, 12, 1)), 0.001)
    }

    @Test fun compoundInterestIsSlightlyMore() {
        val d = Deposit(1, "CBQ", "QAR", 10_000.0, 5.0, LocalDate.of(2026, 1, 1), LocalDate.of(2027, 1, 1), InterestType.Compound)
        val v = Money.atMaturity(d)
        assertTrue(v > 10_500.0 && v < 10_520.0)
    }

    @Test fun convertsThroughQar() {
        val rates = mapOf("QAR" to 1.0, "USD" to 3.64, "LKR" to 0.012)
        assertEquals(303.33, Money.convert(1.0, "USD", "LKR", rates), 0.01)
    }

    @Test fun merchantKeyIgnoresCaseAndSuffixes() {
        assertEquals(merchantKey("Uber"), merchantKey("UBER *TRIP"))
        assertEquals("talabat", merchantKey("Talabat"))
    }

    @Test fun findsMonthlySubscriptionAndNextRenewal() {
        val p = listOf(
            Purchase(1, "Netflix", Category.Subscriptions, 39.0, LocalDate.of(2026, 10, 5)),
            Purchase(2, "Netflix", Category.Subscriptions, 39.0, LocalDate.of(2026, 11, 5)),
            Purchase(3, "Lulu", Category.Groceries, 200.0, LocalDate.of(2026, 10, 5)),
            Purchase(4, "Lulu", Category.Groceries, 200.0, LocalDate.of(2026, 11, 5)),
        )
        val found = SubscriptionFinder.find(p, today)
        assertEquals(1, found.size)
        assertEquals("Monthly", found[0].cycle)
        assertEquals(LocalDate.of(2027, 1, 5), found[0].nextRenewal)
    }

    @Test fun oldRepeatsAreNotSubscriptions() {
        val p = listOf(
            Purchase(1, "Gym", Category.Other, 250.0, LocalDate.of(2026, 5, 5)),
            Purchase(2, "Gym", Category.Other, 250.0, LocalDate.of(2026, 6, 5)),
        )
        assertTrue(SubscriptionFinder.find(p, today).isEmpty())
    }

    @Test fun ratesAreTurnedIntoQarPerUnit() {
        val body = """{"result":"success","rates":{"QAR":1,"USD":0.2747,"AED":1.0089,"LKR":82.5}}"""
        val r = RatesClient.parse(body)
        assertEquals(3.64, r.getValue("USD"), 0.01)
        assertEquals(0.01212, r.getValue("LKR"), 0.0001)
        assertNull(r["EUR"])
    }
}
