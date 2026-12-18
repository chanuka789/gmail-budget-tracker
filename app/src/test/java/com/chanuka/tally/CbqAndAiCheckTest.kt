package com.chanuka.tally

import com.chanuka.tally.domain.Category
import com.chanuka.tally.domain.Learning
import com.chanuka.tally.domain.ai.AiText
import com.chanuka.tally.domain.ai.Verify
import com.chanuka.tally.domain.parse.Direction
import com.chanuka.tally.domain.parse.EmailIn
import com.chanuka.tally.domain.parse.ParsedReceipt
import com.chanuka.tally.domain.parse.ReceiptParsers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// CBQ's alert formats, written out as text with a made-up card number and amounts.
class CbqAndAiCheckTest {
    private val from = "Commercialbank SMS Service <cbqsms@cbq.com.qa>"
    private fun cbq(text: String) = EmailIn("id", from, "Commercialbank SMS Service", text, 0L)

    private val foreign = "Debit Card **1234 was used for CAD 1.50 at Patreon* Membership at 03:18 04-Nov-26 Updated balance QAR 962.04 Enquiry 44490000"
    private val local = "Debit Card **1234 was used for QAR 8.95 at UBR* PENDING.UBER.CO at 09:29 17-Dec-26 Balance: QAR 277.11 Enquiry 44490000"
    private val salary = "Your salary has been credited to your SAV1 for QAR 6,000.00 at 13:48, 01-Nov-26 from KEO INTERNATIONAL"

    @Test fun foreignPaymentIsNotTheBalance() {
        val r = ReceiptParsers.parse(cbq(foreign))!!
        assertEquals(1.50, r.amount, 0.001)
        assertEquals("CAD", r.currency)
        assertEquals(962.04, r.balance!!, 0.001)
        assertEquals("1234", r.cardLast4)
        assertTrue(r.merchant.contains("Patreon", ignoreCase = true))
        assertFalse(r.isWithdrawal)
    }

    @Test fun uberPendingIsUberInTransport() {
        val r = ReceiptParsers.parse(cbq(local))!!
        assertEquals("Uber", r.merchant)
        assertEquals(Category.Transport, r.category)
        assertEquals("uber.com", com.chanuka.tally.domain.CardNames.of("UBR* PENDING.UBER.CO")!!.domain)
        assertTrue(com.chanuka.tally.data.sync.GmailSync.fromUber("Uber Receipts <noreply@uber.com>"))
        assertFalse(com.chanuka.tally.data.sync.GmailSync.fromUber(from))
    }

    @Test fun localPaymentWithBalanceLine() {
        val r = ReceiptParsers.parse(cbq(local))!!
        assertEquals(8.95, r.amount, 0.001)
        assertEquals("QAR", r.currency)
        assertEquals(277.11, r.balance!!, 0.001)
    }

    @Test fun salaryIsMoneyIn() {
        val r = ReceiptParsers.parse(cbq(salary))!!
        assertEquals(6000.0, r.amount, 0.001)
        assertEquals(Direction.Received, r.direction)
    }

    @Test fun cityExchangeIsCashNotSpending() {
        val r = ReceiptParsers.parse(cbq("Debit Card **1234 was used for QAR 2,050.00 at CITY EXCHANGE NAJMA at 18:02 02-Nov-26 Balance: QAR 4,100.00 Enquiry 44490000"))!!
        assertEquals(2050.0, r.amount, 0.001)
        assertTrue(r.isWithdrawal)
    }

    @Test fun quotedOlderAlertsAreIgnored() {
        val text = "$local\n\nOn 16 Dec 2026, Commercialbank SMS Service wrote:\n> Debit Card **1234 was used for QAR 450.00 at LULU at 10:00 16-Dec-26 Balance: QAR 286.06"
        val r = ReceiptParsers.parse(cbq(text))!!
        assertEquals(8.95, r.amount, 0.001)
    }

    @Test fun cbqSmsSenderIsCbq() {
        assertEquals("CBQ", com.chanuka.tally.domain.Duplicates.bankName(from))
    }

    // ---- DeepSeek's answer is checked against the email ----

    private fun ai(amount: Double, cur: String = "QAR", merchant: String = "Uber", cat: Category = Category.Transport, atm: Boolean = false) =
        AiText.AiReceipt(ParsedReceipt(merchant, amount, cur, cat, isWithdrawal = atm), false, "uber.com")

    @Test fun agreeingAnswersAreSure() {
        val rule = ReceiptParsers.parse(cbq(local))
        val out = Verify.combine(rule, ai(8.95), false, local)
        assertTrue(out.receipt!!.confident)
        assertEquals("Uber", out.receipt!!.merchant)
        assertEquals(Category.Transport, out.receipt!!.category)
        assertEquals(277.11, out.receipt!!.balance!!, 0.001)
    }

    @Test fun aiTakingTheBalanceIsOverruled() {
        val rule = ReceiptParsers.parse(cbq(foreign))
        val out = Verify.combine(rule, ai(962.04, "QAR", "Patreon", Category.Subscriptions), false, foreign)
        assertEquals(1.50, out.receipt!!.amount, 0.001)
        assertEquals("CAD", out.receipt!!.currency)
    }

    @Test fun disagreementIsLeftForYou() {
        val rule = ReceiptParsers.parse(cbq(local))
        val out = Verify.combine(rule, ai(9.95), false, local + " total 9.95")
        assertFalse(out.receipt!!.confident)
        assertNotNull(out.reason)
    }

    @Test fun aiSayingNoIsAskedNotDropped() {
        val rule = ReceiptParsers.parse(cbq(local))
        val out = Verify.combine(rule, null, true, local)
        assertNotNull(out.receipt)
        assertFalse(out.receipt!!.confident)
    }

    @Test fun aiAmountNotInTheEmailIsNotTrusted() {
        val text = "Your order is confirmed. We'll email you when it ships."
        val out = Verify.combine(null, ai(42.0, merchant = "Shop"), false, text)
        assertFalse(out.receipt!!.confident)
    }

    @Test fun nothingFoundStaysNothing() {
        assertNull(Verify.combine(null, null, true, "Your code is 482910").receipt)
    }

    // ---- Learning from edits ----

    @Test fun splitSharesComeBackAsExactAmounts() {
        val parts = Learning.shares(listOf(Triple("Groceries", 210.0, false), Triple("Shopping", 90.0, false)))
        val again = Learning.decode(Learning.encode(parts))
        assertEquals(2, again.size)
        val amounts = Learning.amountsFor(333.33, again)
        assertEquals(333.33, amounts.sum(), 0.0001)
        assertEquals(233.33, amounts[0], 0.011)
    }

    @Test fun splitOnlyOnASimilarBill() {
        assertTrue(Learning.splitFits(300.0, 330.0))
        assertFalse(Learning.splitFits(300.0, 699.0))
    }

    @Test fun brokenSplitTextIsIgnored() {
        assertTrue(Learning.decode("Groceries|0.5|0").isEmpty())
        assertTrue(Learning.decode("nonsense").isEmpty())
    }

    // ---- Refunds ----

    @Test fun shopRefundIsMoneyBack() {
        val r = ReceiptParsers.parse(EmailIn("r", "Uber Receipts <noreply@uber.com>", "Your refund from Uber",
            "We've issued a refund of QAR 8.95 for your trip on 17 December. It may take 5 to 7 days to show on your card.", 0L))!!
        assertTrue(r.refund)
        assertEquals(8.95, r.amount, 0.001)
    }

    @Test fun bankReversalIsMoneyBack() {
        val r = ReceiptParsers.parse(cbq("A refund of QAR 4.94 from UBER has been credited to your Debit Card **1234 at 11:02 18-Dec-26 Balance: QAR 282.05"))!!
        assertTrue(r.refund)
        assertEquals(4.94, r.amount, 0.001)
        assertEquals(282.05, r.balance!!, 0.001)
        assertEquals("UBER", r.merchant.uppercase())
    }

    @Test fun refundPolicyTextIsNotARefund() {
        val r = ReceiptParsers.parse(EmailIn("p", "Shop <orders@shop.com>", "Order confirmed",
            "Thanks for your order. Total paid QAR 120.00. Read our refund policy on our website.", 0L))
        assertFalse(r?.refund == true)
    }

    @Test fun aiRefundIsRead() {
        val a = AiText.readReceipt("""{"is_receipt": false, "direction": "refund", "merchant": "Amazon", "amount": 49.5, "currency": "QAR", "category": "Shopping"}""")
        assertTrue(a!!.receipt.refund)
        assertEquals(49.5, a.receipt.amount, 0.001)
    }
}
