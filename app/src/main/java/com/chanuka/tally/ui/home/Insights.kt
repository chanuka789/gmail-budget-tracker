package com.chanuka.tally.ui.home

import androidx.compose.ui.draw.drawBehind
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chanuka.tally.domain.Insights
import com.chanuka.tally.domain.Purchase
import com.chanuka.tally.ui.LocalTally
import com.chanuka.tally.ui.components.CircleButton
import com.chanuka.tally.ui.components.HeroCard
import com.chanuka.tally.ui.components.ListCard
import com.chanuka.tally.ui.components.ListRow
import com.chanuka.tally.ui.components.MerchantLogo
import com.chanuka.tally.ui.components.ScreenTitle
import com.chanuka.tally.ui.components.SectionHeader
import com.chanuka.tally.ui.components.Tally
import com.chanuka.tally.ui.components.ThinDivider
import com.chanuka.tally.ui.components.AmountText
import com.chanuka.tally.ui.components.color
import com.chanuka.tally.ui.components.enterOnce
import com.chanuka.tally.ui.components.glass
import com.chanuka.tally.ui.components.pressable
import com.chanuka.tally.ui.components.shown
import com.chanuka.tally.ui.components.StateMessage
import com.chanuka.tally.ui.theme.LocalReduceMotion
import com.chanuka.tally.ui.theme.LocalTallyColors
import com.chanuka.tally.ui.theme.Lucide
import com.chanuka.tally.ui.theme.Tabular
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter

private val monthName = DateTimeFormatter.ofPattern("MMMM")
private val dayName = DateTimeFormatter.ofPattern("EEE d MMM")

/**
 * A calendar of the month where each day's colour shows how much you spent: pale for a light day,
 * deep ember for the heaviest quarter. Tap a day to see what it was.
 */
@Composable
fun HeatmapCard(all: List<Purchase>, month: YearMonth, modifier: Modifier = Modifier, onDay: () -> Unit = {}) {
    val c = LocalTallyColors.current
    val reduce = LocalReduceMotion.current
    val days = remember(all, month) { Insights.heatmap(all, month) }
    if (days.none { it.amount > 0 }) return
    var picked by remember(month) { mutableStateOf(days.filter { it.amount > 0 }.maxByOrNull { it.amount }) }
    val reveal = remember(month) { Animatable(if (reduce) 1f else 0f) }
    LaunchedEffect(month) { if (!reduce) reveal.animateTo(1f, tween(700, easing = FastOutSlowInEasing)) }
    val levels = listOf(c.iconTint, c.ember.copy(alpha = 0.22f), c.ember.copy(alpha = 0.42f), c.ember.copy(alpha = 0.68f), c.ember)
    Column(modifier.fillMaxWidth().glass(Tally.CardShape).padding(17.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Lucide.Flame, null, tint = c.accent, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Heavy spending days", style = MaterialTheme.typography.titleLarge, color = c.ink, modifier = Modifier.weight(1f))
        }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth()) {
            listOf("M", "T", "W", "T", "F", "S", "S").forEach {
                Text(it, style = MaterialTheme.typography.bodySmall, color = c.soft, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
            }
        }
        Spacer(Modifier.height(6.dp))
        val lead = month.atDay(1).dayOfWeek.value - DayOfWeek.MONDAY.value
        val cells = List(lead) { null } + days
        cells.chunked(7).forEachIndexed { w, week ->
            Row(Modifier.fillMaxWidth().padding(vertical = 2.5.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                (0 until 7).forEach { i ->
                    val d = week.getOrNull(i)
                    Box(Modifier.weight(1f).aspectRatio(1f), contentAlignment = Alignment.Center) {
                        if (d != null) {
                            val order = (w * 7 + i) / 35f
                            val chosen = picked?.date == d.date
                            // The reveal is read only while drawing, so the grid never recomposes while it plays.
                            Box(
                                Modifier.fillMaxSize()
                                    .graphicsLayer { val k = ((reveal.value - order) * 4f).coerceIn(0f, 1f); scaleX = 0.7f + 0.3f * k; scaleY = 0.7f + 0.3f * k }
                                    .drawBehind {
                                        val lvl = if (reveal.value >= order) d.level else 0
                                        drawRoundRect(levels[lvl], cornerRadius = androidx.compose.ui.geometry.CornerRadius(9.dp.toPx()))
                                    }
                                    .let { if (chosen) it.border(2.dp, c.ink.copy(alpha = 0.7f), RoundedCornerShape(9.dp)) else it }
                                    .pressable { picked = d }
                                    .semantics { contentDescription = "${d.date.format(dayName)}: ${shown(d.amount)}" },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    d.date.dayOfMonth.toString(), style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp).merge(Tabular),
                                    color = if (d.level >= 3) Color.White else c.soft,
                                )
                            }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            val p = picked
            Column(Modifier.weight(1f)) {
                if (p != null) {
                    Text(p.date.format(dayName), style = MaterialTheme.typography.bodyMedium, color = c.soft)
                    Text(if (p.amount > 0) shown(p.amount) else "Nothing spent", style = MaterialTheme.typography.titleMedium.merge(Tabular), color = c.ink)
                }
            }
            Text("Less", style = MaterialTheme.typography.bodySmall, color = c.soft)
            Spacer(Modifier.width(5.dp))
            levels.forEach { Box(Modifier.padding(horizontal = 1.5.dp).size(11.dp).clip(RoundedCornerShape(3.dp)).background(it)) }
            Spacer(Modifier.width(5.dp))
            Text("More", style = MaterialTheme.typography.bodySmall, color = c.soft)
        }
    }
}

/** Two tiles under the month: your year on one page, and where your money goes. */
@Composable
fun InsightLinks(onYear: () -> Unit, onPlaces: () -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Tally.Gap)) {
        InsightTile(Lucide.CalendarDays, "Your year", "Every month on one page", onYear, Modifier.weight(1f))
        InsightTile(Lucide.MapPin, "Top places", "Where your money goes", onPlaces, Modifier.weight(1f))
    }
}

@Composable
private fun InsightTile(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, text: String, onClick: () -> Unit, modifier: Modifier) {
    val c = LocalTallyColors.current
    Column(modifier.glass(Tally.CardShape).pressable(onClick = onClick).padding(15.dp)) {
        Box(Modifier.size(36.dp).clip(RoundedCornerShape(12.dp)).background(c.iconTint), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = c.iconInk, modifier = Modifier.size(18.dp))
        }
        Spacer(Modifier.height(10.dp))
        Text(title, style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp), color = c.ink)
        Text(text, style = MaterialTheme.typography.bodySmall, color = c.soft, modifier = Modifier.padding(top = 2.dp))
    }
}

/** The whole year on one page: total, each month, categories, top places and the biggest payment. */
@Composable
fun YearScreen(year: Int, onBack: () -> Unit) {
    val tally = LocalTally.current
    val c = LocalTallyColors.current
    var y by remember { mutableStateOf(year) }
    val today = LocalDate.now()
    val s = remember(tally.purchases, y) { Insights.year(tally.purchases, y, today) }
    LazyColumn(
        modifier = Modifier.fillMaxSize().widthIn(max = Tally.MaxWidth),
        contentPadding = PaddingValues(start = 17.dp, end = 17.dp, top = 23.dp, bottom = 48.dp),
        verticalArrangement = Arrangement.spacedBy(Tally.Gap),
    ) {
        item {
            ScreenTitle("$y", eyebrow = if (tally.isCompany) "${tally.company.shownName} · your year" else "Your year", modifier = Modifier.enterOnce(0),
                leading = { CircleButton(Lucide.ArrowLeft, "Back", onBack) }) {
                CircleButton(Lucide.ChevronLeft, "Year before", { y-- })
                CircleButton(Lucide.ChevronRight, "Year after", { if (y < today.year) y++ }, enabled = y < today.year)
            }
        }
        item {
            HeroCard(Modifier.enterOnce(1)) {
                Text("Total spent", style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp), color = c.soft)
                AmountText(s.total, Modifier.padding(top = 2.dp, bottom = 6.dp))
                Text(
                    buildString {
                        append("${s.payments} payments · about ${shown(s.perMonth)} a month")
                        if (s.lastYearTotal > 0) append(" · ${y - 1}: ${shown(s.lastYearTotal)}")
                    },
                    style = MaterialTheme.typography.bodyMedium, color = c.soft,
                )
            }
        }
        if (s.total <= 0) {
            item { com.chanuka.tally.ui.components.TallyCard { StateMessage(Lucide.CalendarDays, "Nothing in $y yet", "Payments from $y show here once Tally has them.") } }
            return@LazyColumn
        }
        item {
            com.chanuka.tally.ui.components.TallyCard(Modifier.enterOnce(2)) {
                Text("Month by month", style = MaterialTheme.typography.titleLarge, color = c.ink)
                Spacer(Modifier.height(16.dp))
                val totals = (1..12).map { m -> s.byMonth.firstOrNull { it.first.monthValue == m }?.second ?: 0.0 }
                YearBars(totals, if (y == today.year) today.monthValue else null) { }
            }
        }
        item { SectionHeader("Categories", Modifier.enterOnce(3)) }
        item {
            ListCard(Modifier.enterOnce(3)) {
                s.byCategory.take(8).forEachIndexed { i, t ->
                    if (i > 0) ThinDivider()
                    ListRow(
                        t.category.label, subtitle = "${(t.amount / s.total * 100).toInt()}% of the year",
                        leading = { Box(Modifier.size(12.dp).clip(RoundedCornerShape(4.dp)).background(t.category.color)) },
                        value = shown(t.amount),
                    )
                }
            }
        }
        item { SectionHeader("Top places", Modifier.enterOnce(4)) }
        item {
            ListCard(Modifier.enterOnce(4)) {
                s.topPlaces.forEachIndexed { i, p ->
                    if (i > 0) ThinDivider()
                    ListRow(p.name, subtitle = "${p.visits} ${if (p.visits == 1) "time" else "times"}", leading = { MerchantLogo(p.name, p.category, domain = p.domain) }, value = shown(p.total))
                }
            }
        }
        s.biggest?.let { b ->
            item { SectionHeader("Biggest payment", Modifier.enterOnce(5)) }
            item { ListCard(Modifier.enterOnce(5)) { ListRow(b.merchant, subtitle = b.date.format(DateTimeFormatter.ofPattern("d MMMM")), leading = { MerchantLogo(b.merchant, b.category, domain = b.domain) }, value = shown(b.amount)) } }
        }
    }
}

/** Where your money goes most: each shop or service with what you spent, how often, and when you last went. */
@Composable
fun PlacesScreen(onBack: () -> Unit) {
    val tally = LocalTally.current
    val c = LocalTallyColors.current
    val today = LocalDate.now()
    val ranges = listOf("This month" to YearMonth.from(today).atDay(1), "3 months" to today.minusMonths(3), "This year" to LocalDate.of(today.year, 1, 1), "All time" to null)
    var pick by remember { mutableStateOf(2) }
    val places = remember(tally.purchases, pick) { Insights.places(tally.purchases, ranges[pick].second, today) }
    val max = places.firstOrNull()?.total?.takeIf { it > 0 } ?: 1.0
    LazyColumn(
        modifier = Modifier.fillMaxSize().widthIn(max = Tally.MaxWidth),
        contentPadding = PaddingValues(start = 17.dp, end = 17.dp, top = 23.dp, bottom = 48.dp),
        verticalArrangement = Arrangement.spacedBy(Tally.Gap),
    ) {
        item {
            ScreenTitle("Top places", eyebrow = if (tally.isCompany) tally.company.shownName else "Where your money goes", modifier = Modifier.enterOnce(0),
                leading = { CircleButton(Lucide.ArrowLeft, "Back", onBack) })
        }
        item { com.chanuka.tally.ui.components.Segmented(ranges.map { it.first }, pick, { pick = it }, Modifier.enterOnce(1)) }
        if (places.isEmpty()) {
            item { com.chanuka.tally.ui.components.TallyCard { StateMessage(Lucide.MapPin, "No places yet", "Shops and services you pay show here.") } }
        }
        item {
            if (places.isNotEmpty()) ListCard(Modifier.enterOnce(2)) {
                places.take(25).forEachIndexed { i, p ->
                    if (i > 0) ThinDivider()
                    Column {
                        ListRow(
                            p.name,
                            subtitle = "${p.visits} ${if (p.visits == 1) "visit" else "visits"} · last ${p.last.format(DateTimeFormatter.ofPattern("d MMM"))}",
                            leading = { MerchantLogo(p.name, p.category, domain = p.domain) },
                            value = shown(p.total),
                        )
                        Box(Modifier.padding(start = 53.dp, bottom = 8.dp).fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(c.iconTint)) {
                            Box(Modifier.fillMaxWidth((p.total / max).toFloat().coerceIn(0.02f, 1f)).height(4.dp).clip(RoundedCornerShape(2.dp)).background(p.category.color))
                        }
                    }
                }
            }
        }
    }
}
