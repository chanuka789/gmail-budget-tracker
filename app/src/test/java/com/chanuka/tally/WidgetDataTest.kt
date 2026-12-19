package com.chanuka.tally

import com.chanuka.tally.domain.*
import java.time.LocalDate
import java.time.YearMonth
import org.junit.Assert.*
import org.junit.Test

class WidgetDataTest {
    @Test fun renamedCategoryKeepsStoredPaymentsAndLimits() {
        val saved = Category.valueOf("Subscriptions")
        assertEquals("Subscriptions and AI", saved.label)
        assertEquals("Subscriptions", saved.name)
        assertSame(saved, Category.find("Subscriptions and AI"))
        val day = LocalDate.of(2026, 6, 7)
        val payment = Purchase(1, "Assistant", saved, 20.0, day)
        val summary = summarize(listOf(payment, payment.copy(id = 2, category = Category.Transport),
            payment.copy(id = 3, isWithdrawal = true)), YearMonth.from(day))
        assertEquals(40.0, summary.total, 0.001)
        assertEquals(0.5f, budgetUse(summary, mapOf(Category.Subscriptions to 40.0)).single().fraction, 0.001f)
    }
}
