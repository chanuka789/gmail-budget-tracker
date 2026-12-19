@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.chanuka.tally.ui.sheets

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.chanuka.tally.data.AiState
import com.chanuka.tally.domain.Category
import com.chanuka.tally.domain.Purchase
import com.chanuka.tally.domain.formatQar
import com.chanuka.tally.ui.LocalSnackbar
import com.chanuka.tally.ui.LocalTally
import com.chanuka.tally.ui.components.BannerKind
import com.chanuka.tally.ui.components.CategoryIcon
import com.chanuka.tally.ui.components.PrimaryButton
import com.chanuka.tally.ui.components.SecondaryButton
import com.chanuka.tally.ui.components.TallyBanner
import com.chanuka.tally.ui.components.TallySheet
import com.chanuka.tally.ui.components.ThinDivider
import kotlinx.coroutines.launch
import java.time.LocalDate

/** The + button's sheet: a cash spend, or any spend that sent no email. */
@Composable
fun AddSpendSheet(onDismiss: () -> Unit) {
    val tally = LocalTally.current
    val scope = com.chanuka.tally.ui.rememberAppScope()
    val snackbar = LocalSnackbar.current
    var amount by remember { mutableStateOf("") }
    var currency by remember { mutableStateOf("QAR") }
    var category by remember { mutableStateOf<Category?>(null) }
    var merchant by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var date by remember { mutableStateOf(LocalDate.now()) }
    val bankAccounts = tally.accounts.filter { it.kind == com.chanuka.tally.domain.AccountKind.Bank && it.id > 0 }
    var fromAccount by remember { mutableStateOf<Long?>(null) }
    val value = parseAmount(amount)
    var tried by remember { mutableStateOf(false) }
    val missing = when {
        value == null -> "Add the amount."
        category == null -> "Choose a category."
        else -> null
    }

    TallySheet(onDismiss) {
        SheetTitle("Add a spend", "Cash comes out of your cash wallet.")
        TallyField(amount, { amount = it }, "Amount", number = true, hint = "0.00", error = amountError(amount, value))
        Spacer(Modifier.height(2.dp))
        CurrencyChoices(currency) { currency = it }
        Spacer(Modifier.height(16.dp))
        FieldLabel("Category")
        CategoryChoices(category) { category = it }
        Spacer(Modifier.height(16.dp))
        TallyField(merchant, { merchant = it }, "Where (optional)", hint = "e.g. Karak stall")
        Spacer(Modifier.height(2.dp))
        DateLine("Date", date) { date = it }
        Spacer(Modifier.height(2.dp))
        TallyField(note, { note = it }, "Note (optional)")
        if (bankAccounts.isNotEmpty()) {
            Spacer(Modifier.height(16.dp))
            FieldLabel("Paid from")
            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Choice("Cash wallet", fromAccount == null, { fromAccount = null })
                bankAccounts.forEach { a -> Choice(a.name, fromAccount == a.id, { fromAccount = a.id }) }
            }
        }
        Spacer(Modifier.height(24.dp))
        PrimaryButton("Add ${value?.let { formatQar(tally.inQar(it, currency)) } ?: "spend"}", {
            tried = true
            val c = category ?: return@PrimaryButton
            val v = value ?: return@PrimaryButton
            scope.launch {
                tally.repo?.addManual(merchant, v, currency, c, date, note.ifBlank { null }, fromAccount)
                snackbar.showSnackbar("Added ${c.label} spend")
            }
            onDismiss()
        }, Modifier.fillMaxWidth())
        MissingNote(if (tried) missing else null)
    }
}

/** Monthly limits per category. An empty box means no budget. */
@Composable
fun BudgetsSheet(onDismiss: () -> Unit) {
    val tally = LocalTally.current
    val scope = com.chanuka.tally.ui.rememberAppScope()
    val snackbar = LocalSnackbar.current
    val cur = com.chanuka.tally.domain.Display.currency
    // Budgets are kept in QAR and shown in the currency chosen in Settings.
    val values = remember { Category.entries.associateWith { c -> mutableStateOf(tally.budgets[c]?.let { "%.0f".format(com.chanuka.tally.domain.Display.of(it)) } ?: "") } }
    TallySheet(onDismiss) {
        SheetTitle("Monthly budgets", "In $cur. Leave a box empty for no budget. You get a heads-up at 80% and 100%.")
        Category.entries.forEach { c ->
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 6.dp)) {
                CategoryIcon(c, 40.dp)
                Spacer(Modifier.width(12.dp))
                Text(c.label, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                val v = values.getValue(c)
                TallyField(v.value, { v.value = it }, cur, Modifier.width(132.dp), number = true, error = amountError(v.value, parseAmount(v.value)))
            }
        }
        Spacer(Modifier.height(20.dp))
        PrimaryButton("Save budgets", {
            scope.launch {
                values.forEach { (c, v) -> tally.repo?.setBudget(c, parseAmount(v.value)?.let { it * com.chanuka.tally.domain.Display.qarPer }) }
                snackbar.showSnackbar("Budgets saved")
            }
            onDismiss()
        }, Modifier.fillMaxWidth())
    }
}

/** Paste the DeepSeek key. It is checked with DeepSeek first, then stored encrypted on this phone. */
@Composable
fun DeepSeekKeySheet(onDismiss: () -> Unit) {
    val tally = LocalTally.current
    val scope = com.chanuka.tally.ui.rememberAppScope()
    val snackbar = LocalSnackbar.current
    var key by remember { mutableStateOf("") }
    var checking by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    TallySheet(onDismiss) {
        SheetTitle("DeepSeek key", "Tally uses your own DeepSeek key to read unclear receipts and write the monthly summary.")
        when (val ai = tally.ai) {
            is AiState.Ready -> TallyBanner("Key saved", "It's stored encrypted on this phone and never backed up.", BannerKind.Success)
            is AiState.Problem -> TallyBanner("The key stopped working", ai.message, BannerKind.Error)
            AiState.NoKey -> TallyBanner("No key yet", "Get one at platform.deepseek.com, under API keys.", BannerKind.Info)
        }
        Spacer(Modifier.height(16.dp))
        TallyField(key, { key = it; problem = null }, "Paste your key", secret = true, hint = "sk-…", error = problem)
        Spacer(Modifier.height(8.dp))
        Text(
            "Only the parts needed are sent: an unclear receipt with card numbers hidden, or monthly totals. Never your whole inbox.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(20.dp))
        PrimaryButton(if (checking) "Checking with DeepSeek…" else "Check and save", {
            checking = true
            scope.launch {
                val err = tally.repo?.setDeepSeekKey(key)
                checking = false
                if (err == null) { snackbar.showSnackbar("DeepSeek key saved"); onDismiss() } else problem = err
            }
        }, Modifier.fillMaxWidth(), enabled = key.isNotBlank() && !checking)
        if (tally.ai !is AiState.NoKey) {
            Spacer(Modifier.height(8.dp))
            SecondaryButton("Remove key", { tally.repo?.removeDeepSeekKey(); onDismiss() }, Modifier.fillMaxWidth())
        }
    }
}

/**
 * Settings > Test DeepSeek: sends Tally's made-up sample emails through your key, the same way a real receipt
 * is read, and shows for each one whether DeepSeek read it right. Nothing from your inbox is used.
 */
@Composable
fun DeepSeekTestSheet(onDismiss: () -> Unit) {
    val tally = LocalTally.current
    val c = com.chanuka.tally.ui.theme.LocalTallyColors.current
    val scope = com.chanuka.tally.ui.rememberAppScope()
    val results = remember { androidx.compose.runtime.mutableStateListOf<com.chanuka.tally.data.TallyRepository.AiTestResult>() }
    var running by remember { mutableStateOf(false) }
    val total = com.chanuka.tally.domain.ai.SampleReceipts.all.size
    TallySheet(onDismiss) {
        SheetTitle("Test DeepSeek", "Tally sends $total made-up emails (receipts, a refund, a promotion and others) to DeepSeek with your key and checks each answer. Your Gmail isn't used.")
        if (tally.ai is AiState.NoKey) {
            TallyBanner("Add your DeepSeek key first", "Paste it under Settings > DeepSeek key, then come back here.", BannerKind.Info)
        } else {
            val right = results.count { it.problems.isEmpty() }
            when {
                running -> TallyBanner("Checking ${results.size + 1} of $total", "Each email takes a few seconds.", BannerKind.Info)
                results.size == total && right == total -> TallyBanner("DeepSeek read all $total correctly", "Amounts, currencies, shops, categories, renewals and websites all matched.", BannerKind.Success)
                results.isNotEmpty() -> TallyBanner("$right of ${results.size} read correctly", "The ones marked below were read differently from the right answer.", BannerKind.Warning)
            }
            Spacer(Modifier.height(12.dp))
            results.forEach { r ->
                val ok = r.problems.isEmpty()
                com.chanuka.tally.ui.components.ListRow(
                    r.sample.title,
                    subtitle = if (ok) r.read else r.problems.joinToString("; "),
                    subtitleColor = if (ok) null else c.dangerInk,
                    leading = {
                        com.chanuka.tally.ui.components.IconTile(if (ok) com.chanuka.tally.ui.theme.Lucide.CircleCheck else com.chanuka.tally.ui.theme.Lucide.X)
                    },
                )
            }
            Spacer(Modifier.height(16.dp))
            PrimaryButton(if (running) "Checking…" else if (results.isEmpty()) "Run the test" else "Run it again", {
                results.clear(); running = true
                scope.launch {
                    tally.repo?.testDeepSeek(onResult = { r -> results += r })
                    running = false
                }
            }, Modifier.fillMaxWidth(), enabled = !running)
        }
    }
}

/** Move a purchase to another category, optionally for every purchase from that merchant. */
@Composable
fun ChangeCategorySheet(p: Purchase, onDismiss: () -> Unit) {
    val tally = LocalTally.current
    val scope = com.chanuka.tally.ui.rememberAppScope()
    val snackbar = LocalSnackbar.current
    var pick by remember { mutableStateOf(p.category) }
    var always by remember { mutableStateOf(true) }
    TallySheet(onDismiss) {
        SheetTitle("Category for ${p.merchant}")
        CategoryChoices(pick) { pick = it }
        Spacer(Modifier.height(16.dp))
        SwitchLine("Always use this for ${p.merchant}", "Past and future purchases from here move too", always) { always = it }
        Spacer(Modifier.height(20.dp))
        PrimaryButton("Save", {
            scope.launch {
                tally.repo?.setCategory(p, pick, always)
                snackbar.showSnackbar("Moved to ${pick.label}")
            }
            onDismiss()
        }, Modifier.fillMaxWidth())
    }
}

/** Says what an ATM withdrawal was spent on. Whatever isn't split stays in the cash wallet. */
@Composable
fun SplitCashSheet(w: Purchase, onDismiss: () -> Unit) {
    val tally = LocalTally.current
    val scope = com.chanuka.tally.ui.rememberAppScope()
    val snackbar = LocalSnackbar.current
    val parts = remember { mutableStateListOf<Pair<Category, String>>(Category.Food to "") }
    val used = parts.sumOf { parseAmount(it.second) ?: 0.0 }
    val left = w.amount - used
    TallySheet(onDismiss) {
        SheetTitle("Split ${formatQar(w.amount)} cash", "What did you spend it on? Anything left stays in your cash wallet.")
        parts.forEachIndexed { i, (c, v) ->
            if (i > 0) ThinDivider(Modifier.padding(vertical = 8.dp))
            CategoryChoices(c) { parts[i] = it to v }
            Spacer(Modifier.height(8.dp))
            TallyField(v, { parts[i] = c to it }, "Amount in QAR", number = true, error = amountError(v, parseAmount(v)))
        }
        Spacer(Modifier.height(8.dp))
        SecondaryButton("Add another part", { parts.add(Category.Transport to "") }, Modifier.fillMaxWidth())
        Spacer(Modifier.height(2.dp))
        Text(
            if (left >= 0) "${formatQar(left)} stays in your cash wallet" else "That's ${formatQar(-left)} more than you took out",
            style = MaterialTheme.typography.bodyMedium,
            color = if (left >= 0) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
        )
        Spacer(Modifier.height(20.dp))
        PrimaryButton("Save split", {
            scope.launch {
                tally.repo?.splitWithdrawal(w, parts.mapNotNull { (c, v) -> parseAmount(v)?.let { c to it } })
                snackbar.showSnackbar("Cash split saved")
            }
            onDismiss()
        }, Modifier.fillMaxWidth(), enabled = used > 0 && left >= -0.001)
    }
}
