package com.chanuka.tally.work

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.chanuka.tally.MainActivity
import com.chanuka.tally.R
import com.chanuka.tally.data.Prefs
import java.time.LocalTime

/** Every notification Tally sends: same small icon, terracotta accent from the design, short title, one plain line. */
object Notifier {
    enum class Kind(val channel: String, val label: String, val important: Boolean) {
        Purchase("purchases", "New purchases", false),
        Budget("budgets", "Budget alerts", true),
        Renewal("renewals", "Subscription renewals", true),
        Deposit("deposits", "Deposit maturity", true),
        Summary("summary", "Monthly summary", false),
        Problem("problems", "Needs your attention", true),
        Bill("bills", "Bills due", true),
        Week("week", "Weekly summary", false),
    }

    private const val CRAIL = 0xFFC05F3B.toInt()

    fun createChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(NotificationManager::class.java)
        Kind.entries.forEach { k ->
            nm.createNotificationChannel(
                NotificationChannel(k.channel, k.label, if (k.important) NotificationManager.IMPORTANCE_DEFAULT else NotificationManager.IMPORTANCE_LOW),
            )
        }
    }

    fun allowed(kind: Kind, p: Prefs): Boolean = when (kind) {
        Kind.Purchase -> p.notifyPurchases
        Kind.Budget -> p.notifyBudgets
        Kind.Renewal -> p.notifyRenewals
        Kind.Deposit -> p.notifyDeposits
        Kind.Summary -> p.notifySummary
        Kind.Problem -> true
        Kind.Bill -> p.notifyRenewals
        Kind.Week -> p.notifySummary
    }

    /** True between the quiet hours set in Settings (10 PM to 7 AM by default). */
    fun isQuiet(p: Prefs, now: LocalTime = LocalTime.now()): Boolean {
        val h = now.hour
        return if (p.quietFrom > p.quietTo) h >= p.quietFrom || h < p.quietTo else h in p.quietFrom until p.quietTo
    }

    fun show(context: Context, kind: Kind, id: Int, title: String, text: String, prefs: Prefs) {
        if (!allowed(kind, prefs)) return
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        createChannels(context)
        val open = PendingIntent.getActivity(
            context, kind.ordinal,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                .apply { if (kind == Kind.Week) putExtra(MainActivity.OPEN, "chat") },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(context, kind.channel)
            .setSmallIcon(R.drawable.ic_stat_tally)
            .setColor(CRAIL)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setAutoCancel(true)
            .setSilent(isQuiet(prefs) || !kind.important)
            .setGroup(kind.channel)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(kind.ordinal * 100_000 + (id and 0xFFFF), n) }
    }
}
