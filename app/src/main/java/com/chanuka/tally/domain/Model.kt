package com.chanuka.tally.domain

import java.time.LocalDate
import java.time.YearMonth

enum class Category(val label: String, val argb: Long) {
    Food("Food", 0xFFD9963A),
    Groceries("Groceries", 0xFF8A9A4B),
    Transport("Transport", 0xFF6B84A3),
    Subscriptions("Subscriptions", 0xFF9A6E95),
    Bills("Bills", 0xFF7FA08A),
    Rent("Rent", 0xFF9C6B4E),
    Shopping("Shopping", 0xFFCB8A93),
    Other("Other", 0xFF9C958B),
}

data class Purchase(
    val id: Long,
    val merchant: String,
    val category: Category,
    /** Amount in QAR, the main currency. */
    val amount: Double,
    val date: LocalDate,
)

data class CategoryTotal(val category: Category, val amount: Double)

data class MonthSummary(
    val month: YearMonth,
    val total: Double,
    val byCategory: List<CategoryTotal>,
)

data class BudgetUse(val category: Category, val spent: Double, val limit: Double) {
    val fraction: Float get() = if (limit <= 0.0) 0f else (spent / limit).toFloat()
}
