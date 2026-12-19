package com.chanuka.tally.ui.transactions

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chanuka.tally.domain.Category
import com.chanuka.tally.domain.Purchase
import com.chanuka.tally.domain.Source
import com.chanuka.tally.ui.LocalAddSpend
import com.chanuka.tally.ui.LocalSnackbar
import com.chanuka.tally.ui.LocalTally
import com.chanuka.tally.ui.components.AmountText
import com.chanuka.tally.ui.components.BannerKind
import com.chanuka.tally.ui.components.CircleButton
import com.chanuka.tally.ui.components.InfoRow
import com.chanuka.tally.ui.components.ListCard
import com.chanuka.tally.ui.components.MerchantLogo
import com.chanuka.tally.ui.components.Period
import com.chanuka.tally.ui.components.PeriodSelector
import com.chanuka.tally.ui.components.Pill
import com.chanuka.tally.ui.components.PrimaryButton
import com.chanuka.tally.ui.components.ScreenPaddingValues
import com.chanuka.tally.ui.components.ScreenTitle
import com.chanuka.tally.ui.components.SecondaryButton
import com.chanuka.tally.ui.components.StateMessage
import com.chanuka.tally.ui.components.Tally
import com.chanuka.tally.ui.components.TallyBanner
import com.chanuka.tally.ui.components.TallyCard
import com.chanuka.tally.ui.components.TallySheet
import com.chanuka.tally.ui.components.ThinDivider
import com.chanuka.tally.ui.components.enterOnce
import com.chanuka.tally.ui.components.glass
import com.chanuka.tally.ui.components.inkColor
import com.chanuka.tally.ui.components.money
import com.chanuka.tally.ui.components.shown
import com.chanuka.tally.ui.components.pressable
import com.chanuka.tally.ui.components.tileColor
import com.chanuka.tally.ui.home.PurchaseRow
import com.chanuka.tally.ui.theme.LocalReduceMotion
import com.chanuka.tally.ui.theme.LocalTallyColors
import com.chanuka.tally.ui.theme.Lucide
import com.chanuka.tally.ui.theme.Tabular
import kotlinx.coroutines.launch
import java.time.YearMonth
import java.time.format.DateTimeFormatter

private val dayHeader = DateTimeFormatter.ofPattern("EEEE d MMMM")
internal val fullDate = DateTimeFormatter.ofPattern("d MMMM yyyy")

@Composable
fun TransactionsScreen(period: Period, onDuplicates: () -> Unit = {}, onPeriod: (Period) -> Unit) {
    val current = YearMonth.now()
    val c = LocalTallyColors.current
    val reduce = LocalReduceMotion.current
    val addSpend = LocalAddSpend.current
    var query by remember { mutableStateOf("") }
    var category by remember { mutableStateOf<Category?>(null) }
    var open by remember { mutableStateOf<Purchase?>(null) }

    val tally = LocalTally.current
    val all = tally.purchases
    val inPeriod = remember(period, all) {
        all.filter { if (period.wholeYear) it.date.year == period.month.year else YearMonth.from(it.date) == period.month }
    }
    val searching = query.isNotBlank()
    val scope = if (searching) all else inPeriod
    val shown = remember(scope, query, category) {
        com.chanuka.tally.domain.searchPayments(all, inPeriod, query, category)
    }
    val byDay = remember(shown) { shown.groupBy { it.date } }
    val categories = remember(scope) { scope.map { it.category }.distinct().sortedBy { it.ordinal } }

    LazyColumn(
        modifier = Modifier.fillMaxSize().widthIn(max = Tally.MaxWidth),
        contentPadding = ScreenPaddingValues,
    ) {
        item {
            ScreenTitle("Activity", modifier = Modifier.enterOnce(0)) {
                com.chanuka.tally.ui.components.SideChip()
                CircleButton(Lucide.Plus, "Add a cash spend", addSpend)
            }
        }
        item { Box(Modifier.padding(top = 8.dp, bottom = 12.dp).enterOnce(1)) { if (searching) Text("All dates", color = c.soft) else PeriodSelector(period, current, onPeriod) } }
        item { SearchField(query, { if (query.isBlank() != it.isBlank()) category = null; query = it }, Modifier.enterOnce(2)) }
        item {
            // Find duplicates: always here, with how many Tally wants you to look at.
            val n = tally.duplicates.size
            Row(
                Modifier.padding(top = 10.dp).enterOnce(2).clip(Tally.ChipShape).pressable(onClick = onDuplicates)
                    .semantics { contentDescription = "Find duplicates" }.padding(horizontal = 4.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Lucide.Copy, null, tint = c.accent, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(8.dp))
                Text("Find duplicates", style = MaterialTheme.typography.titleSmall, color = c.accent)
                if (n > 0) {
                    Spacer(Modifier.width(8.dp))
                    Text("$n to check", style = MaterialTheme.typography.labelMedium, color = Color.White,
                        modifier = Modifier.clip(Tally.ChipShape).background(c.ember).padding(horizontal = 8.dp, vertical = 3.dp))
                }
            }
        }
        item {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(7.dp),
                contentPadding = PaddingValues(vertical = 13.dp),
                modifier = Modifier.padding(bottom = 3.dp).enterOnce(3),
            ) {
                item { FilterChip("All", category == null) { category = null } }
                items(categories) { cat -> FilterChip(cat.label, category == cat) { category = if (category == cat) null else cat } }
            }
        }
        item {
            Column(Modifier.enterOnce(3)) {
                Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("${shown.size} ${if (shown.size == 1) "payment" else "payments"}", style = MaterialTheme.typography.bodyLarge.copy(fontSize = 14.sp), color = c.soft, modifier = Modifier.weight(1f))
                    AmountText(shown.filter { !it.isWithdrawal }.sumOf { it.amount }, size = 17.sp, animate = false)
                }
                ThinDivider()
            }
        }
        if (shown.isEmpty()) {
            item {
                TallyCard(Modifier.padding(top = 14.dp)) {
                    StateMessage(
                        Lucide.Search,
                        "No payments found",
                        if (query.isNotBlank()) "Nothing matches \"$query\" across all dates." else "No payments in ${period.label}.",
                        action = if (query.isNotBlank() || category != null) "Clear search" else null,
                        onAction = { query = ""; category = null },
                    )
                }
            }
        }
        byDay.entries.forEachIndexed { index, (date, items) ->
            item(key = "h-$date") {
                Row(
                    Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 17.dp, bottom = 8.dp)
                        .let { if (reduce) it else it.animateItem() },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(date.format(if (searching) fullDate else dayHeader), style = MaterialTheme.typography.labelMedium, color = c.soft, modifier = Modifier.weight(1f))
                    Text(shown(items.filter { !it.isWithdrawal }.sumOf { it.amount }), style = MaterialTheme.typography.labelMedium.merge(Tabular), color = c.soft)
                }
            }
            item(key = "l-$date") {
                ListCard(
                    Modifier.enterOnce(4 + index).let { if (reduce) it else it.animateItem() },
                    shape = Tally.ListShape,
                ) {
                    items.forEachIndexed { i, p ->
                        if (i > 0) ThinDivider()
                        PurchaseRow(p, showDate = false, onClick = { open = p })
                    }
                }
            }
        }
    }

    open?.let { p -> PaymentDetailsSheet(p, onDismiss = { open = null }) }
}

@Composable
private fun SearchField(value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier) {
    val c = LocalTallyColors.current
    Row(
        modifier.fillMaxWidth().height(50.dp).glass(Tally.FieldShape, strong = true, elevation = 8.dp).padding(horizontal = 15.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Lucide.Search, null, tint = c.ink, modifier = Modifier.size(21.dp))
        Spacer(Modifier.width(12.dp))
        Box(Modifier.weight(1f)) {
            if (value.isEmpty()) Text("Search payments across all dates", style = MaterialTheme.typography.bodyLarge, color = c.soft)
            BasicTextField(
                value = value,
                onValueChange = onChange,
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = c.ink),
                cursorBrush = SolidColor(c.ember),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (value.isNotEmpty()) Icon(Lucide.X, "Clear", tint = c.soft, modifier = Modifier.size(20.dp).pressable { onChange("") })
    }
}

/**
 * The design's filter chip: a glass pill, filled with ember and white text when chosen.
 * The chip keeps one shape of drawing whether chosen or not, and only its colours change, so a chosen chip can never
 * end up drawn white on white.
 */
@Composable
fun FilterChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val c = LocalTallyColors.current
    val fill by androidx.compose.animation.core.animateFloatAsState(if (selected) 1f else 0f, androidx.compose.animation.core.tween(180), label = "chip")
    val ink by androidx.compose.animation.animateColorAsState(if (selected) Color.White else c.ink, androidx.compose.animation.core.tween(180), label = "chipInk")
    val brush = remember(c.emberLight, c.ember) { Brush.linearGradient(listOf(c.emberLight, c.ember)) }
    Text(
        label,
        style = MaterialTheme.typography.labelMedium,
        color = ink,
        modifier = Modifier
            .glass(Tally.ChipShape, strong = true, elevation = 5.dp)
            .clip(Tally.ChipShape)
            .drawBehind { if (fill > 0f) drawRect(brush, alpha = fill) }
            .border(1.dp, Color.White.copy(alpha = 0.6f * fill), Tally.ChipShape)
            .pressable(onClick)
            .semantics { this.selected = selected }
            .padding(horizontal = 15.dp, vertical = 10.dp),
    )
}

/** "Payment details" pop-up from the design: logo, name, category, amount, date, email brief, actions. */
@Composable
internal fun PaymentDetailsSheet(p: Purchase, onDismiss: () -> Unit) {
    val c = LocalTallyColors.current
    val snackbar = LocalSnackbar.current
    val scope = com.chanuka.tally.ui.rememberAppScope()
    val tally = LocalTally.current
    val context = LocalContext.current
    var next by remember { mutableStateOf<String?>(null) }
    TallySheet(onDismiss, title = "Payment details") {
        Column(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            MerchantLogo(p.merchant, p.category, size = 52.dp, domain = p.domain)
            Spacer(Modifier.height(10.dp))
            Text(p.merchant, style = MaterialTheme.typography.headlineMedium, color = c.ink, textAlign = TextAlign.Center)
            Spacer(Modifier.height(8.dp))
            if (p.isWithdrawal) Pill("Cash withdrawal", c.accent)
            else Pill(p.category.label, p.category.inkColor(), background = p.category.tileColor())
            Spacer(Modifier.height(6.dp))
            val moneyIn = com.chanuka.tally.ui.components.isMoneyIn(p)
            Text(
                when {
                    p.isWithdrawal -> "Cash moved to your Cash wallet"
                    p.transferId != null -> "Transfer between your accounts"
                    p.amount < 0 -> "+ Refund, money back"
                    moneyIn -> "+ Money in"
                    else -> "− Money out"
                },
                style = MaterialTheme.typography.labelLarge, color = if (moneyIn) c.goodInk else c.soft,
            )
            AmountText(kotlin.math.abs(p.amount), size = 46.sp, cents = true, color = if (moneyIn) c.goodInk else c.ink)
            if (p.currency != com.chanuka.tally.domain.Display.currency) {
                Text("Charged as ${p.currency} ${"%,.2f".format(p.originalAmount)}", style = MaterialTheme.typography.bodyMedium, color = c.soft)
            }
            Text("${p.date.format(fullDate)} · ${p.time}", style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp), color = c.soft)
        }
        ChangedByTally(p) { onDismiss() }
        // A part of split ATM cash: the withdrawal itself is hidden from lists, so its story is told here.
        val cashFrom = p.splitFrom?.let { id -> tally.allPurchases.firstOrNull { it.id == id && it.isWithdrawal } }
        if (cashFrom != null) {
            Spacer(Modifier.height(16.dp))
            TallyBanner(
                "Paid in ATM cash",
                "Part of the ${com.chanuka.tally.ui.components.shown(cashFrom.amount)} you took out on ${cashFrom.date.format(fullDate)}. The withdrawal itself isn't spending, so only the parts show.",
                BannerKind.Info, action = "Undo the split",
                onAction = { scope.launch { tally.repo?.unsplitCash(cashFrom.id); snackbar.showSnackbar("The withdrawal is back in one piece") }; onDismiss() },
            )
        }
        if (p.needsCheck) {
            Spacer(Modifier.height(16.dp))
            TallyBanner(
                "Please check this one", (p.checkReason?.let { "$it. " } ?: "") + "Tally read this message but wasn't sure about the shop or the amount.",
                BannerKind.Warning, action = "Looks right",
                onAction = { scope.launch { tally.repo?.markChecked(p) }; onDismiss() },
            )
        }
        Spacer(Modifier.height(18.dp))
        TallyCard(padding = 18.dp) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    if (Source.Email in p.sources) Lucide.Mail else if (Source.Notification in p.sources) Lucide.Bell else Lucide.PencilLine,
                    null, tint = c.ink, modifier = Modifier.size(21.dp),
                )
                Spacer(Modifier.width(10.dp))
                Text(if (Source.Email in p.sources) "Email brief" else "Details", style = MaterialTheme.typography.titleMedium, color = c.ink)
            }
            Spacer(Modifier.height(10.dp))
            p.smsEvidence?.let {
                Text("Source SMS · masked", style = MaterialTheme.typography.labelLarge, color = c.accent)
                Text(it, Modifier.padding(vertical = 8.dp), color = c.ink)
            }
            if (p.smsEvidence == null || Source.Email in p.sources) Text(p.summary.ifBlank { p.note ?: "Added by you." }, style = MaterialTheme.typography.bodyLarge.copy(fontSize = 14.sp), color = c.soft)
            Spacer(Modifier.height(6.dp))
            if (p.sender.isNotBlank()) InfoRow("From", p.sender)
            InfoRow("Found in", p.sources.joinToString(" + ") { it.label })
            p.cardLast4?.let { InfoRow("Card", "•••• $it") }
        }
        Spacer(Modifier.height(12.dp))
        TallyCard(padding = 16.dp, onClick = { next = "edit" }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Lucide.PencilLine, null, tint = c.accent, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text("Edit amount and name", style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp), color = c.ink)
                    Text("Change the amount, date, or minus and plus", style = MaterialTheme.typography.bodyMedium, color = c.soft)
                }
                Icon(Lucide.ChevronRight, null, tint = c.soft, modifier = Modifier.size(18.dp))
            }
        }
        Spacer(Modifier.height(12.dp))
        NoteCard(p)
        Spacer(Modifier.height(12.dp))
        val companyName = tally.company.shownName
        TallyCard(padding = 16.dp, onClick = { next = "side" }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(if (p.company) Lucide.User else Lucide.Building2, null, tint = c.accent, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(if (p.company) "Move to Personal" else "Move to $companyName", style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp), color = c.ink)
                    Text(if (p.company) "It's your own spending" else "It's a company payment", style = MaterialTheme.typography.bodyMedium, color = c.soft)
                }
                Icon(Lucide.ChevronRight, null, tint = c.soft, modifier = Modifier.size(18.dp))
            }
        }
        if (p.kind == com.chanuka.tally.domain.MoveKind.Spend || p.kind == com.chanuka.tally.domain.MoveKind.Out || p.kind == com.chanuka.tally.domain.MoveKind.In) {
            Spacer(Modifier.height(12.dp))
            PaidFromCard(p) { next = "account" }
        }
        if (p.kind == com.chanuka.tally.domain.MoveKind.Spend && !p.isWithdrawal && p.category != Category.Subscriptions) {
            Spacer(Modifier.height(12.dp))
            TallyCard(padding = 16.dp, onClick = { next = "subscription" }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Lucide.Repeat2, null, tint = c.accent, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Make it a subscription", style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp), color = c.ink)
                        Text("It moves to Subscriptions with its renewal date", style = MaterialTheme.typography.bodyMedium, color = c.soft)
                    }
                    Icon(Lucide.ChevronRight, null, tint = c.soft, modifier = Modifier.size(18.dp))
                }
            }
        }
        if (p.kind == com.chanuka.tally.domain.MoveKind.Spend && !p.isWithdrawal) {
            Spacer(Modifier.height(12.dp))
            TallyCard(padding = 16.dp, onClick = { next = "splitparts" }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Lucide.Split, null, tint = c.accent, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Split this payment", style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp), color = c.ink)
                        Text("Into parts with their own category and side", style = MaterialTheme.typography.bodyMedium, color = c.soft)
                    }
                    Icon(Lucide.ChevronRight, null, tint = c.soft, modifier = Modifier.size(18.dp))
                }
            }
        }
        if (p.gmailId != null && tally.repo?.imports?.email != false) {
            Spacer(Modifier.height(12.dp))
            SecondaryButton("See the email", { next = "email" }, Modifier.fillMaxWidth())
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (p.isWithdrawal) PrimaryButton("Split cash", { next = "split" }, Modifier.weight(1f))
            else PrimaryButton("Change category", { next = "category" }, Modifier.weight(1f))
            SecondaryButton("Delete", { next = "delete" }, Modifier.weight(1f), danger = true)
        }
    }
    when (next) {
        "category" -> com.chanuka.tally.ui.sheets.ChangeCategorySheet(p) { next = null; onDismiss() }
        "split" -> com.chanuka.tally.ui.sheets.SplitCashSheet(p) { next = null; onDismiss() }
        "splitparts" -> SplitSheet(p) { split -> next = null; if (split) onDismiss() }
        "side" -> MoveSideSheet(p) { moved -> next = null; if (moved) onDismiss() }
        "delete" -> DeleteSheet(p) { deleted -> next = null; if (deleted) onDismiss() }
        "account" -> AccountPickerSheet(p) { next = null }
        "subscription" -> MakeSubscriptionSheet(p) { next = null; onDismiss() }
        "email" -> EmailSheet(p) { next = null }
        "edit" -> EditPaymentSheet(p) { saved -> next = null; if (saved) onDismiss() }
    }
}

/** A note on the payment, saved when you tap Save. */
@Composable
private fun NoteCard(p: Purchase) {
    val c = LocalTallyColors.current
    val tally = LocalTally.current
    val scope = com.chanuka.tally.ui.rememberAppScope()
    val snackbar = LocalSnackbar.current
    var text by remember(p.id) { mutableStateOf(p.note.orEmpty()) }
    val changed = text.trim() != p.note.orEmpty().trim()
    TallyCard(padding = 16.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Lucide.StickyNote, null, tint = c.ink, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
            Text("Note", style = MaterialTheme.typography.titleMedium, color = c.ink, modifier = Modifier.weight(1f))
            androidx.compose.animation.AnimatedVisibility(changed) {
                com.chanuka.tally.ui.components.LinkText("Save", {
                    scope.launch { tally.repo?.setNote(p, text); snackbar.showSnackbar(if (text.isBlank()) "Note removed" else "Note saved") }
                })
            }
        }
        Spacer(Modifier.height(8.dp))
        com.chanuka.tally.ui.sheets.TallyField(text, { text = it.take(300) }, "Note on this payment", hint = "Like who it was for, or what it covered")
    }
}

/** Moves the payment to the other side, with the choice to send every payment from that merchant there. */
@Composable
private fun MoveSideSheet(p: Purchase, onDone: (moved: Boolean) -> Unit) {
    val tally = LocalTally.current
    val scope = com.chanuka.tally.ui.rememberAppScope()
    val snackbar = LocalSnackbar.current
    val toCompany = !p.company
    val name = if (toCompany) tally.company.shownName else "Personal"
    var always by remember { mutableStateOf(false) }
    TallySheet({ onDone(false) }, title = "Move to $name?", subtitle = "${p.merchant}, ${shown(p.amount)} on ${p.date.format(fullDate)}. It leaves this side's totals and shows under $name.") {
        com.chanuka.tally.ui.sheets.SwitchLine(
            "Always for ${p.merchant}", "Every payment from ${p.merchant}, now and later, goes to $name", always, { always = it },
        )
        Spacer(Modifier.height(16.dp))
        PrimaryButton("Move to $name", {
            scope.launch { tally.repo?.moveToBook(p, toCompany, always); snackbar.showSnackbar("Moved to $name") }
            onDone(true)
        }, Modifier.fillMaxWidth())
    }
}
