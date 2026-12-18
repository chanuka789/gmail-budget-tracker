package com.chanuka.tally.ui.sheets

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chanuka.tally.data.backup.BackupFile
import com.chanuka.tally.data.backup.BackupPreview
import com.chanuka.tally.data.backup.DriveBackup
import com.chanuka.tally.data.secure.SecretBox
import com.chanuka.tally.ui.LocalSnackbar
import com.chanuka.tally.ui.LocalTally
import com.chanuka.tally.ui.components.BannerKind
import com.chanuka.tally.ui.components.LinkText
import com.chanuka.tally.ui.components.ListCard
import com.chanuka.tally.ui.components.PrimaryButton
import com.chanuka.tally.ui.components.SecondaryButton
import com.chanuka.tally.ui.components.SectionHeader
import com.chanuka.tally.ui.components.TallyBanner
import com.chanuka.tally.ui.components.TallySheet
import com.chanuka.tally.ui.components.ThinDivider
import com.chanuka.tally.ui.theme.LocalTallyColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val whenFmt = DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm")
private fun shownTime(ms: Long) = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).format(whenFmt)
private fun shownSize(bytes: Long) = if (bytes < 1024 * 1024) "${(bytes + 1023) / 1024} KB" else "%.1f MB".format(bytes / 1048576.0)

/**
 * Backup and restore in one place, in three parts: your last backup and Back up now, the daily backup and your phrase,
 * and Restore, which lists your backups and shows what one holds before anything on this phone changes.
 */
@Composable
fun BackupSheet(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val tally = LocalTally.current
    val c = LocalTallyColors.current
    val scope = rememberCoroutineScope()
    val snackbar = LocalSnackbar.current
    val box = remember { SecretBox(context) }
    var hasPhrase by remember { mutableStateOf(box.has(SecretBox.BACKUP_PHRASE)) }
    var changingPhrase by remember { mutableStateOf(!hasPhrase) }
    var phrase by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf<String?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    var last by remember { mutableStateOf(DriveBackup.lastBackupMillis(context)) }
    val size = DriveBackup.lastBackupSize(context)
    var files by remember { mutableStateOf<List<BackupFile>?>(null) }
    var listProblem by remember { mutableStateOf<String?>(null) }
    var picked by remember { mutableStateOf<BackupFile?>(null) }
    var restorePhrase by remember { mutableStateOf("") }
    var preview by remember { mutableStateOf<BackupPreview?>(null) }
    var restoreProblem by remember { mutableStateOf<String?>(null) }

    TallySheet(onDismiss, title = "Backup and restore",
        subtitle = "An encrypted copy of everything in Tally, in a hidden folder of your Google Drive that only Tally can open. The newest 10 are kept.") {
        // 1. Your last backup
        TallyBanner(
            if (last != null) "Last backup" else "No backup yet",
            last?.let { shownTime(it) + (size?.let { s -> " · ${shownSize(s)}" } ?: "") } ?: "Set a phrase, then back up now.",
            if (last != null) BannerKind.Success else BannerKind.Info,
        )
        Spacer(Modifier.height(12.dp))
        PrimaryButton(if (busy == "Backing up…") "Backing up…" else "Back up now", {
            if (changingPhrase) {
                if (phrase.length < 8) { problem = "Use at least 8 characters"; return@PrimaryButton }
                box.put(SecretBox.BACKUP_PHRASE, phrase); hasPhrase = true; changingPhrase = false; phrase = ""
            }
            busy = "Backing up…"; problem = null
            scope.launch {
                val err = DriveBackup.backupNow(context)
                busy = null
                if (err == null) {
                    last = DriveBackup.lastBackupMillis(context); files = null
                    tally.repo?.prefsStore?.update { it.copy(backup = true) }
                    snackbar.showSnackbar("Backed up to Google Drive")
                } else problem = err
            }
        }, Modifier.fillMaxWidth(), enabled = busy == null && (hasPhrase || phrase.length >= 8))
        problem?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 6.dp)) }

        // 2. Daily backup and phrase
        Spacer(Modifier.height(18.dp))
        SectionHeader("Every day")
        SwitchLine("Back up every day", "On Wi-Fi. On mobile data too if 3 days pass without one.", tally.prefs.backup) { on ->
            scope.launch { tally.repo?.prefsStore?.update { it.copy(backup = on) } }
        }
        if (changingPhrase) {
            TallyField(phrase, { phrase = it; problem = null }, if (hasPhrase) "New backup phrase" else "Backup phrase", secret = true, hint = "At least 8 characters")
            Text(
                "Write it down. You need it to restore, and nobody can recover it for you. Backups made with an older phrase still need that phrase.",
                style = MaterialTheme.typography.bodySmall, color = c.soft, modifier = Modifier.padding(top = 4.dp),
            )
        } else Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Your backup phrase is set", style = MaterialTheme.typography.bodyLarge, color = c.ink, modifier = Modifier.weight(1f))
            LinkText("Change", { changingPhrase = true })
        }
        Text("Your DeepSeek key and Gmail sign-in are never backed up.", style = MaterialTheme.typography.bodySmall, color = c.soft, modifier = Modifier.padding(top = 6.dp))

        // 3. Restore
        Spacer(Modifier.height(18.dp))
        SectionHeader("Restore", trailing = files?.size?.let { "$it" })
        val list = files
        if (list == null) {
            SecondaryButton(if (busy == "Looking…") "Looking…" else "Show my backups", {
                busy = "Looking…"; listProblem = null
                scope.launch {
                    DriveBackup.backups(context).onSuccess { files = it }.onFailure { listProblem = it.message }
                    busy = null
                }
            }, Modifier.fillMaxWidth(), enabled = busy == null)
            listProblem?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 6.dp)) }
        } else if (list.isEmpty()) {
            Text("No backups in your Google Drive yet.", style = MaterialTheme.typography.bodyMedium, color = c.soft)
        } else ListCard {
            list.forEachIndexed { i, f ->
                if (i > 0) ThinDivider()
                Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(if (f.madeAtMillis > 0) shownTime(f.madeAtMillis) else f.name, style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp), color = c.ink)
                        Text((if (i == 0) "Newest · " else "") + shownSize(f.sizeBytes), style = MaterialTheme.typography.bodyMedium, color = c.soft)
                    }
                    LinkText("Restore", { picked = f; restorePhrase = box.get(SecretBox.BACKUP_PHRASE).orEmpty(); preview = null; restoreProblem = null })
                }
            }
        }
    }

    // Restore: the phrase, then what the backup holds, then your yes.
    picked?.let { f ->
        TallySheet({ picked = null }, title = "Restore this backup?", subtitle = "Made ${if (f.madeAtMillis > 0) shownTime(f.madeAtMillis) else f.name}. Nothing on this phone changes until you confirm.") {
            val p = preview
            if (p == null) {
                TallyField(restorePhrase, { restorePhrase = it; restoreProblem = null }, "Backup phrase for this backup", secret = true, error = restoreProblem)
                Text("Forgot it? A backup can't be opened without its phrase. Set a new phrase and back up now; new backups use it.",
                    style = MaterialTheme.typography.bodySmall, color = c.soft, modifier = Modifier.padding(top = 4.dp))
                Spacer(Modifier.height(16.dp))
                PrimaryButton(if (busy == "Opening…") "Opening…" else "Open it", {
                    busy = "Opening…"
                    scope.launch {
                        DriveBackup.peek(context, f, restorePhrase).onSuccess { preview = it }.onFailure { restoreProblem = it.message }
                        busy = null
                    }
                }, Modifier.fillMaxWidth(), enabled = busy == null && restorePhrase.isNotEmpty())
            } else {
                ListCard {
                    listOf(
                        "Payments" to p.payments, "Accounts" to p.accounts, "Subscriptions" to p.subscriptions,
                        "Budgets" to p.budgets, "Your own categories" to p.categories,
                    ).forEachIndexed { i, (k, v) ->
                        if (i > 0) ThinDivider()
                        Row(Modifier.fillMaxWidth().padding(vertical = 9.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(k, style = MaterialTheme.typography.bodyLarge, color = c.ink)
                            Text("$v", style = MaterialTheme.typography.titleSmall, color = c.ink)
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text("Your rules, notes, splits, what Tally learned, company details and settings come back too. Everything in Tally on this phone now is replaced.",
                    style = MaterialTheme.typography.bodySmall, color = c.soft)
                restoreProblem?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 6.dp)) }
                Spacer(Modifier.height(16.dp))
                PrimaryButton(if (busy == "Restoring…") "Restoring…" else "Replace with this backup", {
                    busy = "Restoring…"
                    scope.launch {
                        val err = DriveBackup.restore(context, f, restorePhrase)
                        busy = null
                        if (err == null) {
                            snackbar.showSnackbar("Backup restored. Tally is opening it…")
                            delay(900)
                            // Starts Tally again so every screen reads the restored data and settings.
                            context.packageManager.getLaunchIntentForPackage(context.packageName)?.let { i ->
                                context.startActivity(Intent.makeRestartActivityTask(i.component))
                                Runtime.getRuntime().exit(0)
                            }
                        } else restoreProblem = err
                    }
                }, Modifier.fillMaxWidth(), enabled = busy == null)
            }
        }
    }
}
