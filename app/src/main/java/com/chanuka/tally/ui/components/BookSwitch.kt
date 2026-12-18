package com.chanuka.tally.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.widthIn
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.chanuka.tally.domain.Book
import com.chanuka.tally.ui.theme.LocalReduceMotion
import com.chanuka.tally.ui.theme.LocalTallyColors
import com.chanuka.tally.ui.theme.Lucide
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Personal or Company, at the top of the app. Tap a side, or slide the pill across: it follows your finger
 * and settles on the side it's nearer to when you let go. Everything in the app then shows that side.
 */
@Composable
fun BookSwitch(book: Book, companyName: String, onChange: (Book) -> Unit, modifier: Modifier = Modifier) {
    val c = LocalTallyColors.current
    val reduce = LocalReduceMotion.current
    val view = androidx.compose.ui.platform.LocalView.current
    val shape = RoundedCornerShape(26.dp)
    val scope = rememberCoroutineScope()
    BoxWithConstraints(
        modifier
            .fillMaxWidth()
            .height(48.dp)
            .shadow(if (c.isDark) 0.dp else 10.dp, shape, ambientColor = Color(0x1F5A3929), spotColor = Color(0x1F5A3929))
            .clip(shape)
            .background(Brush.verticalGradient(if (c.isDark) listOf(Color(0xF0241C16), Color(0xF51E1712)) else listOf(Color(0xF2FFFCF9), Color(0xF7FFF8F3))))
            .border(1.dp, c.cardEdge, shape)
            .padding(4.dp),
    ) {
        val density = LocalDensity.current
        val halfDp = maxWidth / 2
        val half = with(density) { halfDp.toPx() }
        val pos = remember { Animatable(if (book == Book.Company) 1f else 0f) }
        // Moves to the chosen side when it changes from elsewhere (a tap, the chat, a restart).
        LaunchedEffect(book) {
            val target = if (book == Book.Company) 1f else 0f
            if (reduce) pos.snapTo(target) else pos.animateTo(target, spring(dampingRatio = 0.78f, stiffness = 380f))
        }
        fun choose(b: Book) {
            if (b != book) { Haptics.play(view, Haptics.Kind.Toggle); onChange(b) }
            else scope.launch { pos.animateTo(if (b == Book.Company) 1f else 0f, spring(dampingRatio = 0.78f, stiffness = 380f)) }
        }
        val drag = Modifier.pointerInput(book) {
            detectHorizontalDragGestures(
                onDragEnd = { choose(if (pos.value >= 0.5f) Book.Company else Book.Personal) },
                onDragCancel = { choose(book) },
            ) { change, amount ->
                change.consume()
                scope.launch { pos.snapTo((pos.value + amount / half).coerceIn(0f, 1f)) }
            }
        }
        // The sliding pill under the chosen side.
        androidx.compose.foundation.layout.Box(
            Modifier
                .offset { IntOffset((pos.value * half).roundToInt(), 0) }
                .width(halfDp)
                .fillMaxHeight()
                .shadow(if (c.isDark) 0.dp else 3.dp, RoundedCornerShape(22.dp), ambientColor = Color(0x1F93421F), spotColor = Color(0x1F93421F))
                .background(Brush.verticalGradient(listOf(c.navActiveTop, c.navActiveBottom)), RoundedCornerShape(22.dp)),
        )
        Row(Modifier.fillMaxSize().then(drag)) {
            Book.entries.forEach { b ->
                // Only whether the pill is past half matters here, so sliding doesn't recompose the labels each frame.
                val near by remember(b) { androidx.compose.runtime.derivedStateOf { (if (b == Book.Company) pos.value else 1f - pos.value) > 0.5f } }
                val tint by animateColorAsState(if (near) c.navActiveInk else c.soft, tween(180), label = "book")
                Row(
                    Modifier
                        .width(halfDp)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(22.dp))
                        .pressable(haptic = null) { choose(b) }
                        .semantics { role = Role.Tab; selected = b == book; contentDescription = if (b == Book.Company) "Company" else "Personal" },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Icon(if (b == Book.Company) Lucide.Building2 else Lucide.User, null, tint = tint, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(7.dp))
                    Text(
                        if (b == Book.Company) companyName else "Personal",
                        style = MaterialTheme.typography.titleSmall, color = tint, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(end = 4.dp),
                    )
                }
            }
        }
    }
}

/** A small pill in a screen's title showing the side you're on; tap it to change side. */
@Composable
fun SideChip(modifier: Modifier = Modifier) {
    val tally = com.chanuka.tally.ui.LocalTally.current
    val c = LocalTallyColors.current
    val company = tally.isCompany
    val label = if (company) tally.company.shownName else "Personal"
    androidx.compose.animation.AnimatedContent(
        company, label = "side",
        transitionSpec = { (androidx.compose.animation.fadeIn(tween(200)) + androidx.compose.animation.scaleIn(tween(220), initialScale = 0.9f)) togetherWith androidx.compose.animation.fadeOut(tween(140)) },
    ) { isCompany ->
        Row(
            modifier
                .height(34.dp)
                .clip(RoundedCornerShape(17.dp))
                .background(if (isCompany) c.ember.copy(alpha = 0.14f) else c.iconTint)
                .pressable(haptic = Haptics.Kind.Toggle) { tally.repo?.setBook(if (isCompany) Book.Personal else Book.Company) }
                .semantics { contentDescription = "Showing $label. Tap to change." }
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(if (isCompany) Lucide.Building2 else Lucide.User, null, tint = if (isCompany) c.accent else c.iconInk, modifier = Modifier.size(15.dp))
            Spacer(Modifier.width(6.dp))
            Text(label, style = MaterialTheme.typography.labelMedium, color = if (isCompany) c.accent else c.iconInk, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 120.dp))
        }
    }
}
