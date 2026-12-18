package com.chanuka.tally.ui.sheets

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.chanuka.tally.data.AiState
import com.chanuka.tally.data.GmailState
import com.chanuka.tally.ui.LocalTally
import com.chanuka.tally.ui.components.BannerKind
import com.chanuka.tally.ui.components.PrimaryButton
import com.chanuka.tally.ui.components.SecondaryButton
import com.chanuka.tally.ui.components.TallyBanner
import com.chanuka.tally.ui.components.TallySheet
import kotlinx.coroutines.flow.MutableStateFlow
import java.time.LocalDate

/** Pick dates and Tally reads the payment emails from them, with DeepSeek when a key is set. */
@Composable
fun ScanSheet(onDismiss: () -> Unit) {
    val tally = LocalTally.current
    val repo = tally.repo
    val flow = remember(repo) { repo?.scan ?: MutableStateFlow(null) }
    val scan by flow.collectAsState()
    // A scan that stopped part-way opens with its own dates, so starting it again carries on.
    val pending = remember(repo) { repo?.pendingScan() }
    var from by remember { mutableStateOf(pending?.first ?: LocalDate.now().minusMonths(3).withDayOfMonth(1)) }
    var to by remember { mutableStateOf(pending?.second ?: LocalDate.now()) }
    val connected = tally.gmail !is GmailState.NotConnected
    val running = scan?.running == true

    TallySheet({ repo?.clearScan(); onDismiss() }) {
        SheetTitle(
            "Scan older emails",
            if (tally.ai is AiState.NoKey) "Tally reads payment emails between these dates. Add your DeepSeek key in Settings so it can also read shops it doesn't know."
            else "DeepSeek reads every payment email between these dates and sorts it. Emails already in Tally are skipped.",
        )
        if (!connected) {
            TallyBanner("Gmail isn't connected", "Connect Gmail on Home first.", BannerKind.Info)
            Spacer(Modifier.height(16.dp))
        }
        DateLine("From", from) { from = it }
        Spacer(Modifier.height(2.dp))
        DateLine("To", to) { to = it }
        if (to.isBefore(from)) {
            Spacer(Modifier.height(8.dp))
            Text("The end date is before the start date.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "Emails already in Tally are skipped, so a scan that stopped carries on where it was. Each email DeepSeek reads uses a little of your DeepSeek balance.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        scan?.let { s ->
            Spacer(Modifier.height(16.dp))
            if (s.running) {
                Text(
                    if (s.total == 0) "Looking for emails…" else "Reading ${s.done} of ${s.total} new emails…",
                    style = MaterialTheme.typography.titleSmall,
                )
                Spacer(Modifier.height(8.dp))
                if (s.total > 0) {
                    LinearProgressIndicator(
                        progress = { s.done.toFloat() / s.total },
                        modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(50)),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.outlineVariant,
                    )
                } else {
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(50)),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.outlineVariant,
                    )
                }
                Spacer(Modifier.height(6.dp))
                if (s.alreadyRead > 0) Text("${s.alreadyRead} emails were already in Tally and are skipped.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("You can close this; the scan keeps going.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else if (s.message != null) {
                TallyBanner(if (s.added > 0) "Scan finished" else "Scan done", s.message, if (s.added > 0) BannerKind.Success else BannerKind.Info)
            }
        }
        Spacer(Modifier.height(20.dp))
        if (running) {
            // Stop at any time: what was found stays, and Start scan carries on from there.
            SecondaryButton("Stop scan", { repo?.stopScan() }, Modifier.fillMaxWidth(), danger = true)
        } else {
            PrimaryButton(if (pending != null && pending == from to to) "Carry on scanning" else "Start scan", { repo?.scanRange(from, to) },
                Modifier.fillMaxWidth(), enabled = connected && !to.isBefore(from) && repo != null)
        }
        Spacer(Modifier.height(8.dp))
        SecondaryButton("Close", { repo?.clearScan(); onDismiss() }, Modifier.fillMaxWidth())
    }
}
