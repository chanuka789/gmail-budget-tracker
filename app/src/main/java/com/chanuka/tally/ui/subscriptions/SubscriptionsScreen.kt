package com.chanuka.tally.ui.subscriptions

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chanuka.tally.domain.Subscription
import com.chanuka.tally.ui.LocalTally
import com.chanuka.tally.ui.components.AmountText
import com.chanuka.tally.ui.components.Badge
import com.chanuka.tally.ui.components.CircleButton
import com.chanuka.tally.ui.components.HeroCard
import com.chanuka.tally.ui.components.ListCard
import com.chanuka.tally.ui.components.ListRow
import com.chanuka.tally.ui.components.MerchantLogo
import com.chanuka.tally.ui.components.ScreenPaddingValues
import com.chanuka.tally.ui.components.ScreenTitle
import com.chanuka.tally.ui.components.SectionHeader
import com.chanuka.tally.ui.components.StateMessage
import com.chanuka.tally.ui.components.Tally
import com.chanuka.tally.ui.components.TallyCard
import com.chanuka.tally.ui.components.ThinDivider
import com.chanuka.tally.ui.components.enterOnce
import com.chanuka.tally.ui.components.money
import com.chanuka.tally.ui.components.shown
import com.chanuka.tally.ui.theme.LocalTallyColors
import com.chanuka.tally.ui.theme.Lucide
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

private val renewFormat = DateTimeFormatter.ofPattern("d MMM")

@Composable
fun SubscriptionsScreen() {
    val tally = LocalTally.current
    val c = LocalTallyColors.current
    val all = tally.subscriptions
    val subs = all.filter { it.active }.sortedBy { it.nextRenewal }
    val ended = all.filter { !it.active }
    val monthly = subs.sumOf { it.monthlyAmount }
    val next = subs.firstOrNull()
    var editing by remember { mutableStateOf<Subscription?>(null) }
    var adding by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier.fillMaxSize().widthIn(max = Tally.MaxWidth),
        contentPadding = ScreenPaddingValues,
        verticalArrangement = Arrangement.spacedBy(Tally.Gap),
    ) {
        item {
            ScreenTitle("Subscriptions", modifier = Modifier.enterOnce(0)) {
                com.chanuka.tally.ui.components.SideChip()
                CircleButton(Lucide.Plus, "Add a subscription", { adding = true })
            }
        }
        item {
            HeroCard(Modifier.enterOnce(1)) {
                Text("Monthly cost in ${com.chanuka.tally.domain.Display.currency}", style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp), color = c.soft)
                AmountText(monthly, Modifier.padding(top = 2.dp, bottom = 6.dp))
                Text("${shown(monthly * 12)} per year", style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp), color = c.soft)
            }
        }
        if (next != null) {
            item {
                TallyCard(Modifier.enterOnce(2), onClick = { editing = next }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        MerchantLogo(next.name, next.category, domain = next.domain)
                        Spacer(Modifier.width(13.dp))
                        Column(Modifier.weight(1f)) {
                            Text("Next renewal · ${next.name}", style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp), color = c.ink)
                            Text("${amountText(next)} on ${next.nextRenewal.format(renewFormat)}", style = MaterialTheme.typography.bodyMedium, color = c.soft, modifier = Modifier.padding(top = 2.dp))
                        }
                        val d = days(next.nextRenewal)
                        Badge(
                            daysShort(d),
                            ink = if (d <= 3) c.warnInk else c.soft,
                            bg = if (d <= 3) c.warnBg else c.segTrack,
                        )
                    }
                }
            }
        }
        if (subs.isEmpty()) {
            item {
                TallyCard(Modifier.enterOnce(3)) {
                    StateMessage(
                        Lucide.Repeat2, "No subscriptions yet",
                        "Tally finds them in your receipts once a payment repeats. You can add one by hand too.",
                        action = "Add a subscription", onAction = { adding = true },
                    )
                }
            }
        } else {
            item { SectionHeader("Active subscriptions", Modifier.enterOnce(3), trailing = subs.size.toString()) }
            item {
                ListCard(Modifier.enterOnce(4)) {
                    subs.forEachIndexed { i, s ->
                        if (i > 0) ThinDivider()
                        ListRow(
                            s.name,
                            subtitle = "Renews ${daysText(s.nextRenewal)}",
                            subtitleColor = if (days(s.nextRenewal) <= 3) c.warnInk else null,
                            leading = { MerchantLogo(s.name, s.category, domain = s.domain) },
                            value = amountText(s),
                            valueSub = s.cycle,
                            onClick = { editing = s },
                        )
                    }
                }
            }
        }
        if (ended.isNotEmpty()) {
            item { SectionHeader("Cancelled", trailing = ended.size.toString()) }
            item {
                ListCard {
                    ended.forEachIndexed { i, s ->
                        if (i > 0) ThinDivider()
                        ListRow(
                            s.name, subtitle = "Cancelled · tap to turn back on",
                            leading = { MerchantLogo(s.name, s.category, domain = s.domain) },
                            value = amountText(s), valueSub = s.cycle,
                            onClick = { editing = s },
                        )
                    }
                }
            }
        }
        item { Spacer(Modifier.height(4.dp)) }
    }
    if (adding) com.chanuka.tally.ui.sheets.SubscriptionSheet(null) { adding = false }
    editing?.let { s -> com.chanuka.tally.ui.sheets.SubscriptionSheet(s) { editing = null } }
}

private fun amountText(s: Subscription) = "${s.currency} " + if (s.amount % 1.0 == 0.0) money(s.amount) else "%,.2f".format(s.amount)

private fun days(date: LocalDate) = ChronoUnit.DAYS.between(LocalDate.now(), date)

private fun daysShort(d: Long) = when {
    d <= 0L -> "Today"
    d == 1L -> "Tomorrow"
    else -> "$d days"
}

private fun daysText(date: LocalDate): String {
    val d = days(date)
    return when {
        d <= 0L -> "today"
        d == 1L -> "tomorrow"
        else -> "in $d days"
    }
}
