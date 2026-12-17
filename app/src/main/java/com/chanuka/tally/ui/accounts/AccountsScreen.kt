package com.chanuka.tally.ui.accounts

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.AccountBalance
import androidx.compose.material.icons.outlined.Savings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.chanuka.tally.data.SampleData
import com.chanuka.tally.domain.formatQar
import com.chanuka.tally.ui.components.AnimatedAmount
import com.chanuka.tally.ui.components.InfoRow
import com.chanuka.tally.ui.components.Pill
import com.chanuka.tally.ui.components.ScreenTitle
import com.chanuka.tally.ui.components.SectionHeader
import com.chanuka.tally.ui.components.Tally
import com.chanuka.tally.ui.components.TallyCard
import com.chanuka.tally.ui.components.enterOnce
import com.chanuka.tally.ui.components.glass
import com.chanuka.tally.ui.components.pressable
import java.text.NumberFormat
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

private val dateFormat = DateTimeFormatter.ofPattern("d MMM yyyy")
private val number = NumberFormat.getNumberInstance(Locale.US).apply { maximumFractionDigits = 0 }

@Composable
fun AccountsScreen(onBack: () -> Unit) {
    val accounts = SampleData.accounts
    val deposits = SampleData.deposits
    LazyColumn(
        modifier = Modifier.fillMaxSize().widthIn(max = Tally.MaxWidth),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 40.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            Box(Modifier.size(44.dp).pressable(onBack).glass(CircleShape), contentAlignment = Alignment.Center) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back", tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(22.dp))
            }
        }
        item { ScreenTitle("Accounts", eyebrow = "Added by you · never linked to a bank", modifier = Modifier.enterOnce(0)) }
        item {
            TallyCard(Modifier.enterOnce(1)) {
                Text("Total in QAR", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                AnimatedAmount(accounts.sumOf { it.qarValue }, MaterialTheme.typography.displayMedium)
            }
        }
        item { SectionHeader("Bank accounts") }
        accounts.forEachIndexed { i, a ->
            item {
                TallyCard(Modifier.enterOnce(2 + i)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconTile(Icons.Outlined.AccountBalance)
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(a.name, style = MaterialTheme.typography.titleSmall)
                            Text(
                                a.bank + (a.last4?.let { " · card •••• $it" } ?: ""),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text("${a.currency} ${number.format(a.balance)}", style = MaterialTheme.typography.titleSmall)
                            if (a.currency != "QAR") {
                                Text("≈ ${formatQar(a.qarValue)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
        item { SectionHeader("Fixed deposits") }
        deposits.forEachIndexed { i, d ->
            item {
                val totalDays = ChronoUnit.DAYS.between(d.start, d.maturity).coerceAtLeast(1)
                val left = ChronoUnit.DAYS.between(SampleData.today, d.maturity).coerceAtLeast(0)
                val interest = d.principal * d.ratePercent / 100 * totalDays / 365.0
                val done = 1f - left.toFloat() / totalDays
                TallyCard(Modifier.enterOnce(5 + i)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconTile(Icons.Outlined.Savings)
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text("${d.currency} ${number.format(d.principal)}", style = MaterialTheme.typography.titleMedium)
                            Text("${d.bank} · ${d.ratePercent}% a year", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Pill("$left days left", if (left <= 45) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Spacer(Modifier.height(16.dp))
                    Box(Modifier.fillMaxWidth().height(8.dp).background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f), RoundedCornerShape(50))) {
                        Box(Modifier.fillMaxWidth(done.coerceIn(0f, 1f)).height(8.dp).background(MaterialTheme.colorScheme.primary, RoundedCornerShape(50)))
                    }
                    Spacer(Modifier.height(8.dp))
                    InfoRow("Matures on", d.maturity.format(dateFormat))
                    InfoRow("Expected interest", "${d.currency} ${number.format(interest)}")
                    InfoRow("At maturity", "${d.currency} ${number.format(d.principal + interest)}")
                }
            }
        }
        item {
            Text(
                "Sample accounts for now. You'll add your own in a later step.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}

@Composable
private fun IconTile(icon: androidx.compose.ui.graphics.vector.ImageVector) {
    Box(
        Modifier.size(44.dp).background(MaterialTheme.colorScheme.primaryContainer, Tally.IconShape),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp)) }
}
