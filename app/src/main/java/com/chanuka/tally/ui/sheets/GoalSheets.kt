package com.chanuka.tally.ui.sheets

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.chanuka.tally.domain.Display
import com.chanuka.tally.domain.SavingsGoal
import com.chanuka.tally.ui.LocalSnackbar
import com.chanuka.tally.ui.LocalTally
import com.chanuka.tally.ui.components.PrimaryButton
import com.chanuka.tally.ui.components.SecondaryButton
import com.chanuka.tally.ui.components.TallySheet
import com.chanuka.tally.ui.components.exact
import com.chanuka.tally.ui.theme.LocalTallyColors
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit

/** Set, change or remove the savings goal. Amounts are typed in the shown currency and kept in QAR. */
@Composable
fun SavingsGoalSheet(onDismiss: () -> Unit) {
    val tally = LocalTally.current
    val c = LocalTallyColors.current
    val snackbar = LocalSnackbar.current
    val scope = com.chanuka.tally.ui.rememberAppScope()
    val now = tally.goal
    val cur = Display.currency
    var name by remember { mutableStateOf(now?.name ?: "") }
    var target by remember { mutableStateOf(now?.let { exact(Display.of(it.target)).replace(",", "") } ?: "") }
    var saved by remember { mutableStateOf(now?.let { if (it.startSaved > 0) exact(Display.of(it.startSaved)).replace(",", "") else "" } ?: "") }
    var by by remember { mutableStateOf(now?.by ?: LocalDate.now().plusMonths(12)) }
    val t = parseAmount(target)
    val s = if (saved.isBlank()) 0.0 else parseAmount(saved)
    val months = ChronoUnit.MONTHS.between(YearMonth.now(), YearMonth.from(by)).coerceAtLeast(1)
    TallySheet(onDismiss) {
        SheetTitle("Savings goal", "Tally counts your income from Accounts, minus what you spend, to see if you're on pace.")
        TallyField(name, { name = it }, "What it's for", hint = "Like a trip home")
        TallyField(target, { target = it }, "Amount ($cur)", number = true, error = amountError(target, t))
        TallyField(saved, { saved = it }, "Saved already ($cur), optional", number = true, error = if (saved.isNotBlank()) amountError(saved, s) else null)
        DateLine("By", by) { by = if (it.isAfter(LocalDate.now())) it else LocalDate.now().plusMonths(1) }
        if (t != null && s != null) {
            Spacer(Modifier.height(12.dp))
            Text(
                "That's about $cur ${exact(((t - s).coerceAtLeast(0.0)) / months)} a month for $months ${if (months == 1L) "month" else "months"}.",
                style = MaterialTheme.typography.bodyMedium, color = c.soft,
            )
        }
        if (tally.incomes.isEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text("Add your salary in Accounts so Tally can see money coming in.", style = MaterialTheme.typography.bodyMedium, color = c.warnInk)
        }
        Spacer(Modifier.height(20.dp))
        PrimaryButton("Save goal", {
            val goal = SavingsGoal(name.trim().ifBlank { "Savings" }, t!! * Display.qarPer, now?.start ?: LocalDate.now(), by, (s ?: 0.0) * Display.qarPer)
            tally.repo?.setGoal(goal)
            scope.launch { snackbar.showSnackbar("Savings goal saved") }
            onDismiss()
        }, Modifier.fillMaxWidth(), enabled = t != null && t > 0 && s != null)
        if (now != null) {
            Spacer(Modifier.height(8.dp))
            SecondaryButton("Remove goal", { tally.repo?.setGoal(null); onDismiss() }, Modifier.fillMaxWidth(), danger = true)
        }
    }
}

/** The currency every amount in Tally is shown in. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ShownCurrencySheet(onDismiss: () -> Unit) {
    val tally = LocalTally.current
    val c = LocalTallyColors.current
    val list = listOf("QAR", "USD", "LKR", "AED", "EUR", "GBP", "SAR", "KWD", "OMR", "BHD", "INR")
    TallySheet(onDismiss) {
        SheetTitle("Show amounts in", "Every total, budget and chart is changed to this currency with today's rates. Your payments keep their own currency too.")
        Spacer(Modifier.height(12.dp))
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            list.forEach { code ->
                Choice(code, tally.prefs.mainCurrency == code, { tally.repo?.setMainCurrency(code); onDismiss() })
            }
        }
        Spacer(Modifier.height(10.dp))
        Text("Rates come from a daily feed; you can set your own in Currencies.", style = MaterialTheme.typography.bodySmall, color = c.soft)
    }
}

/** Set, change or remove how much to save every month, on the side you're looking at. Typed in the shown currency, kept in QAR. */
@Composable
fun MonthlySavingSheet(onDismiss: () -> Unit) {
    val tally = LocalTally.current
    val c = LocalTallyColors.current
    val snackbar = LocalSnackbar.current
    val scope = com.chanuka.tally.ui.rememberAppScope()
    val now = tally.monthlyGoal
    val cur = Display.currency
    var amount by remember { mutableStateOf(now?.let { exact(Display.of(it)).replace(",", "") } ?: "") }
    val a = parseAmount(amount)
    TallySheet(onDismiss) {
        SheetTitle("Save each month", "Tally counts this month's money in, minus what you spend, and shows if you're keeping this amount.")
        TallyField(amount, { amount = it }, "Amount each month ($cur)", number = true, error = amountError(amount, a))
        if (tally.incomes.isEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text("Add your salary in Accounts so Tally can see money coming in.", style = MaterialTheme.typography.bodyMedium, color = c.warnInk)
        }
        Spacer(Modifier.height(20.dp))
        PrimaryButton("Save", {
            tally.repo?.setMonthlyGoal(tally.book, a!! * Display.qarPer)
            scope.launch { snackbar.showSnackbar("You'll save $cur ${exact(a!!)} each month") }
            onDismiss()
        }, Modifier.fillMaxWidth(), enabled = a != null && a > 0)
        if (now != null) {
            Spacer(Modifier.height(8.dp))
            SecondaryButton("Remove", { tally.repo?.setMonthlyGoal(tally.book, null); onDismiss() }, Modifier.fillMaxWidth(), danger = true)
        }
    }
}
