package com.chanuka.tally.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.chanuka.tally.domain.Category
import com.chanuka.tally.domain.formatQar

val Category.color: Color get() = Color(argb)

/** Rounded white card with a soft border, used on every screen. */
@Composable
fun TallyCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val shape = MaterialTheme.shapes.large
    Column(
        modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainer, shape)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
            .padding(20.dp),
        content = content,
    )
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.titleLarge,
        color = MaterialTheme.colorScheme.onBackground,
        modifier = modifier.padding(top = 8.dp, bottom = 4.dp),
    )
}

/** Round badge with the merchant's first letter. Real logos arrive in a later milestone. */
@Composable
fun MerchantBadge(merchant: String, category: Category, size: Dp = 40.dp) {
    Box(
        Modifier
            .size(size)
            .background(category.color.copy(alpha = 0.18f), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            merchant.take(1).uppercase(),
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
            color = category.color,
        )
    }
}

/** Amount that counts up smoothly when it first shows or changes. */
@Composable
fun AnimatedAmount(amount: Double, style: TextStyle, color: Color = MaterialTheme.colorScheme.onBackground) {
    val anim = remember { Animatable(0f) }
    LaunchedEffect(amount) {
        anim.animateTo(amount.toFloat(), tween(durationMillis = 700, easing = FastOutSlowInEasing))
    }
    Text(formatQar(anim.value.toDouble()), style = style, color = color)
}
