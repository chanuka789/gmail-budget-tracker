package com.chanuka.tally.domain

/**
 * Card alerts name shops the way the card network does: "UBR* PENDING.UBER.CO", "AMZN Mktp", "NETFLIX.COM".
 * This turns those into the name you know, its usual category and its website (for its logo).
 * "Pending" in a card name is part of how the shop is written; the money is taken from the account.
 */
object CardNames {
    data class Known(val name: String, val category: Category, val domain: String)

    private val list: List<Pair<Regex, Known>> = listOf(
        """(?i)uber\s*\*?\s*eats|ubereats""" to Known("Uber Eats", Category.Food, "ubereats.com"),
        """(?i)\bubr\b|\bubr\*|uber""" to Known("Uber", Category.Transport, "uber.com"),
        """(?i)careem""" to Known("Careem", Category.Transport, "careem.com"),
        """(?i)\bkarwa\b""" to Known("Karwa", Category.Transport, "mowasalat.com"),
        """(?i)woqod""" to Known("WOQOD", Category.Transport, "woqod.com"),
        """(?i)talabat""" to Known("Talabat", Category.Food, "talabat.com"),
        """(?i)snoonu""" to Known("Snoonu", Category.Food, "snoonu.com"),
        """(?i)keeta""" to Known("Keeta", Category.Food, "keeta.com"),
        """(?i)netflix""" to Known("Netflix", Category.Subscriptions, "netflix.com"),
        """(?i)spotify""" to Known("Spotify", Category.Subscriptions, "spotify.com"),
        """(?i)patreon""" to Known("Patreon", Category.Subscriptions, "patreon.com"),
        """(?i)youtube\s*premium|google\s*\*?\s*youtube""" to Known("YouTube Premium", Category.Subscriptions, "youtube.com"),
        """(?i)apple\.com/bill|\bitunes\b""" to Known("Apple", Category.Subscriptions, "apple.com"),
        """(?i)openai|chatgpt""" to Known("OpenAI", Category.Subscriptions, "openai.com"),
        """(?i)anthropic|claude\.ai""" to Known("Anthropic", Category.Subscriptions, "anthropic.com"),
        """(?i)\bamzn\b|amazon""" to Known("Amazon", Category.Shopping, "amazon.com"),
        """(?i)\blulu\b""" to Known("LuLu Hypermarket", Category.Groceries, "luluhypermarket.com"),
        """(?i)carrefour""" to Known("Carrefour", Category.Groceries, "carrefourqatar.com"),
        """(?i)ooredoo""" to Known("Ooredoo", Category.Bills, "ooredoo.qa"),
        """(?i)vodafone""" to Known("Vodafone", Category.Bills, "vodafone.qa"),
        """(?i)kahramaa""" to Known("Kahramaa", Category.Bills, "km.qa"),
    ).map { (r, k) -> Regex(r) to k }

    fun of(raw: String): Known? = list.firstOrNull { it.first.containsMatchIn(raw) }?.second

    /** True for a shop written the card network's way, still to be tidied: "Ubr* Pending". */
    fun looksRaw(name: String): Boolean = Regex("""(?i)\*|\bpending\b|\.co\b|\.com\b|\bmktp\b""").containsMatchIn(name)
}
