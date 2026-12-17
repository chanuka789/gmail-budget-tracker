package com.chanuka.tally.ui.subscriptions

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.chanuka.tally.data.SampleData
import androidx.compose.material.icons.outlined.Autorenew
import com.chanuka.tally.ui.components.pressable
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import com.chanuka.tally.domain.formatQar
import com.chanuka.tally.ui.BottomBarSpace
import com.chanuka.tally.ui.LocalSnackbar
import com.chanuka.tally.ui.components.AnimatedAmount
import com.chanuka.tally.ui.components.BannerKind
import com.chanuka.tally.ui.components.MerchantLogo
import com.chanuka.tally.ui.components.Pill
import com.chanuka.tally.ui.components.ScreenTitle
import com.chanuka.tally.ui.components.SecondaryButton
import com.chanuka.tally.ui.components.Tally
import com.chanuka.tally.ui.components.TallyBanner
import com.chanuka.tally.ui.components.TallyCard
import com.chanuka.tally.ui.components.ThinDivider
import com.chanuka.tally.ui.components.enterOnce
import com.chanuka.tally.ui.theme.Warning
import kotlinx.coroutines.launch
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

private val renewFormat = DateTimeFormatter.ofPattern("d MMM")

@Composable
fun SubscriptionsScreen() {
    val tally = com.chanuka.tally.ui.LocalTally.current
    val all = tally.subscriptions
    val subs = all.filter { it.active }
    val ended = all.filter { !it.active }
    val monthly = subs.sumOf { it.monthlyAmount }
    val soon = subs.filter { ChronoUnit.DAYS.between(SampleData.today, it.nextRenewal) in 0..3 }
    var editing by remember { mutableStateOf<com.chanuka.tally.domain.Subscription?>(null) }
    var adding by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier.fillMaxSize().widthIn(max = Tally.MaxWidth),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = BottomBarSpace + 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item { ScreenTitle("Subscriptions", eyebrow = "${subs.size} active", modifier = Modifier.enterOnce(0)) }
        item {
            TallyCard(Modifier.enterOnce(1)) {
                Text("Every month", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                AnimatedAmount(monthly, MaterialTheme.typography.displayMedium)
                Spacer(Modifier.height(4.dp))
                Text("${formatQar(monthly * 12)} a year", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        soon.forEach { s ->
            item {
                Column(Modifier.enterOnce(2)) {
                    TallyBanner(
                        "${s.name} renews ${daysText(s.nextRenewal)}",
                        "${formatQar(tally.inQar(s.amount, s.currency))} on ${s.nextRenewal.format(renewFormat)}.",
                        kind = BannerKind.Warning,
                    )
                }
            }
        }
        if (subs.isEmpty()) {
            item {
                com.chanuka.tally.ui.components.StateMessage(
                    icon = androidx.compose.material.icons.Icons.Outlined.Autorenew,
                    title = "No subscriptions yet",
                    text = "Tally finds them in your receipts once a payment repeats. You can add one by hand too.",
                )
            }
        }
        if (subs.isNotEmpty()) item {
            TallyCard(Modifier.enterOnce(3), padding = 8.dp) {
                subs.forEachIndexed { i, s ->
                    if (i > 0) ThinDivider(Modifier.padding(start = 68.dp, end = 12.dp))
                    Row(Modifier.fillMaxWidth().pressable { if (!tally.isSample) editing = s }.padding(horizontal = 12.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        MerchantLogo(s.name, s.category, domain = s.domain)
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(s.name, style = MaterialTheme.typography.titleSmall)
                            Spacer(Modifier.height(4.dp))
                            val days = ChronoUnit.DAYS.between(SampleData.today, s.nextRenewal)
                            Pill(
                                "Renews ${daysText(s.nextRenewal)}",
                                if (days <= 3) Warning else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                if (s.currency == "QAR") formatQar(s.amount) else "${s.currency} ${"%,.2f".format(s.amount)}",
                                style = MaterialTheme.typography.titleSmall,
                            )
                            Text(s.cycle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
        item {
            SecondaryButton("Add a subscription", { adding = true }, Modifier.fillMaxWidth().enterOnce(4))
        }
        if (ended.isNotEmpty()) {
            item { com.chanuka.tally.ui.components.SectionHeader("Cancelled") }
            item {
                TallyCard(padding = 8.dp) {
                    ended.forEachIndexed { i, s ->
                        if (i > 0) ThinDivider(Modifier.padding(start = 68.dp, end = 12.dp))
                        Row(Modifier.fillMaxWidth().pressable { editing = s }.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            MerchantLogo(s.name, s.category, domain = s.domain)
                            Spacer(Modifier.width(14.dp))
                            Text(s.name, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                            Text("Cancelled", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
    if (adding) com.chanuka.tally.ui.sheets.SubscriptionSheet(null) { adding = false }
    editing?.let { s -> com.chanuka.tally.ui.sheets.SubscriptionSheet(s) { editing = null } }
}

private fun daysText(date: java.time.LocalDate): String {
    val d = ChronoUnit.DAYS.between(SampleData.today, date)
    return when {
        d <= 0L -> "today"
        d == 1L -> "tomorrow"
        else -> "in $d days"
    }
}
