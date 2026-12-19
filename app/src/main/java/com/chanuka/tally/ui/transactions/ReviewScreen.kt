package com.chanuka.tally.ui.transactions

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chanuka.tally.domain.Money
import com.chanuka.tally.domain.Purchase
import com.chanuka.tally.ui.home.PurchaseRow
import com.chanuka.tally.ui.LocalSnackbar
import com.chanuka.tally.ui.LocalTally
import com.chanuka.tally.ui.components.*
import com.chanuka.tally.ui.theme.LocalTallyColors
import com.chanuka.tally.ui.theme.Lucide
import kotlinx.coroutines.launch

/**
 * Everything Tally wants you to look at, in one place: payments it wasn't sure about (with why), money received or
 * sent it couldn't place, possible duplicates and payments on no account. Each count drops as you answer.
 */
@Composable
fun ReviewScreen(onBack: () -> Unit, onDuplicates: () -> Unit, onAccounts: () -> Unit) {
    val c = LocalTallyColors.current
    val tally = LocalTally.current
    val scope = com.chanuka.tally.ui.rememberAppScope()
    val snackbar = LocalSnackbar.current
    var open by remember { mutableStateOf<Purchase?>(null) }
    var deleting by remember { mutableStateOf<Purchase?>(null) }
    val unsure = tally.unsure.sortedByDescending { it.date }
    val loose = remember(tally.allPurchases, tally.allAccounts) { Money.offAccount(tally.purchases.filter { it.kind == com.chanuka.tally.domain.MoveKind.Spend && !it.isWithdrawal }, tally.allAccounts) }
    val nothing = unsure.isEmpty() && tally.movesToCheck.isEmpty() && tally.duplicates.isEmpty() && loose.isEmpty()
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 17.dp, end = 17.dp, top = 23.dp, bottom = 120.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            ScreenTitle("To check", eyebrow = "Review", modifier = Modifier.enterOnce(0),
                leading = { CircleButton(Lucide.ArrowLeft, "Back", onBack) })
        }
        if (nothing) item { TallyBanner("All checked", "Nothing needs a look right now.", BannerKind.Success) }
        if (unsure.isNotEmpty()) {
            item { SectionHeader("Payments to check", trailing = "${unsure.size}") }
            items(unsure, key = { "u${it.id}" }) { p ->
                TallyCard(padding = 16.dp, modifier = Modifier.animateItem()) {
                    PurchaseRow(p, onClick = { open = p })
                    Text(
                        p.checkReason?.let { "$it." } ?: "Tally wasn't sure about the shop or the amount.",
                        style = MaterialTheme.typography.bodyMedium, color = c.soft, modifier = Modifier.padding(top = 4.dp),
                    )
                    if (p.summary.isNotBlank()) Text("From ${p.sender}: \"${p.summary.take(90)}\"", style = MaterialTheme.typography.bodySmall, color = c.soft, modifier = Modifier.padding(top = 2.dp))
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        PrimaryButton("Looks right", {
                            scope.launch { tally.repo?.markChecked(p); snackbar.showSnackbar("Checked") }
                        }, Modifier.weight(1f))
                        SecondaryButton("Change", { open = p }, Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(4.dp))
                    LinkText("It isn't a payment", { deleting = p }, leadingIcon = Lucide.Trash)
                }
            }
        }
        if (tally.movesToCheck.isNotEmpty()) item {
            ReviewLink(Lucide.ArrowLeftRight, "${tally.movesToCheck.size} money ${if (tally.movesToCheck.size == 1) "move" else "moves"} to place",
                "Money received or sent, or a transfer with one side missing", onAccounts)
        }
        if (tally.duplicates.isNotEmpty()) item {
            ReviewLink(Lucide.Copy, "${tally.duplicates.size} possible ${if (tally.duplicates.size == 1) "duplicate" else "duplicates"}",
                "Merge them or keep both", onDuplicates)
        }
        if (loose.isNotEmpty()) item {
            ReviewLink(Lucide.Wallet, "${loose.size} ${if (loose.size == 1) "payment isn't" else "payments aren't"} on an account",
                "Choose where they were paid from, so balances stay right", onAccounts)
        }
    }
    open?.let { p -> PaymentDetailsSheet(p) { open = null } }
    deleting?.let { p -> DeleteSheet(p) { deleting = null } }
}

@Composable
private fun ReviewLink(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, body: String, onClick: () -> Unit) {
    val c = LocalTallyColors.current
    TallyCard(padding = 16.dp, onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = c.accent, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp), color = c.ink)
                Text(body, style = MaterialTheme.typography.bodyMedium, color = c.soft)
            }
            Icon(Lucide.ChevronRight, null, tint = c.soft, modifier = Modifier.size(18.dp))
        }
    }
}
