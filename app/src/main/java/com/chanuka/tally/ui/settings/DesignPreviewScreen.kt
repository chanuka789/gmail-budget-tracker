package com.chanuka.tally.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material.icons.outlined.Mail
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material3.Icon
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
import androidx.compose.ui.unit.dp
import com.chanuka.tally.ui.LocalSnackbar
import com.chanuka.tally.ui.components.BannerKind
import com.chanuka.tally.ui.components.LoadingState
import com.chanuka.tally.ui.components.PrimaryButton
import com.chanuka.tally.ui.components.SamePaymentPrompt
import com.chanuka.tally.ui.components.ScreenTitle
import com.chanuka.tally.ui.components.SecondaryButton
import com.chanuka.tally.ui.components.SectionHeader
import com.chanuka.tally.ui.components.StateMessage
import com.chanuka.tally.ui.components.Tally
import com.chanuka.tally.ui.components.TallyBanner
import com.chanuka.tally.ui.components.TallyCard
import com.chanuka.tally.ui.components.TallyDialog
import com.chanuka.tally.ui.components.TallySheet
import com.chanuka.tally.ui.components.glass
import com.chanuka.tally.ui.components.pressable
import kotlinx.coroutines.launch

/** Every message style in one place, so they can be checked together. */
@Composable
fun DesignPreviewScreen(onBack: () -> Unit) {
    var dialog by remember { mutableStateOf(false) }
    var deleteDialog by remember { mutableStateOf(false) }
    var sheet by remember { mutableStateOf(false) }
    val snackbar = LocalSnackbar.current
    val scope = rememberCoroutineScope()

    LazyColumn(
        modifier = Modifier.fillMaxSize().widthIn(max = Tally.MaxWidth),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 40.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            Box(Modifier.size(44.dp).pressable(onBack).glass(CircleShape), contentAlignment = Alignment.Center) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back", tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(22.dp))
            }
        }
        item { ScreenTitle("Design preview", eyebrow = "Messages and states") }
        item { SectionHeader("Banners") }
        item { TallyBanner("Sign in to Gmail again", "New receipts can't be read until you do.", BannerKind.Error, action = "Sign in") }
        item { TallyBanner("Food at 80%", "QAR 280 of QAR 350 used, 14 days left.", BannerKind.Warning) }
        item { TallyBanner("Backup done", "Saved to your Google Drive at 03:00.", BannerKind.Success) }
        item { TallyBanner("Notification reading is off", "Turn it on to see Wallet payments within seconds.", BannerKind.Info, action = "Turn on") }
        item { SectionHeader("Same payment?") }
        item {
            SamePaymentPrompt(
                first = "Google Wallet" to "Uber · 23:48 · card •••• 4821",
                second = "CBQ email" to "UBER *TRIP · 23:49 · card •••• 4821",
                amount = "QAR 34",
                onYes = { scope.launch { snackbar.showSnackbar("Joined into one payment") } },
                onNo = { scope.launch { snackbar.showSnackbar("Kept as two payments") } },
            )
        }
        item { SectionHeader("Pop-ups") }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                SecondaryButton("Dialog", { dialog = true }, Modifier.weight(1f))
                SecondaryButton("Delete", { deleteDialog = true }, Modifier.weight(1f))
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                SecondaryButton("Sheet", { sheet = true }, Modifier.weight(1f))
                PrimaryButton("Snackbar", { scope.launch { snackbar.showSnackbar("Saved", actionLabel = "Undo") } }, Modifier.weight(1f))
            }
        }
        item { SectionHeader("States") }
        item { TallyCard { StateMessage(Icons.Outlined.Inbox, "No purchases yet", "Your receipts show up here after the first check.", action = "Check now") } }
        item { TallyCard { LoadingState("Reading your receipts…") } }
    }

    if (dialog) {
        TallyDialog(
            title = "Allow notifications?",
            text = "Tally tells you about new purchases, budget alerts and renewals. You can change each one in Settings.",
            confirmText = "Allow",
            onConfirm = { dialog = false },
            onDismiss = { dialog = false },
            dismissText = "Not now",
            icon = Icons.Outlined.NotificationsActive,
        )
    }
    if (deleteDialog) {
        TallyDialog(
            title = "Delete this payment?",
            text = "It's removed from your totals. The email stays in Gmail.",
            confirmText = "Delete",
            onConfirm = { deleteDialog = false },
            onDismiss = { deleteDialog = false },
            icon = Icons.Outlined.DeleteOutline,
            destructive = true,
        )
    }
    if (sheet) {
        TallySheet({ sheet = false }) {
            Text("Connect Gmail", style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(8.dp))
            Text(
                "Tally only reads receipts, with read-only access. It can never send, delete or change your mail.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(20.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Mail, null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.size(10.dp))
                Text("You sign in once with Google.", style = MaterialTheme.typography.bodyMedium)
            }
            Spacer(Modifier.height(24.dp))
            PrimaryButton("Continue with Google", { sheet = false }, Modifier.fillMaxWidth())
        }
    }
}
