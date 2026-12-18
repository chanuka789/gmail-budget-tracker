package com.chanuka.tally.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.chanuka.tally.ui.theme.LocalReduceMotion
import com.chanuka.tally.ui.theme.LocalTallyColors
import com.chanuka.tally.ui.theme.TallyColors
import kotlin.math.pow
import kotlin.math.sin

/**
 * The design's frosted glass: a white gradient fill, a thin bright edge and a soft warm shadow.
 * [strong] is a little more solid, for bars and pop-ups.
 */
fun Modifier.glass(shape: Shape, strong: Boolean = false, edge: Dp = 1.dp, elevation: Dp = 14.dp): Modifier = composed {
    val c = LocalTallyColors.current
    val top = if (strong) c.cardTop.copy(alpha = (c.cardTop.alpha + 0.2f).coerceAtMost(0.96f)) else c.cardTop
    val bottom = if (strong) c.cardBottom.copy(alpha = (c.cardBottom.alpha + 0.35f).coerceAtMost(0.92f)) else c.cardBottom
    this
        .shadow(if (c.isDark) 0.dp else elevation, shape, clip = false, ambientColor = c.shadow, spotColor = c.shadow)
        .background(Brush.linearGradient(listOf(top, bottom), start = Offset.Zero, end = Offset.Infinite), shape)
        .border(edge, Brush.verticalGradient(listOf(c.cardEdge, c.cardEdge.copy(alpha = c.cardEdge.alpha * 0.55f))), shape)
}

/** Page behind every screen: warm off-white with three soft colour washes and a faint silk ribbon at the top. */
@Composable
fun GlassBackground(modifier: Modifier = Modifier) {
    val c = LocalTallyColors.current
    BoxWithConstraints(modifier.fillMaxSize().background(c.page)) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width; val h = size.height
            drawRect(Brush.linearGradient(
                if (c.isDark) listOf(c.page, c.page, c.page) else listOf(Color(0xFFFFFDFB), Color(0xFFF8F6F2), Color(0xFFFFFDFB)),
                start = Offset.Zero, end = Offset(w, h),
            ))
            fun wash(cx: Float, cy: Float, rx: Float, ry: Float, color: Color) {
                // Elliptical glow: a radial gradient squashed on one axis.
                val sx = rx / ry
                drawContext.canvas.save()
                drawContext.canvas.translate(cx, cy)
                drawContext.canvas.scale(sx, 1f)
                drawCircle(Brush.radialGradient(listOf(color, color.copy(alpha = 0f)), center = Offset.Zero, radius = ry), radius = ry, center = Offset.Zero)
                drawContext.canvas.restore()
            }
            wash(w * 1.00f, h * 0.17f, w * 0.80f, h * 0.33f, c.glowA)
            wash(w * -0.08f, h * 0.43f, w * 0.80f, h * 0.45f, c.glowB)
            wash(w * 1.00f, h * 0.78f, w * 0.70f, h * 0.36f, c.glowC)
        }
        // The big blurred ribbon in the top right.
        Box(
            Modifier
                .align(Alignment.TopEnd)
                .offset(x = maxWidth * 0.15f, y = (-55).dp)
                .requiredSize(maxWidth * 1.52f, 470.dp)
                .graphicsLayer { rotationZ = -19f; alpha = 0.37f }
                .blur(4.dp),
        ) { SilkWave(Modifier.fillMaxSize(), animate = false) }
    }
}

/** Stops of the ribbon's colour, from the design. */
private fun waveBrushColors(c: TallyColors): List<Pair<Float, Color>> {
    val end = if (c.isDark) c.page.copy(alpha = 0f) else Color.White
    return listOf(
        0f to end.copy(alpha = 0f), 0.25f to c.waveA, 0.43f to c.waveB,
        0.54f to (if (c.isDark) Color(0xFFC07850) else Color(0xFFF2AD87)), 0.67f to c.waveC,
        0.8f to (if (c.isDark) Color(0xFF6E4330) else Color(0xFFF8D5BE)), 1f to end,
    )
}

/**
 * The silk ribbon from the design: 150 thin curves drawn on a 360 x 200 grid and stretched to fit.
 * It sways very slowly, unless the phone asks for less motion.
 */
@Composable
fun SilkWave(modifier: Modifier = Modifier, animate: Boolean = true) {
    val c = LocalTallyColors.current
    val reduce = LocalReduceMotion.current
    val sway = if (animate && !reduce) {
        val t = rememberInfiniteTransition(label = "silk")
        t.animateFloat(0f, 1f, infiniteRepeatable(tween(14_000, easing = LinearEasing), RepeatMode.Reverse), label = "sway").value
    } else 0.5f
    val stops = remember(c) { waveBrushColors(c).toTypedArray() }
    Box(
        modifier
            .graphicsLayer { translationX = (sway - 0.5f) * 18f; rotationZ = (sway - 0.5f) * 2f }
            .drawWithCache {
                val sx = size.width / 360f; val sy = size.height / 200f
                val curves = (0 until 150).map { i ->
                    val t = i / 149f
                    val p = Path().apply {
                        moveTo((54 + t * 106) * sx, 242 * sy)
                        cubicTo((128 + t * 68) * sx, (32 + 185 * t) * sy, (330 - 95 * t) * sx, (257 - 282 * t) * sy, (413 - 102 * t) * sx, -42 * sy)
                    }
                    p to (0.16f + 0.35f * sin(t * 10.0).pow(2.0).toFloat())
                }
                val brush = Brush.linearGradient(*stops, start = Offset(0f, size.height), end = Offset(size.width, 0f))
                val stroke = Stroke(width = 2.7f * ((sx + sy) / 2f))
                onDrawBehind { curves.forEach { (p, a) -> drawPath(p, brush, alpha = a, style = stroke) } }
            },
    )
}

