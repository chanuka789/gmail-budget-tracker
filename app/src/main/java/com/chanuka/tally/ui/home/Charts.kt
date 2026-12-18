package com.chanuka.tally.ui.home

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chanuka.tally.domain.CategoryTotal
import com.chanuka.tally.ui.components.color
import com.chanuka.tally.ui.components.icon
import com.chanuka.tally.ui.components.money
import com.chanuka.tally.ui.theme.LocalReduceMotion
import com.chanuka.tally.ui.theme.LocalTallyColors
import com.chanuka.tally.ui.theme.Tabular
import java.time.Month
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.atan2
import kotlin.math.hypot

/** Share as "75.2%". */
fun share(part: Double, total: Double): String = if (total <= 0) "0%" else String.format(Locale.US, "%.1f%%", part / total * 100)

/**
 * The design's ring chart: one thick arc per category with small gaps, a white hub in the middle
 * that shows the chosen category, and arcs that sweep in. Tap an arc to choose it.
 */
@Composable
fun DonutChart(totals: List<CategoryTotal>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val c = LocalTallyColors.current
    val reduce = LocalReduceMotion.current
    val sweep = remember { Animatable(if (reduce) 1f else 0f) }
    LaunchedEffect(totals.map { it.category }) {
        if (!reduce) { sweep.snapTo(0f); sweep.animateTo(1f, tween(900, easing = FastOutSlowInEasing)) }
    }
    val total = totals.sumOf { it.amount }.coerceAtLeast(0.0001)
    val chosen = totals.getOrNull(selected)
    BoxWithConstraints(modifier.aspectRatio(1f), contentAlignment = Alignment.Center) {
        val w = maxWidth
        Canvas(
            Modifier.fillMaxSize().pointerInput(totals) {
                detectTapGestures { pos ->
                    val cx = size.width / 2f; val cy = size.height / 2f
                    val r = hypot(pos.x - cx, pos.y - cy)
                    if (r < size.width * 0.31f || r > size.width * 0.5f) return@detectTapGestures
                    var a = Math.toDegrees(atan2((pos.y - cy).toDouble(), (pos.x - cx).toDouble())).toFloat() + 90f
                    if (a < 0) a += 360f
                    var acc = 0f
                    totals.forEachIndexed { i, t ->
                        acc += (t.amount / total * 360f).toFloat()
                        if (a <= acc) { onSelect(i); return@detectTapGestures }
                    }
                }
            },
        ) {
            val stroke = size.width * 0.19f
            val inset = stroke / 2f + 2f
            val arcSize = Size(size.width - inset * 2, size.height - inset * 2)
            val gap = if (totals.size > 1) 1.6f else 0f
            var start = -90f
            totals.forEachIndexed { i, t ->
                val full = (t.amount / total * 360f).toFloat()
                val angle = (full * sweep.value - gap).coerceAtLeast(0.6f)
                val isSel = i == selected
                drawArc(
                    color = t.category.color.copy(alpha = if (selected < 0 || isSel) 1f else 0.9f),
                    startAngle = start + gap / 2f,
                    sweepAngle = angle,
                    useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = arcSize,
                    style = Stroke(width = if (isSel) stroke * 1.06f else stroke),
                )
                start += full * sweep.value
            }
        }
        // The hub: a white disc with the chosen category's icon, share and amount.
        Box(
            Modifier.size(w * 0.63f)
                .shadow(if (c.isDark) 0.dp else 8.dp, CircleShape, ambientColor = Color(0x15572A19), spotColor = Color(0x15572A19))
                .background(
                    if (c.isDark) Brush.linearGradient(listOf(Color(0xFF2A221D), Color(0xFF221B16)))
                    else Brush.linearGradient(listOf(Color.White, Color(0xAAFFF8EF))),
                    CircleShape,
                )
                .border(1.dp, if (c.isDark) Color.White.copy(alpha = 0.08f) else Color.White, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            AnimatedContent(
                targetState = chosen,
                transitionSpec = {
                    if (reduce) fadeIn(tween(0)) togetherWith fadeOut(tween(0))
                    else (fadeIn(tween(220)) + scaleIn(tween(260), initialScale = 0.92f)) togetherWith fadeOut(tween(120))
                },
                label = "hub",
            ) { ct ->
                if (ct == null) return@AnimatedContent
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    Icon(ct.category.icon, null, tint = ct.category.color, modifier = Modifier.size(w * 0.10f))
                    Text(ct.category.label, style = MaterialTheme.typography.titleSmall.copy(fontSize = (w.value * 0.062f).sp), color = c.soft)
                    Text(
                        share(ct.amount, total),
                        style = MaterialTheme.typography.displayLarge.copy(fontSize = (w.value * 0.15f).sp, lineHeight = (w.value * 0.17f).sp, letterSpacing = (-w.value * 0.008f).sp).merge(Tabular),
                        color = c.ink,
                    )
                    Text(com.chanuka.tally.ui.components.shown(ct.amount), style = MaterialTheme.typography.labelMedium.copy(fontSize = (w.value * 0.058f).sp), color = c.soft)
                }
            }
        }
    }
}

/** Twelve monthly bars for the year view; the chosen month is in the accent colour. Tap a bar to open that month. */
@Composable
fun YearBars(totals: List<Double>, highlightMonth: Int?, onMonth: (Int) -> Unit) {
    val c = LocalTallyColors.current
    val reduce = LocalReduceMotion.current
    val progress = remember { Animatable(if (reduce) 1f else 0f) }
    LaunchedEffect(totals) {
        if (!reduce) { progress.snapTo(0f); progress.animateTo(1f, tween(800, easing = FastOutSlowInEasing)) }
    }
    val max = (totals.maxOrNull() ?: 0.0).coerceAtLeast(1.0)
    Column(Modifier.fillMaxWidth()) {
        Canvas(
            Modifier.fillMaxWidth().height(140.dp).pointerInput(totals) {
                detectTapGestures { pos -> onMonth((pos.x / (size.width / 12f)).toInt().coerceIn(0, 11) + 1) }
            },
        ) {
            val slot = size.width / 12f
            val barW = slot * 0.56f
            totals.forEachIndexed { i, v ->
                val h = (v / max).toFloat() * size.height * progress.value
                val on = highlightMonth == i + 1
                drawRoundRect(
                    brush = if (on) Brush.verticalGradient(listOf(c.emberLight, c.ember)) else Brush.verticalGradient(listOf(c.track, c.track)),
                    topLeft = Offset(i * slot + (slot - barW) / 2, size.height - h),
                    size = Size(barW, h.coerceAtLeast(3f)),
                    cornerRadius = CornerRadius(barW / 2, barW / 2),
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth()) {
            Month.entries.forEach { m ->
                Text(
                    m.getDisplayName(TextStyle.NARROW, Locale.ENGLISH),
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                    color = if (highlightMonth == m.value) c.accent else c.soft,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f).graphicsLayer { },
                )
            }
        }
    }
}
