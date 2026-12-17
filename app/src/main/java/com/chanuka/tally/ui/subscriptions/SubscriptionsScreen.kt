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
    val subs = SampleData.subscriptions
    val monthly = subs.sumOf { it.monthlyAmount }
    val soon = subs.filter { ChronoUnit.DAYS.between(SampleData.today, it.nextRenewal) <= 3 }
    val snackbar = LocalSnackbar.current
    val scope = rememberCoroutineScope()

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
                        "${formatQar(s.monthlyAmount)} on ${s.nextRenewal.format(renewFormat)}.",
                        kind = BannerKind.Warning,
                    )
                }
            }
        }
        item {
            TallyCard(Modifier.enterOnce(3), padding = 8.dp) {
                subs.forEachIndexed { i, s ->
                    if (i > 0) ThinDivider(Modifier.padding(start = 68.dp, end = 12.dp))
                    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        MerchantLogo(s.name, s.category)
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
                            Text(formatQar(s.monthlyAmount), style = MaterialTheme.typography.titleSmall)
                            Text(s.cycle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
        item {
            SecondaryButton(
                "Add a subscription",
                { scope.launch { snackbar.showSnackbar("Adding by hand comes in a later step") } },
                Modifier.fillMaxWidth().enterOnce(4),
            )
        }
    }
}

private fun daysText(date: java.time.LocalDate): String {
    val d = ChronoUnit.DAYS.between(SampleData.today, date)
    return when {
        d <= 0L -> "today"
        d == 1L -> "tomorrow"
        else -> "in $d days"
    }
}
