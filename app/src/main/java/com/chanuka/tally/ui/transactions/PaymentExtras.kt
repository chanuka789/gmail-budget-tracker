package com.chanuka.tally.ui.transactions

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chanuka.tally.domain.Account
import com.chanuka.tally.domain.AccountKind
import com.chanuka.tally.domain.Money
import com.chanuka.tally.domain.NO_ACCOUNT
import com.chanuka.tally.domain.Purchase
import com.chanuka.tally.domain.Source
import com.chanuka.tally.ui.LocalSnackbar
import com.chanuka.tally.ui.LocalTally
import com.chanuka.tally.ui.components.*
import com.chanuka.tally.ui.theme.LocalTallyColors
import com.chanuka.tally.ui.theme.Lucide
import kotlinx.coroutines.launch

/** "Paid from": the account this payment comes off, and how Tally chose it. Tap to choose another. */
@Composable
internal fun PaidFromCard(p: Purchase, onPick: () -> Unit) {
    val c = LocalTallyColors.current
    val tally = LocalTally.current
    val acc = Money.accountOf(p, tally.allAccounts)
    val how = when {
        p.accountId == NO_ACCOUNT -> "You said it isn't from any account"
        p.accountId != null && acc != null -> "Chosen by you"
        acc != null && p.cardLast4 != null && acc.cardLast4 == p.cardLast4 -> "From the card's last 4 digits"
        acc != null -> "Your main ${if (acc.zone == "LKR") "LKR" else "QAR and USD"} account"
        else -> "Not on any account yet. Tap to choose."
    }
    TallyCard(padding = 16.dp, onClick = onPick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Lucide.Landmark, null, tint = if (acc == null) c.accent else c.ink, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text("Paid from ${acc?.name ?: "no account"}", style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp), color = c.ink)
                Text(how, style = MaterialTheme.typography.bodyMedium, color = if (acc == null && p.accountId != NO_ACCOUNT) c.accent else c.soft)
            }
            Icon(Lucide.ChevronRight, null, tint = c.soft, modifier = Modifier.size(18.dp))
        }
    }
}

/** Choose the account a payment came off: any of yours, "Let Tally choose", or "Not from any account". */
@Composable
internal fun AccountPickerSheet(p: Purchase, onDone: () -> Unit) {
    val c = LocalTallyColors.current
    val tally = LocalTally.current
    val scope = rememberCoroutineScope()
    val snackbar = LocalSnackbar.current
    val accounts = tally.allAccounts.sortedWith(compareBy({ it.company != p.company }, { it.kind == AccountKind.Cash }, { it.name }))
    val now = Money.accountOf(p, tally.allAccounts)
    fun pick(id: Long?, label: String) {
        scope.launch { tally.repo?.setAccount(p, id); snackbar.showSnackbar(label) }
        onDone()
    }
    TallySheet(onDone, title = "Which account paid?", subtitle = "${p.merchant}, ${shown(p.amount)}. Its amount comes off the account you choose.") {
        if (accounts.isEmpty()) {
            Text("Add your bank accounts in Accounts first.", style = MaterialTheme.typography.bodyLarge, color = c.soft)
        }
        ListCard {
            accounts.forEachIndexed { i, a ->
                if (i > 0) ThinDivider()
                ListRow(
                    title = a.name,
                    subtitle = listOfNotNull(a.currency, a.cardLast4?.let { "•••• $it" }, "Main".takeIf { a.primary }, "Company".takeIf { a.company }).joinToString(" · "),
                    trailing = { if (now?.id == a.id) Icon(Lucide.Check, "Chosen", tint = c.accent, modifier = Modifier.size(20.dp)) },
                    onClick = { pick(a.id, "Now paid from ${a.name}") },
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        if (p.accountId != null) SecondaryButton("Let Tally choose", { pick(null, "Tally chooses the account again") }, Modifier.fillMaxWidth())
        Spacer(Modifier.height(8.dp))
        SecondaryButton("Not from any account", { pick(NO_ACCOUNT, "Left off your account balances") }, Modifier.fillMaxWidth())
    }
}

/** The email the payment came from: who sent it, when, and its words, with a way to open it in the Gmail app. */
@Composable
internal fun EmailSheet(p: Purchase, onDone: () -> Unit) {
    val c = LocalTallyColors.current
    val tally = LocalTally.current
    val context = LocalContext.current
    val snackbar = LocalSnackbar.current
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf<Pair<com.chanuka.tally.domain.parse.EmailIn, String?>?>(null) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(p.id) {
        val got = tally.repo?.sourceEmail(p)
        if (got == null) failed = true else state = got
    }
    TallySheet(onDone, title = "The email", subtitle = "${p.sender} · ${p.date.format(fullDate)} ${p.time}") {
        val mail = state
        when {
            mail != null -> {
                Text(mail.first.subject, style = MaterialTheme.typography.titleMedium, color = c.ink)
                Spacer(Modifier.height(4.dp))
                Text(mail.first.from, style = MaterialTheme.typography.bodyMedium, color = c.soft)
                Spacer(Modifier.height(12.dp))
                TallyCard(padding = 16.dp) {
                    Box(Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState())) {
                        Text(
                            mail.first.text.lines().map { it.trim() }.filter { it.isNotBlank() }.joinToString("\n").take(6000),
                            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp, lineHeight = 20.sp), color = c.ink,
                        )
                    }
                }
            }
            failed -> Text(
                "Tally couldn't read the email from Gmail just now. Check your connection, or open it in the Gmail app.",
                style = MaterialTheme.typography.bodyLarge, color = c.soft,
            )
            else -> Row(Modifier.fillMaxWidth().padding(vertical = 24.dp), horizontalArrangement = Arrangement.Center) {
                CircularProgressIndicator(color = c.accent, strokeWidth = 2.5.dp, modifier = Modifier.size(28.dp))
            }
        }
        Spacer(Modifier.height(14.dp))
        PrimaryButton("Open in the Gmail app", {
            when (openInGmail(context, p.gmailId.orEmpty().substringBefore(":"), state?.second, state?.first?.subject ?: p.summary)) {
                GmailOpen.Email -> Unit
                GmailOpen.AppOnly -> scope.launch { snackbar.showSnackbar("Gmail opened. The subject is copied: paste it in Gmail's search to find the email.") }
                GmailOpen.NoApp -> scope.launch { snackbar.showSnackbar("The Gmail app isn't on this phone") }
            }
        }, Modifier.fillMaxWidth(), icon = Lucide.Mail)
    }
}

enum class GmailOpen { Email, AppOnly, NoApp }

/**
 * Opens one email in the Gmail app (never the browser). Gmail has no official link to a single email, so Tally asks the
 * Gmail app to open the email's own Gmail link under your account; if the app won't take it, it opens the Gmail app and
 * copies the subject, so a paste in Gmail's search finds it.
 */
fun openInGmail(context: android.content.Context, messageId: String, account: String?, subject: String): GmailOpen {
    val gmail = "com.google.android.gm"
    val who = account?.let { Uri.encode(it) } ?: "0"
    val link = Intent(Intent.ACTION_VIEW, Uri.parse("https://mail.google.com/mail/u/$who/#all/$messageId")).setPackage(gmail)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    if (messageId.isNotBlank() && link.resolveActivity(context.packageManager) != null &&
        runCatching { context.startActivity(link) }.isSuccess
    ) return GmailOpen.Email
    val app = context.packageManager.getLaunchIntentForPackage(gmail) ?: return GmailOpen.NoApp
    val clip = context.getSystemService(android.content.ClipboardManager::class.java)
    runCatching { clip?.setPrimaryClip(android.content.ClipData.newPlainText("Email subject", subject)) }
    return if (runCatching { context.startActivity(app.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess) GmailOpen.AppOnly else GmailOpen.NoApp
}

/** Makes the payment a subscription: monthly, yearly or weekly, renewing from its date. */
@Composable
internal fun MakeSubscriptionSheet(p: Purchase, onDone: () -> Unit) {
    val tally = LocalTally.current
    val scope = rememberCoroutineScope()
    val snackbar = LocalSnackbar.current
    val cycles = listOf("Monthly", "Yearly", "Weekly")
    var cycle by remember { mutableIntStateOf(0) }
    TallySheet(onDone, title = "Make it a subscription?", subtitle = "${p.merchant}, ${shown(p.amount)}. It moves to Subscriptions, with its renewal date, and later payments from ${p.merchant} count as this subscription.") {
        FieldLabel("How often it renews")
        Segmented(cycles, cycle, { cycle = it }, Modifier.fillMaxWidth())
        Spacer(Modifier.height(18.dp))
        PrimaryButton("Add to Subscriptions", {
            scope.launch { tally.repo?.makeSubscription(p, cycles[cycle]); snackbar.showSnackbar("${p.merchant} is now a subscription") }
            onDone()
        }, Modifier.fillMaxWidth())
    }
}

/**
 * Delete, with the choice never to count emails like this again (same sender, same kind of subject). Both can be undone
 * in Settings, under Removed payments.
 */
@Composable
internal fun DeleteSheet(p: Purchase, onDone: (deleted: Boolean) -> Unit) {
    val c = LocalTallyColors.current
    val tally = LocalTally.current
    val scope = rememberCoroutineScope()
    val snackbar = LocalSnackbar.current
    val fromEmail = p.gmailId != null && Source.Email in p.sources
    var never by remember { mutableStateOf(false) }
    var others by remember { mutableIntStateOf(0) }
    LaunchedEffect(p.id) { if (fromEmail) others = tally.repo?.likeThis(p) ?: 0 }
    TallySheet({ onDone(false) }, title = "Delete this payment?", subtitle = "${p.merchant}, ${shown(p.amount)} on ${p.date.format(fullDate)}. It leaves your totals. You can bring it back from Settings.") {
        if (fromEmail) {
            com.chanuka.tally.ui.sheets.SwitchLine(
                "Never count emails like this",
                buildString {
                    append("Emails from ${p.sender} with a subject like \"${p.summary.take(60)}\" won't be read as payments again.")
                    if (others > 0) append(" The $others like it already in Tally go too.")
                },
                never, { never = it },
            )
            Spacer(Modifier.height(14.dp))
        }
        SecondaryButton(if (never) "Delete and never count these" else "Delete", {
            scope.launch {
                if (never) {
                    val n = tally.repo?.neverCount(p) ?: 0
                    snackbar.showSnackbar(if (n > 1) "Removed $n payments; emails like these won't count" else "Removed; emails like this won't count")
                } else {
                    tally.repo?.deletePurchase(p)
                    snackbar.showSnackbar("Payment deleted")
                }
            }
            onDone(true)
        }, Modifier.fillMaxWidth(), danger = true)
        Spacer(Modifier.height(8.dp))
        Text("Keep it", style = MaterialTheme.typography.titleSmall, color = c.soft, fontWeight = FontWeight.Medium,
            modifier = Modifier.align(Alignment.CenterHorizontally).pressable { onDone(false) }.padding(12.dp))
    }
}
