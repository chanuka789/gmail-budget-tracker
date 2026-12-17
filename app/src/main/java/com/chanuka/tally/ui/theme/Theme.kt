package com.chanuka.tally.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.unit.dp

private val LightColors = lightColorScheme(
    primary = Crail,
    onPrimary = PureWhite,
    primaryContainer = CrailTint,
    onPrimaryContainer = CrailDeep,
    secondary = InkMuted,
    onSecondary = PureWhite,
    background = PureWhite,
    onBackground = WarmBlack,
    surface = PureWhite,
    onSurface = WarmBlack,
    surfaceVariant = Pampas,
    onSurfaceVariant = InkMuted,
    surfaceContainerLowest = PureWhite,
    surfaceContainerLow = PureWhite,
    surfaceContainer = PureWhite,
    surfaceContainerHigh = PureWhite,
    surfaceContainerHighest = PureWhite,
    outline = Cloudy,
    outlineVariant = Cloudy.copy(alpha = 0.45f),
    error = Negative,
)

private val DarkColors = darkColorScheme(
    primary = CrailLight,
    onPrimary = Charcoal,
    primaryContainer = CrailDarkContainer,
    onPrimaryContainer = CrailLight,
    secondary = Cloudy,
    onSecondary = Charcoal,
    background = Charcoal,
    onBackground = PampasText,
    surface = Charcoal,
    onSurface = PampasText,
    surfaceVariant = CharcoalCard,
    onSurfaceVariant = Cloudy,
    surfaceContainerLowest = CharcoalSurface,
    surfaceContainerLow = CharcoalCard,
    surfaceContainer = CharcoalCard,
    surfaceContainerHigh = CharcoalCard,
    surfaceContainerHighest = CharcoalCard,
    outline = Cloudy.copy(alpha = 0.5f),
    outlineVariant = CharcoalOutline,
    error = Negative,
)

val TallyShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun TallyTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(LocalGlass provides if (darkTheme) DarkGlass else LightGlass) {
        MaterialTheme(
            colorScheme = if (darkTheme) DarkColors else LightColors,
            typography = TallyTypography,
            shapes = TallyShapes,
            content = content,
        )
    }
}
