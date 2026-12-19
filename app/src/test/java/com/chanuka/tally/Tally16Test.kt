package com.chanuka.tally

import com.chanuka.tally.domain.Account
import com.chanuka.tally.domain.AccountKind
import com.chanuka.tally.domain.Category
import com.chanuka.tally.domain.Deposit
import com.chanuka.tally.domain.Income
import com.chanuka.tally.domain.Money
import com.chanuka.tally.domain.MoveKind
import com.chanuka.tally.domain.Purchase
import com.chanuka.tally.domain.Savings
import com.chanuka.tally.domain.ai.AiText
import com.chanuka.tally.domain.ai.Verify
import com.chanuka.tally.domain.parse.Direction
import com.chanuka.tally.domain.parse.EmailIn
import com.chanuka.tally.domain.parse.ParsedReceipt
import com.chanuka.tally.domain.parse.ReceiptParsers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

// Tally 1.6.0: exchange payments are money sent home, "paid you" is money in, deposits take money off an account,
// and the monthly saving goal. Emails are written out with made-up names, card numbers and amounts.
class Tally16Test {
    private val cbqFrom = "Commercialbank SMS Service <cbqsms@cbq.com.qa>"
    private fun cbq(text: String) = EmailIn("id", cbqFrom, "Commercialbank SMS Service", text, 0L)
    private val unimoni = "Debit Card **1234\nwas used for QAR 4,070.00\nat Unimoni Exchange LLC\nat 17:47\n30-Sep-26\nBalance: QAR 870.37\nEnquiry 44490000"

    @Test fun unimoniIsMoneySentHomeNotCash() {
        val r = ReceiptParsers.parse(cbq(unimoni))!!
        assertEquals(Direction.Sent, r.direction)
        assertFalse(r.isWithdrawal)
        assertEquals(4070.0, r.amount, 0.001)
        assertEquals("QAR", r.currency)
        assertEquals("1234", r.cardLast4)
        assertTrue(r.merchant.contains("Unimoni", ignoreCase = true))
    }

    @Test fun cityExchangeStaysCash() {
        val r = ReceiptParsers.parse(cbq("Debit Card **1234 was used for QAR 2,050.00 at CITY EXCHANGE NAJMA at 18:02 02-Nov-26 Balance: QAR 4,100.00"))!!
        assertTrue(r.isWithdrawal)
        assertEquals(Direction.Spent, r.direction)
    }

    @Test fun exchangeNamesAreKnown() {
        listOf("Unimoni Exchange LLC", "AL ZAMAN EXCHANGE", "Lulu Exchange Co", "Western Union", "Al Dar Exchange Works").forEach {
            assertTrue(it, ReceiptParsers.isRemittance(it))
        }
        listOf("City Exchange Najma", "LuLu Hypermarket", "Uber", "Al Dar Properties", "Al Fardan Jewellery").forEach {
            assertFalse(it, ReceiptParsers.isRemittance(it))
        }
    }

    @Test fun deepSeekCantTurnMoneySentHomeIntoCash() {
        val rule = ReceiptParsers.parse(cbq(unimoni))!!
        val ai = AiText.AiReceipt(ParsedReceipt("ATM withdrawal", 4070.0, "QAR", Category.Other, isWithdrawal = true), false, null)
        val out = Verify.combine(rule, ai, false, unimoni)
        assertEquals(Direction.Sent, out.receipt!!.direction)
        assertFalse(out.receipt!!.isWithdrawal)
        assertTrue(out.receipt!!.confident)
        assertEquals(870.37, out.receipt!!.balance!!, 0.001)
    }

    @Test fun splitwisePaidYouIsMoneyIn() {
        val e = EmailIn("s", "Splitwise <hello@splitwise.com>", "Asha Perera paid you QAR23.77 on Splitwise",
            "Asha Perera paid you QAR23.77\nYou are all settled up.", 0L)
        val r = ReceiptParsers.parse(e)!!
        assertEquals(Direction.Received, r.direction)
        assertEquals(23.77, r.amount, 0.001)
        assertEquals("QAR", r.currency)
        assertEquals("Asha Perera", r.merchant)
        val ai = AiText.AiReceipt(ParsedReceipt("Asha Perera", 23.77, "QAR", Category.Other), false, null)
        assertEquals(Direction.Received, Verify.combine(r, ai, false, e.text).receipt!!.direction)
    }

    @Test fun youPaidSomeoneIsNotMoneyIn() {
        val e = EmailIn("s", "Splitwise <hello@splitwise.com>", "You paid Asha Perera QAR10.00", "You paid Asha Perera QAR10.00 on Splitwise.", 0L)
        val r = ReceiptParsers.parse(e)
        assertTrue(r == null || r.direction != Direction.Received)
    }

    @Test fun depositTakesMoneyOffTheAccountItCameFrom() {
        val start = LocalDate.of(2026, 1, 1)
        val today = LocalDate.of(2026, 12, 19)
        val ntb = Account(2, "Nations Trust", AccountKind.Bank, "LKR", 1_000_000.0, start)
        val other = Account(3, "ComBank Flash", AccountKind.Bank, "LKR", 50_000.0, start)
        val fd = Deposit(1, "Dialog Finance PLC", "LKR", 777_000.0, 11.18, LocalDate.of(2026, 4, 7), LocalDate.of(2027, 4, 7), fromAccountId = 2)
        val old = Deposit(2, "Old FD", "LKR", 100_000.0, 10.0, LocalDate.of(2025, 4, 7), LocalDate.of(2027, 4, 7), fromAccountId = null)
        val all = listOf(ntb, other)
        assertEquals(223_000.0, Money.balance(ntb, emptyList(), emptyList(), emptyMap(), today, all, deposits = listOf(fd, old)), 0.01)
        assertEquals(50_000.0, Money.balance(other, emptyList(), emptyList(), emptyMap(), today, all, deposits = listOf(fd, old)), 0.01)
        // Before its start date nothing has moved yet.
        assertEquals(1_000_000.0, Money.balance(ntb, emptyList(), emptyList(), emptyMap(), LocalDate.of(2026, 3, 1), all, deposits = listOf(fd)), 0.01)
    }

    @Test fun monthlySavingCountsMoneyInMinusSpending() {
        val today = LocalDate.of(2026, 12, 15)
        val salary = Income(1, "Salary", 6_000.0, "QAR", 1, 1, LocalDate.of(2026, 1, 1))
        val spending = listOf(
            Purchase(1, "Rent", Category.Other, 1_600.0, LocalDate.of(2026, 12, 7)),
            Purchase(2, "ATM", Category.Other, 2_000.0, LocalDate.of(2026, 12, 7), isWithdrawal = true),
            Purchase(3, "Last month", Category.Food, 900.0, LocalDate.of(2026, 11, 30)),
            Purchase(4, "Refund", Category.Shopping, -100.0, LocalDate.of(2026, 12, 9)),
        )
        val received = listOf(
            Purchase(5, "Asha", Category.Other, 23.77, LocalDate.of(2026, 12, 5), kind = MoveKind.In),
            Purchase(6, "Transfer from CBQ", Category.Other, 500.0, LocalDate.of(2026, 12, 5), kind = MoveKind.In, transferId = 9),
        )
        val m = Savings.month(2_000.0, spending, received, listOf(salary), emptyMap(), today)
        assertEquals(6_023.77, m.moneyIn, 0.001)
        assertEquals(1_500.0, m.spent, 0.001)
        assertEquals(4_523.77, m.saved, 0.001)
        assertTrue(m.reached)
        assertEquals(2_523.77, m.canSpend, 0.001)
        assertEquals(16, m.daysLeft)
    }
}
