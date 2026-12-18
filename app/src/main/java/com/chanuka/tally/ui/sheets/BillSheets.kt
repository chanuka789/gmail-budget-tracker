package com.chanuka.tally.ui.sheets

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.chanuka.tally.domain.Bill
import com.chanuka.tally.ui.LocalSnackbar
import com.chanuka.tally.ui.LocalTally
import com.chanuka.tally.ui.components.PrimaryButton
import com.chanuka.tally.ui.components.SecondaryButton
import com.chanuka.tally.ui.components.TallySheet
import com.chanuka.tally.ui.theme.LocalTallyColors
import kotlinx.coroutines.launch
import java.time.LocalDate

private fun fmt(v: Double) = if (v == 0.0) "" else if (v % 1.0 == 0.0) "%.0f".format(v) else "%.2f".format(v)

/** Add or edit a bill, with how often it comes and how early the reminder is. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun BillSheet(existing: Bill?, onDismiss: () -> Unit) {
    val tally = LocalTally.current
    val scope = rememberCoroutineScope()
    val snackbar = LocalSnackbar.current
    var name by remember { mutableStateOf(existing?.name ?: "") }
    var amount by remember { mutableStateOf(existing?.let { fmt(it.amount) } ?: "") }
    var currency by remember { mutableStateOf(existing?.currency ?: com.chanuka.tally.domain.Display.currency) }
    var due by remember { mutableStateOf(existing?.due ?: LocalDate.now().plusDays(7)) }
    var repeat by remember { mutableStateOf(existing?.repeat ?: "Monthly") }
    var days by remember { mutableStateOf(existing?.remindDaysBefore ?: 3) }
    var tried by remember { mutableStateOf(false) }
    val v = parseAmount(amount)
    val missing = when { name.isBlank() -> "Add the bill's name."; v == null -> "Add the amount."; else -> null }

    TallySheet(onDismiss) {
        SheetTitle(if (existing == null) "Add a bill" else existing.name, "Tally reminds you before it's due. It never pays anything for you.")
        TallyField(name, { name = it }, "Name", hint = "e.g. Rent or Kahramaa")
        Spacer(Modifier.height(2.dp))
        TallyField(amount, { amount = it }, "Amount", number = true, error = amountError(amount, v))
        FieldLabel("Currency")
        CurrencyChoices(currency) { currency = it }
        Spacer(Modifier.height(10.dp))
        DateLine("Next due", due) { due = it }
        FieldLabel("Repeats")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Monthly", "Yearly", "Once").forEach { r -> Choice(r, repeat == r, { repeat = r }) }
        }
        FieldLabel("Remind me")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(1, 3, 5, 7).forEach { d -> Choice(if (d == 1) "1 day before" else "$d days before", days == d, { days = d }) }
        }
        Spacer(Modifier.height(24.dp))
        PrimaryButton("Save", {
            tried = true
            if (missing != null) return@PrimaryButton
            val b = Bill(existing?.id ?: 0, name.trim(), v ?: 0.0, currency, due, repeat, days, company = existing?.company ?: tally.isCompany)
            scope.launch { tally.repo?.saveBill(b); snackbar.showSnackbar("Saved ${b.name}") }
            onDismiss()
        }, Modifier.fillMaxWidth())
        MissingNote(if (tried) missing else null)
        if (existing != null) {
            Spacer(Modifier.height(8.dp))
            SecondaryButton(if (existing.repeat == "Once") "Paid" else "Paid, move to the next one", {
                scope.launch { tally.repo?.billPaid(existing); snackbar.showSnackbar("Marked as paid") }
                onDismiss()
            }, Modifier.fillMaxWidth())
            Spacer(Modifier.height(8.dp))
            SecondaryButton("Remove", {
                scope.launch { tally.repo?.deleteBill(existing) }
                onDismiss()
            }, Modifier.fillMaxWidth(), danger = true)
        }
    }
}

/** The company side's own settings: its name, its usual currency, its registration number, and merchants that always go there. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun CompanySettingsSheet(onDismiss: () -> Unit) {
    val tally = LocalTally.current
    val c = LocalTallyColors.current
    val snackbar = LocalSnackbar.current
    val scope = rememberCoroutineScope()
    val info = tally.company
    var name by remember { mutableStateOf(info.name) }
    var currency by remember { mutableStateOf(info.currency) }
    var reg by remember { mutableStateOf(info.registration) }
    TallySheet(onDismiss) {
        SheetTitle("Company", "Company money is kept apart from yours. Switch sides at the top of Home.")
        TallyField(name, { name = it.take(40) }, "Company name", hint = "e.g. QSGS")
        Spacer(Modifier.height(2.dp))
        TallyField(reg, { reg = it.take(40) }, "Registration number", hint = "Optional, shows on exports")
        FieldLabel("Usual currency")
        CurrencyChoices(currency) { currency = it }
        if (info.alwaysCompany.isNotEmpty()) {
            FieldLabel("Always go to the company")
            Text("Tap one to stop it going there by itself.", style = MaterialTheme.typography.bodyMedium, color = c.soft)
            Spacer(Modifier.height(8.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                info.alwaysCompany.sorted().forEach { m ->
                    Choice("$m  ×", true, { tally.repo?.forgetCompanyMerchant(m); scope.launch { snackbar.showSnackbar("$m stays where you put each payment") } })
                }
            }
        }
        Spacer(Modifier.height(24.dp))
        PrimaryButton("Save", {
            tally.repo?.setCompanyInfo(name, currency, reg)
            scope.launch { snackbar.showSnackbar("Saved") }
            onDismiss()
        }, Modifier.fillMaxWidth())
    }
}
