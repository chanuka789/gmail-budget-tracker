@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.chanuka.tally.ui.sheets

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import com.chanuka.tally.ui.theme.LocalTallyColors
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.chanuka.tally.data.rates.RatesClient
import com.chanuka.tally.domain.Account
import com.chanuka.tally.domain.AccountKind
import com.chanuka.tally.domain.Category
import com.chanuka.tally.domain.Currency
import com.chanuka.tally.domain.Deposit
import com.chanuka.tally.domain.Income
import com.chanuka.tally.domain.InterestType
import com.chanuka.tally.domain.Money
import com.chanuka.tally.domain.Subscription
import com.chanuka.tally.domain.SubscriptionFinder
import com.chanuka.tally.ui.LocalSnackbar
import com.chanuka.tally.ui.LocalTally
import com.chanuka.tally.ui.components.PrimaryButton
import com.chanuka.tally.ui.components.SecondaryButton
import com.chanuka.tally.ui.components.TallyDialog
import com.chanuka.tally.ui.components.TallySheet
import com.chanuka.tally.ui.components.MerchantDomains
import kotlinx.coroutines.launch
import java.time.LocalDate

private fun fmt(v: Double) = if (v == 0.0) "" else if (v % 1.0 == 0.0) "%.0f".format(v) else "%.2f".format(v)

/** Add or edit a bank account or the cash wallet, with its balance on a date. */
@Composable
fun AccountSheet(existing: Account?, onDismiss: () -> Unit) {
    val tally = LocalTally.current
    val scope = com.chanuka.tally.ui.rememberAppScope()
    val snackbar = LocalSnackbar.current
    val isCash = existing?.kind == AccountKind.Cash
    var name by remember { mutableStateOf(existing?.name ?: "") }
    var currency by remember { mutableStateOf(existing?.currency ?: "QAR") }
    var balance by remember { mutableStateOf(existing?.let { fmt(it.openingBalance) } ?: "") }
    var date by remember { mutableStateOf(existing?.openingDate ?: LocalDate.now()) }
    var last4 by remember { mutableStateOf(existing?.cardLast4 ?: "") }
    // The first bank account of its kind is the main one unless you say otherwise.
    val zoneNow = if (currency == "LKR") "LKR" else "QA"
    val hasMain = tally.allAccounts.any { it.primary && it.zone == zoneNow && it.company == (existing?.company ?: tally.isCompany) && it.id != existing?.id }
    var primary by remember(zoneNow) { mutableStateOf(existing?.primary ?: !hasMain) }
    var real by remember { mutableStateOf("") }
    var confirmDelete by remember { mutableStateOf(false) }
    // A balance can be zero or below zero (an overdraft).
    val opening = com.chanuka.tally.domain.Amounts.read(balance, allowZero = true, allowNegative = true)
    var tried by remember { mutableStateOf(false) }

    TallySheet(onDismiss) {
        SheetTitle(
            if (isCash) "Cash wallet" else if (existing == null) (if (tally.isCompany) "Add a ${tally.company.shownName} bank account" else "Add a bank account") else "Edit account",
            "Type the balance on a day you know it. Tally adds salary and takes away spending from then on. It never connects to your bank.",
        )
        if (!isCash) {
            TallyField(name, { name = it }, "Name", hint = "e.g. CBQ salary account", error = if (tried && name.isBlank()) "Give the account a name" else null)
            Spacer(Modifier.height(2.dp))
        }
        FieldLabel("Currency")
        CurrencyChoices(currency) { currency = it }
        Spacer(Modifier.height(2.dp))
        TallyField(balance, { balance = it }, if (isCash) "Cash you have" else "Balance", number = true,
            error = amountError(balance, opening) ?: if (tried && balance.isBlank()) "Type the balance, like 258.67" else null)
        Spacer(Modifier.height(2.dp))
        DateLine("Balance on", date) { date = it }
        if (!isCash) {
            Spacer(Modifier.height(2.dp))
            TallyField(last4, { last4 = it.filter(Char::isDigit).take(4) }, "Card's last 4 digits (optional)", number = true,
                hint = "Card spends from receipts then count here")
            Spacer(Modifier.height(4.dp))
            SwitchLine(
                "Main account",
                if (currency == "LKR") "Every LKR payment with no card number comes off this account, like transfers home and Sri Lankan bank emails."
                else "Every QAR or USD payment with no card number comes off this account, like CBQ emails and shop receipts.",
                primary, { primary = it },
            )
            if (hasMain && primary) Text(
                "Your other main ${if (currency == "LKR") "LKR" else "QAR and USD"} account stops being the main one.",
                style = MaterialTheme.typography.bodyMedium, color = com.chanuka.tally.ui.theme.LocalTallyColors.current.soft,
            )
        }
        if (existing != null && existing.id > 0) {
            Spacer(Modifier.height(8.dp))
            val now = tally.balance(existing)
            TallyField(real, { real = it }, "Correct the balance (optional)", number = true,
                hint = "Tally has ${existing.currency} ${"%,.2f".format(now)}. Type what your bank shows today and Tally matches it.")
        }
        Spacer(Modifier.height(24.dp))
        // Save always responds: if something is missing, the box says what.
        PrimaryButton("Save", {
            tried = true
            if (opening == null || (!isCash && name.isBlank())) return@PrimaryButton
            val a = Account(existing?.id ?: 0, if (isCash) "Cash wallet" else name.trim(), existing?.kind ?: AccountKind.Bank,
                currency, opening, date, last4.takeIf { it.length == 4 }, company = existing?.company ?: tally.isCompany,
                primary = !isCash && primary)
            val realBalance = com.chanuka.tally.domain.Amounts.read(real, allowZero = true, allowNegative = true)
            scope.launch {
                val id = tally.repo?.saveAccount(a) ?: a.id
                val saved = a.copy(id = id)
                if (!isCash) tally.repo?.setPrimary(saved, primary)
                // Last, once the account and its main setting are saved, so the bank's number is matched exactly.
                if (realBalance != null && existing != null) tally.repo?.correctBalance(id, realBalance)
                snackbar.showSnackbar(if (realBalance != null) "Saved ${a.name} at ${a.currency} ${"%,.2f".format(realBalance)}" else "Saved ${a.name}")
            }
            onDismiss()
        }, Modifier.fillMaxWidth())
        if (existing != null && !isCash && existing.id > 0) {
            Spacer(Modifier.height(8.dp))
            SecondaryButton("Delete account", { confirmDelete = true }, Modifier.fillMaxWidth())
        }
    }
    if (confirmDelete && existing != null) {
        TallyDialog(
            title = "Delete ${existing.name}?",
            text = "Its purchases stay. Salary set to land here will stop counting.",
            confirmText = "Delete",
            onConfirm = { scope.launch { tally.repo?.deleteAccount(existing) }; confirmDelete = false; onDismiss() },
            onDismiss = { confirmDelete = false },
            destructive = true,
        )
    }
}

@Composable
fun DepositSheet(existing: Deposit?, onDismiss: () -> Unit) {
    val tally = LocalTally.current
    val scope = com.chanuka.tally.ui.rememberAppScope()
    var bank by remember { mutableStateOf(existing?.bank ?: "") }
    var currency by remember { mutableStateOf(existing?.currency ?: "QAR") }
    var principal by remember { mutableStateOf(existing?.let { fmt(it.principal) } ?: "") }
    var rate by remember { mutableStateOf(existing?.let { fmt(it.ratePercent) } ?: "") }
    var start by remember { mutableStateOf(existing?.start ?: LocalDate.now()) }
    var end by remember { mutableStateOf(existing?.maturity ?: LocalDate.now().plusYears(1)) }
    var type by remember { mutableStateOf(existing?.interestType ?: InterestType.AtMaturity) }
    // Where the money came from: an account (its balance drops on the start date) or none (an older deposit). You pick.
    val sources = tally.allAccounts.filter { !it.company }
    var from by remember { mutableStateOf<Long?>(existing?.let { it.fromAccountId ?: NO_DEDUCTION }) }
    val p = parseAmount(principal)
    val r = com.chanuka.tally.domain.Amounts.read(rate, allowZero = true)?.takeIf { it in 0.0..100.0 }
    val preview = if (p != null && r != null && end.isAfter(start)) Deposit(0, bank, currency, p, r, start, end, type) else null
    var tried by remember { mutableStateOf(false) }
    val missing = when {
        bank.isBlank() -> "Add the bank's name."
        p == null -> "Add the amount deposited."
        r == null -> "Add the interest rate, between 0 and 100."
        !end.isAfter(start) -> "The maturity date has to be after the start date."
        from == null -> "Pick where the money came from."
        else -> null
    }

    TallySheet(onDismiss) {
        SheetTitle(if (existing == null) "Add a fixed deposit" else "Edit deposit", "It's kept under Accounts, not as a payment. You get a reminder a week before it matures.")
        TallyField(bank, { bank = it }, "Bank", hint = "e.g. CBQ")
        Spacer(Modifier.height(2.dp))
        FieldLabel("Currency")
        CurrencyChoices(currency) { currency = it }
        Spacer(Modifier.height(2.dp))
        TallyField(principal, { principal = it }, "Amount deposited", number = true, error = amountError(principal, p))
        Spacer(Modifier.height(2.dp))
        TallyField(rate, { rate = it }, "Interest rate, % a year", number = true, error = if (rate.isNotBlank() && r == null) "Type a rate between 0 and 100" else null)
        Spacer(Modifier.height(2.dp))
        DateLine("Start date", start) { start = it }
        Spacer(Modifier.height(2.dp))
        DateLine("Maturity date", end) { end = it }
        Spacer(Modifier.height(2.dp))
        FieldLabel("Interest")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            InterestType.entries.forEach { t -> Choice(t.label, t == type, { type = t }) }
        }
        Spacer(Modifier.height(2.dp))
        FieldLabel("Money came from")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            sources.forEach { a -> Choice(a.name, from == a.id, { from = a.id }) }
            Choice("No deduction", from == NO_DEDUCTION, { from = NO_DEDUCTION })
        }
        Text(
            when (val f = from) {
                null -> "Tally takes the amount off the account you pick, on the start date."
                NO_DEDUCTION -> "No balance changes. Pick this for an older deposit your balances already leave out."
                else -> "${sources.firstOrNull { it.id == f }?.name ?: "That account"} goes down by the amount on the start date."
            },
            style = MaterialTheme.typography.bodySmall, color = LocalTallyColors.current.soft, modifier = Modifier.padding(top = 6.dp),
        )
        if (preview != null) {
            Spacer(Modifier.height(2.dp))
            Text(
                "At maturity: about $currency ${"%,.0f".format(Money.atMaturity(preview))}",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Spacer(Modifier.height(24.dp))
        PrimaryButton("Save", {
            tried = true
            if (missing != null) return@PrimaryButton
            val d = Deposit(existing?.id ?: 0, bank.trim(), currency, p ?: 0.0, r ?: 0.0, start, end, type, from?.takeIf { it != NO_DEDUCTION })
            scope.launch { tally.repo?.saveDeposit(d) }
            onDismiss()
        }, Modifier.fillMaxWidth())
        MissingNote(if (tried) missing else null)
        if (existing != null && existing.id > 0) {
            Spacer(Modifier.height(8.dp))
            SecondaryButton("Delete deposit", { scope.launch { tally.repo?.deleteDeposit(existing) }; onDismiss() }, Modifier.fillMaxWidth())
        }
    }
}

/** "No deduction" on a deposit: no account's balance changes. */
private const val NO_DEDUCTION = -2L

/** Salary or other money that comes in every month. */
@Composable
fun IncomeSheet(existing: Income?, onDismiss: () -> Unit) {
    val tally = LocalTally.current
    val scope = com.chanuka.tally.ui.rememberAppScope()
    val banks = tally.accounts.filter { it.id > 0 }
    var name by remember { mutableStateOf(existing?.name ?: "Salary") }
    var amount by remember { mutableStateOf(existing?.let { fmt(it.amount) } ?: "") }
    var currency by remember { mutableStateOf(existing?.currency ?: "QAR") }
    var payDay by remember { mutableStateOf(existing?.payDay?.toString() ?: "") }
    var account by remember { mutableStateOf(existing?.accountId ?: banks.firstOrNull { it.kind == AccountKind.Bank }?.id) }
    var repeats by remember { mutableStateOf(existing?.repeatsMonthly ?: true) }
    var start by remember { mutableStateOf(existing?.start ?: LocalDate.now()) }
    val v = parseAmount(amount)
    val day = payDay.toIntOrNull()?.takeIf { it in 1..31 }
    var tried by remember { mutableStateOf(false) }
    val missing = when {
        v == null -> "Add the amount you get."
        day == null -> "Add the pay day, from 1 to 31."
        account == null -> "Add a bank account first, then choose where it goes."
        else -> null
    }

    TallySheet(onDismiss) {
        SheetTitle(if (existing == null) "Add salary or income" else "Edit income", "It's added to the account on its pay day.")
        TallyField(name, { name = it }, "Name")
        Spacer(Modifier.height(2.dp))
        TallyField(amount, { amount = it }, "Amount after deductions", number = true, error = amountError(amount, v))
        Spacer(Modifier.height(2.dp))
        CurrencyChoices(currency) { currency = it }
        Spacer(Modifier.height(2.dp))
        TallyField(payDay, { payDay = it.filter(Char::isDigit).take(2) }, "Pay day (1 to 31)", number = true,
            hint = "A short month uses its last day")
        Spacer(Modifier.height(2.dp))
        DateLine("Counting from", start) { start = it }
        Spacer(Modifier.height(2.dp))
        FieldLabel("Goes into")
        if (banks.isEmpty()) {
            Text("Add a bank account first, so Tally knows where your salary lands.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                banks.forEach { a -> Choice(a.name, account == a.id, { account = a.id }) }
            }
        }
        Spacer(Modifier.height(2.dp))
        SwitchLine("Repeats every month", null, repeats) { repeats = it }
        Spacer(Modifier.height(24.dp))
        PrimaryButton("Save", {
            tried = true
            if (missing != null) return@PrimaryButton
            val i = Income(existing?.id ?: 0, name.trim().ifBlank { "Salary" }, v ?: 0.0, currency, day ?: 1, account, start, repeats, company = existing?.company ?: tally.isCompany)
            scope.launch { tally.repo?.saveIncome(i) }
            onDismiss()
        }, Modifier.fillMaxWidth())
        MissingNote(if (tried) missing else null)
        if (existing != null && existing.id > 0) {
            Spacer(Modifier.height(8.dp))
            SecondaryButton("Delete", { scope.launch { tally.repo?.deleteIncome(existing) }; onDismiss() }, Modifier.fillMaxWidth())
        }
    }
}

/** Add a subscription by hand, or edit or stop one Tally found. */
@Composable
fun SubscriptionSheet(existing: Subscription?, onDismiss: () -> Unit) {
    val tally = LocalTally.current
    val scope = com.chanuka.tally.ui.rememberAppScope()
    var name by remember { mutableStateOf(existing?.name ?: "") }
    var amount by remember { mutableStateOf(existing?.let { fmt(it.amount) } ?: "") }
    var currency by remember { mutableStateOf(existing?.currency ?: "QAR") }
    var cycle by remember { mutableStateOf(existing?.cycle ?: "Monthly") }
    var next by remember { mutableStateOf(existing?.nextRenewal ?: LocalDate.now().plusMonths(1)) }
    var category by remember { mutableStateOf(existing?.category ?: Category.Subscriptions) }
    var website by remember { mutableStateOf(existing?.domain ?: "") }
    val v = parseAmount(amount)
    var tried by remember { mutableStateOf(false) }
    val missing = when {
        name.isBlank() -> "Add the subscription's name."
        v == null -> "Add the price."
        else -> null
    }

    TallySheet(onDismiss) {
        SheetTitle(if (existing == null) "Add a subscription" else name, "You get a reminder 3 days before it renews.")
        TallyField(name, { name = it }, "Name", hint = "e.g. Netflix")
        Spacer(Modifier.height(2.dp))
        TallyField(amount, { amount = it }, "Price", number = true, error = amountError(amount, v))
        Spacer(Modifier.height(2.dp))
        CurrencyChoices(currency) { currency = it }
        Spacer(Modifier.height(2.dp))
        FieldLabel("Renews")
        CycleChoices(cycle) { cycle = it }
        Spacer(Modifier.height(2.dp))
        DateLine("Next renewal", next) { next = it }
        Spacer(Modifier.height(2.dp))
        FieldLabel("Category")
        CategoryChoices(category) { category = it }
        Spacer(Modifier.height(2.dp))
        TallyField(website, { website = it.trim().lowercase() }, "Website for the logo (optional)", hint = MerchantDomains.domainFor(name) ?: "e.g. netflix.com")
        Spacer(Modifier.height(24.dp))
        PrimaryButton("Save", {
            tried = true
            if (missing != null) return@PrimaryButton
            val s = Subscription(
                name = name.trim(), category = category,
                monthlyAmount = SubscriptionFinder.monthlyCost(Currency.toQar(v ?: 0.0, currency, tally.rates), cycle),
                nextRenewal = next, cycle = cycle, id = existing?.id ?: 0,
                domain = website.removePrefix("https://").removePrefix("http://").removePrefix("www.").substringBefore('/').ifBlank { null }, amount = v ?: 0.0, currency = currency, active = true,
                autoDetected = existing?.autoDetected ?: false,
                company = existing?.company ?: tally.isCompany,
            )
            scope.launch { tally.repo?.saveSubscription(s) }
            onDismiss()
        }, Modifier.fillMaxWidth())
        MissingNote(if (tried) missing else null)
        if (existing != null && existing.id > 0) {
            Spacer(Modifier.height(8.dp))
            SecondaryButton(if (existing.active) "Mark as cancelled" else "Mark as active", {
                scope.launch { tally.repo?.saveSubscription(existing.copy(active = !existing.active)) }
                onDismiss()
            }, Modifier.fillMaxWidth())
            Spacer(Modifier.height(8.dp))
            SecondaryButton("Remove from Tally", {
                scope.launch { tally.repo?.deleteSubscription(existing); tally.repo?.ignoreSubscription(existing.name) }
                onDismiss()
            }, Modifier.fillMaxWidth())
        }
    }
}

/** Today's rates, with a box to set your own. */
@Composable
fun RatesSheet(onDismiss: () -> Unit) {
    val tally = LocalTally.current
    val scope = com.chanuka.tally.ui.rememberAppScope()
    val snackbar = LocalSnackbar.current
    val boxes = remember { Currency.supported.filter { it != "QAR" }.associateWith { mutableStateOf("") } }
    TallySheet(onDismiss) {
        SheetTitle("Currencies", "QAR is your main currency. Other amounts are changed to QAR with daily rates.")
        Currency.supported.filter { it != "QAR" }.forEach { code ->
            val now = Currency.toQar(1.0, code, tally.rates)
            TallyField(boxes.getValue(code).value, { boxes.getValue(code).value = it }, "1 $code = %.4f QAR".format(now),
                number = true, hint = "Your own rate (optional)")
            Spacer(Modifier.height(8.dp))
        }
        Text("${RatesClient.CREDIT}. Updated once a day.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(20.dp))
        PrimaryButton("Save", {
            scope.launch {
                boxes.forEach { (code, box) -> com.chanuka.tally.domain.Amounts.read(box.value)?.let { tally.repo?.setManualRate(code, it) } }
                snackbar.showSnackbar("Rates saved")
            }
            onDismiss()
        }, Modifier.fillMaxWidth())
        Spacer(Modifier.height(8.dp))
        SecondaryButton("Use daily rates again", {
            scope.launch {
                Currency.supported.filter { it != "QAR" }.forEach { tally.repo?.setManualRate(it, null) }
                val err = tally.repo?.refreshRatesIfOld(force = true)
                snackbar.showSnackbar(err ?: "Today's rates loaded")
            }
            onDismiss()
        }, Modifier.fillMaxWidth())
    }
}
