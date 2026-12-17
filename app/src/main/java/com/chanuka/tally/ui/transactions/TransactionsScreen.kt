package com.chanuka.tally.ui.transactions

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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Mail
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.unit.dp
import com.chanuka.tally.data.SampleData
import com.chanuka.tally.domain.Category
import com.chanuka.tally.domain.Purchase
import com.chanuka.tally.domain.Source
import com.chanuka.tally.domain.formatQar
import com.chanuka.tally.ui.BottomBarSpace
import com.chanuka.tally.ui.LocalTally
import com.chanuka.tally.ui.LocalSnackbar
import com.chanuka.tally.ui.components.InfoRow
import com.chanuka.tally.ui.components.MerchantLogo
import com.chanuka.tally.ui.components.Period
import com.chanuka.tally.ui.components.PeriodSelector
import com.chanuka.tally.ui.components.Pill
import com.chanuka.tally.ui.components.PrimaryButton
import com.chanuka.tally.ui.components.ScreenTitle
import com.chanuka.tally.ui.components.SecondaryButton
import com.chanuka.tally.ui.components.StateMessage
import com.chanuka.tally.ui.components.Tally
import com.chanuka.tally.ui.components.TallyCard
import com.chanuka.tally.ui.components.TallySheet
import com.chanuka.tally.ui.components.ThinDivider
import com.chanuka.tally.ui.components.color
import com.chanuka.tally.ui.components.enterOnce
import com.chanuka.tally.ui.components.glass
import com.chanuka.tally.ui.components.pressable
import com.chanuka.tally.ui.home.PurchaseRow
import kotlinx.coroutines.launch
import java.time.YearMonth
import java.time.format.DateTimeFormatter

private val dayHeader = DateTimeFormatter.ofPattern("EEEE, d MMMM")
private val fullDate = DateTimeFormatter.ofPattern("d MMMM yyyy")

@Composable
fun TransactionsScreen(period: Period, onPeriod: (Period) -> Unit) {
    val current = YearMonth.from(SampleData.today)
    var query by remember { mutableStateOf("") }
    var category by remember { mutableStateOf<Category?>(null) }
    var open by remember { mutableStateOf<Purchase?>(null) }

    val all = LocalTally.current.purchases
    val inPeriod = remember(period, all) {
        all.filter {
            if (period.wholeYear) it.date.year == period.month.year else YearMonth.from(it.date) == period.month
        }
    }
    val shown = remember(inPeriod, query, category) {
        inPeriod.filter { (category == null || it.category == category) && (query.isBlank() || it.merchant.contains(query.trim(), ignoreCase = true)) }
    }
    val byDay = remember(shown) { shown.groupBy { it.date } }
    val categories = remember(inPeriod) { inPeriod.map { it.category }.distinct().sortedBy { it.ordinal } }

    LazyColumn(
        modifier = Modifier.fillMaxSize().widthIn(max = Tally.MaxWidth),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = BottomBarSpace + 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { ScreenTitle("Activity", eyebrow = "${shown.size} payments · ${formatQar(shown.sumOf { it.amount })}", modifier = Modifier.enterOnce(0)) }
        item { Box(Modifier.enterOnce(1)) { PeriodSelector(period, current, onPeriod) } }
        item { SearchField(query, { query = it }, Modifier.enterOnce(2)) }
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.enterOnce(3)) {
                item { FilterChip("All", category == null) { category = null } }
                items(categories) { c -> FilterChip(c.label, category == c) { category = if (category == c) null else c } }
            }
        }
        if (shown.isEmpty()) {
            item {
                TallyCard {
                    StateMessage(
                        Icons.Outlined.SearchOff,
                        "No payments found",
                        if (query.isNotBlank()) "Nothing matches \"$query\" in ${period.label}." else "No payments in ${period.label}.",
                        action = if (query.isNotBlank() || category != null) "Clear search" else null,
                        onAction = { query = ""; category = null },
                    )
                }
            }
        }
        byDay.entries.forEachIndexed { index, (date, items) ->
            item(key = "h-$date") {
                Row(Modifier.fillMaxWidth().padding(top = 8.dp, start = 4.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(date.format(dayHeader), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                    Text(formatQar(items.sumOf { it.amount }), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            item(key = "l-$date") {
                TallyCard(Modifier.enterOnce(4 + index), padding = 8.dp) {
                    items.forEachIndexed { i, p ->
                        if (i > 0) ThinDivider(Modifier.padding(start = 68.dp, end = 12.dp))
                        PurchaseRow(p, Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) { open = p }
                    }
                }
            }
        }
    }

    open?.let { p -> EmailBriefSheet(p, onDismiss = { open = null }) }
}

@Composable
private fun SearchField(value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(16.dp)
    Row(
        modifier.fillMaxWidth().height(50.dp).glass(shape).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Outlined.Search, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(10.dp))
        Box(Modifier.weight(1f)) {
            if (value.isEmpty()) Text("Search shops", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            BasicTextField(
                value = value,
                onValueChange = onChange,
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (value.isNotEmpty()) {
            Icon(
                Icons.Outlined.Close, "Clear",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp).pressable { onChange("") },
            )
        }
    }
}

@Composable
private fun FilterChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(50)
    Text(
        label,
        style = MaterialTheme.typography.labelLarge,
        color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
        modifier = Modifier
            .pressable(onClick)
            .let { if (selected) it.background(MaterialTheme.colorScheme.primary, shape) else it.glass(shape) }
            .padding(horizontal = 16.dp, vertical = 9.dp),
    )
}

/** Small pop-up on the same screen with a brief of the email the payment came from, and ways to fix it. */
@Composable
private fun EmailBriefSheet(p: Purchase, onDismiss: () -> Unit) {
    val snackbar = LocalSnackbar.current
    val scope = rememberCoroutineScope()
    val tally = LocalTally.current
    val context = LocalContext.current
    var next by remember { mutableStateOf<String?>(null) }
    TallySheet(onDismiss) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            MerchantLogo(p.merchant, p.category, size = 56.dp, domain = p.domain)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(p.merchant, style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.height(4.dp))
                if (p.isWithdrawal) Pill("Cash withdrawal", MaterialTheme.colorScheme.primary) else Pill(p.category.label, p.category.color)
            }
        }
        Spacer(Modifier.height(20.dp))
        Text(formatQar(p.amount), style = MaterialTheme.typography.displayMedium)
        if (p.currency != "QAR") {
            Text("Charged as ${p.currency} ${"%,.2f".format(p.originalAmount)}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(
            "${p.date.format(fullDate)} at ${p.time}",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (p.needsCheck) {
            Spacer(Modifier.height(16.dp))
            com.chanuka.tally.ui.components.TallyBanner(
                "Please check this one", "Tally read this email but wasn't sure about the shop or the amount.",
                com.chanuka.tally.ui.components.BannerKind.Warning, action = "Looks right",
                onAction = { scope.launch { tally.repo?.markChecked(p) }; onDismiss() },
            )
        }
        Spacer(Modifier.height(20.dp))
        TallyCard(padding = 16.dp) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    if (Source.Email in p.sources) Icons.Outlined.Mail else if (Source.Notification in p.sources) Icons.Outlined.NotificationsNone else Icons.Outlined.TouchApp,
                    null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(if (Source.Email in p.sources) "Email brief" else "Details", style = MaterialTheme.typography.titleSmall)
            }
            Spacer(Modifier.height(8.dp))
            Text(p.summary.ifBlank { p.note ?: "Added by you." }, style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(8.dp))
            ThinDivider()
            Spacer(Modifier.height(4.dp))
            if (p.sender.isNotBlank()) InfoRow("From", p.sender)
            InfoRow("Found in", p.sources.joinToString(" + ") { it.label })
            p.cardLast4?.let { InfoRow("Card", "•••• $it") }
        }
        Spacer(Modifier.height(20.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (p.isWithdrawal) SecondaryButton("Split cash", { next = "split" }, Modifier.weight(1f))
            else SecondaryButton("Change category", { next = "category" }, Modifier.weight(1f))
            PrimaryButton(if (p.gmailId != null) "Open in Gmail" else "Delete", {
                if (p.gmailId != null) {
                    val ok = runCatching {
                        context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW,
                            android.net.Uri.parse("https://mail.google.com/mail/u/0/#all/${p.gmailId}")))
                    }.isSuccess
                    if (!ok) scope.launch { snackbar.showSnackbar("Couldn't open Gmail") }
                } else next = "delete"
            }, Modifier.weight(1f))
        }
        if (p.gmailId != null && !tally.isSample) {
            Spacer(Modifier.height(8.dp))
            SecondaryButton("Delete from Tally", { next = "delete" }, Modifier.fillMaxWidth())
        }
    }
    when (next) {
        "category" -> com.chanuka.tally.ui.sheets.ChangeCategorySheet(p) { next = null; onDismiss() }
        "split" -> com.chanuka.tally.ui.sheets.SplitCashSheet(p) { next = null; onDismiss() }
        "delete" -> com.chanuka.tally.ui.components.TallyDialog(
            title = "Delete this payment?",
            text = "It leaves your totals. The email stays in Gmail and won't be read again.",
            confirmText = "Delete",
            onConfirm = { scope.launch { tally.repo?.deletePurchase(p); snackbar.showSnackbar("Deleted") }; next = null; onDismiss() },
            onDismiss = { next = null },
            destructive = true,
        )
    }
}
