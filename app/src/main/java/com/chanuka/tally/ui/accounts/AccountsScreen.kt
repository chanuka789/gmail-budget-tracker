package com.chanuka.tally.ui.accounts

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chanuka.tally.domain.Account
import com.chanuka.tally.domain.AccountKind
import com.chanuka.tally.domain.Deposit
import com.chanuka.tally.domain.Income
import com.chanuka.tally.domain.Money
import com.chanuka.tally.ui.LocalTally
import com.chanuka.tally.ui.components.AmountText
import com.chanuka.tally.ui.components.CircleButton
import com.chanuka.tally.ui.components.HeroCard
import com.chanuka.tally.ui.components.IconTile
import com.chanuka.tally.ui.components.ListCard
import com.chanuka.tally.ui.components.ListRow
import com.chanuka.tally.ui.components.ScreenPaddingValues
import com.chanuka.tally.ui.components.ScreenTitle
import com.chanuka.tally.ui.components.SectionHeader
import com.chanuka.tally.ui.components.Tally
import com.chanuka.tally.ui.components.ThinDivider
import com.chanuka.tally.ui.components.enterOnce
import com.chanuka.tally.ui.components.money
import com.chanuka.tally.ui.components.exact
import com.chanuka.tally.ui.components.pressable
import com.chanuka.tally.ui.sheets.AccountSheet
import com.chanuka.tally.ui.sheets.DepositSheet
import com.chanuka.tally.ui.sheets.IncomeSheet
import com.chanuka.tally.ui.theme.LocalTallyColors
import com.chanuka.tally.ui.theme.Lucide
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

private val dateFormat = DateTimeFormatter.ofPattern("d MMM yyyy")

@Composable
fun AccountsScreen(onBack: () -> Unit) {
    val tally = LocalTally.current
    val c = LocalTallyColors.current
    val accounts = tally.accounts
    val deposits = tally.deposits
    val today = tally.today
    var sheet by remember { mutableStateOf<Any?>(null) }
    var hidden by rememberSaveable { mutableStateOf(false) }
    fun amt(currency: String, v: Double) = if (hidden) "$currency ••••" else "$currency ${exact(v)}"

    LazyColumn(
        modifier = Modifier.fillMaxSize().widthIn(max = Tally.MaxWidth),
        contentPadding = ScreenPaddingValues.let { androidx.compose.foundation.layout.PaddingValues(start = 17.dp, end = 17.dp, top = 23.dp, bottom = 48.dp) },
        verticalArrangement = Arrangement.spacedBy(Tally.Gap),
    ) {
        item {
            ScreenTitle(
                "Accounts", modifier = Modifier.enterOnce(0),
                leading = { CircleButton(Lucide.ArrowLeft, "Back", onBack) },
            ) { CircleButton(Lucide.Plus, "Add a bank account", { sheet = "account" }) }
        }
        item {
            HeroCard(Modifier.enterOnce(1)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Total balance", style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp), color = c.soft)
                    Spacer(Modifier.width(6.dp))
                    Icon(
                        if (hidden) Lucide.EyeOff else Lucide.Eye, if (hidden) "Show amounts" else "Hide amounts", tint = c.soft,
                        modifier = Modifier.size(28.dp).clip(RoundedCornerShape(50)).pressable { hidden = !hidden }.padding(4.dp),
                    )
                }
                if (hidden) Text("${com.chanuka.tally.domain.Display.currency} ••••••", style = MaterialTheme.typography.displayLarge, color = c.ink, modifier = Modifier.padding(top = 2.dp, bottom = 6.dp))
                else AmountText(tally.netWorthQar, Modifier.padding(top = 2.dp, bottom = 6.dp))
                Text(
                    "${accounts.size} ${if (accounts.size == 1) "account" else "accounts"} · No bank connection",
                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp), color = c.soft,
                )
            }
        }
        item { SectionHeader("Accounts", Modifier.enterOnce(2), action = "Add", actionIcon = Lucide.Plus, onAction = { sheet = "account" }) }
        item {
            ListCard(Modifier.enterOnce(3)) {
                accounts.forEachIndexed { i, a ->
                    if (i > 0) ThinDivider()
                    val bal = tally.balance(a)
                    ListRow(
                        a.name,
                        subtitle = when {
                            a.kind == AccountKind.Cash -> "Cash on hand"
                            a.currency != com.chanuka.tally.domain.Display.currency -> "≈ ${com.chanuka.tally.domain.Display.currency} ${if (hidden) "••••" else exact(com.chanuka.tally.domain.Display.of(tally.inQar(bal, a.currency)))}"
                            a.cardLast4 != null -> "•••• ${a.cardLast4}"
                            else -> "Since ${a.openingDate.format(dateFormat)}"
                        },
                        leading = { IconTile(if (a.kind == AccountKind.Cash) Lucide.Wallet else Lucide.Landmark) },
                        value = amt(a.currency, bal),
                        onClick = { if (a.id > 0 || a.kind == AccountKind.Cash) sheet = a },
                    )
                }
                if (accounts.isEmpty()) ListRow("Add your first account", subtitle = "Type a balance you know. Tally never connects to your bank.",
                    leading = { IconTile(Lucide.Plus) }, chevron = true, onClick = { sheet = "account" })
            }
        }
        item { SectionHeader("Salary & income", Modifier.enterOnce(4), action = "Add", actionIcon = Lucide.Plus, onAction = { sheet = "income" }) }
        item {
            ListCard(Modifier.enterOnce(5)) {
                tally.incomes.forEachIndexed { i, inc ->
                    if (i > 0) ThinDivider()
                    val to = accounts.firstOrNull { it.id == inc.accountId }?.name
                    ListRow(
                        inc.name,
                        subtitle = (if (inc.repeatsMonthly) "Monthly on the ${ordinal(inc.payDay)}" else "Once") + (to?.let { " · into $it" } ?: ""),
                        leading = { IconTile(Lucide.Briefcase) },
                        value = amt(inc.currency, inc.amount),
                        onClick = { if (inc.id > 0) sheet = inc },
                    )
                }
                if (tally.incomes.isEmpty()) ListRow("Add your salary", subtitle = "Balances go up on pay day.", leading = { IconTile(Lucide.Briefcase) },
                    chevron = true, onClick = { sheet = "income" })
            }
        }
        item { SectionHeader("Fixed deposits", Modifier.enterOnce(6), action = "Add", actionIcon = Lucide.Plus, onAction = { sheet = "deposit" }) }
        item {
            ListCard(Modifier.enterOnce(7)) {
                deposits.forEachIndexed { i, d ->
                    if (i > 0) ThinDivider()
                    val left = ChronoUnit.DAYS.between(today, d.maturity).coerceAtLeast(0)
                    Column(Modifier.pressable { if (d.id > 0) sheet = d }) {
                        ListRow(
                            d.bank,
                            subtitle = "${d.ratePercent}% a year · " + if (left == 0L) "matured" else "matures ${d.maturity.format(dateFormat)}",
                            subtitleColor = if (left in 0..7) c.warnInk else null,
                            leading = { IconTile(Lucide.Vault) },
                            value = amt(d.currency, d.principal + Money.interestTo(d, today)),
                            valueSub = if (hidden) null else "${d.currency} ${exact(Money.atMaturity(d))} at end",
                        )
                        Box(Modifier.padding(start = 53.dp, bottom = 12.dp).fillMaxWidth().height(5.dp).clip(RoundedCornerShape(5.dp)).background(c.track)) {
                            Box(Modifier.fillMaxWidth(Money.progress(d, today)).height(5.dp).clip(RoundedCornerShape(5.dp)).background(Brush.horizontalGradient(listOf(c.emberLight, c.ember))))
                        }
                    }
                }
                if (deposits.isEmpty()) ListRow("Add a fixed deposit", subtitle = "Get a reminder a week before it matures.", leading = { IconTile(Lucide.Vault) },
                    chevron = true, onClick = { sheet = "deposit" })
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

private fun ordinal(n: Int) = "$n" + when {
    n % 100 in 11..13 -> "th"
    n % 10 == 1 -> "st"
    n % 10 == 2 -> "nd"
    n % 10 == 3 -> "rd"
    else -> "th"
}
