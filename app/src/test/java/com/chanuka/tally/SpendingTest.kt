package com.chanuka.tally

import com.chanuka.tally.domain.Category
import com.chanuka.tally.domain.Purchase
import com.chanuka.tally.domain.budgetUse
import com.chanuka.tally.domain.changeVsLastMonth
import com.chanuka.tally.domain.formatQar
import com.chanuka.tally.domain.summarize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

class SpendingTest {
    private fun p(id: Long, cat: Category, amount: Double, date: String) =
        Purchase(id, "M$id", cat, amount, LocalDate.parse(date))

    private val data = listOf(
        p(1, Category.Food, 100.0, "2026-12-02"),
        p(2, Category.Food, 50.0, "2026-12-10"),
        p(3, Category.Transport, 30.0, "2026-12-05"),
        p(4, Category.Food, 200.0, "2026-11-03"),
        p(5, Category.Rent, 1500.0, "2026-11-20"),
    )

    @Test fun monthTotalOnlyCountsThatMonth() {
        val s = summarize(data, YearMonth.of(2026, 12))
        assertEquals(180.0, s.total, 0.001)
        assertEquals(Category.Food, s.byCategory.first().category)
        assertEquals(150.0, s.byCategory.first().amount, 0.001)
    }

    @Test fun changeComparesSameDaysOfLastMonth() {
        // Dec 1-10: 180. Nov 1-10: 200 (rent on the 20th is not counted). -10%.
        assertEquals(-10, changeVsLastMonth(data, LocalDate.parse("2026-12-10")))
    }

    @Test fun changeIsNullWithoutLastMonthSpending() {
        assertNull(changeVsLastMonth(data.filter { it.date.monthValue == 12 }, LocalDate.parse("2026-12-10")))
    }

    @Test fun budgetFractionUsesMonthSpending() {
        val s = summarize(data, YearMonth.of(2026, 12))
        val use = budgetUse(s, mapOf(Category.Food to 200.0, Category.Shopping to 100.0))
        assertEquals(0.75f, use.first { it.category == Category.Food }.fraction, 0.0001f)
        assertEquals(0f, use.first { it.category == Category.Shopping }.fraction, 0.0001f)
    }

    @Test fun formatsQarWithoutDecimals() {
        assertEquals("QAR 1,240", formatQar(1240.4))
    }
}

class PeriodTest {
    private fun p(id: Long, amount: Double, date: String) =
        Purchase(id, "M$id", Category.Food, amount, LocalDate.parse(date))

    private val data = listOf(
        p(1, 100.0, "2026-10-05"), p(2, 200.0, "2026-11-05"),
        p(3, 50.0, "2026-12-03"), p(4, 300.0, "2025-06-01"),
    )

    @Test fun pastMonthComparesWholePreviousMonth() {
        assertEquals(100, com.chanuka.tally.domain.changeForMonth(data, YearMonth.of(2026, 11), LocalDate.parse("2026-12-10")))
    }

    @Test fun yearSummaryAndMonthlyBars() {
        assertEquals(350.0, com.chanuka.tally.domain.summarizeYear(data, 2026).total, 0.001)
        val bars = com.chanuka.tally.domain.monthlyTotals(data, 2026)
        assertEquals(12, bars.size)
        assertEquals(200.0, bars[10], 0.001)
        assertEquals(0.0, bars[0], 0.001)
    }
}
