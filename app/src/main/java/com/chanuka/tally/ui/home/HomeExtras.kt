package com.chanuka.tally.ui.home

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chanuka.tally.domain.Compare
import com.chanuka.tally.domain.Purchase
import com.chanuka.tally.domain.Savings
import com.chanuka.tally.ui.LocalTally
import com.chanuka.tally.ui.components.Badge
import com.chanuka.tally.ui.components.LinkText
import com.chanuka.tally.ui.components.Tally
import com.chanuka.tally.ui.components.color
import com.chanuka.tally.ui.components.glass
import com.chanuka.tally.ui.components.shown
import com.chanuka.tally.ui.theme.LocalReduceMotion
import com.chanuka.tally.ui.theme.LocalTallyColors
import com.chanuka.tally.ui.theme.Lucide
import com.chanuka.tally.ui.theme.Tabular
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import kotlin.math.abs

private val monthName = DateTimeFormatter.ofPattern("MMMM")
private val shortDate = DateTimeFormatter.ofPattern("d MMM yyyy")

/** This month (or the chosen one) next to the month before, category by category, with paired bars. */
@Composable
fun MonthCompareCard(all: List<Purchase>, month: YearMonth, modifier: Modifier = Modifier) {
    val c = LocalTallyColors.current
    val today = LocalDate.now()
    val cmp = remember(all, month) { Compare.months(all, month.minusMonths(1), month, today) }
    if (cmp.earlierTotal <= 0 && cmp.laterTotal <= 0) return
    val top = cmp.byCategory.take(4)
    val max = top.maxOfOrNull { maxOf(it.before, it.now) }?.takeIf { it > 0 } ?: 1.0
    Column(modifier.fillMaxWidth().glass(Tally.CardShape).padding(17.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("${month.format(monthName)} vs ${month.minusMonths(1).format(monthName)}", style = MaterialTheme.typography.titleLarge, color = c.ink, modifier = Modifier.weight(1f))
            cmp.percent?.let { p ->
                val down = p <= 0
                Badge("${abs(p)}% ${if (down) "less" else "more"}", ink = if (down) c.goodInk else c.dangerInk, bg = if (down) c.goodBg else c.dangerBg,
                    icon = if (down) Lucide.TrendingDown else Lucide.TrendingUp)
            }
        }
        if (cmp.sameDaysOnly) Text("First ${today.dayOfMonth} days of each month", style = MaterialTheme.typography.bodyMedium, color = c.soft, modifier = Modifier.padding(top = 2.dp))
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Legend(c.soft.copy(alpha = 0.45f), month.minusMonths(1).format(monthName))
            Legend(c.ember, month.format(monthName))
        }
        top.forEachIndexed { i, x ->
            Column(Modifier.padding(top = 12.dp)) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(x.category.label, style = MaterialTheme.typography.titleSmall, color = c.ink, modifier = Modifier.weight(1f))
                    val diff = x.change
                    Text(
                        (if (diff > 0) "+" else if (diff < 0) "−" else "") + shown(abs(diff)),
                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp).merge(Tabular),
                        color = if (diff > 0) c.dangerInk else if (diff < 0) c.goodInk else c.soft,
                    )
                }
                PairBar(x.before / max, c.soft.copy(alpha = 0.45f), i, 0)
                PairBar(x.now / max, x.category.color, i, 1)
            }
        }
        Spacer(Modifier.height(12.dp))
        Row {
            Text("Total", style = MaterialTheme.typography.bodyMedium, color = c.soft, modifier = Modifier.weight(1f))
            Text("${shown(cmp.earlierTotal)} → ${shown(cmp.laterTotal)}", style = MaterialTheme.typography.labelMedium.merge(Tabular), color = c.ink)
        }
    }
}

@Composable
private fun Legend(color: Color, text: String) {
    val c = LocalTallyColors.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(5.dp))
        Text(text, style = MaterialTheme.typography.bodySmall, color = c.soft)
    }
}

@Composable
private fun PairBar(fraction: Double, color: Color, index: Int, row: Int) {
    val c = LocalTallyColors.current
    val reduce = LocalReduceMotion.current
    var started by remember { mutableStateOf(reduce) }
    LaunchedEffect(Unit) { started = true }
    val fill by animateFloatAsState(
        if (started) fraction.toFloat().coerceIn(0f, 1f) else 0f,
        tween(if (reduce) 0 else 850, delayMillis = if (reduce) 0 else 70 * index + 60 * row, easing = FastOutSlowInEasing), label = "pair",
    )
    Box(Modifier.padding(top = 5.dp).fillMaxWidth().height(7.dp).clip(RoundedCornerShape(10.dp)).background(c.track)) {
        if (fill > 0f) Box(Modifier.fillMaxWidth(fill).fillMaxHeight().clip(RoundedCornerShape(10.dp)).background(color))
    }
}

/** The savings goal: how far along it is, and whether you're on pace. Tap to set or change it. */
@Composable
fun SavingsGoalCard(modifier: Modifier = Modifier, onEdit: () -> Unit) {
    val c = LocalTallyColors.current
    val tally = LocalTally.current
    val goal = tally.goal
    Column(modifier.fillMaxWidth().glass(Tally.CardShape).padding(17.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(34.dp).clip(CircleShape).background(c.iconTint), contentAlignment = Alignment.Center) {
                Icon(Lucide.Target, null, tint = c.iconInk, modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.width(10.dp))
            Text(goal?.name ?: "Savings goal", style = MaterialTheme.typography.titleLarge, color = c.ink, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            LinkText(if (goal == null) "Set up" else "Edit", onEdit, trailingIcon = Lucide.PencilLine)
        }
        if (goal == null) {
            Text("Pick an amount and a date. Tally tells you if you're on pace and what to put aside each month.",
                style = MaterialTheme.typography.bodyMedium, color = c.soft, modifier = Modifier.padding(top = 8.dp))
            return@Column
        }
        val p = remember(goal, tally.purchases, tally.incomes, tally.rates) { Savings.progress(goal, tally.purchases, tally.incomes, tally.rates, LocalDate.now()) }
        val reduce = LocalReduceMotion.current
        var started by remember { mutableStateOf(reduce) }
        LaunchedEffect(Unit) { started = true }
        val fill by animateFloatAsState(if (started) p.fraction else 0f, tween(if (reduce) 0 else 1000, easing = FastOutSlowInEasing), label = "goal")
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(shown(p.saved.coerceAtLeast(0.0)), style = MaterialTheme.typography.headlineMedium.merge(Tabular), color = c.ink)
            Spacer(Modifier.width(6.dp))
            Text("of ${shown(goal.target)}", style = MaterialTheme.typography.bodyMedium, color = c.soft, modifier = Modifier.padding(bottom = 3.dp))
        }
        Box(Modifier.padding(top = 10.dp).fillMaxWidth().height(10.dp).clip(RoundedCornerShape(10.dp)).background(c.track)) {
            if (fill > 0f) Box(Modifier.fillMaxWidth(fill).fillMaxHeight().clip(RoundedCornerShape(10.dp))
                .background(androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(c.emberLight, c.ember))))
            // Where an even pace would be today.
            val pace = (p.expected / goal.target).toFloat().coerceIn(0f, 1f)
            if (pace in 0.02f..0.98f) Box(Modifier.fillMaxWidth(pace).fillMaxHeight()) {
                Box(Modifier.align(Alignment.CenterEnd).width(2.dp).fillMaxHeight().background(c.ink.copy(alpha = 0.5f)))
            }
        }
        Spacer(Modifier.height(10.dp))
        val left = goal.target - p.saved
        Badge(
            when {
                left <= 0 -> "Goal reached"
                p.onPace -> "On pace"
                else -> "Behind pace by ${shown(p.expected - p.saved)}"
            },
            ink = if (left <= 0 || p.onPace) c.goodInk else c.warnInk, bg = if (left <= 0 || p.onPace) c.goodBg else c.warnBg,
            icon = if (left <= 0 || p.onPace) Lucide.CircleCheck else Lucide.Info,
        )
        Text(
            if (left <= 0) "You saved ${shown(goal.target)} before ${goal.by.format(shortDate)}."
            else "About ${shown(p.perMonthNeeded)} a month until ${goal.by.format(shortDate)}.",
            style = MaterialTheme.typography.bodyMedium, color = c.soft, modifier = Modifier.padding(top = 8.dp),
        )
        if (p.noIncome) Text("Add your salary in Accounts so Tally can see money coming in.", style = MaterialTheme.typography.bodySmall, color = c.warnInk, modifier = Modifier.padding(top = 4.dp))
    }
}


/** The monthly saving goal: money in this month minus what was spent, against what you want to keep. Tap to set it. */
@Composable
fun MonthlySavingCard(modifier: Modifier = Modifier, onEdit: () -> Unit) {
    val c = LocalTallyColors.current
    val tally = LocalTally.current
    val target = tally.monthlyGoal
    Column(modifier.fillMaxWidth().glass(Tally.CardShape).padding(17.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(34.dp).clip(CircleShape).background(c.iconTint), contentAlignment = Alignment.Center) {
                Icon(Lucide.PiggyBank, null, tint = c.iconInk, modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.width(10.dp))
            Text("Save each month", style = MaterialTheme.typography.titleLarge, color = c.ink, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            LinkText(if (target == null) "Set up" else "Edit", onEdit, trailingIcon = Lucide.PencilLine)
        }
        if (target == null) {
            Text("Pick an amount to keep every month. Tally shows what's left to spend and if you're on pace.",
                style = MaterialTheme.typography.bodyMedium, color = c.soft, modifier = Modifier.padding(top = 8.dp))
            return@Column
        }
        val today = LocalDate.now()
        val m = remember(target, tally.purchases, tally.moves, tally.incomes, tally.rates) {
            com.chanuka.tally.domain.Savings.month(target, tally.purchases, tally.moves, tally.incomes, tally.rates, today)
        }
        val reduce = LocalReduceMotion.current
        var started by remember { mutableStateOf(reduce) }
        LaunchedEffect(Unit) { started = true }
        val fill by animateFloatAsState(if (started) m.fraction else 0f, tween(if (reduce) 0 else 1000, easing = FastOutSlowInEasing), label = "month")
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(shown(m.saved.coerceAtLeast(0.0)), style = MaterialTheme.typography.headlineMedium.merge(Tabular), color = c.ink)
            Spacer(Modifier.width(6.dp))
            Text("of ${shown(target)} this month", style = MaterialTheme.typography.bodyMedium, color = c.soft, modifier = Modifier.padding(bottom = 3.dp))
        }
        Box(Modifier.padding(top = 10.dp).fillMaxWidth().height(10.dp).clip(RoundedCornerShape(10.dp)).background(c.track)) {
            if (fill > 0f) Box(Modifier.fillMaxWidth(fill).fillMaxHeight().clip(RoundedCornerShape(10.dp))
                .background(androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(c.emberLight, c.ember))))
        }
        Spacer(Modifier.height(10.dp))
        val good = m.reached || m.onPace
        Badge(
            when {
                m.reached -> "Goal kept so far"
                m.onPace -> "On pace"
                else -> "Behind by ${shown(m.expected - m.saved.coerceAtLeast(0.0))}"
            },
            ink = if (good) c.goodInk else c.warnInk, bg = if (good) c.goodBg else c.warnBg,
            icon = if (good) Lucide.CircleCheck else Lucide.Info,
        )
        Text(
            (if (m.moneyIn <= 0) "No money in yet this month, ${shown(m.spent)} spent. " else "${shown(m.moneyIn)} in, ${shown(m.spent)} spent. ") +
                when {
                    m.reached -> "You can still spend ${shown(m.canSpend)} and keep it."
                    m.saved < 0 -> "You've spent ${shown(-m.saved)} more than came in."
                    else -> "${m.daysLeft} ${if (m.daysLeft == 1) "day" else "days"} left this month."
                },
            style = MaterialTheme.typography.bodyMedium, color = c.soft, modifier = Modifier.padding(top = 8.dp),
        )
        if (tally.incomes.isEmpty()) Text("Add your salary in Accounts so Tally can see money coming in.", style = MaterialTheme.typography.bodySmall, color = c.warnInk, modifier = Modifier.padding(top = 4.dp))
    }
}
