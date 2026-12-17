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
import java.time.LocalDate
import java.util.concurrent.TimeUnit

/**
 * The daily check: reads new receipts, updates rates, joins duplicates, then sends
 * budget, renewal and deposit reminders, makes the backup and refreshes the widgets.
 * Runs about twice a day, only with internet. Opening the app also checks right away.
 */
class DailyWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val repo = TallyRepository.get(applicationContext)
        val prefs = repo.prefs.value
        if (repo.isConnected()) {
            repo.sync()
            when (val g = repo.gmail.value) {
                is GmailState.Connected -> if (g.lastAdded > 0) Notifier.show(
                    applicationContext, Notifier.Kind.Purchase, 1,
                    "${g.lastAdded} new ${if (g.lastAdded == 1) "purchase" else "purchases"}",
                    "Tally found them in your Gmail receipts.", prefs,
                )
                is GmailState.NeedsSignIn -> Notifier.show(
                    applicationContext, Notifier.Kind.Problem, 2,
                    "Sign in to Gmail again", "Tally can't read new receipts until you do. Open Tally to fix it.", prefs,
                )
                else -> Unit
            }
        } else {
            repo.refreshRatesIfOld()
            repo.afterNewPurchases()
        }
        repo.newAlerts().forEach { a ->
            val kind = when (a.kind) { "Budget" -> Notifier.Kind.Budget; "Renewal" -> Notifier.Kind.Renewal; else -> Notifier.Kind.Deposit }
            Notifier.show(applicationContext, kind, a.key.hashCode(), a.title, a.text, prefs)
        }
        if (LocalDate.now().dayOfMonth <= 3 && prefs.monthlySummary) {
            repo.summaryText(java.time.YearMonth.now().minusMonths(1))?.let { text ->
                val key = "summary:${java.time.YearMonth.now().minusMonths(1)}"
                if (repo.markOnce(key)) Notifier.show(applicationContext, Notifier.Kind.Summary, 3, "Last month in a few words", text, prefs)
            }
        }
        runCatching { repo.afterDailyCheck(applicationContext) }
        return Result.success()
    }

    companion object {
        fun schedule(context: Context) {
            val req = PeriodicWorkRequestBuilder<DailyWorker>(12, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork("tally-daily", ExistingPeriodicWorkPolicy.KEEP, req)
        }
    }
}
