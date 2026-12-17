package com.chanuka.tally.ui.sheets

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.chanuka.tally.data.backup.DriveBackup
import com.chanuka.tally.data.secure.SecretBox
import com.chanuka.tally.ui.LocalSnackbar
import com.chanuka.tally.ui.LocalTally
import com.chanuka.tally.ui.components.BannerKind
import com.chanuka.tally.ui.components.PrimaryButton
import com.chanuka.tally.ui.components.SecondaryButton
import com.chanuka.tally.ui.components.TallyBanner
import com.chanuka.tally.ui.components.TallyDialog
import com.chanuka.tally.ui.components.TallySheet
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Daily encrypted backup to your own Google Drive, and restoring it on a new phone. */
@Composable
fun BackupSheet(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val tally = LocalTally.current
    val scope = rememberCoroutineScope()
    val snackbar = LocalSnackbar.current
    val box = remember { SecretBox(context) }
    var phrase by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf<String?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    var confirmRestore by remember { mutableStateOf(false) }
    val hasPhrase = box.has(SecretBox.BACKUP_PHRASE)
    val last = DriveBackup.lastBackupMillis(context)

    TallySheet(onDismiss) {
        SheetTitle("Google Drive backup", "Once a day Tally saves an encrypted copy in a hidden folder of your Google Drive that only Tally can see. The last 7 are kept.")
        TallyBanner(
            if (last != null) "Last backup" else "No backup yet",
            last?.let { Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm")) }
                ?: "Set a phrase, then back up now.",
            if (last != null) BannerKind.Success else BannerKind.Info,
        )
        Spacer(Modifier.height(16.dp))
        TallyField(phrase, { phrase = it; problem = null }, if (hasPhrase) "New backup phrase (optional)" else "Backup phrase",
            secret = true, hint = "At least 8 characters", error = problem)
        Spacer(Modifier.height(6.dp))
        Text(
            "Write this phrase down. You need it to restore on a new phone, and nobody can recover it for you. Your DeepSeek key is never backed up.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(20.dp))
        PrimaryButton(busy ?: "Back up now", {
            if (phrase.isNotEmpty() && phrase.length < 8) { problem = "Use at least 8 characters"; return@PrimaryButton }
            if (phrase.isNotEmpty()) box.put(SecretBox.BACKUP_PHRASE, phrase)
            busy = "Backing up…"
            scope.launch {
                val err = DriveBackup.backupNow(context)
                busy = null
                if (err == null) {
                    tally.repo?.prefsStore?.update { it.copy(backup = true) }
                    snackbar.showSnackbar("Backed up to Google Drive")
                    onDismiss()
                } else problem = err
            }
        }, Modifier.fillMaxWidth(), enabled = busy == null && (hasPhrase || phrase.length >= 8))
        Spacer(Modifier.height(8.dp))
        SecondaryButton("Restore the latest backup", {
            if (phrase.length < 8) problem = "Type the backup phrase you used" else confirmRestore = true
        }, Modifier.fillMaxWidth())
    }
    if (confirmRestore) {
        TallyDialog(
            title = "Replace what's on this phone?",
            text = "Everything in Tally on this phone is replaced by your latest backup. This can't be undone.",
            confirmText = "Restore",
            destructive = true,
            onDismiss = { confirmRestore = false },
            onConfirm = {
                confirmRestore = false
                busy = "Restoring…"
                scope.launch {
                    val err = DriveBackup.restoreLatest(context, phrase)
                    busy = null
                    if (err == null) { snackbar.showSnackbar("Backup restored"); onDismiss() } else problem = err
                }
            },
        )
    }
}
