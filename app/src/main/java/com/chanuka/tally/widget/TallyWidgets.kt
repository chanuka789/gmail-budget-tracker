package com.chanuka.tally.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.LinearProgressIndicator
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.color.ColorProvider
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import com.chanuka.tally.MainActivity
import com.chanuka.tally.data.TallyRepository
import com.chanuka.tally.domain.Purchase
import com.chanuka.tally.domain.formatQar
import com.chanuka.tally.domain.summarize
import kotlinx.coroutines.flow.first
import java.time.YearMonth

/** What the widgets show: this month's total, top categories and the latest payments. */
private data class WidgetData(val total: Double, val top: List<Triple<String, Double, Long>>, val recent: List<Purchase>, val month: String, val today: Double)

private suspend fun load(context: Context): WidgetData {
    val repo = TallyRepository.get(context)
    // The widgets show your own (personal) spending.
    val all = repo.spendsOf(com.chanuka.tally.domain.Book.Personal)
    val month = YearMonth.now()
    val s = summarize(all, month)
    val budgets = repo.budgets.first()
    return WidgetData(
        s.total,
        s.byCategory.take(3).map { Triple(it.category.label, it.amount / (budgets[it.category] ?: s.total.coerceAtLeast(1.0)), it.category.argb) },
        all.filter { !it.isWithdrawal }.take(3),
        month.month.name.lowercase().replaceFirstChar { it.uppercase() },
        all.filter { it.date == java.time.LocalDate.now() && !it.isWithdrawal }.sumOf { it.amount },
    )
}

// Same colours as the app: white or true black glass, Crail accent, Cloudy lines.
internal val surface = ColorProvider(day = Color(0xF5FFFBF7), night = Color(0xF21E1814))
internal val ink = ColorProvider(day = Color(0xFF211E1B), night = Color(0xFFF4EEE8))
internal val muted = ColorProvider(day = Color(0xFF645F59), night = Color(0xFFB8ACA1))
internal val crail = ColorProvider(day = Color(0xFFA44626), night = Color(0xFFEB9670))
internal val track = ColorProvider(day = Color(0x2B80776B), night = Color(0x26FFFFFF))

@Composable
internal fun Shell(content: @Composable () -> Unit) {
    Column(
        GlanceModifier.fillMaxSize().background(surface).cornerRadius(27.dp).padding(17.dp)
            .clickable(actionStartActivity<MainActivity>()),
    ) { content() }
}

@Composable
private fun Header(d: WidgetData) {
    Text("Total spent · ${d.month}", style = TextStyle(color = muted, fontSize = 12.sp))
    Text(formatQar(d.total), style = TextStyle(color = ink, fontSize = 28.sp, fontWeight = FontWeight.Bold))
    Text(if (d.today > 0) "Today ${formatQar(d.today)}" else "Nothing spent today", style = TextStyle(color = crail, fontSize = 12.sp, fontWeight = FontWeight.Medium))
}

class SmallWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val d = load(context)
        provideContent { Shell { Header(d) } }
    }
}

class MediumWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val d = load(context)
        provideContent {
            Shell {
                Header(d)
                Spacer(GlanceModifier.height(10.dp))
                if (d.top.isEmpty()) Text("No spending yet this month", style = TextStyle(color = muted, fontSize = 13.sp))
                d.top.forEach { (label, fraction, argb) ->
                    Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(label, style = TextStyle(color = ink, fontSize = 13.sp), modifier = GlanceModifier.width(96.dp))
                        LinearProgressIndicator(
                            progress = fraction.toFloat().coerceIn(0f, 1f),
                            modifier = GlanceModifier.defaultWeight().height(6.dp),
                            color = ColorProvider(day = Color(argb), night = Color(argb)),
                            backgroundColor = track,
                        )
                    }
                    Spacer(GlanceModifier.height(6.dp))
                }
            }
        }
    }
}

class LargeWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val d = load(context)
        provideContent {
            Shell {
                Header(d)
                Spacer(GlanceModifier.height(12.dp))
                Text("Latest", style = TextStyle(color = crail, fontSize = 12.sp, fontWeight = FontWeight.Medium))
                Spacer(GlanceModifier.height(6.dp))
                if (d.recent.isEmpty()) Text("Payments show here once Tally finds them", style = TextStyle(color = muted, fontSize = 13.sp))
                d.recent.forEach { p ->
                    Row(GlanceModifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(GlanceModifier.defaultWeight()) {
                            Text(p.merchant, style = TextStyle(color = ink, fontSize = 14.sp, fontWeight = FontWeight.Medium), maxLines = 1)
                            Text(p.category.label, style = TextStyle(color = muted, fontSize = 12.sp))
                        }
                        Text(formatQar(p.amount), style = TextStyle(color = ink, fontSize = 14.sp))
                    }
                }
            }
        }
    }
}

class SmallWidgetReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget: GlanceAppWidget = SmallWidget() }
class MediumWidgetReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget: GlanceAppWidget = MediumWidget() }
class LargeWidgetReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget: GlanceAppWidget = LargeWidget() }

object TallyWidgets {
    suspend fun refresh(context: Context) {
        runCatching { SmallWidget().updateAll(context) }
        runCatching { MediumWidget().updateAll(context) }
        runCatching { DailyWidget().updateAll(context) }
        runCatching { MonthlyWidget().updateAll(context) }
        runCatching { RingWidget().updateAll(context) }
        runCatching { BreakdownWidget().updateAll(context) }
        runCatching { BalancesWidget().updateAll(context) }
        runCatching { RenewalsWidget().updateAll(context) }
        runCatching { MinimalWidget().updateAll(context) }
        runCatching { LargeWidget().updateAll(context) }
    }
}

class DailyWidget : InsightWidget(Style.Daily)
class DailyReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget = DailyWidget() }

class MonthlyWidget : InsightWidget(Style.Monthly)
class MonthlyReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget = MonthlyWidget() }

class RingWidget : InsightWidget(Style.Ring)
class RingReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget = RingWidget() }

class BreakdownWidget : InsightWidget(Style.Breakdown)
class BreakdownReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget = BreakdownWidget() }

class BalancesWidget : InsightWidget(Style.Balances)
class BalancesReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget = BalancesWidget() }

class RenewalsWidget : InsightWidget(Style.Renewals)
class RenewalsReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget = RenewalsWidget() }

class MinimalWidget : InsightWidget(Style.Minimal)
class MinimalReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget = MinimalWidget() }
