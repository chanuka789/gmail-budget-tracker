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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.chanuka.tally.ui.theme.LocalGlass
import kotlin.math.cos
import kotlin.math.sin

/** Frosted glass surface: see-through fill with a bright top edge. */
fun Modifier.glass(shape: Shape, strong: Boolean = false, edge: Dp = 1.dp): Modifier = composed {
    val g = LocalGlass.current
    this
        .shadow(if (g.isDark) 0.dp else 10.dp, shape, clip = false, ambientColor = g.shadow, spotColor = g.shadow)
        .background(if (strong) g.fillStrong else g.fill, shape)
        .border(edge, Brush.verticalGradient(listOf(g.edgeTop, g.edgeBottom)), shape)
}

/**
 * Soft warm background with slowly drifting Crail and Cloudy glows,
 * so the glass cards have colour to sit on.
 */
@Composable
fun GlassBackground(modifier: Modifier = Modifier) {
    val g = LocalGlass.current
    val t = rememberInfiniteTransition(label = "blobs")
    val phase = t.animateFloat(
        initialValue = 0f,
        targetValue = (2 * Math.PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(40_000, easing = LinearEasing), RepeatMode.Restart),
        label = "phase",
    )
    Canvas(modifier.fillMaxSize()) {
        val p = phase.value
        val w = size.width
        val h = size.height
        fun blob(cx: Float, cy: Float, r: Float, color: androidx.compose.ui.graphics.Color) {
            drawCircle(
                brush = Brush.radialGradient(listOf(color, color.copy(alpha = 0f)), center = Offset(cx, cy), radius = r),
                radius = r,
                center = Offset(cx, cy),
            )
        }
        blob(w * (0.85f + 0.08f * cos(p)), h * (0.08f + 0.04f * sin(p)), w * 0.75f, g.blobWarm)
        blob(w * (0.10f + 0.08f * sin(p)), h * (0.42f + 0.05f * cos(p)), w * 0.70f, g.blobCool)
        blob(w * (0.75f + 0.06f * sin(p * 2)), h * (0.88f + 0.03f * cos(p)), w * 0.65f, g.blobWarm.copy(alpha = g.blobWarm.alpha * 0.6f))
    }
}
