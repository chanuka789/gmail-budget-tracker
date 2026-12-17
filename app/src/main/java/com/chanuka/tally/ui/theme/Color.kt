package com.chanuka.tally.ui.theme

import androidx.compose.ui.graphics.Color

// Brand palette (from Chanuka). Change a colour here and every screen follows.
// The launcher icon uses the same values in res/values/colors.xml.
val Crail = Color(0xFFC15F3C)        // primary brand orange
val Pampas = Color(0xFFF4F3EE)       // warm off-white background
val Cloudy = Color(0xFFB1ADA1)       // neutral accent: dividers, inactive icons
val PureWhite = Color(0xFFFFFFFF)    // cards, icon glyph
val WarmBlack = Color(0xFF1F1E1D)    // main text on light, background on dark (14.6:1 on Pampas)

// Derived tokens
val CrailDeep = Color(0xFF9E4A2D)    // pressed / emphasis on light
val CrailLight = Color(0xFFD4744F)   // primary on dark (5.1:1 with dark text)
val CrailTint = Color(0xFFF6E3DA)    // soft orange container on light
val InkMuted = Color(0xFF6E6A62)     // secondary text (4.9:1 on Pampas, 5.4:1 on white)

// Dark mode: warm charcoal, never pure black
val Charcoal = WarmBlack
val CharcoalSurface = Color(0xFF242321)
val CharcoalCard = Color(0xFF2A2926)
val CharcoalOutline = Color(0xFF3A3834)
val PampasText = Color(0xFFECEAE3)   // main text on dark (14:1)
val CrailDarkContainer = Color(0xFF4A2A1E)

val Positive = Color(0xFF5E8C61)
val Warning = Color(0xFFD9A443)
val Negative = Color(0xFFB5452F)
