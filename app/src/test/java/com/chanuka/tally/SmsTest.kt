package com.chanuka.tally

import com.chanuka.tally.domain.SmsPolicy
import com.chanuka.tally.domain.parse.Direction
import org.junit.Assert.*
import org.junit.Test

class SmsTest {
    private val alert = "Card 4321 used for QAR 125.50 at Market. Available balance: QAR 900.50"
    private val answer = """{"confirmed":true,"is_receipt":true,"direction":"spent","merchant":"Market","amount":125.50,"currency":"QAR","card_last4":"4321","category":"Groceries"}"""

    @Test fun exactSender() {
        assertEquals("CBQ", SmsPolicy.sender(" cbq "))
        assertEquals("+9741234", SmsPolicy.sender("+974 12-34"))
        assertNotEquals(SmsPolicy.sender("BANK"), SmsPolicy.sender("BANK-FAKE"))
    }

    @Test fun privateOrInvalid() {
        listOf("OTP 234567", "One-time password", "Verification code", "Payment declined",
            "Failed", "Pending", "Do not share", "رمز").forEach { assertNull(SmsPolicy.safeBody("$it $alert")) }
        assertNull(SmsPolicy.safeBody("Call me tomorrow"))
        assertNull(SmsPolicy.safeBody("Card payment available balance: QAR 900"))
    }

    @Test fun redactsBeforeProcessing() {
        val masked = SmsPolicy.safeBody("4111 1111 1111 4321 $alert me@example.org https://example.org")!!
        assertFalse(masked.contains("4111"))
        assertFalse(masked.contains("example"))
        assertTrue(masked.contains("4321"))
    }

    @Test fun validateAmountAndCurrency() {
        val body = SmsPolicy.safeBody(alert)!!
        assertFalse(SmsPolicy.forAnalysis(body).contains("900.50"))
        assertTrue(SmsPolicy.forAnalysis(body).contains("125.50"))
        assertEquals(125.50, SmsPolicy.validate(body,answer)!!.amount, 0.001)
        assertNull(SmsPolicy.validate(body,answer.replace("125.50","900.50")))
        assertNull(SmsPolicy.validate(body,answer.replace("QAR","USD")))
        assertNull(SmsPolicy.validate(body,answer.replace("true","false")))
        assertNull(SmsPolicy.validate(body,"{}"))
    }

    @Test fun creditAndRefund() {
        val text = "Salary credited 1,250.00 QAR"
        val result = SmsPolicy.validate(text, answer.replace("125.50","1250").replace("spent","received"))!!
        assertEquals(Direction.Received, result.direction)
        assertNull(result.cardLast4)
        assertTrue(SmsPolicy.validate("Refund QAR 125.50",answer.replace("spent","refund"))!!.refund)
    }
}
