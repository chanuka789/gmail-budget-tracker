package com.chanuka.tally.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * Frosted glass tokens. Cards and bars are see-through over the soft moving
 * background, with a bright top edge. Opacity is high enough that text keeps
 * WCAG AA contrast.
 */
@Immutable
data class GlassColors(
    val fill: Color,          // cards
    val fillStrong: Color,    // bars, sheets, dialogs: more solid behind lots of text
    val edgeTop: Color,       // light catching the top edge
    val edgeBottom: Color,
    val blobWarm: Color,      // Crail glow in the background
    val blobCool: Color,      // Cloudy glow in the background
    val isDark: Boolean,
    val shadow: Color = Color.Black.copy(alpha = if (isDark) 0.30f else 0.07f),
)

// Light mode sits on pure white, so the glass gets a faint warm tint, a fine
// Cloudy edge and a soft shadow to stand out from the page.
val LightGlass = GlassColors(
    fill = Color(0xFFFCFBF9).copy(alpha = 0.82f),
    fillStrong = Color.White.copy(alpha = 0.90f),
    edgeTop = Color.White,
    edgeBottom = Cloudy.copy(alpha = 0.50f),
    blobWarm = Crail.copy(alpha = 0.10f),
    blobCool = Cloudy.copy(alpha = 0.26f),
    isDark = false,
)

// Dark mode sits on true black; cards are lifted neutral glass with a thin light edge.
val DarkGlass = GlassColors(
    fill = Color.White.copy(alpha = 0.07f),
    fillStrong = Color(0xFF161616).copy(alpha = 0.92f),
    edgeTop = Color.White.copy(alpha = 0.18f),
    edgeBottom = Color.White.copy(alpha = 0.05f),
    blobWarm = CrailLight.copy(alpha = 0.22f),
    blobCool = Cloudy.copy(alpha = 0.10f),
    isDark = true,
)

val LocalGlass = staticCompositionLocalOf { LightGlass }
