package com.chanuka.tally.domain

import kotlinx.serialization.Serializable
import java.time.LocalDate

@Serializable
data class PlanItem(val day: Long, val title: String, val group: String, val cost: Double, val details: String)

@Serializable
data class PackingItem(val title: String, val done: Boolean = false)

@Serializable
data class Vacation(
    val id: String,
    val place: String,
    val start: Long,
    val end: Long,
    val people: Int,
    val budget: Double,
    val saved: Double,
    val notes: String,
    val plans: List<PlanItem> = emptyList(),
    val packing: List<PackingItem> = listOf("Travel documents", "Confirm accommodation", "Travel insurance", "Chargers").map { PackingItem(it) },
    val payments: Set<Long> = emptySet(),
) {
    val days get() = end - start + 1
    val planned get() = plans.sumOf { it.cost }
    fun linked(all: List<Purchase>) = all.filter {
        it.id in payments && !it.company && it.kind == MoveKind.Spend && !it.isWithdrawal
    }
    fun remainingToSave(spent: Double) = (budget - spent - saved).coerceAtLeast(0.0)
    fun status(today: Long = LocalDate.now().toEpochDay()) = when {
        today > end -> "Completed"
        today == start -> "Starts today"
        today > start -> "Day " + (today - start + 1)
        today + 1 == start -> "Tomorrow"
        else -> (start - today).toString() + " days to go"
    }
}
