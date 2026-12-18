package com.chanuka.tally

import com.chanuka.tally.domain.Account
import com.chanuka.tally.domain.AccountKind
import com.chanuka.tally.domain.Book
import com.chanuka.tally.domain.Category
import com.chanuka.tally.domain.Income
import com.chanuka.tally.domain.Insights
import com.chanuka.tally.domain.Money
import com.chanuka.tally.domain.MoveKind
import com.chanuka.tally.domain.Moves
import com.chanuka.tally.domain.Purchase
import com.chanuka.tally.domain.parse.Direction
import com.chanuka.tally.domain.parse.EmailIn
import com.chanuka.tally.domain.parse.ReceiptParsers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

/** Money received, transfers home, personal and company, and the new insights. All sample emails are made up. */
class MovesTest {
    private val rates = mapOf("QAR" to 1.0, "LKR" to 0.0121, "USD" to 3.64)
    private fun email(from: String, subject: String, body: String) = EmailIn("x", from, subject, body, 1_700_000_000_000)

    // ---- Bank emails ----

    @Test fun salaryCreditIsMoneyInNotSpending() {
        val r = ReceiptParsers.parse(email("CBQ Alerts <alerts@cbq.qa>", "Account credited",
            "Dear Customer, your account ending 4821 has been credited with QAR 15,000.00 SALARY on 25/12/2026."))!!
        assertEquals(Direction.Received, r.direction)
        assertEquals("Salary", r.merchant)
        assertEquals(15000.0, r.amount, 0.001)
    }

    @Test fun cardUseIsSpending() {
        val r = ReceiptParsers.parse(email("CBQ Alerts <alerts@cbq.qa>", "Card transaction",
            "Your Credit Card ending 4821 was used for QAR 245.75 at CARREFOUR CITY CENTER on 18/12/2026."))!!
        assertEquals(Direction.Spent, r.direction)
        assertEquals(245.75, r.amount, 0.001)
    }

    @Test fun transferHomeIsSentWithItsFee() {
        val r = ReceiptParsers.parse(email("CBQ Alerts <alerts@cbq.qa>", "Funds transfer",
            "Your funds transfer of QAR 2,000.00 to beneficiary NATIONS TRUST BANK has been processed. Charges: QAR 15.00"))!!
        assertEquals(Direction.Sent, r.direction)
        assertEquals(2000.0, r.amount, 0.001)
        assertEquals(15.0, r.fee!!, 0.001)
    }

    @Test fun moneyArrivingInSriLankaIsReceived() {
        val r = ReceiptParsers.parse(email("Nations Trust Bank <alerts@nationstrust.com>", "Inward remittance",
            "Your account 1234 has been credited with LKR 163,500.00 inward remittance."))!!
        assertEquals(Direction.Received, r.direction)
        assertEquals("LKR", r.currency)
    }

    @Test fun bankOffersAreNotPayments() {
        assertNull(ReceiptParsers.parse(email("CBQ <offers@cbq.qa>", "Earn QAR 500 cashback this weekend", "Earn up to QAR 500 cashback when you shop.")))
        assertNull(ReceiptParsers.parse(email("CBQ <alerts@cbq.qa>", "Your statement", "Your statement is ready. Balance QAR 12,000.00.")))
    }

    @Test fun remindersAndOffersAreNotPayments() {
        assertNull(ReceiptParsers.parse(email("Netflix <info@netflix.com>", "Your plan renews soon", "Your plan will renew on 5 January for QAR 39.00.")))
        assertNull(ReceiptParsers.parse(email("Uber <uber@uber.com>", "50% off your next 3 rides", "Save up to QAR 20 on rides this week.")))
        assertNull(ReceiptParsers.parse(email("Ooredoo <bill@ooredoo.qa>", "Upcoming payment", "Upcoming payment of QAR 300.00 is due on 30 Dec.")))
    }

    // ---- Salary and transfers ----

    private val salary = Income(7, "Salary", 15000.0, "QAR", 25, 1, LocalDate.of(2026, 1, 1))

    @Test fun salaryEmailMatchesSalaryInAccounts() {
        val got = Purchase(1, "Salary", Category.Other, 15000.0, LocalDate.of(2026, 12, 24), kind = MoveKind.In, accountId = 1)
        assertEquals(Moves.Fit.Sure, Moves.incomeFit(got, salary, rates))
        val odd = got.copy(amount = 14200.0, originalAmount = 14200.0)
        assertEquals(Moves.Fit.Maybe, Moves.incomeFit(odd, salary, rates))
        val other = got.copy(amount = 3000.0, originalAmount = 3000.0)
        assertEquals(Moves.Fit.No, Moves.incomeFit(other, salary, rates))
    }

    @Test fun salaryIsCountedOnceInTheBalance() {
        val acc = Account(1, "CBQ salary", AccountKind.Bank, "QAR", 1000.0, LocalDate.of(2026, 12, 1))
        val got = Purchase(1, "Salary", Category.Other, 15000.0, LocalDate.of(2026, 12, 25), kind = MoveKind.In, accountId = 1, incomeId = 7)
        val today = LocalDate.of(2026, 12, 26)
        assertEquals(16000.0, Money.balance(acc, listOf(got), listOf(salary), rates, today), 0.01)
        // Not matched: the email's money counts and there's no income set up.
        val unmatched = got.copy(incomeId = null)
        assertEquals(16000.0, Money.balance(acc, listOf(unmatched), emptyList(), rates, today), 0.01)
    }

    @Test fun transferHomePairsAndMovesMoney() {
        val cbq = Account(1, "CBQ", AccountKind.Bank, "QAR", 5000.0, LocalDate.of(2026, 12, 1))
        val ntb = Account(2, "Nations Trust", AccountKind.Bank, "LKR", 0.0, LocalDate.of(2026, 12, 1))
        val out = Purchase(10, "Transfer from CBQ", Category.Other, 2000.0, LocalDate.of(2026, 12, 10), kind = MoveKind.Out, accountId = 1)
        // At the bank's rate: a little under the market's 82.6 LKR per QAR.
        val inn = Purchase(11, "Money received", Category.Other, 163_500 * 0.0121, LocalDate.of(2026, 12, 11),
            kind = MoveKind.In, accountId = 2, currency = "LKR", originalAmount = 163_500.0)
        val pairs = Moves.pairTransfers(listOf(out, inn), listOf(out, inn), rates)
        assertEquals(1, pairs.size)
        assertEquals(81.75, pairs[0].rate, 0.01)
        val joined = listOf(out.copy(transferId = 10), inn.copy(transferId = 10))
        val today = LocalDate.of(2026, 12, 12)
        assertEquals(3000.0, Money.balance(cbq, joined, emptyList(), rates, today), 0.01)
        assertEquals(163_500.0, Money.balance(ntb, joined, emptyList(), rates, today), 0.01)
        // Neither half is spending.
        assertTrue(Moves.spending(joined, Book.Personal).isEmpty())
    }

    @Test fun transferNotPairedWhenAmountsDontFit() {
        val out = Purchase(10, "Transfer", Category.Other, 2000.0, LocalDate.of(2026, 12, 10), kind = MoveKind.Out, accountId = 1)
        val inn = Purchase(11, "Money", Category.Other, 50.0, LocalDate.of(2026, 12, 11), kind = MoveKind.In, accountId = 2, currency = "LKR", originalAmount = 4000.0)
        assertTrue(Moves.pairTransfers(listOf(out), listOf(inn), rates).isEmpty())
    }

    @Test fun companySpendingIsKeptApart() {
        val list = listOf(
            Purchase(1, "Talabat", Category.Food, 40.0, LocalDate.of(2026, 12, 3)),
            Purchase(2, "AWS", Category.Subscriptions, 300.0, LocalDate.of(2026, 12, 3), company = true),
            Purchase(3, "Salary", Category.Other, 15000.0, LocalDate.of(2026, 12, 3), kind = MoveKind.In),
        )
        assertEquals(listOf(1L), Moves.spending(list, Book.Personal).map { it.id })
        assertEquals(listOf(2L), Moves.spending(list, Book.Company).map { it.id })
    }

    // ---- Insights ----

    @Test fun heatmapMarksTheHeaviestDays() {
        val m = YearMonth.of(2026, 12)
        val list = (1..8).map { Purchase(it.toLong(), "Shop", Category.Food, it * 10.0, m.atDay(it)) }
        val map = Insights.heatmap(list, m)
        assertEquals(31, map.size)
        assertEquals(4, map[7].level)   // the 8th, most spent
        assertEquals(0, map[20].level)  // nothing spent
        assertTrue(map[0].level in 1..2)
    }

    @Test fun yearAndTopPlaces() {
        val list = listOf(
            Purchase(1, "Talabat", Category.Food, 40.0, LocalDate.of(2026, 3, 3)),
            Purchase(2, "Talabat", Category.Food, 60.0, LocalDate.of(2026, 5, 3)),
            Purchase(3, "Carrefour", Category.Groceries, 70.0, LocalDate.of(2026, 5, 9)),
            Purchase(4, "Old", Category.Other, 999.0, LocalDate.of(2025, 5, 9)),
        )
        val y = Insights.year(list, 2026, LocalDate.of(2026, 12, 18))
        assertEquals(170.0, y.total, 0.01)
        assertEquals(12, y.byMonth.size)
        assertEquals("Talabat", y.topPlaces.first().name)
        assertEquals(2, y.topPlaces.first().visits)
        assertEquals(999.0, y.lastYearTotal, 0.01)
    }

    @Test fun canIAffordLooksAtTheBudgetAndPace() {
        val today = LocalDate.of(2026, 12, 10)
        val list = listOf(Purchase(1, "Mall", Category.Shopping, 200.0, LocalDate.of(2026, 12, 5)))
        val yes = Insights.afford(list, mapOf(Category.Shopping to 1000.0), 100.0, Category.Shopping, today)
        assertEquals(true, yes.fits)
        assertEquals(800.0, yes.budgetLeft!!, 0.01)
        val no = Insights.afford(list, mapOf(Category.Shopping to 1000.0), 500.0, Category.Shopping, today)
        assertEquals(false, no.fits) // 200 now, on pace for 620, plus 500 is over 1000
        assertNull(Insights.afford(list, emptyMap(), 100.0, Category.Shopping, today).fits)
    }

    @Test fun weeklySummaryNamesBothSides() {
        val sunday = LocalDate.of(2026, 12, 20)
        val list = listOf(Purchase(1, "Talabat", Category.Food, 40.0, LocalDate.of(2026, 12, 16)), Purchase(2, "Uber", Category.Transport, 20.0, LocalDate.of(2026, 12, 9)))
        val w = Insights.week(list, sunday)
        assertEquals(LocalDate.of(2026, 12, 14), w.from)
        assertEquals(40.0, w.total, 0.01)
        assertEquals(20.0, w.lastWeek, 0.01)
        val comp = Insights.week(listOf(Purchase(3, "AWS", Category.Subscriptions, 300.0, LocalDate.of(2026, 12, 15), company = true)), sunday)
        val text = Insights.weekText(w, comp, "Acme", { "QAR %.2f".format(it) })
        assertTrue(text, text.contains("Personal: **QAR 40.00**"))
        assertTrue(text, text.contains("QAR 20.00 more than the week before"))
        assertTrue(text, text.contains("Acme: **QAR 300.00**"))
        assertFalse(text.contains("|"))
        assertNotNull(w.biggest)
    }
}
