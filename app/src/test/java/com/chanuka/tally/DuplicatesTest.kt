package com.chanuka.tally

import com.chanuka.tally.domain.Account
import com.chanuka.tally.domain.AccountKind
import com.chanuka.tally.domain.Category
import com.chanuka.tally.domain.Duplicates
import com.chanuka.tally.domain.Money
import com.chanuka.tally.domain.MoveKind
import com.chanuka.tally.domain.Moves
import com.chanuka.tally.domain.NO_ACCOUNT
import com.chanuka.tally.domain.Purchase
import com.chanuka.tally.domain.Source
import com.chanuka.tally.domain.parse.EmailIn
import com.chanuka.tally.domain.parse.ReceiptParsers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

/**
 * One purchase saved twice, real repeats kept apart, and which account each payment lands on.
 * Every sample is made up, shaped like the cases in your screenshots.
 */
class DuplicatesTest {
    private val rates = mapOf("QAR" to 1.0, "LKR" to 0.0121, "USD" to 3.64)
    private var next = 1L
    private fun p(
        merchant: String, amount: Double, day: Int, time: String = "12:00", sender: String = merchant, subject: String = "Your receipt",
        month: Int = 12, category: Category = Category.Other, domain: String? = null, card: String? = null, currency: String = "QAR",
        original: Double = amount, kind: MoveKind = MoveKind.Spend, accountId: Long? = null,
    ) = Purchase(
        next++, merchant, category, amount, LocalDate.of(2026, month, day), LocalTime.parse(time), listOf(Source.Email), sender, subject,
        card, original, currency, domain = domain, kind = kind, accountId = accountId,
    )

    private fun sure(list: List<Purchase>) = Duplicates.find(list).filter { it.level == Duplicates.Level.Sure }
    private fun maybe(list: List<Purchase>) = Duplicates.find(list).filter { it.level == Duplicates.Level.Maybe }

    // ---- Uber: the CBQ alert and the Uber receipt are one ride; two rides at one price stay two ----

    @Test fun uberCardAlertAndReceiptAreOneRide() {
        val bank = p("Ubr* Pending.Uber.Com", 4.94, 16, "21:04", sender = "CBQ", subject = "Card transaction alert", card = "4821")
        val uber = p("Uber", 4.94, 16, "21:02", sender = "Uber Receipts", subject = "Your Wednesday evening trip with Uber", domain = "uber.com")
        val found = sure(listOf(bank, uber))
        assertEquals(1, found.size)
        // The Uber receipt stays (its name and logo); the bank's card digits go with it, so the account still pays.
        assertEquals(uber.id, found[0].keep.id)
        assertEquals(bank.id, found[0].drop.id)
    }

    @Test fun twoRidesAtOnePriceOnTwoDaysStayTwo() {
        val a = p("Uber", 5.93, 9, "08:10", sender = "Uber Receipts", subject = "Your Monday morning trip with Uber", month = 11, domain = "uber.com")
        val b = p("Uber", 5.93, 10, "08:12", sender = "Uber Receipts", subject = "Your Tuesday morning trip with Uber", month = 11, domain = "uber.com")
        assertTrue(Duplicates.find(listOf(a, b)).isEmpty())
    }

    @Test fun twoRidesWithTheirTwoCardAlertsBecomeTwoNotOne() {
        val ride1 = p("Uber", 5.93, 9, "08:10", sender = "Uber Receipts", subject = "Your Monday morning trip with Uber", month = 11, domain = "uber.com")
        val ride2 = p("Uber", 5.93, 10, "08:12", sender = "Uber Receipts", subject = "Your Tuesday morning trip with Uber", month = 11, domain = "uber.com")
        val alert1 = p("Ubr* Pending.Uber.Com", 5.93, 9, "08:14", sender = "CBQ", subject = "Card transaction alert", month = 11, card = "4821")
        val alert2 = p("Ubr* Pending.Uber.Com", 5.93, 10, "08:15", sender = "CBQ", subject = "Card transaction alert", month = 11, card = "4821")
        val found = sure(listOf(ride1, ride2, alert1, alert2))
        assertEquals(2, found.size)
        // Each alert joins the ride of its own day.
        assertTrue(found.any { it.keep.id == ride1.id && it.drop.id == alert1.id })
        assertTrue(found.any { it.keep.id == ride2.id && it.drop.id == alert2.id })
    }

    @Test fun twoCardAlertsAreTwoCharges() {
        val a = p("Carrefour", 45.0, 3, "10:00", sender = "CBQ", subject = "Card transaction alert", card = "4821")
        val b = p("Carrefour", 45.0, 3, "18:30", sender = "CBQ", subject = "Card transaction alert", card = "4821")
        assertTrue(Duplicates.find(listOf(a, b)).isEmpty())
    }

    // ---- Shops: one order's emails, any shop ----

    @Test fun centrepointOrderEmailsBecomeOneAndBabyShopIsAsked() {
        val placed = p("Centrepoint", 280.0, 26, "20:00", sender = "Centrepoint", subject = "Your order 70012345 is confirmed", month = 11, category = Category.Shopping)
        val delivered = p("Centrepoint", 280.0, 27, "11:00", sender = "Centrepoint", subject = "Your order 70012345 has been delivered", month = 11, category = Category.Shopping)
        val invoice = p("Centrepoint", 280.0, 27, "11:05", sender = "Centrepoint", subject = "Invoice for your order 70012345", month = 11, category = Category.Shopping)
        val paid = p("Centrepoint", 280.0, 27, "11:06", sender = "Centrepoint", subject = "Payment received for order 70012345", month = 11, category = Category.Shopping)
        val bank = p("Baby Shop WLL", 280.0, 26, "20:01", sender = "CBQ", subject = "Card transaction alert", month = 11, card = "4821")
        val all = listOf(placed, delivered, invoice, paid, bank)
        val joined = sure(all)
        // The four Centrepoint emails are one order: three join, and the first one is what stays.
        assertEquals(3, joined.size)
        assertTrue(joined.none { it.drop.id == placed.id })
        assertEquals(setOf(delivered.id, invoice.id, paid.id), joined.map { it.drop.id }.toSet())
        // The bank names the shop differently, so Tally asks instead of guessing.
        val ask = maybe(all)
        assertEquals(1, ask.size)
        assertEquals(setOf(placed.id, bank.id), setOf(ask[0].keep.id, ask[0].drop.id))
    }

    @Test fun luluCopiesJoinWhateverCategoryEachGot() {
        val bank = p("LULU HYPERMARKET DOHA QA", 699.0, 24, "17:40", sender = "CBQ", subject = "Card transaction alert", month = 11, card = "4821")
        val receipt = p("LuLu Hypermarket", 699.0, 24, "17:45", sender = "LuLu Hypermarket", subject = "Your e-receipt", month = 11, category = Category.Groceries)
        val order = p("LuLu Hypermarket", 699.0, 24, "17:46", sender = "LuLu Hypermarket", subject = "Your order is confirmed", month = 11, category = Category.Shopping)
        val found = sure(listOf(bank, receipt, order))
        // Three copies of one shop: two join the e-receipt, whatever category each was filed in.
        assertEquals(2, found.size)
        assertEquals(setOf(bank.id, order.id), found.map { it.drop.id }.toSet())
        assertTrue(maybe(listOf(bank, receipt, order)).isEmpty())
    }

    @Test fun differentOrderNumbersAreDifferentOrders() {
        val a = p("Noon", 120.0, 5, "10:00", sender = "Noon", subject = "Order 51200001 confirmed")
        val b = p("Noon", 120.0, 5, "10:05", sender = "Noon", subject = "Order 51200002 confirmed")
        assertTrue(Duplicates.find(listOf(a, b)).isEmpty())
    }

    @Test fun keepBothIsRemembered() {
        val bank = p("Ubr* Pending.Uber.Com", 4.94, 16, sender = "CBQ", card = "4821", subject = "Card transaction alert")
        val uber = p("Uber", 4.94, 16, sender = "Uber Receipts", domain = "uber.com")
        val key = com.chanuka.tally.domain.Matcher.pairKey(bank, uber)
        assertTrue(Duplicates.find(listOf(bank, uber), setOf(key)).isEmpty())
    }

    @Test fun moneyReceivedAndCashAreNeverJoined() {
        val inn = p("Salary", 15000.0, 25, sender = "CBQ", kind = MoveKind.In)
        val other = p("Salary", 15000.0, 25, sender = "HR", kind = MoveKind.In)
        assertTrue(Duplicates.find(listOf(inn, other)).isEmpty())
    }

    // ---- Picking the right emails ----

    @Test fun anOrdersLaterEmailsAreNotPayments() {
        fun e(subject: String) = EmailIn("x", "Centrepoint <orders@centrepointstores.com>", subject, "Order total: QAR 280.00 Paid by card", 1_700_000_000_000)
        assertNull(ReceiptParsers.parse(e("Your order is on its way")))
        assertNull(ReceiptParsers.parse(e("Your order has been shipped")))
        assertNull(ReceiptParsers.parse(e("Your order was cancelled")))
        assertNull(ReceiptParsers.parse(e("Rate your order")))
    }

    @Test fun bankBalanceIsReadButNeverTakenAsThePayment() {
        val r = ReceiptParsers.parse(EmailIn("x", "CBQ Alerts <alerts@cbq.qa>", "Card transaction alert",
            "Available balance: QAR 12,480.50. Your card ending 4821 was used for QAR 45.00 at CARREFOUR on 03/12/2026.", 1_700_000_000_000))!!
        assertEquals(45.0, r.amount, 0.001)
        assertEquals(12480.50, r.balance!!, 0.001)
    }

    @Test fun subjectShapeIgnoresDatesAndNumbers() {
        assertEquals(Duplicates.subjectShape("Your Thursday evening trip with Uber"), Duplicates.subjectShape("Your Monday morning trip with Uber"))
        assertEquals(Duplicates.subjectShape("Order 123 on 9 Nov"), Duplicates.subjectShape("Order 456 on 10 Dec"))
    }

    // ---- Which account a payment lands on ----

    private val cbq = Account(1, "CBQ salary", AccountKind.Bank, "QAR", 10_000.0, LocalDate.of(2026, 12, 1), cardLast4 = "4821", primary = true)
    private val cbqSavings = Account(2, "CBQ savings", AccountKind.Bank, "QAR", 25_000.0, LocalDate.of(2026, 12, 1))
    private val ntb = Account(3, "Nations Trust", AccountKind.Bank, "LKR", 100_000.0, LocalDate.of(2026, 12, 1), primary = true)
    private val flash = Account(4, "Commercial Bank Flash", AccountKind.Bank, "LKR", 50_000.0, LocalDate.of(2026, 12, 1))
    private val cash = Account(5, "Cash wallet", AccountKind.Cash, "QAR", 300.0, LocalDate.of(2026, 12, 1))
    private val all = listOf(cbq, cbqSavings, ntb, flash, cash)

    @Test fun eachPaymentLandsOnTheRightAccount() {
        // Card digits first.
        assertEquals(cbq, Money.accountOf(p("Carrefour", 45.0, 3, sender = "CBQ", card = "4821"), all))
        // No digits: a QAR or USD payment comes off the main CBQ account, an LKR one off the main LKR account.
        assertEquals(cbq, Money.accountOf(p("Uber", 22.0, 3, sender = "Uber Receipts"), all))
        assertEquals(cbq, Money.accountOf(p("OpenAI", 72.8, 3, currency = "USD", original = 20.0, sender = "OpenAI"), all))
        assertEquals(ntb, Money.accountOf(p("Keells", 2.42, 3, currency = "LKR", original = 2000.0, sender = "Nations Trust"), all))
        assertEquals(ntb, Money.accountOf(p("Dialog", 1.21, 3, currency = "LKR", original = 1000.0, sender = "Dialog"), all))
        // Chosen by hand wins, and "not from any account" stays off every balance.
        assertEquals(flash, Money.accountOf(p("Keells", 2.42, 3, currency = "LKR", original = 2000.0, accountId = 4), all))
        assertNull(Money.accountOf(p("Gift", 50.0, 3, accountId = NO_ACCOUNT), all))
        // With no main account, a payment without digits lands nowhere and is listed to place.
        val noMain = all.map { it.copy(primary = false) }
        val loose = p("Uber", 22.0, 3, sender = "Uber Receipts")
        assertNull(Money.accountOf(loose, noMain))
        assertEquals(listOf(loose), Money.offAccount(listOf(loose), noMain))
    }

    @Test fun balancesMoveOnceForEveryKindOfMoney() {
        val today = LocalDate.of(2026, 12, 20)
        val rows = listOf(
            p("Carrefour", 45.0, 3, sender = "CBQ", card = "4821"),                                        // -45 CBQ
            p("OpenAI", 72.8, 4, currency = "USD", original = 20.0, sender = "OpenAI"),                  // -72.80 CBQ (QAR at the time)
            p("Keells", 24.2, 5, currency = "LKR", original = 2000.0, sender = "Nations Trust"),          // -2000 LKR NTB
            p("Transfer to Nations Trust", 2000.0, 6, sender = "CBQ", kind = MoveKind.Out).copy(transferId = 99), // -2000 CBQ
            p("Transfer from CBQ", 1978.35, 7, currency = "LKR", original = 163_500.0, sender = "Nations Trust", kind = MoveKind.In).copy(transferId = 99), // +163,500 NTB
            p("Transfer charge", 15.0, 6, sender = "CBQ", category = Category.Fees),                     // -15 CBQ
            p("ATM withdrawal", 200.0, 8, sender = "CBQ", card = "4821").copy(isWithdrawal = true),       // -200 CBQ, +200 cash
        )
        assertEquals(10_000 - 45 - 72.8 - 2000 - 15 - 200, Money.balance(cbq, rows, emptyList(), rates, today, all), 0.01)
        assertEquals(100_000 - 2000 + 163_500.0, Money.balance(ntb, rows, emptyList(), rates, today, all), 0.01)
        assertEquals(300 + 200.0, Money.balance(cash, rows, emptyList(), rates, today, all), 0.01)
        assertEquals(25_000.0, Money.balance(cbqSavings, rows, emptyList(), rates, today, all), 0.01)
    }

    @Test fun transferBetweenTwoOwnAccountsInOneCurrencyPairsAndRecordsTheFee() {
        val out = p("Transfer from CBQ", 5000.0, 10, sender = "CBQ", kind = MoveKind.Out, subject = "Own account transfer", accountId = 1)
        val inn = p("Money received at CBQ", 4990.0, 10, sender = "CBQ", kind = MoveKind.In, accountId = 2)
        val pairs = Moves.pairTransfers(listOf(out, inn), listOf(out, inn), rates, all)
        assertEquals(1, pairs.size)
        // Money from someone else, same amount, no own-account wording, no known account: not a transfer of yours.
        val a = p("Transfer from CBQ", 5000.0, 10, sender = "CBQ", kind = MoveKind.Out, subject = "Transfer sent")
        val b = p("Money received at CBQ", 5000.0, 11, sender = "CBQ", kind = MoveKind.In, subject = "Account credited")
        assertTrue(Moves.pairTransfers(listOf(a, b), listOf(a, b), rates, listOf(cbq.copy(primary = false))).isEmpty())
    }

    @Test fun theBanksBalanceIsComparedWithTallys() {
        val alert = p("Carrefour", 45.0, 3, "10:00", sender = "CBQ", card = "4821").copy(balanceAfter = 9_955.0)
        val ok = Money.checks(all, listOf(alert), emptyList(), rates).single { it.account.id == 1L }
        assertTrue(!ok.off)
        val missing = p("Carrefour", 45.0, 4, "10:00", sender = "CBQ", card = "4821").copy(balanceAfter = 9_810.0)
        val off = Money.checks(all, listOf(alert, missing), emptyList(), rates).single { it.account.id == 1L }
        assertTrue(off.off)
        assertEquals(-100.0, off.gap, 0.01)
    }
}
