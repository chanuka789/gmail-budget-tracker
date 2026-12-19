package com.chanuka.tally.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.CurrencyExchange
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Mail
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.PieChart
import androidx.compose.material.icons.outlined.Summarize
import androidx.compose.material.icons.outlined.Widgets
import androidx.compose.material.icons.outlined.ManageSearch
import androidx.compose.material.icons.outlined.TableChart
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.chanuka.tally.data.GmailState
import com.chanuka.tally.ui.BottomBarSpace
import com.chanuka.tally.ui.LocalTally
import com.chanuka.tally.ui.LocalSnackbar
import com.chanuka.tally.ui.components.ScreenTitle
import com.chanuka.tally.ui.components.Tally
import com.chanuka.tally.ui.components.TallyCard
import com.chanuka.tally.ui.components.ThinDivider
import com.chanuka.tally.ui.components.enterOnce
import com.chanuka.tally.ui.components.pressable
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(onOpen: (String) -> Unit = {}, onDesignPreview: () -> Unit) {
    val snackbar = LocalSnackbar.current
    val scope = com.chanuka.tally.ui.rememberAppScope()
    val tally = LocalTally.current

    val mode = tally.repo?.imports?.mode?.collectAsState()?.value ?: com.chanuka.tally.work.ImportMode.Email
    val p = tally.prefs
    val set: ((com.chanuka.tally.data.Prefs) -> com.chanuka.tally.data.Prefs) -> Unit = { change -> tally.repo?.prefsStore?.update(change) }
    var sheet by remember { mutableStateOf<String?>(null) }
    val context = androidx.compose.ui.platform.LocalContext.current
    val bg = com.chanuka.tally.ui.components.BackgroundCheck.rememberHealth()
    var checkMinutes by remember { mutableIntStateOf(com.chanuka.tally.work.MailWorker.minutes(context)) }
    val listenerOn = remember(sheet, p.readNotifications) {
        androidx.core.app.NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)
    }
    val exportFile = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"),
    ) { uri ->
        if (uri != null) scope.launch {
            val ok = runCatching {
                val bytes = com.chanuka.tally.data.export.XlsxWriter.tallyExport(tally.purchases)
                context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
            }.isSuccess
            snackbar.showSnackbar(if (ok) "Exported ${tally.purchases.size} purchases" else "Couldn't save the file")
        }
    }
    // The monthly report for the side you're on: Excel or PDF, for the month you pick.
    var reportMonth by remember { mutableStateOf(java.time.YearMonth.now()) }
    suspend fun report(): com.chanuka.tally.data.export.MonthReport {
        val per = com.chanuka.tally.domain.Currency.toQar(1.0, p.mainCurrency, tally.rates)
        val name = if (tally.isCompany) tally.company.shownName else "Personal"
        return com.chanuka.tally.data.export.MonthReport(
            name, reportMonth, tally.purchases, tally.moves, tally.budgets, p.mainCurrency, per,
            if (tally.isCompany && tally.company.registration.isNotBlank()) "Reg. ${tally.company.registration}" else "",
        )
    }
    fun saveTo(uri: android.net.Uri?, pdf: Boolean) {
        if (uri == null) return
        scope.launch {
            val r = report()
            val ok = runCatching {
                val bytes = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { if (pdf) com.chanuka.tally.data.export.PdfReport.write(r) else r.xlsx() }
                context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) } ?: error("no file")
            }.isSuccess
            snackbar.showSnackbar(if (ok) "Saved the ${r.monthName} report" else "Couldn't save the file")
        }
    }
    val reportXlsx = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"),
    ) { saveTo(it, pdf = false) }
    val reportPdf = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/pdf"),
    ) { saveTo(it, pdf = true) }
    val aiText = when (val ai = tally.ai) {
        com.chanuka.tally.data.AiState.NoKey -> "Not set · tap to add"
        com.chanuka.tally.data.AiState.Ready -> "Saved, encrypted on this phone"
        is com.chanuka.tally.data.AiState.Problem -> ai.message
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().widthIn(max = Tally.MaxWidth),
        contentPadding = com.chanuka.tally.ui.components.ScreenPaddingValues,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item { ScreenTitle("Settings", modifier = Modifier.enterOnce(0)) }
        item {
            Group("Connections", 1) {
                Row(com.chanuka.tally.ui.theme.Lucide.ArrowLeftRight, "Transaction sources", mode.name, onClick = { onOpen("sources") })
                Row(com.chanuka.tally.ui.theme.Lucide.ReceiptText, "Messages used", "Review imported transactions", onClick = { onOpen("messages") })
                if (mode == com.chanuka.tally.work.ImportMode.Email) Row(com.chanuka.tally.ui.theme.Lucide.Mail, "Gmail", gmailText(tally.gmail), onClick = {
                    val g = tally.gmail
                    when {
                        g is GmailState.Error && g.fixUrl != null ->
                            runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(g.fixUrl))) }
                        g is GmailState.Error && g.signInAgain -> tally.connectGmail()
                        g is GmailState.NotConnected || g is GmailState.NeedsSignIn -> tally.connectGmail()
                        else -> tally.checkNow()
                    }
                })
                if (com.chanuka.tally.ui.home.gmailLinked(tally.gmail)) {
                    Row(com.chanuka.tally.ui.theme.Lucide.MailX, "Disconnect Google", "Stop reading Gmail; your saved spending stays", onClick = { sheet = "disconnect" })
                }
                if (mode == com.chanuka.tally.work.ImportMode.Email && com.chanuka.tally.ui.home.gmailLinked(tally.gmail)) {
                    Row(com.chanuka.tally.ui.theme.Lucide.Clock, "Check Gmail every", com.chanuka.tally.work.MailWorker.label(checkMinutes), onClick = { sheet = "interval" })
                    Row(com.chanuka.tally.ui.theme.Lucide.RefreshCw, "Background checks",
                        (if (bg.blocked) "Your phone may pause them. Tap to fix." else "Running, even when Tally is closed.") +
                            (bg.lastCheckMillis?.let { " Last checked ${com.chanuka.tally.ui.components.BackgroundCheck.ago(it)}." } ?: ""),
                        onClick = { com.chanuka.tally.ui.components.BackgroundCheck.fix(context) })
                }
                Row(com.chanuka.tally.ui.theme.Lucide.KeyRound, "DeepSeek key", aiText, onClick = { sheet = "key" })
                if (mode == com.chanuka.tally.work.ImportMode.Email) Row(com.chanuka.tally.ui.theme.Lucide.MailSearch, "Scan older emails", "Pick dates; DeepSeek reads and sorts them", onClick = { sheet = "scan" })
                // Payment-notification reading is left out of this build: Google Play Protect blocks installing
                // apps from outside the Play Store that ask to read notifications.
            }
        }
        item {
            Group(if (tally.isCompany) tally.company.shownName else "Company", 2) {
                Row(com.chanuka.tally.ui.theme.Lucide.Building2, "Company details", tally.company.name.ifBlank { "Name, currency and registration" }, onClick = { sheet = "company" })
                Row(com.chanuka.tally.ui.theme.Lucide.ReceiptText, "Bills", if (tally.bills.isEmpty()) "Get reminded before a bill is due" else "${tally.bills.size} on this side", onClick = { sheet = "bills" })
            }
        }
        item {
            Group("Smart features", 2) {
                Row(com.chanuka.tally.ui.theme.Lucide.Sparkles, "Help with unsure matches", "DeepSeek checks before asking you", checked = p.smartMatch) { v -> set { it.copy(smartMatch = v) } }
                Row(com.chanuka.tally.ui.theme.Lucide.FileText, "Monthly summary", "A short note in plain words", checked = p.monthlySummary) { v -> set { it.copy(monthlySummary = v) } }
                val removed = tally.setAside.count { it.reason == "deleted" }
                Row(com.chanuka.tally.ui.theme.Lucide.MailX, "Removed payments", when {
                    tally.blocks.isEmpty() && removed == 0 -> "Deleted payments and emails you never count"
                    else -> listOfNotNull("$removed removed".takeIf { removed > 0 }, "${tally.blocks.size} never counted".takeIf { tally.blocks.isNotEmpty() }).joinToString(" · ")
                }, onClick = { sheet = "removed" })
                Row(com.chanuka.tally.ui.theme.Lucide.Sparkles, "What Tally learned", when (tally.lessons.size) {
                    0 -> "Tally learns from your edits and uses them next time"
                    1 -> "1 shop"
                    else -> "${tally.lessons.size} shops"
                }, onClick = { sheet = "lessons" })
            }
        }
        item {
            Group("Money", 3) {
                Row(com.chanuka.tally.ui.theme.Lucide.ChartPie, "Budgets", if (tally.budgets.isEmpty()) "None yet" else "${tally.budgets.size} categories", onClick = { sheet = "budgets" })
                Row(com.chanuka.tally.ui.theme.Lucide.Tag, "Categories", if (tally.categories.isEmpty()) "${com.chanuka.tally.domain.Category.builtIn.size} built in · add your own" else "${com.chanuka.tally.domain.Category.builtIn.size} built in · ${tally.categories.size} of yours", onClick = { sheet = "categories" })
                Row(com.chanuka.tally.ui.theme.Lucide.CircleDollarSign, "Show amounts in", p.mainCurrency, onClick = { sheet = "currency" })
                Row(com.chanuka.tally.ui.theme.Lucide.Target, "Savings goal", tally.goal?.let { "${it.name} · ${com.chanuka.tally.ui.components.shown(it.target)}" } ?: "None yet", onClick = { sheet = "goal" })
                Row(com.chanuka.tally.ui.theme.Lucide.PiggyBank, "Save each month", tally.monthlyGoal?.let { com.chanuka.tally.ui.components.shown(it) + " a month" } ?: "None yet", onClick = { sheet = "monthly" })
                Row(com.chanuka.tally.ui.theme.Lucide.Coins, "Currencies", "Daily rates for QAR, USD, LKR, AED", onClick = { sheet = "rates" })
            }
        }
        item {
            Group("Notifications", 4) {
                Row(com.chanuka.tally.ui.theme.Lucide.ShoppingBag, "New purchases", null, checked = p.notifyPurchases) { v -> set { it.copy(notifyPurchases = v) } }
                Row(com.chanuka.tally.ui.theme.Lucide.ChartPie, "Budget alerts", "At 80% and 100%", checked = p.notifyBudgets) { v -> set { it.copy(notifyBudgets = v) } }
                Row(com.chanuka.tally.ui.theme.Lucide.Repeat2, "Renewals", "3 days before", checked = p.notifyRenewals) { v -> set { it.copy(notifyRenewals = v) } }
                Row(com.chanuka.tally.ui.theme.Lucide.Vault, "Deposit maturity", "A week before", checked = p.notifyDeposits) { v -> set { it.copy(notifyDeposits = v) } }
            }
        }
        item {
            Group("Security & backup", 5) {
                Row(com.chanuka.tally.ui.theme.Lucide.FingerprintPattern, "Fingerprint lock", "Fingerprint, face or phone PIN", checked = p.lock) { v ->
                    if (!v) set { it.copy(lock = false) }
                    else if (!com.chanuka.tally.MainActivity.canLock(context)) scope.launch {
                        snackbar.showSnackbar("Set up a fingerprint or screen lock in your phone's settings first")
                    }
                    else (context as? androidx.fragment.app.FragmentActivity)?.let { act ->
                        androidx.biometric.BiometricPrompt(act, androidx.core.content.ContextCompat.getMainExecutor(act),
                            object : androidx.biometric.BiometricPrompt.AuthenticationCallback() {
                                override fun onAuthenticationSucceeded(result: androidx.biometric.BiometricPrompt.AuthenticationResult) {
                                    set { it.copy(lock = true) }
                                    scope.launch { snackbar.showSnackbar("Lock is on. Tally asks each time you open it") }
                                }
                            }).authenticate(com.chanuka.tally.MainActivity.promptInfo())
                    }
                }
                Row(com.chanuka.tally.ui.theme.Lucide.CloudUpload, "Google Drive backup", (com.chanuka.tally.data.backup.DriveBackup.lastBackupMillis(context)?.let { ms ->
                    "Last " + java.time.Instant.ofEpochMilli(ms).atZone(java.time.ZoneId.systemDefault()).format(java.time.format.DateTimeFormatter.ofPattern("d MMM, HH:mm")) + " · "
                } ?: "") + if (p.backup) "daily on" else "daily off", onClick = { sheet = "backup" })
                Row(com.chanuka.tally.ui.theme.Lucide.Sheet, "Export to Excel", "All purchases and monthly totals", onClick = { exportFile.launch("Tally ${java.time.LocalDate.now()}.xlsx") })
                Row(com.chanuka.tally.ui.theme.Lucide.FileText, "Monthly report", "Excel or PDF, for ${if (tally.isCompany) tally.company.shownName else "your personal side"}", onClick = { sheet = "report" })
            }
        }
        item {
            Group("Home screen", 6) {
                Row(com.chanuka.tally.ui.theme.Lucide.LayoutGrid, "Add a widget", "Choose a style for your home screen", onClick = { sheet = "widgets" })
                // The design preview is only for checking the design in test builds, never in the real app.
                if ((context.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0) {
                    Row(com.chanuka.tally.ui.theme.Lucide.Sparkles, "Design preview", "Test builds only", onClick = onDesignPreview)
                }
            }
        }
        item {
            Text(
                "Tally " + (runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: ""),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
            )
        }
    }
    if (sheet == "widgets") com.chanuka.tally.ui.components.TallySheet({ sheet = null }, title = "Add a widget",
        subtitle = "Personal figures are visible on your home screen. Resize after adding. Colours follow your phone.") {
        listOf(
            "Today" to com.chanuka.tally.widget.DailyReceiver::class.java,
            "Month at a glance" to com.chanuka.tally.widget.MonthlyReceiver::class.java,
            "Budget progress" to com.chanuka.tally.widget.RingReceiver::class.java,
            "Spending mix" to com.chanuka.tally.widget.BreakdownReceiver::class.java,
            "Account balances" to com.chanuka.tally.widget.BalancesReceiver::class.java,
            "Next renewals" to com.chanuka.tally.widget.RenewalsReceiver::class.java,
            "Transparent total" to com.chanuka.tally.widget.MinimalReceiver::class.java,
            "Classic total" to com.chanuka.tally.widget.SmallWidgetReceiver::class.java,
            "Classic categories" to com.chanuka.tally.widget.MediumWidgetReceiver::class.java,
            "Latest payments" to com.chanuka.tally.widget.LargeWidgetReceiver::class.java,
        ).forEach { (label, receiver) ->
            com.chanuka.tally.ui.components.SecondaryButton(label, {
                sheet = null
                val manager = android.appwidget.AppWidgetManager.getInstance(context)
                val asked = manager.isRequestPinAppWidgetSupported && manager.requestPinAppWidget(
                    android.content.ComponentName(context, receiver), null, null)
                if (!asked) scope.launch { snackbar.showSnackbar("Long-press your home screen, tap Widgets, then pick Tally") }
            }, Modifier.fillMaxWidth().padding(vertical = 3.dp))
        }
    }
    if (sheet == "report") com.chanuka.tally.ui.components.TallySheet({ sheet = null }, title = "Monthly report",
        subtitle = "Totals, categories against budgets, top places, every payment and money received, for ${if (tally.isCompany) tally.company.shownName else "your personal side"}.") {
        com.chanuka.tally.ui.components.PeriodSelector(
            com.chanuka.tally.ui.components.Period(reportMonth), java.time.YearMonth.now(), { reportMonth = it.month }, allowYear = false,
        )
        androidx.compose.foundation.layout.Spacer(Modifier.padding(top = 18.dp))
        val file = "Tally ${if (tally.isCompany) tally.company.shownName else "Personal"} ${reportMonth}"
        com.chanuka.tally.ui.components.PrimaryButton("Save as PDF", { sheet = null; reportPdf.launch("$file.pdf") }, Modifier.fillMaxWidth())
        androidx.compose.foundation.layout.Spacer(Modifier.padding(top = 8.dp))
        com.chanuka.tally.ui.components.SecondaryButton("Save as Excel", { sheet = null; reportXlsx.launch("$file.xlsx") }, Modifier.fillMaxWidth())
    }
    if (sheet == "company") com.chanuka.tally.ui.sheets.CompanySettingsSheet { sheet = null }
    if (sheet == "bills") BillsListSheet { sheet = null }
    if (sheet == "interval") com.chanuka.tally.ui.components.TallySheet({ sheet = null }, title = "Check Gmail every",
        subtitle = "How often Tally looks for new payment emails while the app is closed. 15 minutes is the shortest Android allows; longer saves battery.") {
        com.chanuka.tally.work.MailWorker.CHOICES.forEach { m ->
            com.chanuka.tally.ui.sheets.SwitchLine(com.chanuka.tally.work.MailWorker.label(m), if (m == 15) "The default" else null, checkMinutes == m) { on ->
                if (on) { com.chanuka.tally.work.MailWorker.setMinutes(context, m); checkMinutes = m; sheet = null }
            }
        }
    }
    SettingsSheets(sheet) { sheet = null }
}

@Composable
private fun SettingsSheets(sheet: String?, close: () -> Unit) {
    when (sheet) {
        "removed" -> RemovedSheet(close)
        "lessons" -> LessonsSheet(close)
        "key" -> com.chanuka.tally.ui.sheets.DeepSeekKeySheet(close)
        "disconnect" -> {
            val tally = LocalTally.current
            val snackbar = LocalSnackbar.current
            val scope = com.chanuka.tally.ui.rememberAppScope()
            com.chanuka.tally.ui.components.TallyDialog(
                title = "Disconnect Google?",
                text = "Tally stops reading your Gmail, and Google removes Tally's access. Your saved spending, accounts and settings stay. Drive backup pauses until you connect again. To connect, tap Gmail and pick an account.",
                confirmText = "Disconnect",
                destructive = true,
                icon = com.chanuka.tally.ui.theme.Lucide.MailX,
                onConfirm = {
                    close()
                    scope.launch {
                        tally.repo?.disconnectGoogle()
                        snackbar.showSnackbar("Google disconnected. Your spending is still here.")
                    }
                },
                onDismiss = close,
            )
        }
        "budgets" -> com.chanuka.tally.ui.sheets.BudgetsSheet(close)
        "rates" -> com.chanuka.tally.ui.sheets.RatesSheet(close)
        "currency" -> com.chanuka.tally.ui.sheets.ShownCurrencySheet(close)
        "categories" -> com.chanuka.tally.ui.sheets.CategoriesSheet(close)
        "goal" -> com.chanuka.tally.ui.sheets.SavingsGoalSheet(close)
        "monthly" -> com.chanuka.tally.ui.sheets.MonthlySavingSheet(close)
        "backup" -> com.chanuka.tally.ui.sheets.BackupSheet(close)
        "scan" -> com.chanuka.tally.ui.sheets.ScanSheet(close)
        "listener" -> {
            val context = androidx.compose.ui.platform.LocalContext.current
            com.chanuka.tally.ui.components.TallyDialog(
                title = "Allow Tally to read payment notifications",
                text = "On the next screen, turn on Tally. Tally only reads Google Wallet and CBQ payment notifications and ignores every other app.",
                confirmText = "Open settings",
                onConfirm = {
                    runCatching { context.startActivity(android.content.Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
                    close()
                },
                onDismiss = close,
            )
        }
    }
}

private fun gmailText(g: GmailState): String = when (g) {
    is GmailState.NotConnected -> "Not connected · tap to connect"
    is GmailState.Checking -> if (g.total > 0) "Checking · ${g.done} of ${g.total} emails" else "Checking now…"
    is GmailState.Slowing -> "Going slower for Gmail's limit · ${g.done} of ${g.total} emails"
    is GmailState.Paused -> "Paused for Gmail's limit · tries again in 5 minutes"
    is GmailState.NeedsSignIn -> "Sign in again · tap to fix"
    is GmailState.Error -> if (g.fixUrl != null) "Gmail API is off in Google Cloud" else if (g.signInAgain) "Needs your OK again · tap to sign in" else "Couldn't check · tap to retry"
    is GmailState.Connected -> g.lastSyncMillis?.let {
        "Connected · checked " + java.time.Instant.ofEpochMilli(it).atZone(java.time.ZoneId.systemDefault())
            .format(java.time.format.DateTimeFormatter.ofPattern("d MMM, HH:mm")) + " · tap to check"
    } ?: "Connected"
}

private class GroupScope { val rows = mutableListOf<@Composable () -> Unit>() }

@Composable
private fun Group(title: String, index: Int, build: GroupScope.() -> Unit) {
    val scope = GroupScope().apply(build)
    Column(Modifier.enterOnce(index)) {
        com.chanuka.tally.ui.components.SectionHeader(title, Modifier.padding(bottom = 8.dp))
        com.chanuka.tally.ui.components.ListCard {
            scope.rows.forEachIndexed { i, row ->
                if (i > 0) ThinDivider()
                row()
            }
        }
    }
}

/** One Settings row from the design: soft icon tile, title, small line, then a toggle or an arrow. */
private fun GroupScope.Row(
    icon: ImageVector,
    title: String,
    subtitle: String?,
    checked: Boolean? = null,
    onClick: () -> Unit = {},
    onChecked: (Boolean) -> Unit = {},
) {
    rows += {
        val c = com.chanuka.tally.ui.theme.LocalTallyColors.current
        val warn = subtitle != null && (subtitle.startsWith("Couldn't") || subtitle.startsWith("Gmail API is off") || subtitle.startsWith("Needs your OK") || subtitle.startsWith("Sign in again") || subtitle.startsWith("Not connected"))
        com.chanuka.tally.ui.components.ListRow(
            title,
            subtitle = subtitle,
            subtitleColor = if (warn) c.accent else null,
            leading = { com.chanuka.tally.ui.components.IconTile(icon) },
            chevron = checked == null,
            trailing = if (checked != null) ({ com.chanuka.tally.ui.components.TallyToggle(checked, onChecked) }) else null,
            onClick = { if (checked != null) onChecked(!checked) else onClick() },
        )
    }
}

/** The bills of the side you're on, with Add. */
@Composable
private fun BillsListSheet(onDismiss: () -> Unit) {
    val tally = LocalTally.current
    var edit by remember { mutableStateOf<Any?>(null) }
    com.chanuka.tally.ui.components.TallySheet(onDismiss, title = "Bills", subtitle = "Tally reminds you before each one is due.") {
        tally.bills.forEach { b ->
            com.chanuka.tally.ui.components.ListRow(
                b.name, subtitle = "Due ${b.due.format(java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy"))} · ${b.repeat.lowercase()}",
                value = "${b.currency} ${com.chanuka.tally.ui.components.exact(b.amount)}", onClick = { edit = b },
            )
        }
        androidx.compose.foundation.layout.Spacer(Modifier.padding(top = 12.dp))
        com.chanuka.tally.ui.components.PrimaryButton("Add a bill", { edit = "new" }, Modifier.fillMaxWidth())
    }
    when (val e = edit) {
        "new" -> com.chanuka.tally.ui.sheets.BillSheet(null) { edit = null }
        is com.chanuka.tally.domain.Bill -> com.chanuka.tally.ui.sheets.BillSheet(e) { edit = null }
    }
}
