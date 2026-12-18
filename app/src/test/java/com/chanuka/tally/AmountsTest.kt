package com.chanuka.tally

import com.chanuka.tally.domain.Amounts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AmountsTest {
    private fun ok(text: String, v: Double, zero: Boolean = false, neg: Boolean = false) =
        assertEquals(text, v, Amounts.read(text, zero, neg)!!, 0.0001)

    @Test fun typedOnPhones() {
        ok("258.67", 258.67)
        ok("258. 67", 258.67)       // a space after the dot, as Chanuka's keyboard typed it
        ok(" 258.67 ", 258.67)
        ok("258,67", 258.67)
        ok("1,250.50", 1250.50)
        ok("1.250,50", 1250.50)
        ok("1 250", 1250.0)
        ok("12,480", 12480.0)
        ok("640,000", 640000.0)
        ok("1.250.000", 1250000.0)
        ok("QAR 74", 74.0)
        ok("٢٥٨٫٦٧", 258.67)
        ok(".5", 0.5)
        ok("10.", 10.0)
    }

    @Test fun zeroAndNegativeOnlyWhenAllowed() {
        assertNull(Amounts.read("0"))
        ok("0", 0.0, zero = true)
        assertNull(Amounts.read("-50"))
        ok("-50", -50.0, neg = true)
    }

    @Test fun notNumbers() {
        assertNull(Amounts.read(""))
        assertNull(Amounts.read("abc"))
        assertNull(Amounts.read("12a"))
        assertNull(Amounts.read("."))
    }
}
