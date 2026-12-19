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
import kotlinx.coroutines.launch
import com.chanuka.tally.ui.components.*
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
                eyebrow = if (tally.isCompany) tally.company.shownName else null,
                leading = { CircleButton(Lucide.ArrowLeft, "Back", onBack) },
            ) {
                com.chanuka.tally.ui.components.SideChip()
                CircleButton(Lucide.Plus, "Add a bank account", { sheet = "account" })
            }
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
                        } + if (a.primary) " · Main" else "",
                        leading = { IconTile(if (a.kind == AccountKind.Cash) Lucide.Wallet else Lucide.Landmark) },
                        value = amt(a.currency, bal),
                        onClick = { if (a.id > 0 || a.kind == AccountKind.Cash) sheet = a },
                    )
                }
                if (accounts.isEmpty()) ListRow("Add your first account", subtitle = "Type a balance you know. Tally never connects to your bank.",
                    leading = { IconTile(Lucide.Plus) }, chevron = true, onClick = { sheet = "account" })
            }
        }
        // The bank's own balance, from its latest email, beside Tally's at that moment.
        val checks = com.chanuka.tally.domain.Money.checks(tally.allAccounts, tally.allPurchases, tally.allIncomes, tally.rates, tally.depositsAll).filter { it.off && it.account.company == tally.isCompany }
        items(checks.size, key = { "bal" + checks[it].account.id }) { i ->
            val k = checks[i]
            val scope = com.chanuka.tally.ui.rememberAppScope()
            val snackbar = com.chanuka.tally.ui.LocalSnackbar.current
            TallyBanner(
                "${k.account.name} doesn't match your bank",
                "Your bank said ${k.account.currency} ${exact(k.bankSaid)} on ${k.on.format(dateFormat)}. Tally had ${k.account.currency} ${exact(k.tallyHas)} then. " +
                    "A payment may be missing, counted twice or on another account.",
                BannerKind.Warning, action = "Use the bank's balance",
                onAction = { scope.launch { tally.repo?.correctBalance(k.account.id, k.bankSaid, k.on); snackbar.showSnackbar("${k.account.name} now matches your bank") } },
            )
        }
        // Payments from emails that land on no account, to place.
        val loose = com.chanuka.tally.domain.Money.offAccount(tally.allPurchases.filter { it.company == tally.isCompany }, tally.allAccounts)
        if (loose.isNotEmpty() && accounts.any { it.kind == AccountKind.Bank }) {
            item {
                TallyCard(Modifier.enterOnce(3), padding = 16.dp, onClick = { sheet = "loose" }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconTile(Lucide.Landmark)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text("${loose.size} ${if (loose.size == 1) "payment isn't" else "payments aren't"} on an account", style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp), color = c.ink)
                            Text("Choose which account paid, or set a main account", style = MaterialTheme.typography.bodyMedium, color = c.soft)
                        }
                        Icon(Lucide.ChevronRight, null, tint = c.soft, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
        if (tally.movesToCheck.isNotEmpty()) {
            item { SectionHeader("To check", Modifier.enterOnce(3)) }
            items(tally.movesToCheck.size, key = { "check" + tally.movesToCheck[it].id }) { i ->
                MoveToCheck(tally.movesToCheck[i], Modifier.enterOnce(3))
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
        item { MoneyInCard(tally.moves.filter { !it.needsCheck }, accounts, Modifier.enterOnce(5)) }
        item { SectionHeader("Bills", Modifier.enterOnce(6), action = "Add", actionIcon = Lucide.Plus, onAction = { sheet = "bill" }) }
        item {
            ListCard(Modifier.enterOnce(6)) {
                tally.bills.forEachIndexed { i, b ->
                    if (i > 0) ThinDivider()
                    val days = ChronoUnit.DAYS.between(today, b.due)
                    ListRow(
                        b.name,
                        subtitle = when { days < 0 -> "Was due ${b.due.format(dateFormat)}"; days == 0L -> "Due today"; days == 1L -> "Due tomorrow"; else -> "Due ${b.due.format(dateFormat)} · in $days days" } +
                            if (b.repeat != "Once") " · ${b.repeat.lowercase()}" else "",
                        subtitleColor = if (days <= b.remindDaysBefore) c.warnInk else null,
                        leading = { IconTile(Lucide.ReceiptText) },
                        value = amt(b.currency, b.amount),
                        onClick = { sheet = b },
                    )
                }
                if (tally.bills.isEmpty()) ListRow("Add a bill", subtitle = "Rent, electricity, a loan: get a reminder before it's due.", leading = { IconTile(Lucide.ReceiptText) },
                    chevron = true, onClick = { sheet = "bill" })
            }
        }
        if (!tally.isCompany) item { SectionHeader("Fixed deposits", Modifier.enterOnce(6), action = "Add", actionIcon = Lucide.Plus, onAction = { sheet = "deposit" }) }
        if (!tally.isCompany) item {
            ListCard(Modifier.enterOnce(7)) {
                deposits.forEachIndexed { i, d ->
                    if (i > 0) ThinDivider()
                    val left = ChronoUnit.DAYS.between(today, d.maturity).coerceAtLeast(0)
                    Column(Modifier.pressable { if (d.id > 0) sheet = d }) {
                        ListRow(
                            d.bank,
                            subtitle = "${d.ratePercent}% a year · " + (if (left == 0L) "matured" else "matures ${d.maturity.format(dateFormat)}") +
                                (tally.allAccounts.firstOrNull { it.id == d.fromAccountId }?.let { " · from ${it.name}" } ?: ""),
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
        "loose" -> LooseSheet { sheet = null }
        "income" -> IncomeSheet(null) { sheet = null }
        "deposit" -> DepositSheet(null) { sheet = null }
        is Account -> AccountSheet(s) { sheet = null }
        is Income -> IncomeSheet(s) { sheet = null }
        is Deposit -> DepositSheet(s) { sheet = null }
        "bill" -> com.chanuka.tally.ui.sheets.BillSheet(null) { sheet = null }
        is com.chanuka.tally.domain.Bill -> com.chanuka.tally.ui.sheets.BillSheet(s) { sheet = null }
    }
}

private fun ordinal(n: Int) = "$n" + when {
    n % 100 in 11..13 -> "th"
    n % 10 == 1 -> "st"
    n % 10 == 2 -> "nd"
    n % 10 == 3 -> "rd"
    else -> "th"
}

/** Received or sent money Tally wasn't sure about, with the answers that settle it. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun MoveToCheck(p: com.chanuka.tally.domain.Purchase, modifier: Modifier = Modifier) {
    val tally = LocalTally.current
    val c = LocalTallyColors.current
    val scope = com.chanuka.tally.ui.rememberAppScope()
    val snackbar = com.chanuka.tally.ui.LocalSnackbar.current
    val repo = tally.repo
    val incoming = p.kind == com.chanuka.tally.domain.MoveKind.In
    val salary = remember(p, tally.incomes) { if (incoming) com.chanuka.tally.domain.Moves.bestIncome(p, tally.incomes, tally.rates)?.first else null }
    fun answer(a: com.chanuka.tally.data.TallyRepository.MoveAnswer, inc: Income? = null, msg: String) {
        scope.launch { repo?.answerMove(p, a, inc); snackbar.showSnackbar(msg) }
    }
    com.chanuka.tally.ui.components.TallyCard(modifier, padding = 16.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconTile(if (incoming) Lucide.ArrowLeftRight else Lucide.ArrowUpRight)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(if (incoming) "Money received" else "Money sent", style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp), color = c.ink)
                Text("${p.date.format(dateFormat)} · ${p.sender.ifBlank { p.merchant }}", style = MaterialTheme.typography.bodyMedium, color = c.soft)
            }
            Text("${p.currency} ${exact(p.originalAmount)}", style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp), color = c.ink)
        }
        Spacer(Modifier.height(10.dp))
        Text(
            when {
                salary != null -> "Is this your ${salary.name}? It's close to the amount and pay day you set up."
                incoming -> "Tally found this money arriving but no transfer you sent for it. What is it?"
                else -> "Tally found this money leaving but not where it arrived. What was it?"
            },
            style = MaterialTheme.typography.bodyMedium, color = c.soft,
        )
        Spacer(Modifier.height(12.dp))
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (salary != null) com.chanuka.tally.ui.transactions.FilterChip("Yes, my ${salary.name}", false) { answer(com.chanuka.tally.data.TallyRepository.MoveAnswer.IsSalary, salary, "Joined to your ${salary.name}, counted once") }
            if (incoming) com.chanuka.tally.ui.transactions.FilterChip("From my other account", false) { answer(com.chanuka.tally.data.TallyRepository.MoveAnswer.OwnTransfer, msg = "Marked as your own transfer") }
            else {
                // Money sent home: say which of your accounts it went to, and Tally adds it arriving there.
                val src = com.chanuka.tally.domain.Money.accountOf(p, tally.allAccounts)?.id
                val targets = tally.allAccounts.filter { it.kind == com.chanuka.tally.domain.AccountKind.Bank && it.id != src && it.company == p.company }
                    .sortedBy { if (it.currency != p.currency) 0 else 1 }.take(3)
                targets.forEach { acc ->
                    com.chanuka.tally.ui.transactions.FilterChip("To ${acc.name}", false) {
                        scope.launch { repo?.sentTo(p, acc); snackbar.showSnackbar("Added it arriving in ${acc.name}") }
                    }
                }
                if (targets.isEmpty()) com.chanuka.tally.ui.transactions.FilterChip("To my own account", false) { answer(com.chanuka.tally.data.TallyRepository.MoveAnswer.OwnTransfer, msg = "Marked as your own transfer") }
            }
            if (incoming) com.chanuka.tally.ui.transactions.FilterChip("Other money in", false) { answer(com.chanuka.tally.data.TallyRepository.MoveAnswer.OtherMoney, msg = "Kept as money received") }
            else com.chanuka.tally.ui.transactions.FilterChip("It was a payment", false) { answer(com.chanuka.tally.data.TallyRepository.MoveAnswer.WasPayment, msg = "Moved to your spending") }
            com.chanuka.tally.ui.transactions.FilterChip("Not mine", false) { answer(com.chanuka.tally.data.TallyRepository.MoveAnswer.NotMine, msg = "Removed") }
        }
    }
}

/** Money received and transfers between your own accounts, with the rate you got. */
@Composable
private fun MoneyInCard(moves: List<com.chanuka.tally.domain.Purchase>, accounts: List<Account>, modifier: Modifier = Modifier) {
    val c = LocalTallyColors.current
    if (moves.isEmpty()) return
    val transfers = moves.filter { it.transferId != null }.groupBy { it.transferId }.values
        .mapNotNull { g -> g.firstOrNull { it.kind == com.chanuka.tally.domain.MoveKind.Out }?.let { it to g.firstOrNull { x -> x.kind == com.chanuka.tally.domain.MoveKind.In } } }
    val received = moves.filter { it.kind == com.chanuka.tally.domain.MoveKind.In && it.transferId == null }
    val sentAlone = moves.filter { it.kind == com.chanuka.tally.domain.MoveKind.Out && it.transferId == null }
    Column(modifier) {
        SectionHeader("Money in & transfers")
        Spacer(Modifier.height(8.dp))
        ListCard {
            var first = true
            transfers.sortedByDescending { it.first.date }.take(6).forEach { (out, inn) ->
                if (!first) ThinDivider(); first = false
                ListRow(
                    out.merchant,
                    subtitle = buildString {
                        append(out.date.format(dateFormat))
                        if (inn != null) append(" · 1 ${out.currency} = ${"%.2f".format(inn.originalAmount / out.originalAmount)} ${inn.currency}")
                    },
                    leading = { IconTile(Lucide.ArrowLeftRight) },
                    value = "${out.currency} ${exact(out.originalAmount)}",
                    valueSub = inn?.let { "${it.currency} ${exact(it.originalAmount)} arrived" },
                )
            }
            received.sortedByDescending { it.date }.take(6).forEach { p ->
                if (!first) ThinDivider(); first = false
                ListRow(
                    p.merchant,
                    subtitle = p.date.format(dateFormat) + (accounts.firstOrNull { it.id == p.accountId }?.name?.let { " · into $it" } ?: "") +
                        if (p.incomeId != null) " · counted once" else "",
                    subtitleColor = null,
                    leading = { IconTile(Lucide.HandCoins) },
                    value = "+${p.currency} ${exact(p.originalAmount)}",
                )
            }
            sentAlone.sortedByDescending { it.date }.take(4).forEach { p ->
                if (!first) ThinDivider(); first = false
                ListRow(p.merchant, subtitle = p.date.format(dateFormat), leading = { IconTile(Lucide.ArrowUpRight) }, value = "−${p.currency} ${exact(p.originalAmount)}")
            }
        }
        Text("Transfers to your own accounts and money received never count as spending.", style = MaterialTheme.typography.bodySmall, color = c.soft, modifier = Modifier.padding(start = 4.dp, top = 6.dp))
    }
}


/** Payments not on any account: tap one to choose which account paid it. */
@Composable
private fun LooseSheet(onDone: () -> Unit) {
    val tally = LocalTally.current
    val c = LocalTallyColors.current
    var open by remember { mutableStateOf<com.chanuka.tally.domain.Purchase?>(null) }
    val loose = com.chanuka.tally.domain.Money.offAccount(tally.allPurchases.filter { it.company == tally.isCompany }, tally.allAccounts)
        .sortedByDescending { it.date }
    com.chanuka.tally.ui.components.TallySheet(onDone, title = "Not on an account",
        subtitle = "These came from emails that don't show a card Tally knows. Tap one to choose its account, or make an account the main one so payments like these land there.") {
        if (loose.isEmpty()) Text("All placed.", style = MaterialTheme.typography.bodyLarge, color = c.soft)
        ListCard {
            loose.take(80).forEachIndexed { i, p ->
                if (i > 0) ThinDivider()
                com.chanuka.tally.ui.home.PurchaseRow(p, onClick = { open = p })
            }
        }
    }
    open?.let { p -> com.chanuka.tally.ui.transactions.AccountPickerSheet(p) { open = null } }
}
