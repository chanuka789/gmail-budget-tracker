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
        if (!repo.isConnected()) return Result.success()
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
        fun schedule(context: Context) {
            val req = PeriodicWorkRequestBuilder<MailWorker>(15, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork("tally-mail", ExistingPeriodicWorkPolicy.KEEP, req)
        }
    }
}
