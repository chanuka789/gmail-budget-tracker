@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package com.chanuka.tally.ui.sheets

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.sp
import com.chanuka.tally.domain.Category
import com.chanuka.tally.domain.Currency
import com.chanuka.tally.ui.components.Segmented
import com.chanuka.tally.ui.components.Tally
import com.chanuka.tally.ui.components.color
import com.chanuka.tally.ui.components.pressable
import com.chanuka.tally.ui.theme.LocalTallyColors
import com.chanuka.tally.ui.theme.Lucide
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/** The design's field: bold label above, a soft white rounded box, and a short red line under it when something is wrong. */
@Composable
fun TallyField(
    value: String,
    onChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    number: Boolean = false,
    secret: Boolean = false,
    hint: String? = null,
    error: String? = null,
) {
    val c = LocalTallyColors.current
    var focused by remember { mutableStateOf(false) }
    Column(modifier.fillMaxWidth()) {
        FieldLabel(label)
        BasicTextField(
            value = value,
            onValueChange = onChange,
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = c.ink),
            cursorBrush = SolidColor(c.ember),
            visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
            keyboardOptions = KeyboardOptions(keyboardType = if (number) KeyboardType.Decimal else if (secret) KeyboardType.Password else KeyboardType.Text),
            // The label is read out with the box, so screen readers (and the device tests) know which box it is.
            modifier = Modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused }
                .semantics { contentDescription = label },
            decorationBox = { inner ->
                Box(
                    Modifier.fillMaxWidth().heightIn(min = 50.dp).clip(Tally.FieldShape).background(c.field)
                        .border(1.dp, when { error != null -> c.dangerInk.copy(alpha = 0.6f); focused -> c.ember.copy(alpha = 0.55f); else -> c.cardEdge }, Tally.FieldShape)
                        .padding(horizontal = 14.dp, vertical = 13.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (value.isEmpty() && hint != null) Text(hint, style = MaterialTheme.typography.bodyLarge, color = c.soft.copy(alpha = 0.8f))
                    inner()
                }
            },
        )
        if (error != null) Text(error, style = MaterialTheme.typography.bodySmall, color = c.dangerInk, modifier = Modifier.padding(top = 5.dp, start = 4.dp))
    }
}

/** Reads a typed amount like "1,250.50" or "258. 67"; null when it isn't a positive number. */
fun parseAmount(s: String): Double? = com.chanuka.tally.domain.Amounts.read(s)

/** Message under an amount box once something is typed that isn't a number. */
fun amountError(s: String, value: Double?): String? = if (s.isNotBlank() && value == null) "Type a number, like 258.67" else null

/** A pick-one chip: glass pill, or the warm gradient when chosen. */
@Composable
fun Choice(text: String, selected: Boolean, onClick: () -> Unit, dot: Color? = null) {
    val c = LocalTallyColors.current
    Row(
        Modifier
            .let {
                if (selected) it.clip(Tally.ChipShape).background(Brush.linearGradient(listOf(c.emberLight, c.ember))).border(1.dp, Color.White.copy(alpha = 0.6f), Tally.ChipShape)
                else it.clip(Tally.ChipShape).background(c.field).border(1.dp, c.cardEdge, Tally.ChipShape)
            }
            .pressable(onClick)
            .padding(horizontal = 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (dot != null) {
            Spacer(Modifier.size(9.dp).background(if (selected) Color.White else dot, CircleShape))
            Spacer(Modifier.width(7.dp))
        }
        Text(text, style = MaterialTheme.typography.labelMedium, color = if (selected) Color.White else c.ink)
    }
}

@Composable
fun CategoryChoices(selected: Category?, onSelect: (Category) -> Unit) {
    var adding by remember { mutableStateOf(false) }
    // Read so the chips redraw when you add a category.
    com.chanuka.tally.ui.LocalTally.current.categories.size
    FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Category.entries.forEach { c -> Choice(c.label, c == selected, { onSelect(c) }, dot = c.color) }
        Choice("+ New", false, { adding = true })
    }
    if (adding) CategoryEditSheet(null) { made -> adding = false; made?.let(onSelect) }
}

/** Currency picker as the design's segmented switch: QAR · USD · LKR · AED. */
@Composable
fun CurrencyChoices(selected: String, onSelect: (String) -> Unit) {
    val list = Currency.supported
    Segmented(list, list.indexOf(selected).coerceAtLeast(0), { onSelect(list[it]) })
}

/** Weekly / Monthly / Yearly as a segmented switch. */
@Composable
fun CycleChoices(selected: String, onSelect: (String) -> Unit) {
    val list = listOf("Weekly", "Monthly", "Yearly")
    Segmented(list, list.indexOf(selected).coerceAtLeast(1), { onSelect(list[it]) })
}

@Composable
fun FieldLabel(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelMedium.copy(fontSize = 13.sp),
        color = LocalTallyColors.current.soft,
        modifier = Modifier.padding(top = 14.dp, bottom = 6.dp, start = 1.dp),
    )
}

@Composable
fun SwitchLine(title: String, subtitle: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    val c = LocalTallyColors.current
    Row(Modifier.fillMaxWidth().pressable { onChange(!checked) }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp), color = c.ink)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = c.soft)
        }
        com.chanuka.tally.ui.components.TallyToggle(checked, onChange)
    }
}

private val pretty = DateTimeFormatter.ofPattern("EEE d MMM yyyy")

/** A date box like the design's, with a calendar icon; opens a calendar in Tally's colours. */
@Composable
fun DateLine(label: String, date: LocalDate, onChange: (LocalDate) -> Unit) {
    val c = LocalTallyColors.current
    var open by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth()) {
        FieldLabel(label)
        Row(
            Modifier.fillMaxWidth().heightIn(min = 50.dp).clip(Tally.FieldShape).background(c.field).border(1.dp, c.cardEdge, Tally.FieldShape)
                .pressable { open = true }.padding(horizontal = 14.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(date.format(pretty), style = MaterialTheme.typography.bodyLarge, color = c.ink, modifier = Modifier.weight(1f))
            Icon(Lucide.Calendar, "Choose date", tint = c.ink, modifier = Modifier.size(20.dp))
        }
    }
    if (open) {
        val state = rememberDatePickerState(initialSelectedDateMillis = date.atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli())
        val colors = DatePickerDefaults.colors(
            containerColor = c.sheetTop.copy(alpha = 1f),
            selectedDayContainerColor = c.ember, todayDateBorderColor = c.ember, todayContentColor = c.accent,
            selectedYearContainerColor = c.ember, titleContentColor = c.soft, headlineContentColor = c.ink,
            weekdayContentColor = c.soft, dayContentColor = c.ink, yearContentColor = c.ink, navigationContentColor = c.ink,
        )
        DatePickerDialog(
            onDismissRequest = { open = false },
            shape = androidx.compose.foundation.shape.RoundedCornerShape(30.dp),
            colors = colors,
            confirmButton = {
                TextButton({
                    state.selectedDateMillis?.let { onChange(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) }
                    open = false
                }) { Text("Done", style = MaterialTheme.typography.labelLarge, color = c.accent) }
            },
            dismissButton = { TextButton({ open = false }) { Text("Cancel", style = MaterialTheme.typography.labelLarge, color = c.soft) } },
        ) { DatePicker(state = state, colors = colors) }
    }
}

/** Title of a pop-up, with the round close button from the design and a short line under it. */
@Composable
fun SheetTitle(title: String, subtitle: String? = null) {
    val c = LocalTallyColors.current
    val close = com.chanuka.tally.ui.components.LocalSheetClose.current
    Column(Modifier.fillMaxWidth().padding(bottom = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.headlineMedium, color = c.ink, modifier = Modifier.weight(1f))
            if (close != null) com.chanuka.tally.ui.components.CircleButton(Lucide.X, "Close", close, size = 36.dp)
        }
        if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = c.soft, modifier = Modifier.padding(top = 4.dp))
    }
}

/** Shown under Save after it's pressed with something missing, so the button never just sits there. */
@Composable
fun MissingNote(text: String?) {
    if (text == null) return
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = LocalTallyColors.current.dangerInk,
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
    )
}
