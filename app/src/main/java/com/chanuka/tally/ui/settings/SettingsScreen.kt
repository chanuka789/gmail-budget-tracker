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
    val later: () -> Unit = { scope.launch { snackbar.showSnackbar("This setting arrives in a later step") } }

    val p = tally.prefs
    val set: ((com.chanuka.tally.data.Prefs) -> com.chanuka.tally.data.Prefs) -> Unit = { change -> tally.repo?.prefsStore?.update(change) }
    var sheet by remember { mutableStateOf<String?>(null) }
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
                Row(Icons.Outlined.Mail, "Gmail", gmailText(tally.gmail), onClick = tally.checkNow)
                Row(Icons.Outlined.Key, "DeepSeek key", aiText, onClick = { sheet = "key" })
                Row(Icons.Outlined.NotificationsNone, "Read payment notifications", "Google Wallet and CBQ only", checked = p.readNotifications) { v -> set { it.copy(readNotifications = v) } }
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
                Row(Icons.Outlined.Fingerprint, "Fingerprint lock", "Fingerprint, face or phone PIN", checked = p.lock) { v -> set { it.copy(lock = v) } }
                Row(Icons.Outlined.Backup, "Daily Google Drive backup", "Encrypted, last 7 kept", checked = p.backup) { v -> set { it.copy(backup = v) } }
            }
        }
        item {
            Group("Look", 6) {
                Row(Icons.Outlined.Palette, "Design preview", "Every message, pop-up and state", onClick = onDesignPreview)
                Row(Icons.Outlined.Widgets, "Widgets", "Arrive in a later step", onClick = later)
            }
        }
        item {
            Text(
                "Tally 0.1",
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
    }
}

private fun gmailText(g: GmailState): String = when (g) {
    is GmailState.NotConnected -> "Not connected · tap to connect"
    is GmailState.Checking -> "Checking now…"
    is GmailState.NeedsSignIn -> "Sign in again · tap to fix"
    is GmailState.Error -> "Couldn't check · tap to retry"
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
