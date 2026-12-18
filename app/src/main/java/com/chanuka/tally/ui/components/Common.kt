package com.chanuka.tally.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chanuka.tally.domain.Category
import com.chanuka.tally.ui.theme.LocalReduceMotion
import com.chanuka.tally.ui.theme.LocalTallyColors
import com.chanuka.tally.ui.theme.Lucide
import com.chanuka.tally.ui.theme.Tabular
import kotlinx.coroutines.delay
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.roundToLong

// ---- Shared sizes from the design ----
object Tally {
    val CardShape = RoundedCornerShape(27.dp)
    val ListShape = RoundedCornerShape(22.dp)
    val ChipShape = RoundedCornerShape(50)
    val IconShape = RoundedCornerShape(15.dp)
    val TileShape = RoundedCornerShape(13.dp)
    val FieldShape = RoundedCornerShape(17.dp)
    val SheetShape = RoundedCornerShape(topStart = 33.dp, topEnd = 33.dp)
    val ScreenPadding = 17.dp
    val Gap = 14.dp
    val MaxWidth = 640.dp
    /** Space at the bottom of every list so the last row clears the floating bar. */
    val BottomSpace = 128.dp
}

val Category.color: Color get() = Color(argb)

/** Icons from the design, one per category. */
val Category.icon: ImageVector
    get() = when (this) {
        Category.Rent -> Lucide.House
        Category.Groceries -> Lucide.ShoppingBasket
        Category.Shopping -> Lucide.ShoppingBag
        Category.Bills -> Lucide.Zap
        Category.Food -> Lucide.Utensils
        Category.Transport -> Lucide.CarFront
        Category.Subscriptions -> Lucide.Repeat2
        Category.Fees -> Lucide.Landmark
        Category.Other -> Lucide.Ellipsis
        // Your own categories share one icon; their colour tells them apart.
        else -> Lucide.Tag
    }

/** Tile colour for a category: the tone mixed 16% into white (or into the dark page at night). */
@Composable
fun Category.tileColor(): Color {
    val c = LocalTallyColors.current
    return if (c.isDark) color.copy(alpha = 0.22f).compositeOver(c.page) else lerp(Color.White, color, 0.16f)
}

/** Icon colour on that tile: the tone darkened a little (lightened at night). */
@Composable
fun Category.inkColor(): Color {
    val c = LocalTallyColors.current
    return if (c.isDark) lerp(color, Color.White, 0.25f) else lerp(color, Color.Black, 0.18f)
}

/** Press feedback from the design: shrink to 96% while held, back in 180 ms. */
fun Modifier.pressable(enabled: Boolean = true, role: Role = Role.Button, haptic: Haptics.Kind? = Haptics.Kind.Tap, onClick: () -> Unit): Modifier = composed {
    val view = androidx.compose.ui.platform.LocalView.current
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale = animateFloatAsState(if (pressed && enabled) 0.96f else 1f, tween(180), label = "press")
    // Read while drawing only, so a press never redraws the content inside.
    graphicsLayer { scaleX = scale.value; scaleY = scale.value }
        .clickable(interactionSource = source, indication = null, enabled = enabled, role = role) {
            // Every tap gets a light tick, so the app feels the same everywhere.
            haptic?.let { Haptics.play(view, it) }
            onClick()
        }
}

fun Modifier.pressable(onClick: () -> Unit): Modifier = pressable(true, Role.Button, Haptics.Kind.Tap, onClick)

/** When the current screen opened. Rows that appear later, while scrolling, show at once. */
val LocalScreenOpened = androidx.compose.runtime.staticCompositionLocalOf { 0L }

/** Gives a screen its own opening time, so its first rows can fade in and later ones don't. */
@Composable
fun ScreenEntrance(content: @Composable () -> Unit) {
    val opened = remember { android.os.SystemClock.uptimeMillis() }
    androidx.compose.runtime.CompositionLocalProvider(LocalScreenOpened provides opened, content = content)
}

/**
 * Fade and rise in once, staggered by [index], only while the screen is opening.
 * Skipped for rows scrolled into view later, and when the phone asks for less motion.
 */
fun Modifier.enterOnce(index: Int): Modifier = composed {
    val opened = LocalScreenOpened.current
    val late = opened == 0L || android.os.SystemClock.uptimeMillis() - opened > 700
    val reduce = LocalReduceMotion.current || late
    val progress = remember { Animatable(if (reduce) 1f else 0f) }
    LaunchedEffect(Unit) {
        if (reduce) return@LaunchedEffect
        delay(40L * index.coerceAtMost(6))
        progress.animateTo(1f, tween(460, easing = FastOutSlowInEasing))
    }
    if (reduce) this else graphicsLayer {
        alpha = progress.value
        translationY = (1f - progress.value) * 18.dp.toPx()
        val s = 0.985f + 0.015f * progress.value
        scaleX = s; scaleY = s
    }
}

/** Glass card used on every screen. */
@Composable
fun TallyCard(
    modifier: Modifier = Modifier,
    padding: Dp = 17.dp,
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

/** Card holding rows with hairlines between them. */
@Composable
fun ListCard(modifier: Modifier = Modifier, shape: androidx.compose.ui.graphics.Shape = Tally.CardShape, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth().glass(shape).padding(horizontal = 15.dp, vertical = 3.dp), content = content)
}

/** Big hero card: frosted glass with a soft light from the left (the ribbon artwork is gone in 1.2.2). */
@Composable
fun HeroCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val c = LocalTallyColors.current
    Box(
        modifier
            .fillMaxWidth()
            .glass(Tally.CardShape)
            .clip(Tally.CardShape)
            .background(Brush.horizontalGradient(listOf(Color.White.copy(alpha = if (c.isDark) 0.04f else 0.30f), Color.Transparent))),
    ) {
        Column(Modifier.padding(19.dp), content = content)
    }
}

/** Screen title, 31sp, with an optional line above (like "Good morning") and buttons on the right. */
@Composable
fun ScreenTitle(
    title: String,
    eyebrow: String? = null,
    modifier: Modifier = Modifier,
    leading: (@Composable () -> Unit)? = null,
    actions: (@Composable RowScope.() -> Unit)? = null,
) {
    Row(modifier.fillMaxWidth().padding(start = 3.dp, end = 3.dp, top = 2.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (leading != null) { leading(); Spacer(Modifier.width(14.dp)) }
        Column(Modifier.weight(1f)) {
            if (eyebrow != null) Text(eyebrow, style = MaterialTheme.typography.bodyLarge.copy(fontSize = 14.sp), color = LocalTallyColors.current.soft)
            Text(title, style = MaterialTheme.typography.headlineLarge, color = LocalTallyColors.current.ink)
        }
        if (actions != null) Row(horizontalArrangement = Arrangement.spacedBy(11.dp), verticalAlignment = Alignment.CenterVertically, content = actions)
    }
}

/** Heading above a group of cards, with an optional link on the right like "+ Add". */
@Composable
fun SectionHeader(title: String, modifier: Modifier = Modifier, action: String? = null, actionIcon: ImageVector? = null, trailing: String? = null, onAction: () -> Unit = {}) {
    val c = LocalTallyColors.current
    Row(modifier.fillMaxWidth().padding(start = 3.dp, end = 3.dp, top = 8.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.titleMedium.copy(fontSize = 17.sp), color = c.ink, modifier = Modifier.weight(1f))
        if (trailing != null) Text(trailing, style = MaterialTheme.typography.titleSmall, color = c.ink)
        if (action != null) LinkText(action, onAction, leadingIcon = actionIcon)
    }
}

/** The design's text link in the accent colour, with an optional icon. */
@Composable
fun LinkText(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, leadingIcon: ImageVector? = null, trailingIcon: ImageVector? = null) {
    val c = LocalTallyColors.current
    Row(
        modifier.heightIn(min = 36.dp).clip(Tally.ChipShape).pressable(onClick).padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (leadingIcon != null) Icon(leadingIcon, null, tint = c.accent, modifier = Modifier.size(16.dp))
        Text(text, style = MaterialTheme.typography.labelMedium, color = c.accent)
        if (trailingIcon != null) Icon(trailingIcon, null, tint = c.accent, modifier = Modifier.size(16.dp))
    }
}

/** Round glass button with one icon, 44dp. */
@Composable
fun CircleButton(icon: ImageVector, description: String, onClick: () -> Unit, modifier: Modifier = Modifier, size: Dp = 44.dp, enabled: Boolean = true, tint: Color? = null) {
    val c = LocalTallyColors.current
    Box(
        modifier.size(size).graphicsLayer { alpha = if (enabled) 1f else 0.35f }.glass(CircleShape, strong = true, elevation = 8.dp)
            .clip(CircleShape).pressable(enabled = enabled) { onClick() },
        contentAlignment = Alignment.Center,
    ) { Icon(icon, description, tint = tint ?: c.ink, modifier = Modifier.size(size * 0.48f)) }
}

/** Category icon in its tinted tile (36dp in lists). */
@Composable
fun CategoryIcon(category: Category, size: Dp = 36.dp) {
    Box(
        Modifier.size(size).background(category.tileColor(), RoundedCornerShape(size * 0.36f)),
        contentAlignment = Alignment.Center,
    ) { Icon(category.icon, contentDescription = null, tint = category.inkColor(), modifier = Modifier.size(size * 0.53f)) }
}

/** Soft orange tile with an icon, used in Settings and Accounts rows. */
@Composable
fun IconTile(icon: ImageVector, size: Dp = 40.dp) {
    val c = LocalTallyColors.current
    Box(Modifier.size(size).background(c.iconTint, Tally.IconShape), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = c.iconInk, modifier = Modifier.size(size * 0.5f))
    }
}

/** Small rounded label, for example a category or a status. */
@Composable
fun Pill(text: String, color: Color, modifier: Modifier = Modifier, background: Color? = null) {
    Text(
        text,
        style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp),
        color = color,
        modifier = modifier.background(background ?: color.copy(alpha = 0.13f), Tally.ChipShape).padding(horizontal = 10.dp, vertical = 5.dp),
    )
}

/** Green or amber badge with an icon, like "3% less than last month to date". */
@Composable
fun Badge(text: String, ink: Color, bg: Color, icon: ImageVector? = null, modifier: Modifier = Modifier) {
    Row(modifier.background(bg, Tally.ChipShape).padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) { Icon(icon, null, tint = ink, modifier = Modifier.size(15.dp)); Spacer(Modifier.width(5.dp)) }
        Text(text, style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp), color = ink)
    }
}

@Composable
fun ThinDivider(modifier: Modifier = Modifier) =
    HorizontalDivider(modifier, thickness = 1.dp, color = LocalTallyColors.current.hairline)

/** Whole numbers with thousands commas, like 4,657. */
fun money(v: Double): String = NumberFormat.getIntegerInstance(Locale.US).format(v.roundToLong())

/** A QAR amount in the shown currency, whole numbers: "QAR 1,240" or "USD 341". */
fun shown(qar: Double): String = com.chanuka.tally.domain.Display.currency + " " + money(com.chanuka.tally.domain.Display.of(qar))

/** A QAR amount in the shown currency, with cents when there are any. */
/**
 * A payment's amount with its sign: money out "-QAR 8.95", money in and refunds "+QAR 6,000.00".
 * Cash taken out and transfers between your own accounts are moves, not spending, so they show an arrow instead.
 */
fun signedAmount(p: com.chanuka.tally.domain.Purchase): String = when {
    p.isWithdrawal -> "⇄ " + shownExact(p.amount)
    p.kind == com.chanuka.tally.domain.MoveKind.Out && p.transferId != null -> "⇄ " + shownExact(p.amount)
    p.kind == com.chanuka.tally.domain.MoveKind.In && p.transferId != null -> "⇄ " + shownExact(p.amount)
    p.kind == com.chanuka.tally.domain.MoveKind.In || p.amount < 0 -> "+" + shownExact(kotlin.math.abs(p.amount))
    else -> "-" + shownExact(p.amount)
}

/** True for money coming in (salary, money received, a refund), shown in green. */
fun isMoneyIn(p: com.chanuka.tally.domain.Purchase): Boolean =
    !p.isWithdrawal && p.transferId == null && (p.kind == com.chanuka.tally.domain.MoveKind.In || p.amount < 0)

fun shownExact(qar: Double): String = com.chanuka.tally.domain.Display.currency + " " + exact(com.chanuka.tally.domain.Display.of(qar))

/** Exact amount for a single payment or balance: "258.67", or "65" when there are no cents. */
fun exact(v: Double): String {
    val cents = kotlin.math.round(v * 100) / 100
    return if (cents % 1.0 == 0.0) money(cents) else String.format(Locale.US, "%,.2f", cents)
}

/**
 * The design's big amount: a small "QAR" then the number, which counts up when it first shows or changes.
 */
@Composable
fun AmountText(
    amount: Double,
    modifier: Modifier = Modifier,
    /** Leave out for a QAR amount: it is shown in the currency chosen in Settings. */
    currency: String? = null,
    size: TextUnit = 46.sp,
    color: Color = LocalTallyColors.current.ink,
    animate: Boolean = true,
    /** Show cents once the count-up ends, for a single payment. */
    cents: Boolean = false,
) {
    val reduce = LocalReduceMotion.current
    val code = currency ?: com.chanuka.tally.domain.Display.currency
    val value = if (currency == null) com.chanuka.tally.domain.Display.of(amount) else amount
    val anim = remember { Animatable(if (reduce || !animate) value.toFloat() else 0f) }
    LaunchedEffect(value) {
        if (reduce || !animate) anim.snapTo(value.toFloat()) else anim.animateTo(value.toFloat(), tween(850, easing = FastOutSlowInEasing))
    }
    val big = MaterialTheme.typography.displayLarge.copy(fontSize = size, letterSpacing = (-size.value * 0.054f).sp, lineHeight = (size.value * 1.2f).sp).merge(Tabular)
    Text(
        buildAnnotatedString {
            withStyle(SpanStyle(fontSize = (size.value * 0.46f).sp, letterSpacing = (-0.7).sp, fontWeight = androidx.compose.ui.text.font.FontWeight(600))) { append(code) }
            append(" ")
            append(if (cents && !anim.isRunning) exact(value) else money(anim.value.toDouble()))
        },
        style = big, color = color, modifier = modifier,
    )
}

/** Old name kept for the sheets: plain "QAR 1,240" that counts up. */
@Composable
fun AnimatedAmount(amount: Double, style: TextStyle, color: Color = LocalTallyColors.current.ink, modifier: Modifier = Modifier) {
    val reduce = LocalReduceMotion.current
    val value = com.chanuka.tally.domain.Display.of(amount)
    val anim = remember { Animatable(if (reduce) value.toFloat() else 0f) }
    LaunchedEffect(value) { if (reduce) anim.snapTo(value.toFloat()) else anim.animateTo(value.toFloat(), tween(850, easing = FastOutSlowInEasing)) }
    Text(com.chanuka.tally.domain.Display.currency + " " + money(anim.value.toDouble()), style = style.merge(Tabular), color = color, modifier = modifier)
}

/** Label on the left, value on the right. */
@Composable
fun InfoRow(label: String, value: String, valueColor: Color = LocalTallyColors.current.ink) {
    Row(Modifier.fillMaxWidth().padding(vertical = 9.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodyLarge.copy(fontSize = 14.sp), color = LocalTallyColors.current.soft)
        Spacer(Modifier.width(16.dp))
        Text(value, style = MaterialTheme.typography.bodyLarge.copy(fontSize = 14.sp), color = valueColor)
    }
}

/**
 * One list row from the design: icon tile, title and small line, value on the right, then an optional chevron or toggle.
 */
@Composable
fun ListRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    subtitleColor: Color? = null,
    leading: (@Composable () -> Unit)? = null,
    value: String? = null,
    valueSub: String? = null,
    valueColor: Color? = null,
    chevron: Boolean = false,
    trailing: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null,
) {
    val c = LocalTallyColors.current
    Row(
        modifier.fillMaxWidth().heightIn(min = 66.dp)
            .let { if (onClick != null) it.pressable(onClick) else it }
            .padding(vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) { leading(); Spacer(Modifier.width(13.dp)) }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp), color = c.ink)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp), color = subtitleColor ?: c.soft, modifier = Modifier.padding(top = 2.dp))
        }
        if (value != null || valueSub != null) {
            Column(horizontalAlignment = Alignment.End, modifier = Modifier.padding(start = 10.dp)) {
                if (value != null) Text(value, style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp).merge(Tabular), color = valueColor ?: c.ink)
                if (valueSub != null) Text(valueSub, style = MaterialTheme.typography.bodyMedium, color = c.soft, modifier = Modifier.padding(top = 2.dp))
            }
        }
        if (trailing != null) { Spacer(Modifier.width(10.dp)); trailing() }
        if (chevron) { Spacer(Modifier.width(8.dp)); Icon(Lucide.ChevronRight, null, tint = c.ink, modifier = Modifier.size(20.dp)) }
    }
}

/** The design's switch: 45 x 27, ember when on, the knob slides across. */
@Composable
fun TallyToggle(checked: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    val c = LocalTallyColors.current
    val view = androidx.compose.ui.platform.LocalView.current
    val reduce = LocalReduceMotion.current
    val pos by animateFloatAsState(if (checked) 1f else 0f, tween(if (reduce) 0 else 200, easing = FastOutSlowInEasing), label = "toggle")
    Box(
        modifier.size(45.dp, 27.dp).clip(Tally.ChipShape)
            .background(
                if (checked) Brush.linearGradient(listOf(c.emberLight, c.ember)) else Brush.linearGradient(listOf(c.toggleOff, c.toggleOff)),
            )
            .clickable(role = Role.Switch) { Haptics.play(view, Haptics.Kind.Toggle); onChange(!checked) }
            .padding(3.dp),
    ) {
        Box(
            Modifier.graphicsLayer { translationX = pos * 18.dp.toPx() }.size(21.dp)
                .background(Color.White, CircleShape)
                .border(0.5.dp, Color.Black.copy(alpha = 0.06f), CircleShape),
        )
    }
}

/** Padding every screen uses. */
val ScreenPaddingValues = PaddingValues(start = Tally.ScreenPadding, end = Tally.ScreenPadding, top = 23.dp, bottom = Tally.BottomSpace)
