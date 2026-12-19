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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chanuka.tally.domain.Duplicates
import com.chanuka.tally.domain.Purchase
import com.chanuka.tally.ui.LocalSnackbar
import com.chanuka.tally.ui.LocalTally
import com.chanuka.tally.ui.components.*
import com.chanuka.tally.ui.theme.LocalTallyColors
import com.chanuka.tally.ui.theme.Lucide
import com.chanuka.tally.ui.theme.Tabular
import kotlinx.coroutines.launch
import java.time.format.DateTimeFormatter

private val dayTime = DateTimeFormatter.ofPattern("EEE d MMM, HH:mm")

/**
 * Find duplicates: payments that may be one purchase saved twice, side by side, to merge or keep both,
 * and the ones Tally joined by itself, each with Restore.
 */
@Composable
fun DuplicatesScreen(onBack: () -> Unit) {
    val c = LocalTallyColors.current
    val tally = LocalTally.current
    val scope = com.chanuka.tally.ui.rememberAppScope()
    val snackbar = LocalSnackbar.current
    var pairs by remember { mutableStateOf<List<Duplicates.Pair>?>(null) }
    var refresh by remember { mutableIntStateOf(0) }
    LaunchedEffect(refresh, tally.allPurchases) { pairs = tally.repo?.possibleDuplicates() ?: tally.duplicates }
    val joined = tally.setAside.filter { it.reason == "merged" }
    val aiSays by (tally.repo?.aiSays ?: kotlinx.coroutines.flow.MutableStateFlow(emptyMap())).collectAsState()
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 17.dp, end = 17.dp, top = 23.dp, bottom = 48.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            ScreenTitle("Duplicates", eyebrow = "Find duplicates", modifier = Modifier.enterOnce(0),
                leading = { CircleButton(Lucide.ArrowLeft, "Back", onBack) })
        }
        item {
            Text(
                "Tally joins a payment saved twice when it's sure, like a bank's card alert and the shop's receipt for one purchase. " +
                    "When it isn't sure, it asks you here. Nothing is ever deleted: a joined payment comes back with Restore.",
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp), color = c.soft, modifier = Modifier.enterOnce(1),
            )
        }
        val list = pairs
        when {
            list == null -> item { Text("Looking…", style = MaterialTheme.typography.bodyLarge, color = c.soft) }
            list.isEmpty() -> item {
                TallyBanner("No possible duplicates", "Every payment looks like its own purchase.", BannerKind.Success)
            }
            else -> {
                item { SectionHeader("To check", trailing = "${list.size}") }
                // The pairs DeepSeek thinks are one payment come first.
                items(list.sortedBy { if (aiSays[it.key] == true) 0 else if (aiSays[it.key] == false) 2 else 1 }, key = { it.key }) { pr ->
                    PairCard(pr, aiSays[pr.key],
                        onMerge = {
                            scope.launch {
                                tally.repo?.merge(pr.keep, pr.drop, "You said they're the same payment")
                                snackbar.showSnackbar("Merged into one. Restore it below any time.")
                                refresh++
                            }
                        },
                        onKeep = {
                            tally.repo?.keepBoth(pr.keep, pr.drop)
                            scope.launch { snackbar.showSnackbar("Kept both. Tally won't ask about these again.") }
                            refresh++
                        },
                    )
                }
            }
        }
        if (joined.isNotEmpty()) {
            item { SectionHeader("Joined by Tally", trailing = "${joined.size}") }
            items(joined.take(40), key = { "j${it.id}" }) { s ->
                val kept = tally.allPurchases.firstOrNull { it.id == s.keptId }
                TallyCard(padding = 16.dp) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("${s.purchase.merchant} · ${shown(s.purchase.amount)}", style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp), color = c.ink)
                            Text(
                                listOfNotNull(s.purchase.date.atTime(s.purchase.time).format(dayTime), s.purchase.sender.takeIf { it.isNotBlank() }).joinToString(" · "),
                                style = MaterialTheme.typography.bodyMedium, color = c.soft,
                            )
                            Text(
                                (s.why.ifBlank { "Joined" }) + (kept?.let { " into ${it.merchant}" } ?: ""),
                                style = MaterialTheme.typography.bodyMedium, color = c.soft, maxLines = 2, overflow = TextOverflow.Ellipsis,
                            )
                        }
                        LinkText("Restore", {
                            scope.launch { tally.repo?.restore(s.id); snackbar.showSnackbar("Restored as its own payment"); refresh++ }
                        }, leadingIcon = Lucide.RotateCcw)
                    }
                }
            }
        }
    }
}

/** Two payments side by side, with what makes them look like one, and Merge or Keep both. */
@Composable
private fun PairCard(pr: Duplicates.Pair, ai: Boolean?, onMerge: () -> Unit, onKeep: () -> Unit) {
    val c = LocalTallyColors.current
    TallyCard(padding = 16.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Lucide.Copy, null, tint = c.accent, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(pr.why, style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp), color = c.ink)
            if (ai != null) Text(
                if (ai) "Tally's AI thinks these are one payment" else "Tally's AI thinks these are two payments",
                style = MaterialTheme.typography.bodyMedium, color = if (ai) c.accent else c.soft,
            )
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Side(pr.keep, Modifier.weight(1f))
            Side(pr.drop, Modifier.weight(1f))
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PrimaryButton("Merge", onMerge, Modifier.weight(1f))
            SecondaryButton("Keep both", onKeep, Modifier.weight(1f))
        }
    }
}

@Composable
private fun Side(p: Purchase, modifier: Modifier) {
    val c = LocalTallyColors.current
    Column(modifier.glass(Tally.CardShape).padding(12.dp)) {
        Text(p.merchant, style = MaterialTheme.typography.titleSmall, color = c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(shownExact(p.amount), style = MaterialTheme.typography.titleMedium.merge(Tabular), color = c.ink)
        if (p.currency != com.chanuka.tally.domain.Display.currency) Text("${p.currency} ${"%,.2f".format(p.originalAmount)}", style = MaterialTheme.typography.bodySmall, color = c.soft)
        Text(p.date.atTime(p.time).format(dayTime), style = MaterialTheme.typography.bodySmall, color = c.soft)
        Text(p.category.label, style = MaterialTheme.typography.bodySmall, color = c.soft)
        if (p.sender.isNotBlank()) Text("From ${p.sender}", style = MaterialTheme.typography.bodySmall, color = c.soft, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (p.summary.isNotBlank()) Text(p.summary, style = MaterialTheme.typography.bodySmall, color = c.soft, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}
