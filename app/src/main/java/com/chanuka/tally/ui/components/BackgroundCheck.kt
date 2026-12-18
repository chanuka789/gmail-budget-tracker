package com.chanuka.tally.ui.components

import android.app.ActivityManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle

/**
 * Whether Android lets Tally check Gmail every 15 minutes while the app is closed.
 * Battery saving for Tally, or "background restricted", can delay or stop those checks.
 */
object BackgroundCheck {
    data class Health(val batterySaving: Boolean, val restricted: Boolean, val lastCheckMillis: Long?) {
        val blocked get() = restricted || batterySaving
        /** No check for 3 hours while connected: Android is most likely holding Tally back. */
        fun late(now: Long = System.currentTimeMillis()) = lastCheckMillis != null && now - lastCheckMillis > 3 * 3600_000L
    }

    fun health(context: Context): Health {
        val pm = context.getSystemService(PowerManager::class.java)
        val saving = pm?.isIgnoringBatteryOptimizations(context.packageName) == false
        val am = context.getSystemService(ActivityManager::class.java)
        val restricted = Build.VERSION.SDK_INT >= 28 && am?.isBackgroundRestricted == true
        val last = context.getSharedPreferences("tally", Context.MODE_PRIVATE).getLong("gmail_last_sync", 0L).takeIf { it > 0 }
        return Health(saving, restricted, last)
    }

    /**
     * Opens Android's own question to let Tally run in the background; where a phone has an autostart list
     * (Xiaomi, Redmi, POCO and others), opens that next; otherwise Tally's App info, where Battery is.
     */
    fun fix(context: Context) {
        val pkg = context.packageName
        val tries = buildList {
            if (health(context).batterySaving) add(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$pkg")))
            add(Intent().setComponent(ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity")))
            add(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg")))
        }
        for (i in tries) {
            if (runCatching { context.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess) return
        }
    }

    private fun dismissedToday(context: Context) =
        System.currentTimeMillis() - context.getSharedPreferences("tally", Context.MODE_PRIVATE).getLong("bg_card_dismissed", 0L) < 24 * 3600_000L

    private fun dismiss(context: Context) =
        context.getSharedPreferences("tally", Context.MODE_PRIVATE).edit().putLong("bg_card_dismissed", System.currentTimeMillis()).apply()

    /** Reads the health again each time you come back to Tally, so the card goes away once it's fixed. */
    @Composable
    fun rememberHealth(): Health {
        val context = LocalContext.current
        val owner = LocalLifecycleOwner.current
        var tick by remember { mutableIntStateOf(0) }
        LaunchedEffect(owner) { owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { tick++ } }
        return remember(tick) { health(context) }
    }

    /** The Home card: only while Gmail is connected and Android holds Tally back, and at most once a day. */
    @Composable
    fun Card(connected: Boolean, modifier: Modifier = Modifier) {
        val context = LocalContext.current
        val h = rememberHealth()
        var hidden by remember { mutableStateOf(dismissedToday(context)) }
        if (!connected || !h.blocked || hidden) return
        androidx.compose.foundation.layout.Column(modifier) {
            TallyBanner(
                "Your phone may pause Tally's Gmail checks",
                (if (h.restricted) "Tally is restricted in the background. " else "Battery saving is on for Tally. ") +
                    "New payments then come in only when you open the app." + (h.lastCheckMillis?.let { " Last checked ${ago(it)}." } ?: ""),
                BannerKind.Warning, action = "Fix it", onAction = { fix(context) },
            )
            LinkText("Not now", { dismiss(context); hidden = true })
        }
    }

    fun ago(ms: Long, now: Long = System.currentTimeMillis()): String {
        val min = ((now - ms) / 60_000).coerceAtLeast(0)
        return when {
            min < 1 -> "just now"
            min < 60 -> "$min min ago"
            min < 24 * 60 -> "${min / 60} h ago"
            else -> "${min / (24 * 60)} days ago"
        }
    }
}
