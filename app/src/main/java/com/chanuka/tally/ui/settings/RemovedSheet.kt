package com.chanuka.tally.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chanuka.tally.ui.LocalSnackbar
import com.chanuka.tally.ui.LocalTally
import com.chanuka.tally.ui.components.*
import com.chanuka.tally.ui.theme.LocalTallyColors
import com.chanuka.tally.ui.theme.Lucide
import kotlinx.coroutines.launch
import java.time.format.DateTimeFormatter

private val day = DateTimeFormatter.ofPattern("d MMM yyyy")

/**
 * Removed payments: the "Never count emails like this" rules, each with Undo (which brings back what it removed),
 * and payments you deleted, each with Restore.
 */
@Composable
internal fun RemovedSheet(onDone: () -> Unit) {
    val c = LocalTallyColors.current
    val tally = LocalTally.current
    val scope = rememberCoroutineScope()
    val snackbar = LocalSnackbar.current
    val deleted = tally.setAside.filter { it.reason == "deleted" }
    TallySheet(onDone, title = "Removed payments", subtitle = "Nothing here counts in your totals. Undo or Restore puts it back.") {
        SectionHeader("Emails you never count", trailing = "${tally.blocks.size}")
        if (tally.blocks.isEmpty()) {
            Text("When you delete a payment, you can choose never to count emails like it.", style = MaterialTheme.typography.bodyMedium, color = c.soft)
        } else ListCard {
            tally.blocks.forEachIndexed { i, b ->
                if (i > 0) ThinDivider()
                Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(b.sender, style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp), color = c.ink)
                        Text("\"${b.example}\"", style = MaterialTheme.typography.bodyMedium, color = c.soft, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    LinkText("Undo", {
                        scope.launch { tally.repo?.removeBlock(b); snackbar.showSnackbar("Emails like this count again") }
                    }, leadingIcon = Lucide.RotateCcw)
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        SectionHeader("Deleted payments", trailing = "${deleted.size}")
        if (deleted.isEmpty()) {
            Text("None.", style = MaterialTheme.typography.bodyMedium, color = c.soft)
        } else ListCard {
            deleted.take(60).forEachIndexed { i, s ->
                if (i > 0) ThinDivider()
                Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("${s.purchase.merchant} · ${shown(s.purchase.amount)}", style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp), color = c.ink)
                        Text(s.purchase.date.format(day), style = MaterialTheme.typography.bodyMedium, color = c.soft)
                    }
                    LinkText("Restore", {
                        scope.launch { tally.repo?.restore(s.id); snackbar.showSnackbar("Restored") }
                    }, leadingIcon = Lucide.RotateCcw)
                }
            }
        }
    }
}
