package com.chanuka.tally.ui.home

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.chanuka.tally.domain.*
import com.chanuka.tally.ui.LocalTally
import com.chanuka.tally.ui.components.*
import com.chanuka.tally.ui.sheets.*
import com.chanuka.tally.ui.theme.LocalTallyColors
import com.chanuka.tally.ui.theme.Lucide
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.UUID
import kotlin.math.abs

private const val KEY = "vacations_v1"
private fun date(day: Long) = LocalDate.ofEpochDay(day).format(DateTimeFormatter.ofPattern("d MMM yyyy"))
private fun amt(value: Double) = "QAR " + String.format(java.util.Locale.US, "%,.2f", value)
private fun read(raw: String) = Json.decodeFromString<List<Vacation>>(raw)
private fun change(update: (Long) -> Unit): (LocalDate) -> Unit = { update(it.toEpochDay()) }

@Composable
fun VacationLink(open: () -> Unit) {
    val c = LocalTallyColors.current
    val prefs = LocalContext.current.getSharedPreferences("tally", 0)
    val next = remember { runCatching { read(prefs.getString(KEY, null) ?: "[]") }.getOrNull()
        ?.filter { it.end >= LocalDate.now().toEpochDay() }?.minByOrNull { it.start } }
    TallyCard(padding = 14.dp, onClick = open) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Lucide.MapPin, null, tint = c.accent)
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text("Vacation planner", color = c.ink, style = MaterialTheme.typography.titleMedium)
                Text(next?.let { it.place + " · " + it.status() } ?: "Plan a trip and start saving", color = c.soft)
            }
            Icon(Lucide.ChevronRight, null, tint = c.soft)
        }
    }
}

@Composable
private fun Figure(label: String, value: String) {
    val c = LocalTallyColors.current
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, Modifier.weight(1f), color = c.soft)
        Text(value, color = c.ink, style = MaterialTheme.typography.titleSmall)
    }
}

@Composable
private fun Heading(title: String, action: String, click: () -> Unit) {
    val c = LocalTallyColors.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, color = c.ink)
        TextButton(onClick = click) { Text(action, color = c.accent) }
    }
}

@Composable
fun VacationScreen(back: () -> Unit) {
    val c = LocalTallyColors.current
    val prefs = LocalContext.current.getSharedPreferences("tally", 0)
    val initial = remember { runCatching { read(prefs.getString(KEY, null) ?: "[]") }.getOrNull() }
    if (initial == null) {
        TallyCard { Text("Saved trips could not be read. Your data is unchanged."); SecondaryButton("Back", back) }
        return
    }
    var trips by remember { mutableStateOf(initial) }
    val today = LocalDate.now().toEpochDay()
    var selected by rememberSaveable { mutableStateOf(trips.filter { it.end >= today }.minByOrNull { it.start }?.id) }
    val t = trips.find { it.id == selected } ?: trips.firstOrNull()
    var sheet by rememberSaveable { mutableStateOf("") }
    var index by rememberSaveable { mutableIntStateOf(-1) }
    val close = { sheet = "" }
    fun save(list: List<Vacation>) {
        prefs.edit().putString(KEY, Json.encodeToString(list)).apply()
        trips = list
    }
    fun put(v: Vacation) {
        save(if (trips.any { it.id == v.id }) trips.map { if (it.id == v.id) v else it } else trips + v)
        selected = v.id
    }
    val all = LocalTally.current.allPurchases
    val linked = remember(t, all) { t?.linked(all).orEmpty() }
    val spent = linked.sumOf { it.amount }
    LazyColumn(Modifier.fillMaxSize().widthIn(max = Tally.MaxWidth), contentPadding = PaddingValues(17.dp, 24.dp, 17.dp, 60.dp),
        verticalArrangement = Arrangement.spacedBy(Tally.Gap)) {
        item {
            ScreenTitle("Vacations", eyebrow = "Personal planner", leading = { CircleButton(Lucide.ArrowLeft, "Back", back) }) {
                CircleButton(Lucide.Plus, "New trip", { sheet = "new" })
            }
        }
        if (t == null) item {
            TallyCard {
                Text("Where to next?", style = MaterialTheme.typography.headlineMedium, color = c.ink)
                Text("Choose your dates, set a budget and build a daily itinerary. Link payments as you book.", Modifier.padding(vertical = 16.dp), color = c.soft)
                PrimaryButton("Plan a vacation", { sheet = "new" }, Modifier.fillMaxWidth())
            }
        } else {
            if (trips.size > 1) item {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    trips.forEach { v -> Choice(v.place + " · " + date(v.start), v.id == t.id, { selected = v.id }) }
                }
            }
            item {
                TallyCard {
                    Text(t.status(), color = c.accent, style = MaterialTheme.typography.labelLarge)
                    Heading(t.place, "Edit trip") { sheet = "edit" }
                    Text(date(t.start) + " – " + date(t.end), color = c.ink)
                    Text("${t.days} days  ·  ${t.days - 1} nights  ·  ${t.people} travelling", color = c.soft)
                    if (t.notes.isNotBlank()) Text(t.notes, Modifier.padding(top = 12.dp), color = c.ink)
                }
            }
            item {
                TallyCard {
                    val left = t.budget - spent
                    Text(if (left < 0) "Over budget" else "Budget remaining", color = c.accent)
                    Text(amt(abs(left)), style = MaterialTheme.typography.headlineMedium, color = c.ink)
                    LinearProgressIndicator(progress = { (spent / t.budget).toFloat().coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp), color = c.ember, trackColor = c.soft.copy(alpha = 0.15f))
                    Figure("Total budget", amt(t.budget))
                    Figure("Paid", amt(spent))
                    Figure("Per traveller", amt(t.budget / t.people))
                    Figure("Daily budget", amt(t.budget / t.days))
                    ThinDivider()
                    Heading("Savings", "Update") { sheet = "edit" }
                    Figure("Saved, unspent", amt(t.saved))
                    val gap = t.remainingToSave(spent)
                    Figure("Still to save", amt(gap))
                    if (gap > 0 && today < t.start) Figure("Save per day until departure", amt(gap / (t.start - today)))
                    Text("Savings are a planning figure. No money moves between accounts.", color = c.soft, style = MaterialTheme.typography.bodySmall)
                }
            }
            item {
                TallyCard {
                    Heading("Itinerary", "+ Add plan") { index = -1; sheet = "plan" }
                    if (t.plans.isEmpty()) Text("Add flights, stays, meals or activities and their estimated costs.", color = c.soft)
                    t.plans.withIndex().sortedBy { it.value.day }.forEach { (i, p) ->
                        ThinDivider()
                        Column(Modifier.fillMaxWidth().clickable { index = i; sheet = "plan" }.padding(vertical = 9.dp)) {
                            Text(date(p.day) + "  ·  " + p.group, color = c.accent, style = MaterialTheme.typography.labelMedium)
                            Figure(p.title, amt(p.cost))
                            if (p.details.isNotBlank()) Text(p.details, color = c.ink)
                        }
                    }
                    if (t.plans.isNotEmpty()) {
                        ThinDivider()
                        Figure("Planned total", amt(t.planned))
                        t.plans.groupBy { it.group }.forEach { (group, rows) -> Figure(group, amt(rows.sumOf { it.cost })) }
                        Figure(if (t.planned > t.budget) "Over plan budget" else "Unallocated", amt(abs(t.budget - t.planned)))
                        Text("Tap a plan to edit it. Only linked payments count as paid.", color = c.soft, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            item {
                TallyCard {
                    Heading("Payments", "Link payments") { sheet = "pay" }
                    if (linked.isEmpty()) Text("Choose personal payments, including advance bookings.", color = c.soft)
                    linked.sortedBy { it.date }.forEach { Figure(it.merchant + " · " + date(it.date.toEpochDay()), amt(it.amount)) }
                }
            }
            item {
                TallyCard {
                    Heading("Checklist", "+ Add") { sheet = "task" }
                    Text("${t.packing.count { it.done }} of ${t.packing.size} ready", color = c.soft)
                    t.packing.forEachIndexed { i, task ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(task.done, { done -> put(t.copy(packing = t.packing.mapIndexed { j, row -> if (i == j) row.copy(done = done) else row })) })
                            Text(task.title, Modifier.weight(1f), color = c.ink)
                            TextButton(onClick = { put(t.copy(packing = t.packing.filterIndexed { j, _ -> j != i })) }) { Text("Remove", color = c.soft) }
                        }
                    }
                }
            }
            item { SecondaryButton("Delete trip", { sheet = "delete" }, Modifier.fillMaxWidth(), danger = true) }
        }
    }
    if (sheet == "new" || sheet == "edit") TripEditor(if (sheet == "new") null else t, close) { put(it); close() }
    if (t == null) return
    when (sheet) {
        "delete" -> TallySheet(close, "Delete " + t.place + "?", "The itinerary and checklist will be removed. All original payments stay in Tally.") {
            SecondaryButton("Delete this trip", { save(trips - t); selected = trips.firstOrNull()?.id; close() }, Modifier.fillMaxWidth(), danger = true)
            SecondaryButton("Cancel", close)
        }
        "task" -> TallySheet(close, "Add checklist item") {
            var title by rememberSaveable { mutableStateOf("") }
            TallyField(title, { title = it }, "What to pack or do")
            PrimaryButton("Add", { put(t.copy(packing = t.packing + PackingItem(title.trim()))); close() }, enabled = title.isNotBlank())
        }
        "plan" -> PlanEditor(t, index, close) { put(it); close() }
        "pay" -> TallySheet(close, "Link payments", "Select or clear payments from any date. Changes save immediately.") {
            var query by rememberSaveable { mutableStateOf("") }
            var limit by remember { mutableIntStateOf(20) }
            TallyField(query, { query = it; limit = 20 }, "Search merchant, note or amount")
            val choices = remember(all, trips, query) {
                val taken = trips.filter { it.id != t.id }.flatMap { it.payments }.toSet()
                searchPayments(all, all, query, null).filter { !it.company && !it.isWithdrawal && it.kind == MoveKind.Spend && it.id !in taken }
                    .sortedByDescending { it.date.toEpochDay() in t.start..t.end }
            }
            if (choices.isEmpty()) Text("No matching personal payments", color = c.soft)
            choices.take(limit).forEach { p ->
                SwitchLine(p.merchant, date(p.date.toEpochDay()) + " · " + amt(p.amount), p.id in t.payments) { on ->
                    put(t.copy(payments = if (on) t.payments + p.id else t.payments - p.id))
                }
            }
            if (choices.size > limit) SecondaryButton("Show more", { limit += 20 })
            PrimaryButton("Done", close)
        }
    }
}

@Composable
private fun TripEditor(old: Vacation?, close: () -> Unit, save: (Vacation) -> Unit) {
    val today = LocalDate.now().toEpochDay()
    var place by rememberSaveable { mutableStateOf(old?.place.orEmpty()) }
    var start by rememberSaveable { mutableLongStateOf(old?.start ?: today + 30) }
    var end by rememberSaveable { mutableLongStateOf(old?.end ?: start + 6) }
    var people by rememberSaveable { mutableStateOf(old?.people?.toString() ?: "1") }
    var budget by rememberSaveable { mutableStateOf(old?.budget?.toString().orEmpty()) }
    var saved by rememberSaveable { mutableStateOf(old?.saved?.toString().orEmpty()) }
    var notes by rememberSaveable { mutableStateOf(old?.notes.orEmpty()) }
    val count = people.toIntOrNull() ?: 0
    val total = Amounts.read(budget)
    val cash = Amounts.read(saved.ifBlank { "0" }, allowZero = true)
    val datesOk = start <= end && old?.plans.orEmpty().all { it.day in start..end }
    TallySheet(close, if (old == null) "New vacation" else "Trip details") {
        TallyField(place, { place = it }, "Destination")
        DateLine("Departure", LocalDate.ofEpochDay(start), change { start = it; if (end < start) end = start })
        DateLine("Return", LocalDate.ofEpochDay(end), change { end = it })
        if (!datesOk) Text("Return must be on or after departure. Include all existing itinerary dates.")
        TallyField(people, { people = it }, "Travellers", number = true, error = if (count < 1) "Enter at least 1" else null)
        TallyField(budget, { budget = it }, "Total trip budget (QAR)", number = true, error = amountError(budget, total))
        TallyField(saved, { saved = it }, "Unspent savings (QAR)", number = true, error = amountError(saved, cash))
        TallyField(notes, { notes = it }, "Travel notes or accommodation")
        PrimaryButton("Save trip", {
            val v = old ?: Vacation(UUID.randomUUID().toString(), "", start, end, count, 0.0, 0.0, "")
            save(v.copy(place = place.trim(), start = start, end = end, people = count, budget = total!!, saved = cash!!, notes = notes))
        }, Modifier.fillMaxWidth(), enabled = place.isNotBlank() && count > 0 && datesOk && total != null && cash != null)
    }
}

@Composable
private fun PlanEditor(trip: Vacation, index: Int, close: () -> Unit, save: (Vacation) -> Unit) {
    val old = trip.plans.getOrNull(index)
    var day by rememberSaveable { mutableLongStateOf(old?.day ?: trip.start) }
    var title by rememberSaveable { mutableStateOf(old?.title.orEmpty()) }
    var group by rememberSaveable { mutableStateOf(old?.group ?: "Flights") }
    var cost by rememberSaveable { mutableStateOf(old?.cost?.toString().orEmpty()) }
    var details by rememberSaveable { mutableStateOf(old?.details.orEmpty()) }
    val amount = Amounts.read(cost.ifBlank { "0" }, allowZero = true)
    TallySheet(close, if (old == null) "Add a plan" else "Edit plan", date(trip.start) + " – " + date(trip.end)) {
        DateLine("Day", LocalDate.ofEpochDay(day), change { day = it })
        if (day !in trip.start..trip.end) Text("Choose a day during your trip.")
        TallyField(title, { title = it }, "Activity or booking")
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("Flights", "Stay", "Transport", "Food", "Activities", "Other").forEach {
                Choice(it, group == it, { group = it })
            }
        }
        TallyField(cost, { cost = it }, "Estimated cost (QAR)", number = true, error = amountError(cost, amount))
        TallyField(details, { details = it }, "Time, address or booking notes")
        PrimaryButton("Save plan", {
            val item = PlanItem(day, title.trim(), group, amount!!, details)
            save(trip.copy(plans = if (old == null) trip.plans + item else trip.plans.toMutableList().apply { set(index, item) }))
        }, Modifier.fillMaxWidth(), enabled = title.isNotBlank() && amount != null && day in trip.start..trip.end)
        if (old != null) SecondaryButton("Remove plan", { save(trip.copy(plans = trip.plans.filterIndexed { i, _ -> i != index })) }, danger = true)
    }
}
