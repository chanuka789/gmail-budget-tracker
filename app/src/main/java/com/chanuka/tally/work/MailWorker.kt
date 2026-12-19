package com.chanuka.tally.work

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.chanuka.tally.data.GmailState
import com.chanuka.tally.data.TallyRepository
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.TimeUnit

/**
 * Reads new emails in your Gmail inbox about every 15 minutes (the shortest wait Android allows),
 * only with internet. It also carries on a scan of older emails that stopped. Nothing old is read
 * unless you started a scan yourself.
 */
class MailWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val repo = TallyRepository.get(applicationContext)
        weekly(repo)
        dueBills(repo)
        if (!repo.imports.email || !repo.isConnected()) return Result.success()
        repo.sync()
        when (val g = repo.gmail.value) {
            is GmailState.Connected -> if (g.lastAdded > 0) Notifier.show(
                applicationContext, Notifier.Kind.Purchase, 1,
                "${g.lastAdded} new ${if (g.lastAdded == 1) "purchase" else "purchases"}",
                "Tally found them in your Gmail receipts.", repo.prefs.value,
            )
            is GmailState.NeedsSignIn -> Notifier.show(
                applicationContext, Notifier.Kind.Problem, 2,
                "Sign in to Gmail again", "Tally can't read new receipts until you do. Open Tally to fix it.", repo.prefs.value,
            )
            else -> Unit
        }
        // A scan that stopped part-way goes on; what it finds is saved as it goes, so a stop loses nothing.
        if (repo.resumeScan()) withTimeoutOrNull(8 * 60_000L) { repo.awaitScan() }
        return Result.success()
    }

    /** On Sunday evening, the week's summary: saved for the chat, and a notification that opens it. */
    private suspend fun weekly(repo: TallyRepository) {
        val now = java.time.LocalDateTime.now()
        if (now.dayOfWeek != java.time.DayOfWeek.SUNDAY || now.hour < 18) return
        if (!repo.markOnce("week:${now.toLocalDate()}")) return
        val text = runCatching { repo.writeWeekSummary(now.toLocalDate()) }.getOrNull() ?: return
        Notifier.show(applicationContext, Notifier.Kind.Week, 4, "Your week in money", text.lines().drop(1).joinToString(" ").replace("**", "").replace("- ", ""), repo.prefs.value)
    }

    /** Bills coming up are checked here too, so a reminder never waits for the twice-a-day check. */
    private suspend fun dueBills(repo: TallyRepository) {
        repo.newAlerts(onlyKind = "Bill").forEach { a ->
            Notifier.show(applicationContext, Notifier.Kind.Bill, a.key.hashCode(), a.title, a.text, repo.prefs.value)
        }
    }

    companion object {
        /** How often you chose to check Gmail, in minutes. 15 is the shortest Android allows for background work. */
        val CHOICES = listOf(15, 30, 60, 180, 360)

        fun minutes(context: Context): Int =
            context.getSharedPreferences("tally_prefs", Context.MODE_PRIVATE).getInt("check_minutes", 15).takeIf { it in CHOICES } ?: 15

        fun label(m: Int) = when {
            m < 60 -> "$m minutes"
            m == 60 -> "1 hour"
            else -> "${m / 60} hours"
        }

        fun schedule(context: Context, changed: Boolean = false) {
            val req = PeriodicWorkRequestBuilder<MailWorker>(minutes(context).toLong(), TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                "tally-mail", if (changed) ExistingPeriodicWorkPolicy.UPDATE else ExistingPeriodicWorkPolicy.KEEP, req,
            )
        }

        /** Saves a new interval and puts the background check on it straight away. */
        fun setMinutes(context: Context, m: Int) {
            context.getSharedPreferences("tally_prefs", Context.MODE_PRIVATE).edit().putInt("check_minutes", m).apply()
            schedule(context, changed = true)
        }
    }
}
