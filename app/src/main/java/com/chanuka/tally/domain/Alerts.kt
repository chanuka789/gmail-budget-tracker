package com.chanuka.tally.domain

import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit

/** Something worth a notification. [key] makes sure each one is sent only once. */
data class Alert(val key: String, val kind: String, val title: String, val text: String)

object Alerts {
    /** At 80% and at 100% of a category's budget, once each per month. */
    fun budgets(purchases: List<Purchase>, budgets: Map<Category, Double>, month: YearMonth): List<Alert> {
        val s = summarize(purchases, month)
        return budgetUse(s, budgets).mapNotNull { b ->
            val level = when { b.fraction >= 1f -> 100; b.fraction >= 0.8f -> 80; else -> return@mapNotNull null }
            val left = b.limit - b.spent
            Alert(
                "budget:$month:${b.category.name}:$level", "Budget",
                if (level == 100) "${b.category.label} budget used up" else "${b.category.label} at $level%",
                if (level == 100) "You've spent ${formatQar(b.spent)} of ${formatQar(b.limit)} this month."
                else "${formatQar(left)} left for the rest of the month.",
            )
        }
    }

    /** Three days before a subscription renews. */
    fun renewals(subs: List<Subscription>, today: LocalDate): List<Alert> = subs
        .filter { it.active && ChronoUnit.DAYS.between(today, it.nextRenewal) in 0..3 }
        .map { s ->
            val d = ChronoUnit.DAYS.between(today, s.nextRenewal)
            Alert(
                "renew:${s.name}:${s.nextRenewal}", "Renewal",
                "${s.name} renews ${if (d == 0L) "today" else if (d == 1L) "tomorrow" else "in $d days"}",
                "${s.currency} ${"%,.2f".format(s.amount)} on ${s.nextRenewal.dayOfMonth} ${s.nextRenewal.month.name.lowercase().replaceFirstChar { it.uppercase() }}.",
            )
        }

    /** A week before a fixed deposit matures. */
    fun deposits(deposits: List<Deposit>, today: LocalDate): List<Alert> = deposits
        .filter { ChronoUnit.DAYS.between(today, it.maturity) in 0..7 }
        .map { d ->
            Alert(
                "deposit:${d.id}:${d.maturity}", "Deposit",
                "${d.bank} deposit matures soon",
                "${d.currency} ${"%,.0f".format(Money.atMaturity(d))} on ${d.maturity}. Decide whether to renew it.",
            )
        }

    /** A bill coming up: from [Bill.remindDaysBefore] days before it's due, and on the day. */
    fun bills(bills: List<Bill>, today: LocalDate): List<Alert> = bills
        .filter { ChronoUnit.DAYS.between(today, it.due) in 0..it.remindDaysBefore.toLong() }
        .map { b ->
            val d = ChronoUnit.DAYS.between(today, b.due)
            Alert(
                "bill:${b.id}:${b.due}", "Bill",
                "${b.name} is due ${if (d == 0L) "today" else if (d == 1L) "tomorrow" else "in $d days"}",
                "${b.currency} ${"%,.2f".format(b.amount)} on ${b.due.dayOfMonth} ${b.due.month.name.lowercase().replaceFirstChar { it.uppercase() }}.",
            )
        }
}
