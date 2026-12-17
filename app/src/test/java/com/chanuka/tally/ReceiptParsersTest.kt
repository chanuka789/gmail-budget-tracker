package com.chanuka.tally

import com.chanuka.tally.data.gmail.MimeText
import com.chanuka.tally.domain.Category
import com.chanuka.tally.domain.parse.EmailIn
import com.chanuka.tally.domain.parse.ReceiptParsers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

// Made-up emails in the general shape of each sender. Real wording gets checked later.
class ReceiptParsersTest {
    private fun email(from: String, subject: String, text: String) = EmailIn("id", from, subject, text, 0L)

    @Test fun cbqCardAlert() {
        val r = ReceiptParsers.parse(email(
            "CBQ Alerts <alerts@cbq.qa>", "Card transaction",
            "Your CBQ card ending 4821 was used for QAR 214.75 at LULU HYPERMARKET on 02/12/2026.",
        ))!!
        assertEquals(214.75, r.amount, 0.001)
        assertEquals("QAR", r.currency)
        assertEquals("4821", r.cardLast4)
        assertEquals("Lulu Hypermarket", r.merchant)
        assertFalse(r.isWithdrawal)
    }

    @Test fun cbqAtmWithdrawalIsNotSpending() {
        val r = ReceiptParsers.parse(email("alerts@cbq.qa", "ATM", "Cash withdrawal of QAR 2,000.00 from ATM using card xxxx4821."))!!
        assertTrue(r.isWithdrawal)
        assertEquals(2000.0, r.amount, 0.001)
        assertEquals("ATM withdrawal", r.merchant)
    }

    @Test fun uberUsesTotalLine() {
        val r = ReceiptParsers.parse(email(
            "Uber Receipts <noreply@uber.com>", "Your Thursday evening trip with Uber",
            "Trip fare QAR 29.00\nBooking fee QAR 2.00\nTotal QAR 34.00\nTip QAR 3.00",
        ))!!
        assertEquals("Uber", r.merchant)
        assertEquals(Category.Transport, r.category)
        assertEquals(34.0, r.amount, 0.001)
    }

    @Test fun amountAfterNumber() {
        assertEquals(45.5 to "QAR", ReceiptParsers.findAmount("Total: 45.50 QAR"))
    }

    @Test fun unknownSenderReceiptIsNotConfident() {
        val r = ReceiptParsers.parse(email("\"Netflix\" <info@account.netflix.com>", "Your payment receipt", "Amount charged: USD 10.99"))!!
        assertEquals("Netflix", r.merchant)
        assertEquals("USD", r.currency)
        assertFalse(r.confident)
    }

    @Test fun newsletterIsIgnored() {
        assertNull(ReceiptParsers.parse(email("news@shop.com", "Big winter sale", "Up to 50% off this week only")))
    }

    @Test fun mimePrefersPlainTextAndDecodesBase64Url() {
        val enc = Base64.getUrlEncoder().withoutPadding().encodeToString("Total QAR 12.00".toByteArray())
        val html = Base64.getUrlEncoder().withoutPadding().encodeToString("<p>ignored</p>".toByteArray())
        val root = MimeText.Part("multipart/alternative", null, listOf(MimeText.Part("text/html", html), MimeText.Part("text/plain", enc)))
        assertEquals("Total QAR 12.00", MimeText.extract(root))
    }

    @Test fun htmlFallbackStripsTags() {
        val html = Base64.getUrlEncoder().withoutPadding().encodeToString("<style>x{}</style><p>Total&nbsp;QAR 9.00</p>".toByteArray())
        val text = MimeText.extract(MimeText.Part("text/html", html))
        assertNotNull(ReceiptParsers.findAmount(text))
        assertEquals("Total QAR 9.00", text)
    }
}
