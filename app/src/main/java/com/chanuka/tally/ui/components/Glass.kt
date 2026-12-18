package com.chanuka.tally.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.State
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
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

/** Page behind every screen: warm off-white with three soft colour washes and a faint silk ribbon at the top.
 * Everything here is drawn once into a picture and reused, so scrolling never redraws it. */
@Composable
fun GlassBackground(modifier: Modifier = Modifier) {
    val c = LocalTallyColors.current
    val stops = remember(c) { waveBrushColors(c).toTypedArray() }
    Spacer(
        modifier
            .fillMaxSize()
            .background(c.page)
            .drawWithCache {
                val w = size.width; val h = size.height
                // A small picture, scaled up: soft like the design's blur, and cheap to draw.
                val scale = 0.25f
                val bw = (w * scale).toInt().coerceAtLeast(1); val bh = (h * scale).toInt().coerceAtLeast(1)
                val picture = ImageBitmap(bw, bh)
                val canvas = androidx.compose.ui.graphics.Canvas(picture)
                CanvasDrawScope().draw(this, layoutDirection, canvas, Size(bw.toFloat(), bh.toFloat())) {
                    val sw = size.width; val sh = size.height
                    drawRect(Brush.linearGradient(
                        if (c.isDark) listOf(c.page, c.page, c.page) else listOf(Color(0xFFFFFDFB), Color(0xFFF8F6F2), Color(0xFFFFFDFB)),
                        start = Offset.Zero, end = Offset(sw, sh),
                    ))
                    fun wash(cx: Float, cy: Float, rx: Float, ry: Float, color: Color) {
                        withTransform({ translate(cx, cy); scale(rx / ry, 1f, Offset.Zero) }) {
                            drawCircle(Brush.radialGradient(listOf(color, color.copy(alpha = 0f)), center = Offset.Zero, radius = ry), radius = ry, center = Offset.Zero)
                        }
                    }
                    wash(sw * 1.00f, sh * 0.17f, sw * 0.80f, sh * 0.33f, c.glowA)
                    wash(sw * -0.08f, sh * 0.43f, sw * 0.80f, sh * 0.45f, c.glowB)
                    wash(sw * 1.00f, sh * 0.78f, sw * 0.70f, sh * 0.36f, c.glowC)
                    // The big ribbon in the top right, tilted like the design.
                    val rw = sw * 1.52f; val rh = 470.dp.toPx() * scale
                    val left = sw - rw + sw * 0.15f; val top = -55.dp.toPx() * scale
                    withTransform({ rotate(-19f, Offset(left + rw / 2, top + rh / 2)); translate(left, top) }) {
                        drawSilk(Size(rw, rh), stops, alpha = 0.22f)
                    }
                }
                onDrawBehind {
                    drawImage(picture, dstSize = androidx.compose.ui.unit.IntSize(w.toInt(), h.toInt()), filterQuality = FilterQuality.Low)
                }
            },
    )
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

/** The design's 150 thin curves on a 360 x 200 grid, stretched to [area]. */
private fun DrawScope.drawSilk(area: Size, stops: Array<Pair<Float, Color>>, alpha: Float = 1f) {
    val sx = area.width / 360f; val sy = area.height / 200f
    val brush = Brush.linearGradient(*stops, start = Offset(0f, area.height), end = Offset(area.width, 0f))
    val stroke = Stroke(width = 2.7f * ((sx + sy) / 2f))
    val p = Path()
    for (i in 0 until 150) {
        val t = i / 149f
        p.reset()
        p.moveTo((54 + t * 106) * sx, 242 * sy)
        p.cubicTo((128 + t * 68) * sx, (32 + 185 * t) * sy, (330 - 95 * t) * sx, (257 - 282 * t) * sy, (413 - 102 * t) * sx, -42 * sy)
        drawPath(p, brush, alpha = alpha * (0.16f + 0.35f * sin(t * 10.0).pow(2.0).toFloat()), style = stroke)
    }
}

/**
 * The silk ribbon from the design, drawn once into a picture for its size.
 * It sways very slowly by moving that picture only, unless the phone asks for less motion.
 */
@Composable
fun SilkWave(modifier: Modifier = Modifier, animate: Boolean = true) {
    val c = LocalTallyColors.current
    val reduce = LocalReduceMotion.current
    val stops = remember(c) { waveBrushColors(c).toTypedArray() }
    val sway: State<Float>? = if (animate && !reduce) {
        rememberInfiniteTransition(label = "silk")
            .animateFloat(0f, 1f, infiniteRepeatable(tween(14_000, easing = LinearEasing), RepeatMode.Reverse), label = "sway")
    } else null
    Spacer(
        modifier
            // Read only while drawing the layer: the sway never recomposes or repaints the curves.
            .graphicsLayer {
                val v = sway?.value ?: 0.5f
                translationX = (v - 0.5f) * 18f; rotationZ = (v - 0.5f) * 2f
            }
            .drawWithCache {
                val bw = size.width.toInt().coerceAtLeast(1); val bh = size.height.toInt().coerceAtLeast(1)
                val picture = ImageBitmap(bw, bh)
                CanvasDrawScope().draw(this, layoutDirection, androidx.compose.ui.graphics.Canvas(picture), size) { drawSilk(size, stops) }
                onDrawBehind { drawImage(picture) }
            },
    )
}
