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
    val inbox = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        sheet = if (granted) "picker" else "inboxDenied"
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        denied = !granted
        if (granted && senders.isNotEmpty() && tally.ai !is AiState.NoKey) repo.selectImport(ImportMode.SMS)
    }
    if (sheet == "picker") {
        SenderPicker(senders, { sheet = "" }) { chosen ->
            config.update(mode, senders + chosen)
            sheet = ""
        }
        return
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
                Text("Choose one or more senders from your inbox or enter the exact sender ID or phone number. Use only trusted bank senders. Sender IDs can be spoofed.", color = c.soft)
                SecondaryButton("Choose from inbox", { sheet = "inbox" }, Modifier.fillMaxWidth().padding(vertical = 10.dp))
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
    if (sheet == "inbox") TallySheet({ sheet = "" }, "Choose from your inbox") {
        Text("Android requires permission to read SMS. For this list, Tally requests only sender addresses from received texts. It does not retrieve old message bodies or send this list to DeepSeek. Only senders you add are saved.", color = c.ink)
        Text("This does not import past payments. You can also type a sender without giving inbox access.", Modifier.padding(vertical = 12.dp), color = c.soft)
        PrimaryButton("Show senders", { sheet = ""; inbox.launch(Manifest.permission.READ_SMS) }, Modifier.fillMaxWidth())
        SecondaryButton("Cancel", { sheet = "" })
    }
    if (sheet == "inboxDenied") TallySheet({ sheet = "" }, "Inbox access unavailable") {
        Text("Enter your bank sender manually, or check the SMS permission under Android Settings → Apps → Tally.", color = c.ink)
        SecondaryButton("Enter manually", { sheet = "" })
    }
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

@Composable
private fun SenderPicker(approved: Set<String>, back: () -> Unit, add: (Set<String>) -> Unit) {
    androidx.activity.compose.BackHandler(onBack = back)
    val c = LocalTallyColors.current
    val resolver = androidx.compose.ui.platform.LocalContext.current.contentResolver
    var addresses by remember { mutableStateOf<List<String>?>(null) }
    var failed by remember { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var chosen by remember { mutableStateOf(emptySet<String>()) }
    LaunchedEffect(resolver) {
        try {
            addresses = com.chanuka.tally.data.inboxSenders(resolver)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            failed = true
        }
    }
    val visible = remember(addresses, query) {
        addresses.orEmpty().filter { it.contains(SmsPolicy.sender(query), ignoreCase = true) }
    }
    Column(Modifier.fillMaxSize().widthIn(max = Tally.MaxWidth).imePadding().padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ScreenTitle("Senders", eyebrow = "SMS inbox · recent first", leading = { CircleButton(Lucide.ArrowLeft, "Cancel", back) }) {}
        TallyField(query, { query = it }, "Search sender ID or number")
        Text("Select trusted bank senders. Only future SMS will be analysed in SMS mode.", color = c.soft)
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (visible.isEmpty()) item {
                Text(when {
                    failed -> "Could not open the inbox. Go back to enter a sender manually."
                    addresses == null -> "Loading sender names…"
                    addresses?.isEmpty() == true -> "No received SMS found. Go back to enter a sender."
                    else -> "No matching senders"
                }, color = c.soft)
            }
            items(visible, key = { it }) { id ->
                val existing = id in approved
                val toggle: () -> Unit = { if (!existing) chosen = if (id in chosen) chosen - id else chosen + id }
                TallyCard(padding = 8.dp, onClick = toggle) {
                    androidx.compose.foundation.layout.Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(existing || id in chosen, { toggle() }, enabled = !existing)
                        Text(id, Modifier.weight(1f), color = c.ink)
                        if (existing) Text("Approved", color = c.soft)
                    }
                }
            }
        }
        PrimaryButton(if (chosen.isEmpty()) "Select senders" else "Add selected (${chosen.size})",
            { add(chosen) }, Modifier.fillMaxWidth().navigationBarsPadding(), enabled = chosen.isNotEmpty())
    }
}
