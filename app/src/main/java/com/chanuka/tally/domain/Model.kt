package com.chanuka.tally.domain

import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth

/**
 * A spending category. The eight built-in ones have muted, warm colours that sit well beside
 * Crail; you can add your own with a name and a colour. [name] is what's saved with each payment
 * and never changes; [label] is what you see, and you can rename your own categories.
 */
class Category private constructor(val name: String, val label: String, val argb: Long, val custom: Boolean) {
    override fun equals(other: Any?) = other is Category && other.name == name
    override fun hashCode() = name.hashCode()
    override fun toString() = name
    /** Built-in categories first, in their usual order; your own after them. */
    val ordinal: Int get() = entries.indexOfFirst { it.name == name }.let { if (it < 0) Int.MAX_VALUE else it }

    companion object {
        val Food = Category("Food", "Food", 0xFFD08B40, false)
        val Groceries = Category("Groceries", "Groceries", 0xFF869659, false)
        val Transport = Category("Transport", "Transport", 0xFF627F97, false)
        val Subscriptions = Category("Subscriptions", "Subscriptions", 0xFF8F6B98, false)
        val Bills = Category("Bills", "Bills", 0xFF589A89, false)
        val Rent = Category("Rent", "Rent", 0xFFAA7452, false)
        val Shopping = Category("Shopping", "Shopping", 0xFFC7798F, false)
        val Other = Category("Other", "Other", 0xFF968F83, false)

        val builtIn: List<Category> = listOf(Food, Groceries, Transport, Subscriptions, Bills, Rent, Shopping, Other)

        /** Colours offered for a new category: warm tones that match the built-in ones. */
        val palette: List<Long> = listOf(0xFFD5714B, 0xFFB5895A, 0xFF7E9C6B, 0xFF4F8A8B, 0xFF6F7FB0, 0xFFA0729A, 0xFFC4677A, 0xFF8C7A6B, 0xFFB0A04A, 0xFF5E9E7A)

        @Volatile private var customs: List<Category> = emptyList()

        /** Every category: the built-in ones, then yours. */
        val entries: List<Category> get() = builtIn + customs

        /** Your own categories, as saved on the phone: (name, label, colour). */
        fun setCustom(list: List<Triple<String, String, Long>>) {
            customs = list.map { (n, l, c) -> Category(n, l, c, true) }
        }

        fun custom(name: String, label: String, argb: Long) = Category(name, label, argb, true)

        /** A saved name back to its category; Other when it's gone. */
        fun valueOf(name: String): Category = entries.firstOrNull { it.name == name } ?: Other

        /** Finds a category by its name or what it's called, ignoring case. */
        fun find(text: String?): Category? {
            val t = text?.trim().orEmpty()
            if (t.isEmpty()) return null
            return entries.firstOrNull { it.name.equals(t, true) || it.label.equals(t, true) }
        }
    }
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
