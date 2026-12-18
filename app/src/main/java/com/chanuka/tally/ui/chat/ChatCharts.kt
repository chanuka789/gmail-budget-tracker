package com.chanuka.tally.ui.chat

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chanuka.tally.data.chat.ChartSpec
import com.chanuka.tally.domain.Category
import com.chanuka.tally.ui.components.Tally
import com.chanuka.tally.ui.components.glass
import com.chanuka.tally.ui.theme.LocalReduceMotion
import com.chanuka.tally.ui.theme.LocalTallyColors
import com.chanuka.tally.ui.theme.Tabular
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.roundToLong

/** Tally's warm colours for chart parts that aren't a spending category. */
private val warm = listOf(0xFFD5714B, 0xFFD08B40, 0xFF869659, 0xFF627F97, 0xFF8F6B98, 0xFF589A89, 0xFFC7798F, 0xFFAA7452, 0xFF968F83)

/** A category's own colour when the label names one, so charts match the rest of the app. */
private fun colourFor(label: String, i: Int): Color =
    Color(Category.entries.firstOrNull { it.label.equals(label.trim(), true) || it.name.equals(label.trim(), true) }?.argb ?: warm[i % warm.size])

private fun amount(v: Double, currency: String): String {
    val n = if (v >= 1000 || v % 1.0 == 0.0) NumberFormat.getIntegerInstance(Locale.US).format(v.roundToLong())
    else String.format(Locale.US, "%,.2f", v)
    return "$currency $n"
}

/** A small chart in an answer: bars, a ring or a line, which draw themselves in when they appear. */
@Composable
fun ChatChart(spec: ChartSpec, modifier: Modifier = Modifier) {
    val c = LocalTallyColors.current
    val reduce = LocalReduceMotion.current
    val grow = remember { Animatable(if (reduce) 1f else 0f) }
    LaunchedEffect(spec) { if (!reduce) grow.animateTo(1f, tween(900, easing = FastOutSlowInEasing)) }
    val describe = spec.labels.zip(spec.values).joinToString(", ") { (l, v) -> "$l ${amount(v, spec.currency)}" }
    Column(
        modifier.fillMaxWidth().glass(Tally.CardShape).padding(16.dp).semantics { contentDescription = "${spec.title}: $describe" },
    ) {
        Text(spec.title, style = MaterialTheme.typography.titleMedium, color = c.ink)
        Spacer(Modifier.height(12.dp))
        when (spec.kind) {
            ChartSpec.Kind.Bar -> Bars(spec, grow.value)
            ChartSpec.Kind.Donut -> Ring(spec, grow.value)
            ChartSpec.Kind.Line -> Line(spec, grow.value)
        }
    }
}

@Composable
private fun Bars(spec: ChartSpec, t: Float) {
    val c = LocalTallyColors.current
    val max = spec.values.maxOrNull()?.takeIf { it > 0 } ?: 1.0
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        spec.labels.forEachIndexed { i, label ->
            val v = spec.values[i]
            Column {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(label, style = MaterialTheme.typography.bodyMedium, color = c.ink, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(amount(v, spec.currency), style = MaterialTheme.typography.labelMedium.merge(Tabular), color = c.ink)
                }
                Spacer(Modifier.height(5.dp))
                Box(Modifier.fillMaxWidth().height(9.dp).clip(RoundedCornerShape(5.dp)).background(c.track)) {
                    val f = ((v / max).toFloat() * t).coerceIn(0f, 1f)
                    if (f > 0f) Box(
                        Modifier.fillMaxWidth(f).fillMaxHeight().clip(RoundedCornerShape(5.dp))
                            .background(Brush.horizontalGradient(listOf(colourFor(label, i).copy(alpha = 0.75f), colourFor(label, i)))),
                    )
                }
            }
        }
    }
}

@Composable
private fun Ring(spec: ChartSpec, t: Float) {
    val c = LocalTallyColors.current
    val total = spec.values.sum().takeIf { it > 0 } ?: 1.0
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(118.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.size(118.dp)) {
                val stroke = 16.dp.toPx()
                val inset = stroke / 2
                val arc = Size(size.width - stroke, size.height - stroke)
                drawArc(c.track, 0f, 360f, false, Offset(inset, inset), arc, style = Stroke(stroke))
                var start = -90f
                spec.values.forEachIndexed { i, v ->
                    val sweep = (v / total * 360f).toFloat() * t
                    if (sweep > 0.5f) drawArc(colourFor(spec.labels[i], i), start + 1f, (sweep - 2f).coerceAtLeast(0.5f), false, Offset(inset, inset), arc, style = Stroke(stroke, cap = StrokeCap.Butt))
                    start += (v / total * 360f).toFloat() * t
                }
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Total", style = MaterialTheme.typography.bodySmall, color = c.soft)
                Text(amount(spec.values.sum(), spec.currency).removePrefix(spec.currency + " "), style = MaterialTheme.typography.titleMedium.merge(Tabular), color = c.ink)
            }
        }
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            spec.labels.forEachIndexed { i, label ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(9.dp).clip(CircleShape).background(colourFor(label, i)))
                    Spacer(Modifier.width(7.dp))
                    Text(label, style = MaterialTheme.typography.bodyMedium, color = c.ink, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${(spec.values[i] / total * 100).toInt()}%", style = MaterialTheme.typography.labelMedium.merge(Tabular), color = c.soft)
                }
            }
        }
    }
}

@Composable
private fun Line(spec: ChartSpec, t: Float) {
    val c = LocalTallyColors.current
    val max = spec.values.maxOrNull()?.takeIf { it > 0 } ?: 1.0
    Column {
        Canvas(Modifier.fillMaxWidth().height(120.dp)) {
            val n = spec.values.size
            if (n == 0) return@Canvas
            val stepX = if (n > 1) size.width / (n - 1) else 0f
            fun point(i: Int) = Offset(if (n > 1) i * stepX else size.width / 2, size.height - (spec.values[i] / max).toFloat() * (size.height - 12.dp.toPx()) - 6.dp.toPx())
            for (g in 0..3) drawLine(c.hairline, Offset(0f, size.height * g / 3f), Offset(size.width, size.height * g / 3f), 1f)
            val path = Path().apply { moveTo(point(0).x, point(0).y); for (i in 1 until n) lineTo(point(i).x, point(i).y) }
            val fill = Path().apply { addPath(path); lineTo(point(n - 1).x, size.height); lineTo(point(0).x, size.height); close() }
            clipRect(right = size.width * t) {
                drawPath(fill, Brush.verticalGradient(listOf(c.ember.copy(alpha = 0.28f), Color.Transparent)))
                drawPath(path, c.ember, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round))
                for (i in 0 until n) drawCircle(c.ember, 4.dp.toPx(), point(i))
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            val step = maxOf(1, spec.labels.size / 4)
            spec.labels.forEachIndexed { i, l -> if (i % step == 0 || i == spec.labels.lastIndex) Text(l, style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp), color = c.soft, maxLines = 1) }
        }
        Spacer(Modifier.height(4.dp))
        Text("Highest: ${amount(max, spec.currency)}", style = MaterialTheme.typography.bodySmall, color = c.soft)
    }
}
