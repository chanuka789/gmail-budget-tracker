package com.chanuka.tally.domain

import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth

/** Muted, warm category colours that sit well beside Crail. */
enum class Category(val label: String, val argb: Long) {
    Food("Food", 0xFFD08B40),
    Groceries("Groceries", 0xFF869659),
    Transport("Transport", 0xFF627F97),
    Subscriptions("Subscriptions", 0xFF8F6B98),
    Bills("Bills", 0xFF589A89),
    Rent("Rent", 0xFFAA7452),
    Shopping("Shopping", 0xFFC7798F),
    Other("Other", 0xFF968F83),
}

enum class Source(val label: String) { Email("Email"), Notification("Notification"), Manual("Added by you") }

data class Purchase(
    val id: Long,
    val merchant: String,
    val category: Category,
    /** Amount in QAR, the main currency. */
    val amount: Double,
    val date: LocalDate,
    val time: LocalTime = LocalTime.NOON,
    val sources: List<Source> = listOf(Source.Email),
    val sender: String = "",
    val summary: String = "",
    val cardLast4: String? = null,
    /** Amount and currency as charged, before conversion to QAR. */
    val originalAmount: Double = amount,
    val currency: String = "QAR",
    /** Cash taken out at an ATM: moves money to the cash wallet, so it isn't spending. */
    val isWithdrawal: Boolean = false,
    val accountId: Long? = null,
    val domain: String? = null,
    val needsCheck: Boolean = false,
    val note: String? = null,
    /** Gmail's id for the email, to open it in Gmail. */
    val gmailId: String? = null,
)

data class Subscription(
    val name: String,
    val category: Category,
    val monthlyAmount: Double,
    val nextRenewal: LocalDate,
    val cycle: String = "Monthly",
    val id: Long = 0,
    val domain: String? = null,
    val amount: Double = monthlyAmount,
    val currency: String = "QAR",
    val active: Boolean = true,
    val autoDetected: Boolean = false,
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
