package com.chanuka.tally.ui.settings

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.chanuka.tally.data.AiState
import com.chanuka.tally.domain.*
import com.chanuka.tally.ui.LocalTally
import com.chanuka.tally.ui.components.*
import com.chanuka.tally.ui.sheets.*
import com.chanuka.tally.ui.theme.LocalTallyColors
import com.chanuka.tally.ui.theme.Lucide
import com.chanuka.tally.work.ImportMode

@Composable
fun ImportScreen(back: () -> Unit, history: () -> Unit) {
    val tally = LocalTally.current
    val repo = tally.repo ?: return
    val config = repo.imports
    val mode by config.mode.collectAsState()
    val senders by config.senders.collectAsState()
    val status by config.status.collectAsState()
    val c = LocalTallyColors.current
    var sender by rememberSaveable { mutableStateOf("") }
    var sheet by rememberSaveable { mutableStateOf("") }
    var denied by rememberSaveable { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        denied = !granted
        if (granted && senders.isNotEmpty() && tally.ai !is AiState.NoKey) repo.selectImport(ImportMode.SMS)
    }
    LazyColumn(Modifier.fillMaxSize().widthIn(max = Tally.MaxWidth).imePadding(), contentPadding = ScreenPaddingValues,
        verticalArrangement = Arrangement.spacedBy(Tally.Gap)) {
        item { ScreenTitle("Sources", eyebrow = "Automatic transactions", leading = { CircleButton(Lucide.ArrowLeft, "Back", back) }) {} }
        item {
            TallyCard {
                Text("Choose one source", style = MaterialTheme.typography.titleLarge, color = c.ink)
                Text("Switching pauses the previous source. Saved transactions stay in Tally.", color = c.soft)
                ImportMode.entries.forEach { option ->
                    val label = when (option) {
                        ImportMode.Email -> "Email · Gmail"
                        ImportMode.SMS -> "SMS · selected senders"
                        ImportMode.Off -> "Off · manual entry only"
                    }
                    val select = {
                        if (option == ImportMode.SMS) sheet = "consent" else repo.selectImport(option)
                    }
                    androidx.compose.foundation.layout.Row(Modifier.fillMaxWidth().pressable(onClick = select),
                        verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(mode == option, onClick = select)
                        Text(label, color = c.ink)
                    }
                }
                if (mode == ImportMode.Email && !repo.isConnected()) SecondaryButton("Connect Gmail", tally.connectGmail)
                if (mode == ImportMode.SMS && config.permitted()) Text(status ?: "Listening for new bank messages", color = c.accent)
                if (denied || mode == ImportMode.SMS && !config.permitted())
                    Text("SMS permission unavailable. Check Android Settings → Apps → Tally → Permissions. Some installers restrict SMS access.", color = c.accent)
            }
        }
        item {
            TallyCard {
                Text("Approved SMS senders", style = MaterialTheme.typography.titleLarge, color = c.ink)
                Text("Enter the exact sender ID or phone number shown in Messages, including the country code. Use only trusted bank senders. Sender IDs can be spoofed.", color = c.soft)
                senders.sorted().forEach { id ->
                    androidx.compose.foundation.layout.Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(id, Modifier.weight(1f), color = c.ink)
                        TextButton(onClick = { config.update(mode, senders - id) }) { Text("Remove", color = c.accent) }
                    }
                }
                TallyField(sender, { sender = it.take(32) }, "Bank sender ID or number", hint = "CBQ")
                val id = SmsPolicy.sender(sender)
                SecondaryButton("Add sender", { config.update(mode, senders + id); sender = "" },
                    Modifier.fillMaxWidth(), enabled = id.any { it.isLetterOrDigit() } && id !in senders)
                Text("Removing a sender cancels pending analyses. Removing the last sender switches SMS off.", style = MaterialTheme.typography.bodySmall, color = c.soft)
            }
        }
        item {
            TallyCard {
                Text("DeepSeek analysis", style = MaterialTheme.typography.titleLarge, color = c.ink)
                Text("New messages only. Analysis needs internet and may use paid API credits. Tally skips unverified amounts.", color = c.soft)
                SecondaryButton(if (tally.ai is AiState.NoKey) "Add DeepSeek key" else "Manage DeepSeek key", { sheet = "key" })
                PrimaryButton("Messages used", history, Modifier.fillMaxWidth())
            }
        }
    }
    if (sheet == "key") DeepSeekKeySheet { sheet = "" }
    if (sheet == "consent") TallySheet({ sheet = "" }, "Allow SMS analysis?") {
        Text("Android delivers incoming SMS events to Tally even when closed. Tally checks the sender first and ignores all other senders. It does not scan your inbox.", color = c.ink)
        Text("For approved senders, Tally filters common verification codes and masks long numbers. Filtering can miss sensitive details. DeepSeek receives the remaining financial text, including amounts and merchants. Accepted messages are saved with transactions and included in your backups.", Modifier.padding(vertical = 14.dp), color = c.soft)
        when {
            senders.isEmpty() -> SecondaryButton("Add a sender first", { sheet = "" })
            tally.ai is AiState.NoKey -> SecondaryButton("Set up DeepSeek first", { sheet = "key" })
            else -> PrimaryButton("Allow and switch to SMS", {
                sheet = ""
                denied = false
                if (config.permitted()) repo.selectImport(ImportMode.SMS) else permission.launch(Manifest.permission.RECEIVE_SMS)
            }, Modifier.fillMaxWidth())
        }
        SecondaryButton("Cancel", { sheet = "" })
    }
}

@Composable
fun MessagesScreen(back: () -> Unit) {
    val tally = LocalTally.current
    val c = LocalTallyColors.current
    var query by rememberSaveable { mutableStateOf("") }
    var selected by remember { mutableStateOf<Purchase?>(null) }
    val rows = remember(tally.allPurchases, tally.book, query) {
        tally.allPurchases.filter { p -> p.book == tally.book && (p.smsEvidence != null || Source.Email in p.sources) &&
            listOf(p.merchant, p.sender, p.summary, p.smsEvidence.orEmpty()).any { it.contains(query.trim(), true) } }
            .sortedWith(compareByDescending<Purchase> { it.date }.thenByDescending { it.time })
    }
    LazyColumn(Modifier.fillMaxSize().widthIn(max = Tally.MaxWidth), contentPadding = ScreenPaddingValues,
        verticalArrangement = Arrangement.spacedBy(Tally.Gap)) {
        item { ScreenTitle("Messages used", eyebrow = tally.book.name, leading = { CircleButton(Lucide.ArrowLeft, "Back", back) }) {} }
        item { TallyField(query, { query = it }, "Search sender, merchant or message") }
        if (rows.isEmpty()) item { TallyCard { Text("No matching transactions. Messages appear here when a payment is saved.", color = c.soft) } }
        items(rows, key = { it.id }) { p ->
            TallyCard(onClick = { selected = p }) {
                Text(p.sources.joinToString(" + ") { it.label } + " · " + p.date, color = c.accent)
                Text(p.merchant + " · " + formatQar(p.amount), style = MaterialTheme.typography.titleMedium, color = c.ink)
                if (Source.Email in p.sources) Text(p.sender + " · " + p.summary, color = c.soft)
                p.smsEvidence?.let { Text(it, Modifier.padding(top = 6.dp), color = c.ink) }
            }
        }
    }
    selected?.let { com.chanuka.tally.ui.transactions.PaymentDetailsSheet(it) { selected = null } }
}
