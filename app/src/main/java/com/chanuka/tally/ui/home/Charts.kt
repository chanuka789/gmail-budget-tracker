package com.chanuka.tally.ui.home

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.chanuka.tally.domain.CategoryTotal
import com.chanuka.tally.ui.components.color
import java.time.Month
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.roundToInt

/** Donut that grows in, with rounded segment ends and the top share in the middle. */
@Composable
fun DonutChart(totals: List<CategoryTotal>, size: Dp = 156.dp, thickness: Dp = 18.dp) {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(totals) {
        progress.snapTo(0f)
        progress.animateTo(1f, tween(durationMillis = 900, easing = FastOutSlowInEasing))
    }
    val sum = totals.sumOf { it.amount }
    val track = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)

    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(size)) {
            val stroke = thickness.toPx()
            val inset = stroke / 2
            val arcSize = Size(this.size.width - stroke, this.size.height - stroke)
            val topLeft = Offset(inset, inset)
            drawArc(track, 0f, 360f, false, topLeft, arcSize, style = Stroke(stroke))
            if (sum <= 0.0) return@Canvas
            val gap = if (totals.size > 1) 7f else 0f
            var start = -90f
            totals.forEach { t ->
                val sweep = (t.amount / sum * 360f).toFloat()
                val drawn = ((sweep - gap).coerceAtLeast(0.8f)) * progress.value
                drawArc(t.category.color, start + gap / 2, drawn, false, topLeft, arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
                start += sweep
            }
        }
        val top = totals.firstOrNull()
        if (top != null && sum > 0) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("${(top.amount / sum * 100).roundToInt()}%", style = MaterialTheme.typography.headlineMedium)
                Text(top.category.label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** Twelve monthly bars for the year view; the chosen month is in Crail. */
@Composable
fun YearBars(totals: List<Double>, highlightMonth: Int?, onMonth: (Int) -> Unit) {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(totals) {
        progress.snapTo(0f)
        progress.animateTo(1f, tween(800, easing = FastOutSlowInEasing))
    }
    val max = (totals.maxOrNull() ?: 0.0).coerceAtLeast(1.0)
    val accent = MaterialTheme.colorScheme.primary
    val muted = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
    Column(Modifier.fillMaxWidth()) {
        Canvas(Modifier.fillMaxWidth().height(140.dp)) {
            val slot = size.width / 12f
            val barW = slot * 0.56f
            totals.forEachIndexed { i, v ->
                val h = (v / max).toFloat() * size.height * progress.value
                drawRoundRect(
                    color = if (highlightMonth == i + 1) accent else muted,
                    topLeft = Offset(i * slot + (slot - barW) / 2, size.height - h),
                    size = Size(barW, h.coerceAtLeast(2f)),
                    cornerRadius = CornerRadius(barW / 2, barW / 2),
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Month.entries.forEach { m ->
                Text(
                    m.getDisplayName(TextStyle.NARROW, Locale.ENGLISH),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (highlightMonth == m.value) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}
