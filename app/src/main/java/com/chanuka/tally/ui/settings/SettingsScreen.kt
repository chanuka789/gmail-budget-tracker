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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
fun SettingsScreen(onDesignPreview: () -> Unit) {
    val snackbar = LocalSnackbar.current
    val scope = rememberCoroutineScope()
    val tally = LocalTally.current

    val p = tally.prefs
    val set: ((com.chanuka.tally.data.Prefs) -> com.chanuka.tally.data.Prefs) -> Unit = { change -> tally.repo?.prefsStore?.update(change) }
    var sheet by remember { mutableStateOf<String?>(null) }
    val context = androidx.compose.ui.platform.LocalContext.current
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
    val aiText = when (val ai = tally.ai) {
        com.chanuka.tally.data.AiState.NoKey -> "Not set · tap to add"
        com.chanuka.tally.data.AiState.Ready -> "Saved, encrypted on this phone"
        is com.chanuka.tally.data.AiState.Problem -> ai.message
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().widthIn(max = Tally.MaxWidth),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = BottomBarSpace + 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { ScreenTitle("Settings", modifier = Modifier.enterOnce(0)) }
        item {
            Group("Connections", 1) {
                Row(Icons.Outlined.Mail, "Gmail", gmailText(tally.gmail), onClick = {
                    val g = tally.gmail
                    when {
                        g is GmailState.Error && g.fixUrl != null ->
                            runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(g.fixUrl))) }
                        g is GmailState.Error && g.signInAgain -> tally.connectGmail()
                        g is GmailState.NotConnected || g is GmailState.NeedsSignIn -> tally.connectGmail()
                        else -> tally.checkNow()
                    }
                })
                Row(Icons.Outlined.Key, "DeepSeek key", aiText, onClick = { sheet = "key" })
                Row(Icons.Outlined.ManageSearch, "Scan older emails", "Pick dates; DeepSeek reads and sorts them", onClick = { sheet = "scan" })
                // Payment-notification reading is left out of this build: Google Play Protect blocks installing
                // apps from outside the Play Store that ask to read notifications.
            }
        }
        item {
            Group("Smart features", 2) {
                Row(Icons.Outlined.AutoAwesome, "Help with unsure matches", "DeepSeek checks before asking you", checked = p.smartMatch) { v -> set { it.copy(smartMatch = v) } }
                Row(Icons.Outlined.Summarize, "Monthly summary", "A short note in plain words", checked = p.monthlySummary) { v -> set { it.copy(monthlySummary = v) } }
            }
        }
        item {
            Group("Money", 3) {
                Row(Icons.Outlined.PieChart, "Budgets", if (tally.budgets.isEmpty()) "None yet" else "${tally.budgets.size} categories", onClick = { sheet = "budgets" })
                Row(Icons.Outlined.CurrencyExchange, "Currencies", "QAR · also USD, LKR, AED", onClick = { sheet = "rates" })
            }
        }
        item {
            Group("Notifications", 4) {
                Row(Icons.Outlined.NotificationsNone, "New purchases", null, checked = p.notifyPurchases) { v -> set { it.copy(notifyPurchases = v) } }
                Row(Icons.Outlined.PieChart, "Budget alerts", "At 80% and 100%", checked = p.notifyBudgets) { v -> set { it.copy(notifyBudgets = v) } }
                Row(Icons.Outlined.NotificationsNone, "Renewals", "3 days before", checked = p.notifyRenewals) { v -> set { it.copy(notifyRenewals = v) } }
                Row(Icons.Outlined.NotificationsNone, "Deposit maturity", "A week before", checked = p.notifyDeposits) { v -> set { it.copy(notifyDeposits = v) } }
            }
        }
        item {
            Group("Security & backup", 5) {
                Row(Icons.Outlined.Fingerprint, "Fingerprint lock", "Fingerprint, face or phone PIN", checked = p.lock) { v ->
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
                Row(Icons.Outlined.Backup, "Google Drive backup", if (p.backup) "On · daily, encrypted, last 7 kept" else "Off · tap to set up", onClick = { sheet = "backup" })
                Row(Icons.Outlined.TableChart, "Export to Excel", "All purchases and monthly totals", onClick = { exportFile.launch("Tally ${java.time.LocalDate.now()}.xlsx") })
            }
        }
        item {
            Group("Home screen", 6) {
                Row(Icons.Outlined.Widgets, "Add a widget", "This month's total on your home screen", onClick = {
                    val mgr = android.appwidget.AppWidgetManager.getInstance(context)
                    val asked = mgr.isRequestPinAppWidgetSupported && mgr.requestPinAppWidget(
                        android.content.ComponentName(context, com.chanuka.tally.widget.MediumWidgetReceiver::class.java), null, null,
                    )
                    if (!asked) scope.launch { snackbar.showSnackbar("Long-press your home screen, tap Widgets, then pick Tally") }
                })
                // The design preview is only for checking the design in test builds, never in the real app.
                if ((context.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0) {
                    Row(Icons.Outlined.Palette, "Design preview", "Test builds only", onClick = onDesignPreview)
                }
            }
        }
        item {
            Text(
                "Tally " + (runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: ""),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            )
        }
    }
    SettingsSheets(sheet) { sheet = null }
}

@Composable
private fun SettingsSheets(sheet: String?, close: () -> Unit) {
    when (sheet) {
        "key" -> com.chanuka.tally.ui.sheets.DeepSeekKeySheet(close)
        "budgets" -> com.chanuka.tally.ui.sheets.BudgetsSheet(close)
        "rates" -> com.chanuka.tally.ui.sheets.RatesSheet(close)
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
    is GmailState.Checking -> "Checking now…"
    is GmailState.Slowing -> "Going slower for Gmail's limit · still checking"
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
        Text(
            title.uppercase(),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 8.dp, top = 12.dp, bottom = 8.dp),
        )
        TallyCard(padding = 4.dp) {
            scope.rows.forEachIndexed { i, row ->
                if (i > 0) ThinDivider(Modifier.padding(start = 64.dp, end = 16.dp))
                row()
            }
        }
    }
}

private fun GroupScope.Row(
    icon: ImageVector,
    title: String,
    subtitle: String?,
    checked: Boolean? = null,
    onClick: () -> Unit = {},
    onChecked: (Boolean) -> Unit = {},
) {
    rows += {
        Row(
            Modifier
                .fillMaxWidth()
                .pressable { if (checked != null) onChecked(!checked) else onClick() }
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(36.dp).background(MaterialTheme.colorScheme.primaryContainer, Tally.IconShape),
                contentAlignment = Alignment.Center,
            ) { Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp)) }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (checked != null) {
                Switch(
                    checked = checked,
                    onCheckedChange = onChecked,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                        checkedTrackColor = MaterialTheme.colorScheme.primary,
                        uncheckedThumbColor = MaterialTheme.colorScheme.outline,
                        uncheckedTrackColor = MaterialTheme.colorScheme.surfaceVariant,
                        uncheckedBorderColor = MaterialTheme.colorScheme.outline,
                    ),
                )
            } else {
                Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
