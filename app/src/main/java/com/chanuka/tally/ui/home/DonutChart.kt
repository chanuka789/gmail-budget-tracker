package com.chanuka.tally.ui.home

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.chanuka.tally.domain.CategoryTotal
import com.chanuka.tally.domain.formatQar
import com.chanuka.tally.ui.components.color

/** Donut chart that grows in when it first shows. */
@Composable
fun DonutChart(totals: List<CategoryTotal>, size: Dp = 168.dp, thickness: Dp = 22.dp) {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(totals) {
        progress.snapTo(0f)
        progress.animateTo(1f, tween(durationMillis = 800, easing = FastOutSlowInEasing))
    }
    val sum = totals.sumOf { it.amount }.coerceAtLeast(0.01)
    val track = MaterialTheme.colorScheme.outlineVariant

    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(size)) {
            val stroke = thickness.toPx()
            val inset = stroke / 2
            val arcSize = Size(this.size.width - stroke, this.size.height - stroke)
            val topLeft = Offset(inset, inset)
            drawArc(track, 0f, 360f, false, topLeft, arcSize, style = Stroke(stroke))
            val gap = if (totals.size > 1) 2.5f else 0f
            var start = -90f
            totals.forEach { t ->
                val sweep = (t.amount / sum * 360f).toFloat()
                val drawn = (sweep - gap).coerceAtLeast(0.5f) * progress.value
                drawArc(t.category.color, start + gap / 2, drawn, false, topLeft, arcSize, style = Stroke(stroke, cap = StrokeCap.Butt))
                start += sweep
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("${totals.size} categories", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(formatQar(sum), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
        }
    }
}
