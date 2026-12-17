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
import com.chanuka.tally.domain.Account
import com.chanuka.tally.domain.AccountKind
import com.chanuka.tally.domain.Deposit
import com.chanuka.tally.domain.Income
import com.chanuka.tally.domain.Money
import com.chanuka.tally.ui.LocalTally
import com.chanuka.tally.ui.sheets.AccountSheet
import com.chanuka.tally.ui.sheets.DepositSheet
import com.chanuka.tally.ui.sheets.IncomeSheet
import androidx.compose.material.icons.outlined.Payments
import androidx.compose.material.icons.outlined.Work
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
    val tally = LocalTally.current
    val accounts = tally.accounts
    val deposits = tally.deposits
    val today = tally.today
    var sheet by remember { mutableStateOf<Any?>(null) }
    val canEdit = !tally.isSample || tally.repo != null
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
                Text("Everything you have, in QAR", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                AnimatedAmount(tally.netWorthQar, MaterialTheme.typography.displayMedium)
                if (tally.isSample) {
                    Spacer(Modifier.height(6.dp))
                    Text("Sample figures. Add your own accounts below.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        item { SectionHeader("Accounts", action = "Add", onAction = { sheet = "account" }) }
        accounts.forEachIndexed { i, a ->
            item {
                val bal = tally.balance(a)
                TallyCard(Modifier.enterOnce(2 + i), onClick = { if (a.id > 0) sheet = a }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconTile(if (a.kind == AccountKind.Cash) Icons.Outlined.Payments else Icons.Outlined.AccountBalance)
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(a.name, style = MaterialTheme.typography.titleSmall)
                            Text(
                                if (a.kind == AccountKind.Cash) "ATM cash in, cash spends out"
                                else "Since ${a.openingDate.format(dateFormat)}" + (a.cardLast4?.let { " · card •••• $it" } ?: ""),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text("${a.currency} ${number.format(bal)}", style = MaterialTheme.typography.titleSmall,
                                color = if (bal < 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
                            if (a.currency != "QAR") {
                                Text("≈ ${formatQar(tally.inQar(bal, a.currency))}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
        item { SectionHeader("Salary and income", action = "Add", onAction = { sheet = "income" }) }
        if (tally.incomes.isEmpty()) {
            item {
                Text("Add your salary so balances go up on pay day.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        tally.incomes.forEach { inc ->
            item {
                TallyCard(onClick = { if (inc.id > 0) sheet = inc }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconTile(Icons.Outlined.Work)
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(inc.name, style = MaterialTheme.typography.titleSmall)
                            val to = accounts.firstOrNull { it.id == inc.accountId }?.name ?: "No account"
                            Text(
                                (if (inc.repeatsMonthly) "Every month on day ${inc.payDay}" else "Once") + " · into $to",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Text("${inc.currency} ${number.format(inc.amount)}", style = MaterialTheme.typography.titleSmall)
                    }
                }
            }
        }
        item { SectionHeader("Fixed deposits", action = "Add", onAction = { sheet = "deposit" }) }
        if (deposits.isEmpty()) {
            item {
                Text("No fixed deposits yet.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        deposits.forEachIndexed { i, d ->
            item {
                val left = ChronoUnit.DAYS.between(today, d.maturity).coerceAtLeast(0)
                TallyCard(Modifier.enterOnce(5 + i), onClick = { if (d.id > 0) sheet = d }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconTile(Icons.Outlined.Savings)
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text("${d.currency} ${number.format(d.principal)}", style = MaterialTheme.typography.titleMedium)
                            Text("${d.bank} · ${d.ratePercent}% a year · ${d.interestType.label.lowercase()}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Pill(if (left == 0L) "Matured" else "$left days left", if (left <= 45) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Spacer(Modifier.height(16.dp))
                    Box(Modifier.fillMaxWidth().height(8.dp).background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f), RoundedCornerShape(50))) {
                        Box(Modifier.fillMaxWidth(Money.progress(d, today)).height(8.dp).background(MaterialTheme.colorScheme.primary, RoundedCornerShape(50)))
                    }
                    Spacer(Modifier.height(8.dp))
                    InfoRow("Matures on", d.maturity.format(dateFormat))
                    InfoRow("Interest so far", "${d.currency} ${number.format(Money.interestTo(d, today))}")
                    InfoRow("At maturity", "${d.currency} ${number.format(Money.atMaturity(d))}")
                }
            }
        }
    }
    when (val s = sheet) {
        "account" -> AccountSheet(null) { sheet = null }
        "income" -> IncomeSheet(null) { sheet = null }
        "deposit" -> DepositSheet(null) { sheet = null }
        is Account -> AccountSheet(s) { sheet = null }
        is Income -> IncomeSheet(s) { sheet = null }
        is Deposit -> DepositSheet(s) { sheet = null }
    }
}

@Composable
private fun IconTile(icon: androidx.compose.ui.graphics.vector.ImageVector) {
    Box(
        Modifier.size(44.dp).background(MaterialTheme.colorScheme.primaryContainer, Tally.IconShape),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp)) }
}
