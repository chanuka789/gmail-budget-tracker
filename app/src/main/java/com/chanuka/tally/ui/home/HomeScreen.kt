package com.chanuka.tally.ui.home

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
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
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.AccountBalance
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.chanuka.tally.data.SampleData
import com.chanuka.tally.domain.BudgetUse
import com.chanuka.tally.domain.Purchase
import com.chanuka.tally.domain.budgetUse
import com.chanuka.tally.domain.changeForMonth
import com.chanuka.tally.domain.formatQar
import com.chanuka.tally.domain.monthlyTotals
import com.chanuka.tally.domain.summarize
import com.chanuka.tally.domain.summarizeYear
import com.chanuka.tally.data.GmailState
import com.chanuka.tally.ui.BottomBarSpace
import com.chanuka.tally.ui.LocalTally
import com.chanuka.tally.ui.TallyState
import com.chanuka.tally.ui.components.BannerKind
import com.chanuka.tally.ui.components.TallyBanner
import com.chanuka.tally.ui.LocalSnackbar
import com.chanuka.tally.ui.components.AnimatedAmount
import com.chanuka.tally.ui.components.MerchantLogo
import com.chanuka.tally.ui.components.Period
import com.chanuka.tally.ui.components.PeriodSelector
import com.chanuka.tally.ui.components.SectionHeader
import com.chanuka.tally.ui.components.StateMessage
import com.chanuka.tally.ui.components.Tally
import com.chanuka.tally.ui.components.TallyCard
import com.chanuka.tally.ui.components.ThinDivider
import com.chanuka.tally.ui.components.color
import com.chanuka.tally.ui.components.enterOnce
import com.chanuka.tally.ui.components.glass
import com.chanuka.tally.ui.components.pressable
import com.chanuka.tally.ui.theme.Negative
import com.chanuka.tally.ui.theme.Positive
import com.chanuka.tally.ui.theme.Warning
import kotlinx.coroutines.launch
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private val dayFormat = DateTimeFormatter.ofPattern("d MMM")

@Composable
fun HomeScreen(period: Period, onPeriod: (Period) -> Unit, onSeeAll: () -> Unit, onAccounts: () -> Unit) {
    val today = SampleData.today
    val current = YearMonth.from(today)
    val tally = LocalTally.current
    val all = tally.purchases
    val summary = remember(period, all) {
        if (period.wholeYear) summarizeYear(all, period.month.year) else summarize(all, period.month)
    }
    val change = remember(period, all) { if (period.wholeYear) null else changeForMonth(all, period.month, today) }
    val budgets = remember(summary) { budgetUse(summary, SampleData.budgets) }
    val yearBars = remember(period.month.year, all) { monthlyTotals(all, period.month.year) }
    val recent = remember(period, all) {
        all.filter { if (period.wholeYear) it.date.year == period.month.year else YearMonth.from(it.date) == period.month }.take(5)
    }
    val snackbar = LocalSnackbar.current
    val scope = rememberCoroutineScope()

    // Swipe left or right anywhere on Home to change month (or year).
    var drag by remember { mutableFloatStateOf(0f) }
    val swipe = Modifier.pointerInput(period) {
        detectHorizontalDragGestures(
            onDragStart = { drag = 0f },
            onDragEnd = {
                if (drag > 120f) onPeriod(period.previous())
                else if (drag < -120f && period.hasNext(current)) onPeriod(period.next())
                drag = 0f
            },
        ) { _, amount -> drag += amount }
    }

    Box(Modifier.fillMaxSize().then(swipe)) {
        LazyColumn(
            modifier = Modifier.fillMaxSize().widthIn(max = Tally.MaxWidth).align(Alignment.TopCenter),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = BottomBarSpace + 72.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().enterOnce(0)) {
                    Column(Modifier.weight(1f)) {
                        Text(greeting(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("Tally", style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.onBackground)
                    }
                    Box(
                        Modifier.size(44.dp).pressable(onAccounts).glass(CircleShape),
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Outlined.AccountBalance, "Accounts", tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(22.dp)) }
                }
            }
            item { Box(Modifier.enterOnce(1)) { GmailBanner(tally) } }
            item { Box(Modifier.enterOnce(1)) { PeriodSelector(period, current, onPeriod) } }
            item {
                Column(Modifier.fillMaxWidth().padding(vertical = 8.dp).enterOnce(2), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        if (period.wholeYear) "Spent in ${period.month.year}" else "Spent in ${period.month.month.getDisplayName(TextStyle.FULL, Locale.ENGLISH)}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(4.dp))
                    AnimatedAmount(summary.total, MaterialTheme.typography.displayLarge)
                    Spacer(Modifier.height(10.dp))
                    if (change != null) ChangeChip(change, period.isCurrent(current))
                    else if (period.wholeYear) {
                        Text(
                            "About ${formatQar(summary.total / yearBars.count { it > 0 }.coerceAtLeast(1))} a month",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            if (summary.total <= 0.0) {
                item {
                    TallyCard(Modifier.enterOnce(3)) {
                        StateMessage(Icons.Outlined.Inbox, "Nothing here yet", "No spending found for ${period.label}. Try another month.")
                    }
                }
            } else {
                if (period.wholeYear) {
                    item {
                        TallyCard(Modifier.enterOnce(3)) {
                            Text("Month by month", style = MaterialTheme.typography.titleLarge)
                            Spacer(Modifier.height(16.dp))
                            YearBars(yearBars, if (period.month.year == current.year) current.monthValue else null) { }
                        }
                    }
                }
                item {
                    TallyCard(Modifier.enterOnce(4)) {
                        Text("Where it went", style = MaterialTheme.typography.titleLarge)
                        Spacer(Modifier.height(16.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            DonutChart(summary.byCategory)
                            Spacer(Modifier.width(20.dp))
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.weight(1f)) {
                                summary.byCategory.take(5).forEach { ct ->
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Box(Modifier.size(8.dp).background(ct.category.color, CircleShape))
                                        Spacer(Modifier.width(8.dp))
                                        Text(ct.category.label, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f), maxLines = 1)
                                        Text(
                                            "${(ct.amount / summary.total * 100).roundToInt()}%",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                if (!period.wholeYear && budgets.isNotEmpty()) {
                    item {
                        TallyCard(Modifier.enterOnce(5)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("Budgets", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                                val over = budgets.count { it.fraction >= 1f }
                                if (over > 0) Text("$over over", style = MaterialTheme.typography.labelMedium, color = Negative)
                            }
                            Spacer(Modifier.height(16.dp))
                            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) { budgets.forEach { BudgetBar(it) } }
                        }
                    }
                }
                item {
                    TallyCard(Modifier.enterOnce(6), onClick = onAccounts) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Accounts & deposits", style = MaterialTheme.typography.titleLarge)
                                Spacer(Modifier.height(4.dp))
                                val total = SampleData.accounts.sumOf { it.qarValue }
                                Text(
                                    "${formatQar(total)} across ${SampleData.accounts.size} accounts · ${SampleData.deposits.size} deposits",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                item { SectionHeader("Recent", Modifier.enterOnce(7), action = "See all", onAction = onSeeAll) }
                item {
                    TallyCard(Modifier.enterOnce(8), padding = 8.dp) {
                        recent.forEachIndexed { i, p ->
                            if (i > 0) ThinDivider(Modifier.padding(start = 68.dp, end = 12.dp))
                            PurchaseRow(p, Modifier.padding(horizontal = 12.dp, vertical = 10.dp))
                        }
                    }
                }
            }
        }

        // Round + button for cash spends, sitting just above the floating bar on the right.
        Box(
            Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 24.dp, bottom = BottomBarSpace + 8.dp)
                .size(56.dp)
                .pressable { scope.launch { snackbar.showSnackbar("Adding cash spends comes in a later step") } }
                .background(MaterialTheme.colorScheme.primary, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Filled.Add, "Add cash spend", tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(26.dp))
        }
    }
}

@Composable
private fun GmailBanner(tally: TallyState) {
    when (val g = tally.gmail) {
        is GmailState.NotConnected -> TallyBanner(
            "Showing sample data",
            "Connect Gmail to see your real receipts. Tally only reads them.",
            BannerKind.Info, action = "Connect Gmail", onAction = tally.connectGmail,
        )
        is GmailState.Checking -> TallyBanner("Checking your receipts", "This can take a minute the first time.", BannerKind.Info)
        is GmailState.NeedsSignIn -> TallyBanner(
            "Sign in to Gmail again",
            "New receipts can't be read until you do.",
            BannerKind.Error, action = "Sign in", onAction = tally.connectGmail,
        )
        is GmailState.Error -> TallyBanner("Couldn't check Gmail", g.message, BannerKind.Error, action = "Try again", onAction = tally.checkNow)
        is GmailState.Connected -> if (tally.isSample) TallyBanner(
            "No receipts found yet",
            "Gmail is connected. Sample data shows until receipts are found.",
            BannerKind.Success, action = "Check now", onAction = tally.checkNow,
        )
    }
}

private fun greeting(): String {
    val h = java.time.LocalTime.now().hour
    return when {
        h < 12 -> "Good morning"
        h < 17 -> "Good afternoon"
        else -> "Good evening"
    }
}

@Composable
private fun ChangeChip(percent: Int, sameDays: Boolean) {
    val up = percent > 0
    val tint = if (up) Negative else Positive
    Row(
        Modifier.background(tint.copy(alpha = 0.10f), RoundedCornerShape(50)).padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(if (up) Icons.Outlined.ArrowUpward else Icons.Outlined.ArrowDownward, null, tint = tint, modifier = Modifier.size(14.dp))
        Spacer(Modifier.width(4.dp))
        Text(
            "${abs(percent)}% " + if (sameDays) "vs same days last month" else "vs the month before",
            style = MaterialTheme.typography.labelMedium,
            color = tint,
        )
    }
}

@Composable
private fun BudgetBar(use: BudgetUse) {
    var started by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { started = true }
    val fill by animateFloatAsState(
        targetValue = if (started) use.fraction.coerceIn(0f, 1f) else 0f,
        animationSpec = tween(1000, easing = FastOutSlowInEasing),
        label = "budget",
    )
    val barColor: Color = when {
        use.fraction >= 1f -> Negative
        use.fraction >= 0.8f -> Warning
        else -> use.category.color
    }
    Column {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
            Text(use.category.label, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            Text(formatQar(use.spent), style = MaterialTheme.typography.titleSmall)
            Text(
                " / ${formatQar(use.limit)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(8.dp))
        Box(
            Modifier.fillMaxWidth().height(8.dp)
                .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f), RoundedCornerShape(50)),
        ) {
            Box(Modifier.fillMaxWidth(fill).height(8.dp).background(barColor, RoundedCornerShape(50)))
        }
    }
}

@Composable
fun PurchaseRow(p: Purchase, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null) {
    Row(
        modifier = Modifier.fillMaxWidth().let { if (onClick != null) it.pressable(onClick) else it }.then(modifier),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MerchantLogo(p.merchant, p.category)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(p.merchant, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(2.dp))
            Text(
                "${p.category.label} · ${p.date.format(dayFormat)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(formatQar(p.amount), style = MaterialTheme.typography.titleSmall)
    }
}
