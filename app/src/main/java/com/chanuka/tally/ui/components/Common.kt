package com.chanuka.tally.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.DirectionsCar
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LocalGroceryStore
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.Restaurant
import androidx.compose.material.icons.outlined.ShoppingBag
import androidx.compose.material.icons.outlined.Subscriptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.chanuka.tally.domain.Category
import com.chanuka.tally.domain.formatQar
import kotlinx.coroutines.delay

// ---- Shared sizes: 8dp grid, one corner size for cards everywhere ----
object Tally {
    val CardShape = RoundedCornerShape(22.dp)
    val ChipShape = RoundedCornerShape(50)
    val IconShape = RoundedCornerShape(14.dp)
    val ScreenPadding = 20.dp
    val Gap = 16.dp
    val MaxWidth = 640.dp
}

val Category.color: Color get() = Color(argb)

val Category.icon: ImageVector
    get() = when (this) {
        Category.Food -> Icons.Outlined.Restaurant
        Category.Groceries -> Icons.Outlined.LocalGroceryStore
        Category.Transport -> Icons.Outlined.DirectionsCar
        Category.Subscriptions -> Icons.Outlined.Subscriptions
        Category.Bills -> Icons.Outlined.Bolt
        Category.Rent -> Icons.Outlined.Home
        Category.Shopping -> Icons.Outlined.ShoppingBag
        Category.Other -> Icons.Outlined.MoreHoriz
    }

/** Gentle shrink while pressed, springs back on release. */
fun Modifier.pressable(onClick: () -> Unit): Modifier = composed {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(
        if (pressed) 0.97f else 1f,
        spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "press",
    )
    graphicsLayer { scaleX = scale; scaleY = scale }
        .clickable(interactionSource = source, indication = null, onClick = onClick)
}

/** Fade and rise in once, staggered by [index]. */
fun Modifier.enterOnce(index: Int): Modifier = composed {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        delay(40L * index.coerceAtMost(8))
        progress.animateTo(1f, tween(420, easing = FastOutSlowInEasing))
    }
    graphicsLayer {
        alpha = progress.value
        translationY = (1f - progress.value) * 24.dp.toPx()
    }
}

/** White card with a hairline border, used on every screen. */
@Composable
fun TallyCard(
    modifier: Modifier = Modifier,
    padding: Dp = 20.dp,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier
            .fillMaxWidth()
            .let { if (onClick != null) it.pressable(onClick) else it }
            .glass(Tally.CardShape)
            .padding(padding),
        content = content,
    )
}

/** Screen title in serif, with an optional small line above it. */
@Composable
fun ScreenTitle(title: String, eyebrow: String? = null, modifier: Modifier = Modifier) {
    Column(modifier.padding(top = 8.dp, bottom = 4.dp)) {
        if (eyebrow != null) {
            Text(eyebrow.uppercase(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(6.dp))
        }
        Text(title, style = MaterialTheme.typography.headlineLarge, color = MaterialTheme.colorScheme.onBackground)
    }
}

@Composable
fun SectionHeader(title: String, modifier: Modifier = Modifier, action: String? = null, onAction: () -> Unit = {}) {
    Row(modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onBackground, modifier = Modifier.weight(1f))
        if (action != null) {
            Text(
                action,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.pressable(onAction).padding(horizontal = 8.dp, vertical = 6.dp),
            )
        }
    }
}


/** Category icon in a soft tinted rounded square. Company logos replace it later. */
@Composable
fun CategoryIcon(category: Category, size: Dp = 44.dp) {
    Box(
        Modifier.size(size).background(category.color.copy(alpha = 0.14f), Tally.IconShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(category.icon, contentDescription = null, tint = category.color, modifier = Modifier.size(size * 0.5f))
    }
}

/** Small rounded label, for example a category or a status. */
@Composable
fun Pill(text: String, color: Color, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        color = color,
        modifier = modifier.background(color.copy(alpha = 0.12f), Tally.ChipShape).padding(horizontal = 10.dp, vertical = 4.dp),
    )
}

@Composable
fun ThinDivider(modifier: Modifier = Modifier) =
    HorizontalDivider(modifier, thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)

/** Amount that counts up smoothly when it first shows or changes. */
@Composable
fun AnimatedAmount(amount: Double, style: TextStyle, color: Color = MaterialTheme.colorScheme.onBackground, modifier: Modifier = Modifier) {
    val anim = remember { Animatable(0f) }
    LaunchedEffect(amount) {
        anim.animateTo(amount.toFloat(), tween(durationMillis = 900, easing = FastOutSlowInEasing))
    }
    Text(formatQar(anim.value.toDouble()), style = style, color = color, modifier = modifier)
}

/** Label on the left, value on the right. */
@Composable
fun InfoRow(label: String, value: String, valueColor: Color = MaterialTheme.colorScheme.onSurface) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(16.dp))
        Text(value, style = MaterialTheme.typography.bodyMedium, color = valueColor)
    }
}
