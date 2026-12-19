package com.chanuka.tally.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.*
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.*
import androidx.glance.color.ColorProvider
import androidx.glance.layout.*
import androidx.glance.text.*
import com.chanuka.tally.MainActivity
import com.chanuka.tally.data.TallyRepository
import com.chanuka.tally.domain.*
import kotlinx.coroutines.flow.first
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

enum class Style { Daily, Monthly, Ring, Breakdown, Balances, Renewals, Minimal }

private data class Line(val label: String, val value: String, val share: Float? = null, val color: Long = 0)
private fun money(code: String, amount: Double) = code + " " + String.format(java.util.Locale.US, "%,.2f", amount)

abstract class InsightWidget(private val style: Style) : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val repo = TallyRepository.get(context)
        val today = LocalDate.now()
        val month = YearMonth.from(today)
        val date = DateTimeFormatter.ofPattern("d MMM")
        val monthName = today.format(DateTimeFormatter.ofPattern("MMMM"))
        val all = if (style == Style.Balances || style == Style.Renewals) emptyList()
            else repo.spendsOf(Book.Personal).filter { !it.isWithdrawal && it.date <= today }
        val summary = summarize(all, month)
        val total = formatQar(summary.total)
        val lines = when (style) {
            Style.Balances -> repo.accounts.first().filterNot { it.company }.take(6).mapNotNull { a ->
                repo.balanceOf(a.id)?.let { Line(a.name, money(a.currency, it)) }
            }
            Style.Renewals -> repo.subscriptions.first().filter { it.active && !it.company && it.nextRenewal >= today }
                .sortedBy { it.nextRenewal }.take(6).map {
                    Line(it.nextRenewal.format(date) + "  ·  " + it.name, money(it.currency, it.amount))
                }
            Style.Breakdown -> summary.byCategory.take(6).map {
                val part = if (summary.total > 0) (it.amount / summary.total).toFloat() else 0f
                Line(it.category.label, (100 * part).roundToInt().toString() + "%", part, it.category.argb)
            }
            else -> emptyList()
        }
        val budgets = if (style == Style.Ring) repo.budgets.first().filterValues { it > 0 } else emptyMap()
        val progress = budgetUse(summary, budgets)
        val limit = progress.sumOf { it.limit }
        val used = progress.sumOf { it.spent }
        val week = if (style == Style.Daily) (6L downTo 0L).map { day ->
            val target = today.minusDays(day)
            all.filter { it.date == target }.sumOf { it.amount }
        } else emptyList()
        val count = all.count { YearMonth.from(it.date) == month }
        provideContent {
            val w = LocalSize.current.width.value
            val h = LocalSize.current.height.value
            val compact = w < 200
            val base = GlanceModifier.fillMaxSize().clickable(actionStartActivity<MainActivity>())
            val card = if (style == Style.Minimal) base else base.background(surface).cornerRadius(24.dp)
            Column(card.padding(if (compact) 11.dp else 15.dp), verticalAlignment = Alignment.CenterVertically) {
                when (style) {
                    Style.Daily, Style.Monthly, Style.Minimal -> {
                        val daily = style == Style.Daily
                        val amount = if (daily) formatQar(week.last()) else total
                        val minimal = style == Style.Minimal
                        val tint = if (minimal) ColorProvider(day = Color.White, night = Color.White) else ink
                        val backing = if (minimal) GlanceModifier.background(Color(0xAA211E1B)).cornerRadius(16.dp).padding(8.dp) else GlanceModifier
                        Column(backing) {
                            Text(if (daily) "Today" else monthName + " spent", style = TextStyle(color = if (minimal) tint else crail, fontSize = 13.sp))
                            Text(amount, style = TextStyle(color = tint, fontSize = (if (compact) 17 else 25).sp, fontWeight = FontWeight.Bold))
                            if (daily && h >= 100) {
                                Spacer(GlanceModifier.height(6.dp))
                                Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                                    val max = week.max().coerceAtLeast(1.0)
                                    week.forEachIndexed { index, value ->
                                        Box(GlanceModifier.defaultWeight().padding(horizontal = 2.dp)) {
                                            Box(GlanceModifier.fillMaxWidth().height((3 + 20 * value / max).toInt().dp)
                                                .background(if (index == 6) crail else track).cornerRadius(4.dp)) {}
                                        }
                                    }
                                }
                                if (h >= 135) Detail("Last 7 days")
                            }
                            if (style == Style.Monthly) {
                                Detail(formatQar(summary.total / today.dayOfMonth) + " / day")
                                if (h >= 135) Detail("$count payments")
                            }
                        }
                    }
                    Style.Ring -> {
                        Title("Budgeted spending · $monthName")
                        if (limit <= 0) Detail("Set a category budget in Tally")
                        else {
                            val ratio = (used / limit).toFloat()
                            val percent = (ratio * 100).roundToInt().toString() + "% used"
                            Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Image(ImageProvider(ring(ratio)), percent, GlanceModifier.size(if (h > 165 && w > 270) 90.dp else 58.dp))
                                Spacer(GlanceModifier.width(12.dp))
                                Column(GlanceModifier.defaultWeight()) {
                                    Text(percent, style = TextStyle(color = ink, fontSize = 17.sp, fontWeight = FontWeight.Bold))
                                    Detail(formatQar(kotlin.math.abs(limit - used)) + if (used > limit) " over" else " left")
                                    if (h > 165) Detail(formatQar(limit) + " budget")
                                }
                            }
                        }
                    }
                    else -> {
                        val chart = style == Style.Breakdown
                        Title(when (style) {
                            Style.Balances -> "Personal balances"
                            Style.Renewals -> "Next renewals"
                            else -> "$monthName  ·  $total"
                        })
                        if (lines.isEmpty()) Detail(when (style) {
                            Style.Balances -> "Add an account in Tally"
                            Style.Renewals -> "No upcoming renewals"
                            else -> "No spending yet"
                        })
                        val rows = ((h - 54) / if (chart) 32 else 25).toInt().coerceIn(1, 6)
                        lines.take(rows).forEach { line ->
                            Row(GlanceModifier.fillMaxWidth().padding(vertical = 3.dp)) {
                                Text(line.label, GlanceModifier.defaultWeight(), TextStyle(color = ink, fontSize = 13.sp), maxLines = 1)
                                Text(line.value, style = TextStyle(color = ink, fontSize = 13.sp, fontWeight = FontWeight.Bold))
                            }
                            line.share?.let {
                                LinearProgressIndicator(it.coerceIn(0f, 1f), GlanceModifier.fillMaxWidth().height(5.dp),
                                    color = ColorProvider(day = Color(line.color), night = Color(line.color)), backgroundColor = track)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Title(value: String) {
    Text(value, style = TextStyle(color = crail, fontSize = 13.sp, fontWeight = FontWeight.Bold))
    Spacer(GlanceModifier.height(6.dp))
}

@Composable
private fun Detail(value: String) {
    Text(value, style = TextStyle(color = muted, fontSize = 12.sp))
}

private fun ring(fraction: Float): Bitmap {
    val bitmap = Bitmap.createBitmap(240, 240, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 24f
        color = 0x428F8379
    }
    canvas.drawCircle(120f, 120f, 100f, paint)
    paint.color = if (fraction > 1) 0xFFD45843.toInt() else 0xFFCA7951.toInt()
    canvas.drawArc(20f, 20f, 220f, 220f, -90f, 360 * fraction.coerceIn(0f, 1f), false, paint)
    return bitmap
}
