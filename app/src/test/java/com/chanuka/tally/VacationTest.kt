package com.chanuka.tally

import com.chanuka.tally.domain.*
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class VacationTest {
    private val trip = Vacation("abc", "Tokyo", 10, 15, 2, 4000.0, 500.0, "Hotel",
        plans = listOf(PlanItem(11, "Rail", "Transport", 300.0, "Station")),
        payments = setOf(1L, 2L, 3L, 4L))

    @Test fun datesAndSavings() {
        assertEquals(6L, trip.days)
        assertEquals("Tomorrow", trip.status(9))
        assertEquals("Starts today", trip.status(10))
        assertEquals("Day 6", trip.status(15))
        assertEquals("Completed", trip.status(16))
        assertEquals(0.0, trip.remainingToSave(4200.0), 0.001)
    }

    @Test fun personalAdvanceBookingsCountOnce() {
        val p = Purchase(1, "Rail", Category.Transport, 230.0, LocalDate.ofEpochDay(5))
        val paid = trip.linked(listOf(p, p.copy(id = 2, company = true), p.copy(id = 3, isWithdrawal = true),
            p.copy(id = 4, kind = MoveKind.In), p.copy(id = 5))).sumOf { it.amount }
        assertEquals(230.0, paid, 0.001)
        assertEquals(300.0, trip.planned, 0.001)
        assertEquals(3270.0, trip.remainingToSave(paid), 0.001)
    }

    @Test fun roundTrip() {
        val trips = listOf(trip.copy(packing = listOf(PackingItem("Passport", true))), trip.copy(id = "second"))
        assertEquals(trips, Json.decodeFromString<List<Vacation>>(Json.encodeToString(trips)))
    }
}
