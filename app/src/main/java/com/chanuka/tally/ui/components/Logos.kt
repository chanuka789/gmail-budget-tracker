package com.chanuka.tally.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.shape.RoundedCornerShape
import com.chanuka.tally.ui.theme.LocalTallyColors
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.chanuka.tally.domain.Category

/**
 * Finds a company's website from its name, so its logo can be shown.
 * Later DeepSeek also returns the domain for merchants not in this list,
 * and you can set one by hand.
 */
object MerchantDomains {
    private val known = mapOf(
        "talabat" to "talabat.com",
        "uber" to "uber.com",
        "careem" to "careem.com",
        "snoonu" to "snoonu.com",
        "youtube" to "youtube.com",
        "google one" to "one.google.com",
        "google play" to "play.google.com",
        "netflix" to "netflix.com",
        "spotify" to "spotify.com",
        "shahid" to "shahid.mbc.net",
        "apple" to "apple.com",
        "icloud" to "icloud.com",
        "amazon" to "amazon.com",
        "ooredoo" to "ooredoo.qa",
        "vodafone" to "vodafone.qa",
        "kahramaa" to "km.qa",
        "cbq" to "cbq.qa",
        "lulu" to "luluhypermarket.com",
        "carrefour" to "carrefour.com",
        "al meera" to "almeera.com.qa",
        "decathlon" to "decathlon.com",
        "ikea" to "ikea.com",
        "h&m" to "hm.com",
        "virgin megastore" to "virginmegastore.me",
        "% arabica" to "arabica.coffee",
        "karwa" to "mowasalat.com",
        "qatar airways" to "qatarairways.com",
    )

    fun domainFor(merchant: String): String? {
        val key = merchant.lowercase()
        return known.entries.firstOrNull { key.startsWith(it.key) || key.contains(it.key) }?.value
    }

    /** Logo address for a domain. The image is cached on the phone after the first download. */
    fun logoUrl(domain: String): String = "https://www.google.com/s2/favicons?domain=$domain&sz=128"
}

/**
 * Company logo in a white rounded tile, like the design. While it loads, or when there is no logo,
 * the first letter shows in the category's tinted tile instead.
 */
@Composable
fun MerchantLogo(merchant: String, category: Category, size: Dp = 40.dp, domain: String? = null) {
    val site = domain?.takeIf { it.isNotBlank() } ?: MerchantDomains.domainFor(merchant)
    if (site == null) {
        Monogram(merchant, category, size)
        return
    }
    val c = LocalTallyColors.current
    val shape = RoundedCornerShape(size * 0.35f)
    Box(
        Modifier
            .size(size)
            .clip(shape)
            .background(Color.White)
            .border(1.dp, if (c.isDark) Color.White.copy(alpha = 0.12f) else Color(0xFFEDE4DC), shape),
        contentAlignment = Alignment.Center,
    ) {
        // One light image node per logo (no sub-layout), with the letter shown until it arrives.
        val painter = coil3.compose.rememberAsyncImagePainter(MerchantDomains.logoUrl(site))
        val state by painter.state.collectAsState()
        androidx.compose.foundation.Image(
            painter = painter,
            contentDescription = merchant,
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize().padding(size * 0.16f).clip(RoundedCornerShape(size * 0.2f)),
        )
        if (state !is coil3.compose.AsyncImagePainter.State.Success) Monogram(merchant, category, size)
    }
}

@Composable
private fun Monogram(merchant: String, category: Category, size: Dp) {
    val letter = merchant.trim().firstOrNull { it.isLetter() }?.uppercase()
    Box(
        Modifier.size(size).clip(RoundedCornerShape(size * 0.35f)).background(category.tileColor()),
        contentAlignment = Alignment.Center,
    ) {
        if (letter == null) {
            Icon(category.icon, null, tint = category.inkColor(), modifier = Modifier.size(size * 0.5f))
        } else {
            Text(
                letter,
                color = category.inkColor(),
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight(800), fontSize = (size.value * 0.45f).sp),
            )
        }
    }
}
