package com.chanuka.tally.ui.home

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chanuka.tally.data.GmailState
import com.chanuka.tally.domain.BudgetUse
import com.chanuka.tally.domain.Category
import com.chanuka.tally.domain.CategoryTotal
import com.chanuka.tally.domain.Purchase
import com.chanuka.tally.domain.budgetUse
import com.chanuka.tally.domain.changeForMonth
import com.chanuka.tally.domain.formatQar
import com.chanuka.tally.domain.monthlyTotals
import com.chanuka.tally.domain.summarize
import com.chanuka.tally.domain.summarizeYear
import com.chanuka.tally.ui.LocalTally
import com.chanuka.tally.ui.TallyState
import com.chanuka.tally.ui.components.AmountText
import com.chanuka.tally.ui.components.Badge
import com.chanuka.tally.ui.components.BannerKind
import com.chanuka.tally.ui.components.CategoryIcon
import com.chanuka.tally.ui.components.CircleButton
import com.chanuka.tally.ui.components.HeroCard
import com.chanuka.tally.ui.components.LinkText
import com.chanuka.tally.ui.components.MerchantLogo
import com.chanuka.tally.ui.components.Period
import com.chanuka.tally.ui.components.PeriodSelector
import com.chanuka.tally.ui.components.ScreenPaddingValues
import com.chanuka.tally.ui.components.ScreenTitle
import com.chanuka.tally.ui.components.SecondaryButton
import com.chanuka.tally.ui.components.Segmented
import com.chanuka.tally.ui.components.StateMessage
import com.chanuka.tally.ui.components.Tally
import com.chanuka.tally.ui.components.TallyBanner
import com.chanuka.tally.ui.components.TallyCard
import com.chanuka.tally.ui.components.ThinDivider
import com.chanuka.tally.ui.components.color
import com.chanuka.tally.ui.components.enterOnce
import com.chanuka.tally.ui.components.glass
import com.chanuka.tally.ui.components.money
import com.chanuka.tally.ui.components.shown
import com.chanuka.tally.ui.components.shownExact
import com.chanuka.tally.ui.components.exact
import com.chanuka.tally.ui.components.pressable
import com.chanuka.tally.ui.theme.LocalReduceMotion
import com.chanuka.tally.ui.theme.LocalTallyColors
import com.chanuka.tally.ui.theme.Lucide
import com.chanuka.tally.ui.theme.Tabular
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.abs

private val dayFormat = DateTimeFormatter.ofPattern("d MMM")

@Composable
fun HomeScreen(period: Period, onPeriod: (Period) -> Unit, onSeeAll: () -> Unit, onAccounts: () -> Unit, onOpen: (String) -> Unit = {}, onReview: () -> Unit = onSeeAll) {
    val today = LocalDate.now()
    val current = YearMonth.from(today)
    val tally = LocalTally.current
    val c = LocalTallyColors.current
    val mode = tally.repo?.imports?.mode?.collectAsState()?.value ?: com.chanuka.tally.work.ImportMode.Email
    val email = mode == com.chanuka.tally.work.ImportMode.Email
    val all = tally.purchases
    val summary = remember(period, all) {
        if (period.wholeYear) summarizeYear(all, period.month.year) else summarize(all, period.month)
    }
    val change = remember(period, all) { if (period.wholeYear) null else changeForMonth(all, period.month, today) }
    val budgets = remember(summary, tally.budgets) { budgetUse(summary, tally.budgets) }
    var sheet by remember { mutableStateOf<String?>(null) }
    val yearBars = remember(period.month.year, all) { monthlyTotals(all, period.month.year) }
    val inPeriod = remember(period, all) {
        all.filter { !it.isWithdrawal && if (period.wholeYear) it.date.year == period.month.year else YearMonth.from(it.date) == period.month }
    }
    val recent = remember(inPeriod) { inPeriod.take(5) }
    val scope = com.chanuka.tally.ui.rememberAppScope()

    // Swipe left or right anywhere on Home to change month (or year).
    var drag by remember { mutableFloatStateOf(0f) }
    val view = androidx.compose.ui.platform.LocalView.current
    val swipe = Modifier.pointerInput(period) {
        detectHorizontalDragGestures(
            onDragStart = { drag = 0f },
            onDragEnd = {
                if (drag > 120f) { com.chanuka.tally.ui.components.Haptics.play(view, com.chanuka.tally.ui.components.Haptics.Kind.Tick); onPeriod(period.previous()) }
                else if (drag < -120f && period.hasNext(current)) { com.chanuka.tally.ui.components.Haptics.play(view, com.chanuka.tally.ui.components.Haptics.Kind.Tick); onPeriod(period.next()) }
                drag = 0f
            },
        ) { _, amount -> drag += amount }
    }

    Box(Modifier.fillMaxSize().then(swipe)) {
        LazyColumn(
            modifier = Modifier.fillMaxSize().widthIn(max = Tally.MaxWidth).align(Alignment.TopCenter),
            contentPadding = ScreenPaddingValues,
            verticalArrangement = Arrangement.spacedBy(Tally.Gap),
        ) {
            item {
                ScreenTitle("Tally", eyebrow = greeting(), modifier = Modifier.enterOnce(0)) {
                    val g = tally.gmail
                    // The crossed-out mail only means "not connected"; a failed check keeps the plain mail, in the warm colour.
                    val problem = g is GmailState.Error || g is GmailState.NeedsSignIn || g is GmailState.NotConnected
                    if (!email) CircleButton(Lucide.ReceiptText, "Messages used", { onOpen("messages") })
                    else CircleButton(if (gmailLinked(g)) Lucide.Mail else Lucide.MailX, "Gmail", { sheet = "gmail" }, tint = if (problem) c.accent else null)
                    CircleButton(Lucide.Landmark, "Accounts", onAccounts)
                }
            }
            item {
                com.chanuka.tally.ui.components.BookSwitch(
                    tally.book, tally.company.shownName, { b -> tally.repo?.setBook(b) },
                    Modifier.enterOnce(1).padding(bottom = 2.dp),
                )
            }
            if (!tally.isCompany) item { VacationLink { onOpen("vacation") } }
            if (!email) item {
                TallyCard(onClick = { onOpen("sources") }) {
                    Text(if (mode.name == "SMS") "SMS imports" else "Automatic imports off", color = c.ink, style = MaterialTheme.typography.titleMedium)
                    Text(if (mode.name == "SMS") tally.repo?.imports?.status?.collectAsState()?.value ?: "Manage approved senders" else "Choose Email or SMS", color = c.soft)
                }
            }
            if (email) item { Box(Modifier.enterOnce(1)) { GmailBanner(tally) { sheet = "scan" } } }
            if (email) item { com.chanuka.tally.ui.components.BackgroundCheck.Card(gmailLinked(tally.gmail)) }
            if (tally.movesToCheck.isNotEmpty()) {
                item {
                    TallyBanner(
                        "${tally.movesToCheck.size} money ${if (tally.movesToCheck.size == 1) "move" else "moves"} to check",
                        "Tally found money received or sent and isn't sure what it is. Your answer keeps balances right.",
                        BannerKind.Warning, action = "Check", onAction = onAccounts,
                    )
                }
            }
            if (tally.unsure.isNotEmpty()) {
                item {
                    TallyBanner(
                        "${tally.unsure.size} ${if (tally.unsure.size == 1) "payment" else "payments"} to check",
                        "Tally wasn't sure about these. A quick look keeps your totals right.",
                        BannerKind.Warning, action = "Review", onAction = onReview,
                    )
                }
            }
            if (tally.duplicates.isNotEmpty()) {
                item {
                    TallyBanner(
                        "${tally.duplicates.size} possible ${if (tally.duplicates.size == 1) "duplicate" else "duplicates"}",
                        "These may be one purchase saved twice. Have a look, then merge or keep both.",
                        BannerKind.Warning, action = "Check", onAction = { onOpen("duplicates") },
                    )
                }
            }
            if (email) (tally.gmail as? GmailState.Connected)?.aiProblem?.let { msg ->
                item { TallyBanner("DeepSeek needs a look", msg, BannerKind.Error, action = "Open Settings") { sheet = "key" } }
            }
            // Hero: period, total spent, and how it compares.
            item {
                HeroCard(Modifier.enterOnce(2)) {
                    PeriodSelector(period, current, onPeriod)
                    Spacer(Modifier.height(16.dp))
                    Text("Total spent", style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp), color = c.soft)
                    AmountText(summary.total, Modifier.padding(top = 2.dp, bottom = 9.dp))
                    when {
                        change != null && change != 0 -> {
                            val down = change < 0
                            Badge(
                                "${abs(change)}% ${if (down) "less" else "more"} than last month${if (period.isCurrent(current)) " to date" else ""}",
                                ink = if (down) c.goodInk else c.dangerInk, bg = if (down) c.goodBg else c.dangerBg,
                                icon = if (down) Lucide.TrendingDown else Lucide.TrendingUp,
                            )
                        }
                        period.wholeYear && summary.total > 0 -> Text(
                            "About ${shown(summary.total / yearBars.count { it > 0 }.coerceAtLeast(1))} a month",
                            style = MaterialTheme.typography.bodyMedium, color = c.soft,
                        )
                        else -> Text("${inPeriod.size} recorded ${if (inPeriod.size == 1) "payment" else "payments"}", style = MaterialTheme.typography.bodyMedium, color = c.soft)
                    }
                }
            }
            if (summary.total <= 0.0) {
                item {
                    TallyCard(Modifier.enterOnce(3)) {
                        val g = tally.gmail
                        when {
                            !email -> StateMessage(Lucide.ReceiptText, "Nothing here yet",
                                "Add a payment manually or manage automatic imports.", action = "Transaction sources", onAction = { onOpen("sources") })
                            !gmailLinked(g) -> StateMessage(
                                Lucide.ReceiptText, "Nothing here yet",
                                "Connect Gmail and Tally fills this in from your receipts.",
                                action = "Connect Gmail", onAction = tally.connectGmail,
                            )
                            g is GmailState.Error -> StateMessage(
                                Lucide.ReceiptText, "Nothing here yet",
                                "Gmail is connected. Tally adds your receipts as soon as it can reach Gmail.",
                                action = "Try again", onAction = tally.checkNow,
                            )
                            g is GmailState.Checking || g is GmailState.Slowing || g is GmailState.Paused -> StateMessage(
                                Lucide.ReceiptText, "Nothing here yet",
                                "Tally is checking your receipts now. They show here as they're found.",
                            )
                            else -> StateMessage(
                                Lucide.ReceiptText, "Nothing here yet",
                                "No spending found for ${period.label}. Try another month, or scan older emails.",
                                action = "Scan older emails", onAction = { sheet = "scan" },
                            )
                        }
                    }
                }
            } else {
                if (period.wholeYear) {
                    item {
                        TallyCard(Modifier.enterOnce(3)) {
                            Text("Month by month", style = MaterialTheme.typography.titleLarge, color = c.ink)
                            Spacer(Modifier.height(16.dp))
                            YearBars(yearBars, if (period.month.year == current.year) current.monthValue else null) { m ->
                                onPeriod(Period(YearMonth.of(period.month.year, m), false))
                            }
                        }
                    }
                }
                item { Breakdown(summary.byCategory, onSeeAll, Modifier.enterOnce(4)) }
                if (!period.wholeYear) {
                    item { BudgetsCard(budgets, Modifier.enterOnce(5)) { sheet = "budgets" } }
                    item { MonthCompareCard(all, period.month, Modifier.enterOnce(5)) }
                    item { HeatmapCard(all, period.month, Modifier.enterOnce(6), onDay = onSeeAll) }
                    if (!tally.isCompany) item { SavingsGoalCard(Modifier.enterOnce(6)) { sheet = "goal" } }
                    item { MonthlySavingCard(Modifier.enterOnce(6)) { sheet = "monthly" } }
                }
                if (!period.wholeYear && period.month.isBefore(current)) {
                    item { MonthlySummaryCard(period.month, Modifier.enterOnce(6)) }
                }
                item { InsightLinks(onYear = { onOpen("year") }, onPlaces = { onOpen("places") }, modifier = Modifier.enterOnce(7)) }
                item {
                    Column(Modifier.enterOnce(7)) {
                        com.chanuka.tally.ui.components.SectionHeader("Latest payments", action = "See all", onAction = onSeeAll)
                        Spacer(Modifier.height(8.dp))
                        com.chanuka.tally.ui.components.ListCard {
                            recent.forEachIndexed { i, p ->
                                if (i > 0) ThinDivider()
                                PurchaseRow(p, onClick = onSeeAll)
                            }
                        }
                    }
                }
            }
        }
    }
    when (sheet) {
        "budgets" -> com.chanuka.tally.ui.sheets.BudgetsSheet { sheet = null }
        "goal" -> com.chanuka.tally.ui.sheets.SavingsGoalSheet { sheet = null }
        "monthly" -> com.chanuka.tally.ui.sheets.MonthlySavingSheet { sheet = null }
        "scan" -> com.chanuka.tally.ui.sheets.ScanSheet { sheet = null }
        "key" -> com.chanuka.tally.ui.sheets.DeepSeekKeySheet { sheet = null }
        "gmail" -> GmailSheet(tally, onScan = { sheet = "scan" }) { sheet = null }
    }
}

/**
 * "Spending breakdown" from the design: All spending / Without rent, the ring with arrows to step
 * through categories, and the list of categories with the chosen one highlighted.
 */
@Composable
private fun Breakdown(byCategory: List<CategoryTotal>, onPayments: () -> Unit, modifier: Modifier = Modifier) {
    val c = LocalTallyColors.current
    val hasRent = byCategory.any { it.category == Category.Rent }
    var skipRent by remember { mutableStateOf(false) }
    val shown = remember(byCategory, skipRent) { if (skipRent) byCategory.filter { it.category != Category.Rent } else byCategory }
    var active by remember(shown) { mutableIntStateOf(0) }
    var expanded by remember { mutableStateOf(false) }
    val total = shown.sumOf { it.amount }
    Column(
        modifier.fillMaxWidth().glass(Tally.CardShape, strong = !LocalTallyColors.current.isDark).padding(start = 17.dp, end = 17.dp, top = 17.dp, bottom = 9.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Spending breakdown", style = MaterialTheme.typography.titleLarge, color = c.ink, modifier = Modifier.weight(1f))
            LinkText("Payments", onPayments, trailingIcon = Lucide.ArrowUpRight)
        }
        if (hasRent) {
            Spacer(Modifier.height(12.dp))
            Segmented(listOf("All spending", "Without rent"), if (skipRent) 1 else 0, { skipRent = it == 1 })
        }
        Spacer(Modifier.height(12.dp))
        if (shown.isEmpty()) {
            Text("No spending outside rent.", style = MaterialTheme.typography.bodyMedium, color = c.soft, modifier = Modifier.padding(bottom = 16.dp))
            return@Column
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            CircleButton(Lucide.ChevronLeft, "Previous category", { active = (active - 1 + shown.size) % shown.size }, size = 40.dp, tint = c.accent, enabled = shown.size > 1)
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                DonutChart(shown, active, { active = it }, Modifier.widthIn(max = 230.dp).fillMaxWidth(0.92f))
            }
            CircleButton(Lucide.ChevronRight, "Next category", { active = (active + 1) % shown.size }, size = 40.dp, tint = c.accent, enabled = shown.size > 1)
        }
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 12.dp, bottom = 6.dp)) {
            Text("${shown.size} ${if (shown.size == 1) "category" else "categories"}", style = MaterialTheme.typography.bodySmall, color = c.soft, modifier = Modifier.weight(1f))
            Text(shown(total), style = MaterialTheme.typography.labelMedium.merge(Tabular), color = c.ink)
        }
        val visible = if (expanded || shown.size <= 3) shown else shown.take(3)
        Column(Modifier.animateContentSize(tween(300, easing = FastOutSlowInEasing))) {
            visible.forEachIndexed { i, ct ->
                if (i > 0 && i != active && i - 1 != active) ThinDivider()
                else if (i > 0) Spacer(Modifier.height(1.dp))
                SplitLine(ct, total, i == active) { active = i }
            }
        }
        if (shown.size > 3) {
            ThinDivider(Modifier.padding(top = 2.dp))
            Row(
                Modifier.fillMaxWidth().height(44.dp).clip(RoundedCornerShape(12.dp)).pressable { expanded = !expanded },
                horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(if (expanded) "Show less" else "Show all ${shown.size} categories", style = MaterialTheme.typography.labelMedium, color = c.accent)
                Spacer(Modifier.width(6.dp))
                Icon(if (expanded) Lucide.ChevronUp else Lucide.ChevronDown, null, tint = c.accent, modifier = Modifier.size(16.dp))
            }
        }
    }
}

@Composable
private fun SplitLine(ct: CategoryTotal, total: Double, selected: Boolean, onClick: () -> Unit) {
    val c = LocalTallyColors.current
    val tone = ct.category.color
    val highlight by animateFloatAsState(if (selected) 1f else 0f, tween(if (LocalReduceMotion.current) 0 else 240), label = "line")
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(RoundedCornerShape(15.dp))
            .background(Brush.horizontalGradient(listOf(tone.copy(alpha = 0.14f * highlight), tone.copy(alpha = 0.05f * highlight))))
            .pressable(onClick).padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CategoryIcon(ct.category, 36.dp)
        Spacer(Modifier.width(10.dp))
        Text(ct.category.label, style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp), color = c.ink, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(money(com.chanuka.tally.domain.Display.of(ct.amount)), style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.sp).merge(Tabular), color = c.ink)
        Text(share(ct.amount, total), style = MaterialTheme.typography.bodySmall.merge(Tabular), color = c.soft, modifier = Modifier.width(56.dp), textAlign = androidx.compose.ui.text.style.TextAlign.End)
    }
}

@Composable
private fun BudgetsCard(budgets: List<BudgetUse>, modifier: Modifier = Modifier, onEdit: () -> Unit) {
    val c = LocalTallyColors.current
    TallyCard(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Budgets", style = MaterialTheme.typography.titleLarge, color = c.ink, modifier = Modifier.weight(1f))
            LinkText(if (budgets.isEmpty()) "Set up" else "Edit", onEdit, trailingIcon = Lucide.PencilLine)
        }
        if (budgets.isEmpty()) {
            Text("Set a monthly limit for the categories you want to watch.", style = MaterialTheme.typography.bodyMedium, color = c.soft, modifier = Modifier.padding(top = 4.dp))
        } else {
            budgets.forEachIndexed { i, b -> BudgetBar(b, i) }
        }
    }
}

@Composable
private fun BudgetBar(use: BudgetUse, index: Int) {
    val c = LocalTallyColors.current
    val reduce = LocalReduceMotion.current
    var started by remember { mutableStateOf(reduce) }
    LaunchedEffect(Unit) { started = true }
    val fill by animateFloatAsState(
        targetValue = if (started) use.fraction.coerceIn(0f, 1f) else 0f,
        animationSpec = tween(if (reduce) 0 else 900, delayMillis = if (reduce) 0 else 80 * index, easing = FastOutSlowInEasing),
        label = "budget",
    )
    val bar: Color = when {
        use.fraction >= 1f -> com.chanuka.tally.ui.theme.Negative
        use.fraction >= 0.8f -> Color(0xFFD9A443)
        else -> use.category.color
    }
    Column(Modifier.padding(top = 14.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
            Text(use.category.label, style = MaterialTheme.typography.titleSmall, color = c.ink, modifier = Modifier.weight(1f))
            Text("${shown(use.spent)} / ${money(com.chanuka.tally.domain.Display.of(use.limit))}", style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp).merge(Tabular), color = if (use.fraction >= 1f) c.dangerInk else c.soft)
        }
        Box(Modifier.padding(top = 7.dp).fillMaxWidth().height(7.dp).clip(RoundedCornerShape(10.dp)).background(c.track)) {
            Box(Modifier.fillMaxWidth(fill).height(7.dp).clip(RoundedCornerShape(9.dp)).background(bar))
        }
    }
}

/** A short note on a finished month, written by DeepSeek from the category totals. */
@Composable
private fun MonthlySummaryCard(month: YearMonth, modifier: Modifier = Modifier) {
    val tally = LocalTally.current
    val c = LocalTallyColors.current
    val repo = tally.repo
    val scope = com.chanuka.tally.ui.rememberAppScope()
    val flow = remember(month, repo) { repo?.summary(month) ?: kotlinx.coroutines.flow.flowOf(null) }
    val text by flow.collectAsState(initial = null)
    var busy by remember(month) { mutableStateOf(false) }
    var problem by remember(month) { mutableStateOf<String?>(null) }
    if (!tally.prefs.monthlySummary && text == null) return
    TallyCard(modifier.animateContentSize()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            com.chanuka.tally.ui.components.IconTile(Lucide.Sparkles, 36.dp)
            Spacer(Modifier.width(11.dp))
            Text("${month.month.getDisplayName(TextStyle.FULL, Locale.ENGLISH)} in a few words", style = MaterialTheme.typography.titleMedium, color = c.ink)
        }
        Spacer(Modifier.height(10.dp))
        val body = when {
            text != null -> text!!
            busy -> "Writing…"
            problem != null -> problem!!
            tally.ai is com.chanuka.tally.data.AiState.NoKey -> "Add your DeepSeek key in Settings to get a short summary of each month."
            else -> "No summary for this month yet."
        }
        Text(body, style = MaterialTheme.typography.bodyLarge.copy(fontSize = 14.sp), color = c.soft)
        if (text == null && !busy && tally.ai !is com.chanuka.tally.data.AiState.NoKey && repo != null) {
            Spacer(Modifier.height(12.dp))
            SecondaryButton("Write summary", {
                busy = true
                scope.launch { problem = repo.writeSummary(month); busy = false }
            })
        }
    }
}

@Composable
private fun GmailBanner(tally: TallyState, onScan: () -> Unit) {
    when (val g = tally.gmail) {
        is GmailState.NotConnected -> TallyBanner(
            "Connect your Gmail",
            "Tally finds your receipts there. It can only read your emails, never send or change them.",
            BannerKind.Info, action = "Connect Gmail", onAction = tally.connectGmail,
        )
        is GmailState.Checking -> TallyBanner("Checking your receipts", checkingLine(g.done, g.total, g.added), BannerKind.Info)
        is GmailState.Slowing -> TallyBanner(
            "Still checking, a little slower",
            "Gmail limits how fast apps can read, so Tally waits ${g.seconds} seconds and carries on. " + checkingLine(g.done, g.total, g.added),
            BannerKind.Info,
        )
        is GmailState.Paused -> TallyBanner(
            "Paused for a few minutes",
            "Gmail asked Tally to wait. Everything found so far is saved, and Tally tries again by itself in 5 minutes.",
            BannerKind.Info,
        )
        is GmailState.NeedsSignIn -> TallyBanner(
            "Sign in to Gmail again",
            "New receipts can't be read until you do.",
            BannerKind.Error, action = "Sign in", onAction = tally.connectGmail,
        )
        is GmailState.Error -> {
            val context = androidx.compose.ui.platform.LocalContext.current
            when {
                g.fixUrl != null -> TallyBanner("Couldn't check Gmail", g.message, BannerKind.Error, action = "Open Google Cloud") {
                    runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(g.fixUrl))) }
                }
                g.signInAgain -> TallyBanner("Couldn't check Gmail", g.message, BannerKind.Error, action = "Sign in again", onAction = tally.connectGmail)
                else -> TallyBanner("Couldn't check Gmail", g.message, BannerKind.Error, action = "Try again", onAction = tally.checkNow)
            }
        }
        is GmailState.Connected -> if (tally.purchases.isEmpty()) TallyBanner(
            "No receipts found yet",
            "Gmail is connected. Scan older emails to bring in past months.",
            BannerKind.Success, action = "Scan older emails", onAction = onScan,
        )
    }
}

/** What the Gmail button on Home opens: the connection's state and what to do about it. */
@Composable
private fun GmailSheet(tally: TallyState, onScan: () -> Unit, onDismiss: () -> Unit) {
    val c = LocalTallyColors.current
    val g = tally.gmail
    val (title, line) = when (g) {
        is GmailState.NotConnected -> "Not connected" to "Connect Gmail so Tally can find your receipts. It only reads; it never sends, deletes or changes mail."
        is GmailState.Checking -> "Checking now" to checkingLine(g.done, g.total, g.added)
        is GmailState.Slowing -> "Still checking, a little slower" to "Gmail limits how fast apps can read, so Tally waits ${g.seconds} seconds and carries on. " + checkingLine(g.done, g.total, g.added)
        is GmailState.Paused -> "Paused for a few minutes" to "Gmail asked Tally to wait. Everything found so far is saved, and Tally tries again by itself in 5 minutes."
        is GmailState.NeedsSignIn -> "Sign-in needed" to "Google asked you to sign in again before Tally can read new receipts."
        is GmailState.Error -> "Couldn't check Gmail" to g.message
        is GmailState.Connected -> "Connected" to ((g.lastSyncMillis?.let { "Last checked " + java.time.Instant.ofEpochMilli(it).atZone(java.time.ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("d MMM, HH:mm")) + ". " } ?: "") +
            "Tally looks for new receipts about every 15 minutes. For older emails, use Scan older emails.")
    }
    com.chanuka.tally.ui.components.TallySheet(onDismiss, title = "Gmail") {
        Spacer(Modifier.height(8.dp))
        com.chanuka.tally.ui.components.ListCard {
            com.chanuka.tally.ui.components.ListRow(
                title, subtitle = line, subtitleColor = if (g is GmailState.Error || g is GmailState.NeedsSignIn) c.accent else null,
                leading = { com.chanuka.tally.ui.components.IconTile(if (g is GmailState.Connected) Lucide.Mail else Lucide.MailX) },
            )
        }
        tally.repo?.gmailNote()?.let { note ->
            Text(note, style = MaterialTheme.typography.bodySmall, color = c.soft, modifier = Modifier.padding(top = 10.dp, start = 4.dp, end = 4.dp))
        }
        Spacer(Modifier.height(18.dp))
        when (g) {
            is GmailState.Connected -> Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SecondaryButton("Scan older emails", { onDismiss(); onScan() }, Modifier.weight(1f))
                com.chanuka.tally.ui.components.PrimaryButton("Check now", { tally.checkNow(); onDismiss() }, Modifier.weight(1f))
            }
            is GmailState.Checking, is GmailState.Slowing -> com.chanuka.tally.ui.components.LoadingState("Checking your receipts")
            is GmailState.Paused -> SecondaryButton("Close", onDismiss, Modifier.fillMaxWidth())
            is GmailState.Error -> {
                val context = androidx.compose.ui.platform.LocalContext.current
                when {
                    g.fixUrl != null -> com.chanuka.tally.ui.components.PrimaryButton("Open Google Cloud", {
                        runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(g.fixUrl))) }
                    }, Modifier.fillMaxWidth())
                    g.signInAgain -> com.chanuka.tally.ui.components.PrimaryButton("Sign in again", { tally.connectGmail(); onDismiss() }, Modifier.fillMaxWidth())
                    else -> com.chanuka.tally.ui.components.PrimaryButton("Try again", { tally.checkNow(); onDismiss() }, Modifier.fillMaxWidth())
                }
            }
            else -> com.chanuka.tally.ui.components.PrimaryButton("Connect Gmail", { tally.connectGmail(); onDismiss() }, Modifier.fillMaxWidth())
        }
    }
}

/** "Read 120 of 480 emails · 12 new payments so far", or a short line before the count is known. */
internal fun checkingLine(done: Int, total: Int, added: Int): String =
    if (total == 0) "Finding your receipt emails. You can leave the app; it carries on."
    else "Read $done of $total emails" + (if (added > 0) " · $added new ${if (added == 1) "payment" else "payments"} so far." else ".") +
        " You can leave the app; it carries on."

/** Gmail is connected, even if the last check failed or is still running. */
internal fun gmailLinked(g: GmailState): Boolean =
    g !is GmailState.NotConnected && g !is GmailState.NeedsSignIn && !(g is GmailState.Error && g.signInAgain)

private fun greeting(): String {
    val h = java.time.LocalTime.now().hour
    return when {
        h < 12 -> "Good morning"
        h < 17 -> "Good afternoon"
        else -> "Good evening"
    }
}

/** One payment: logo, name, category, amount. Shared with Activity. */
@Composable
fun PurchaseRow(p: Purchase, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, showDate: Boolean = true) {
    val c = LocalTallyColors.current
    com.chanuka.tally.ui.components.ListRow(
        title = p.merchant,
        subtitle = when {
            p.isWithdrawal -> "Cash to your Cash wallet"
            p.transferId != null -> "Transfer between your accounts"
            p.amount < 0 -> "Refund · ${p.category.label}"
            p.kind == com.chanuka.tally.domain.MoveKind.In -> "Money in"
            p.kind == com.chanuka.tally.domain.MoveKind.Out -> "Sent to your own account"
            p.splitFrom != null && p.sender == "From ATM cash" -> "${p.category.label} · paid in ATM cash"
            else -> p.category.label
        } + if (showDate) " · ${p.date.format(dayFormat)}" else "",
        leading = { MerchantLogo(p.merchant, p.category, domain = p.domain) },
        value = com.chanuka.tally.ui.components.signedAmount(p),
        valueColor = if (com.chanuka.tally.ui.components.isMoneyIn(p)) c.goodInk else null,
        trailing = if (p.needsCheck) ({ Box(Modifier.size(8.dp).background(Color(0xFFD9A443), RoundedCornerShape(50))) }) else null,
        onClick = onClick,
        modifier = modifier,
    )
}
