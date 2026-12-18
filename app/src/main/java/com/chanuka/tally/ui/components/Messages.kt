@file:OptIn(ExperimentalMaterial3Api::class)

package com.chanuka.tally.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SnackbarData
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.chanuka.tally.ui.theme.LocalReduceMotion
import com.chanuka.tally.ui.theme.LocalTallyColors
import com.chanuka.tally.ui.theme.Lucide
import kotlinx.coroutines.launch

private val ButtonShape = RoundedCornerShape(30.dp)

/** Closes the pop-up it is used in, with the slide-down animation. Null outside a pop-up. */
val LocalSheetClose = androidx.compose.runtime.staticCompositionLocalOf<(() -> Unit)?> { null }

/** The design's main button: full pill, warm gradient, white text, soft glow. */
@Composable
fun PrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, icon: ImageVector? = null) {
    val c = LocalTallyColors.current
    Row(
        modifier
            .heightIn(min = 50.dp)
            .graphicsLayer { alpha = if (enabled) 1f else 0.4f }
            .shadow(if (c.isDark) 0.dp else 10.dp, ButtonShape, ambientColor = c.ember.copy(alpha = 0.35f), spotColor = c.ember.copy(alpha = 0.35f))
            .clip(ButtonShape)
            .background(Brush.linearGradient(listOf(c.emberLight, c.ember), start = androidx.compose.ui.geometry.Offset.Zero, end = androidx.compose.ui.geometry.Offset(400f, 900f)))
            .border(1.dp, Color.White.copy(alpha = 0.55f), ButtonShape)
            .pressable(enabled = enabled) { onClick() }
            .padding(horizontal = 20.dp, vertical = 13.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) { Icon(icon, null, tint = Color.White, modifier = Modifier.size(19.dp)); Spacer(Modifier.width(8.dp)) }
        Text(text, style = MaterialTheme.typography.labelLarge, color = Color.White, textAlign = TextAlign.Center)
    }
}

/** Quiet button: glass pill with dark text. [danger] makes it the soft red "Delete" from the design. */
@Composable
fun SecondaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, danger: Boolean = false, enabled: Boolean = true) {
    val c = LocalTallyColors.current
    Box(
        modifier
            .heightIn(min = 50.dp)
            .graphicsLayer { alpha = if (enabled) 1f else 0.4f }
            .let { if (danger) it.clip(ButtonShape).background(c.dangerBg).border(1.dp, Color.White.copy(alpha = if (c.isDark) 0.08f else 0.7f), ButtonShape) else it.glass(ButtonShape, strong = true, elevation = 6.dp).clip(ButtonShape) }
            .pressable(enabled = enabled) { onClick() }
            .padding(horizontal = 20.dp, vertical = 13.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, style = MaterialTheme.typography.labelLarge, color = if (danger) c.dangerInk else c.ink, textAlign = TextAlign.Center) }
}

/** Confirmation or alert in the design's style: a glass card over a soft dark wash. */
@Composable
fun TallyDialog(
    title: String,
    text: String,
    confirmText: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    dismissText: String = "Cancel",
    icon: ImageVector? = null,
    destructive: Boolean = false,
) {
    val c = LocalTallyColors.current
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth()
                .shadow(24.dp, RoundedCornerShape(30.dp), ambientColor = c.shadow, spotColor = c.shadow)
                .clip(RoundedCornerShape(30.dp))
                .background(Brush.linearGradient(listOf(c.sheetTop, c.sheetBottom)))
                .border(1.dp, c.cardEdge, RoundedCornerShape(30.dp))
                .padding(22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (icon != null) {
                Box(Modifier.size(52.dp).background(if (destructive) c.dangerBg else c.iconTint, CircleShape), contentAlignment = Alignment.Center) {
                    Icon(icon, null, tint = if (destructive) c.dangerInk else c.iconInk, modifier = Modifier.size(24.dp))
                }
                Spacer(Modifier.height(14.dp))
            }
            Text(title, style = MaterialTheme.typography.headlineSmall, color = c.ink, textAlign = TextAlign.Center)
            Spacer(Modifier.height(6.dp))
            Text(text, style = MaterialTheme.typography.bodyLarge.copy(fontSize = 14.sp), color = c.soft, textAlign = TextAlign.Center)
            Spacer(Modifier.height(20.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SecondaryButton(dismissText, onDismiss, Modifier.weight(1f))
                if (destructive) SecondaryButton(confirmText, onConfirm, Modifier.weight(1f), danger = true)
                else PrimaryButton(confirmText, onConfirm, Modifier.weight(1f))
            }
        }
    }
}

/**
 * Bottom sheet from the design: rounded 33dp top, warm gradient, small handle,
 * big title with a round close button, then the content.
 */
@Composable
fun TallySheet(
    onDismiss: () -> Unit,
    title: String? = null,
    subtitle: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = LocalTallyColors.current
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val close: () -> Unit = { scope.launch { state.hide() }.invokeOnCompletion { onDismiss() } }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = state,
        shape = Tally.SheetShape,
        containerColor = Color.Transparent,
        scrimColor = c.scrim,
        tonalElevation = 0.dp,
        dragHandle = null,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(Tally.SheetShape)
                .background(Brush.linearGradient(listOf(c.sheetTop, c.sheetTop, c.sheetBottom)))
                .border(1.dp, c.cardEdge, Tally.SheetShape)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(top = 10.dp, bottom = 24.dp)
                .navigationBarsPadding()
                .imePadding(),
        ) {
            Box(Modifier.align(Alignment.CenterHorizontally).size(40.dp, 4.dp).background(c.soft.copy(alpha = 0.45f), RoundedCornerShape(9.dp)))
            Spacer(Modifier.height(10.dp))
            if (title != null) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp)) {
                    Text(title, style = MaterialTheme.typography.headlineMedium, color = c.ink, modifier = Modifier.weight(1f))
                    CircleButton(Lucide.X, "Close", close, size = 36.dp)
                }
                if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = c.soft, modifier = Modifier.padding(bottom = 4.dp))
            }
            androidx.compose.runtime.CompositionLocalProvider(LocalSheetClose provides close) { content() }
        }
    }
}

/** Short messages at the bottom: dark rounded pill with white text. */
@Composable
fun TallySnackbarHost(state: SnackbarHostState, modifier: Modifier = Modifier) {
    val c = LocalTallyColors.current
    SnackbarHost(state, modifier) { data: SnackbarData ->
        Row(
            Modifier.padding(horizontal = 17.dp).fillMaxWidth()
                .shadow(16.dp, RoundedCornerShape(22.dp), ambientColor = c.shadow, spotColor = c.shadow)
                .clip(RoundedCornerShape(22.dp))
                .background(if (c.isDark) Color(0xFFF4EEE8) else Color(0xFF2A2421))
                .padding(horizontal = 18.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Lucide.CircleCheck, null, tint = if (c.isDark) c.ember else Color(0xFFF2AD87), modifier = Modifier.size(19.dp))
            Spacer(Modifier.width(10.dp))
            Text(data.visuals.message, style = MaterialTheme.typography.bodyLarge.copy(fontSize = 14.sp), color = if (c.isDark) Color(0xFF211E1B) else Color.White, modifier = Modifier.weight(1f))
            val label = data.visuals.actionLabel
            if (label != null) {
                Spacer(Modifier.width(10.dp))
                Text(label, style = MaterialTheme.typography.labelMedium, color = if (c.isDark) c.ember else Color(0xFFF2AD87), modifier = Modifier.pressable { data.performAction() })
            }
        }
    }
}

enum class BannerKind { Info, Success, Warning, Error }

/** Card-style notice inside a screen, like "Couldn't check Gmail". */
@Composable
fun TallyBanner(
    title: String,
    text: String,
    kind: BannerKind = BannerKind.Info,
    action: String? = null,
    onAction: () -> Unit = {},
) {
    val c = LocalTallyColors.current
    val (ink, bg, icon) = when (kind) {
        BannerKind.Info -> Triple(c.iconInk, c.iconTint, Lucide.Info)
        BannerKind.Success -> Triple(c.goodInk, c.goodBg, Lucide.CircleCheck)
        BannerKind.Warning -> Triple(c.warnInk, c.warnBg, Lucide.BellRing)
        BannerKind.Error -> Triple(c.dangerInk, c.dangerBg, Lucide.CloudOff)
    }
    Row(
        Modifier.fillMaxWidth().glass(Tally.CardShape).clip(Tally.CardShape)
            .background(Brush.linearGradient(listOf(bg.copy(alpha = 0.55f), bg.copy(alpha = 0.2f))))
            .padding(17.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Box(Modifier.size(40.dp).background(bg, Tally.IconShape), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = ink, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(13.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp), color = c.ink)
            Spacer(Modifier.height(2.dp))
            Text(text, style = MaterialTheme.typography.bodyMedium, color = c.soft)
            if (action != null) {
                Spacer(Modifier.height(6.dp))
                LinkText(action, onAction, Modifier.padding(start = 0.dp))
            }
        }
    }
}

/** Friendly empty, error or info state: icon in a soft tile, title, one line, optional button. */
@Composable
fun StateMessage(
    icon: ImageVector,
    title: String,
    text: String,
    modifier: Modifier = Modifier,
    action: String? = null,
    onAction: () -> Unit = {},
    tint: Color? = null,
) {
    val c = LocalTallyColors.current
    Column(
        modifier.fillMaxWidth().padding(vertical = 32.dp, horizontal = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(64.dp).glass(RoundedCornerShape(22.dp), strong = true, elevation = 8.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.size(46.dp).background(c.iconTint, RoundedCornerShape(16.dp)), contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = tint ?: c.iconInk, modifier = Modifier.size(23.dp))
            }
        }
        Spacer(Modifier.height(16.dp))
        Text(title, style = MaterialTheme.typography.titleLarge, color = c.ink, textAlign = TextAlign.Center)
        Spacer(Modifier.height(6.dp))
        Text(text, style = MaterialTheme.typography.bodyLarge.copy(fontSize = 14.sp), color = c.soft, textAlign = TextAlign.Center)
        if (action != null) {
            Spacer(Modifier.height(20.dp))
            PrimaryButton(action, onAction, Modifier.fillMaxWidth())
        }
    }
}

/** Spinning ring in the accent colour, with a short line under it. */
@Composable
fun LoadingState(text: String, modifier: Modifier = Modifier) {
    val c = LocalTallyColors.current
    Column(modifier.fillMaxWidth().padding(vertical = 36.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Spinner(Modifier.size(30.dp))
        Spacer(Modifier.height(14.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = c.soft)
    }
}

/** Small spinner from the design's loader icon. Still when the phone asks for less motion. */
@Composable
fun Spinner(modifier: Modifier = Modifier, tint: Color? = null) {
    val c = LocalTallyColors.current
    val reduce = LocalReduceMotion.current
    val angle = if (reduce) 0f else rememberInfiniteTransition(label = "spin")
        .animateFloat(0f, 360f, infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Restart), label = "a").value
    Icon(Lucide.LoaderCircle, null, tint = tint ?: c.ember, modifier = modifier.graphicsLayer { rotationZ = angle })
}

/** The "Same payment?" question shown when Tally isn't sure two messages are one payment. */
@Composable
fun SamePaymentPrompt(
    first: Pair<String, String>,
    second: Pair<String, String>,
    amount: String,
    onYes: () -> Unit,
    onNo: () -> Unit,
) {
    val c = LocalTallyColors.current
    TallyCard {
        Text("Same payment?", style = MaterialTheme.typography.titleLarge, color = c.ink)
        Spacer(Modifier.height(4.dp))
        Text("These look alike. Tally counts them once until you decide.", style = MaterialTheme.typography.bodyMedium, color = c.soft)
        Spacer(Modifier.height(10.dp))
        listOf(first, second).forEachIndexed { i, (source, detail) ->
            if (i > 0) ThinDivider()
            ListRow(source, subtitle = detail, value = amount, leading = { IconTile(if (i == 0) Lucide.Mail else Lucide.Receipt) })
        }
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SecondaryButton("Keep both", onNo, Modifier.weight(1f))
            PrimaryButton("Yes, same", onYes, Modifier.weight(1f))
        }
    }
}
