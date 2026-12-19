package com.chanuka.tally

import com.chanuka.tally.domain.*
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class PaymentSearchTest {
    @Test fun searchesOutsidePeriodAndRespectsExplicitFilters() {
        val old = Purchase(1, "Lulu", Category.valueOf("Groceries"), 1234.5,
            LocalDate.of(2024, 1, 1), summary = "Market", note = "Lunch", originalAmount = 340.0)
        val recent = old.copy(id = 2, merchant = "Taxi", category = Category.Transport,
            date = LocalDate.of(2026, 1, 1), summary = "", note = null, amount = 12.0, originalAmount = 12.0)
        fun search(q: String, c: Category? = null) = searchPayments(listOf(recent, old), listOf(recent), q, c)
        for (q in listOf("lUlU", "market", " lunch ", "1,234.50", "340")) assertEquals(listOf(old), search(q))
        assertEquals(listOf(recent), search(" "))
        assertTrue(search("Lulu", Category.Transport).isEmpty())
        assertEquals(Category.Food, old.category)
        assertEquals("Foods & groceries", old.category.label)
        assertEquals(1, Category.entries.count { it == old.category })
    }
}
