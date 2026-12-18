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
import com.chanuka.tally.domain.Learning
import com.chanuka.tally.ui.LocalSnackbar
import com.chanuka.tally.ui.LocalTally
import com.chanuka.tally.ui.components.*
import com.chanuka.tally.ui.theme.LocalTallyColors
import com.chanuka.tally.ui.theme.Lucide
import kotlinx.coroutines.launch

/** What Tally learned from your edits, one line per shop, each with Forget. */
@Composable
internal fun LessonsSheet(onDone: () -> Unit) {
    val c = LocalTallyColors.current
    val tally = LocalTally.current
    val scope = rememberCoroutineScope()
    val snackbar = LocalSnackbar.current
    TallySheet(onDone, title = "What Tally learned", subtitle = "From your edits. Tally uses these on new payments from each shop, and every change it makes can be undone on the payment.") {
        if (tally.lessons.isEmpty()) {
            Text("Nothing yet. Rename a shop, change a category, move a payment to the company side, choose its account, add a note or split it, and Tally will do the same next time.",
                style = MaterialTheme.typography.bodyMedium, color = c.soft)
        } else ListCard {
            tally.lessons.forEachIndexed { i, l ->
                if (i > 0) ThinDivider()
                val account = l.accountId?.let { id -> tally.allAccounts.firstOrNull { it.id == id }?.name }
                val parts = Learning.decode(l.split)
                val what = listOfNotNull(
                    l.merchant?.let { "Named $it" },
                    l.category?.let { cat -> "In ${tally.categories.firstOrNull { it.name == cat }?.label ?: cat}" },
                    l.company?.let { if (it) "On ${tally.company.shownName}" else "Personal" },
                    account?.let { "From $it" },
                    l.note?.let { "Note: $it" },
                    parts.takeIf { it.isNotEmpty() }?.let { ps -> "Split " + ps.joinToString(" / ") { "${(it.share * 100).toInt()}%" } },
                ).joinToString(" · ")
                Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(l.seenAs, style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp), color = c.ink)
                        Text(what.ifBlank { "Nothing to change" }, style = MaterialTheme.typography.bodyMedium, color = c.soft, maxLines = 3, overflow = TextOverflow.Ellipsis)
                        if (l.uses > 0) Text("Used ${l.uses} ${if (l.uses == 1) "time" else "times"}", style = MaterialTheme.typography.bodySmall, color = c.soft)
                    }
                    LinkText("Forget", {
                        scope.launch { tally.repo?.forgetLesson(l.key); snackbar.showSnackbar("Tally forgot what it learned about ${l.seenAs}") }
                    }, leadingIcon = Lucide.RotateCcw)
                }
            }
        }
    }
}
