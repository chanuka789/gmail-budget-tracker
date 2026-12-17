package com.chanuka.tally.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.time.Month
import java.time.YearMonth
import java.time.format.TextStyle
import java.util.Locale

/** What the screens are showing: one month, or a whole year. */
data class Period(val month: YearMonth, val wholeYear: Boolean = false) {
    val label: String
        get() = if (wholeYear) month.year.toString()
        else "${month.month.getDisplayName(TextStyle.FULL, Locale.ENGLISH)} ${month.year}"

    fun previous() = if (wholeYear) copy(month = month.minusYears(1)) else copy(month = month.minusMonths(1))
    fun next() = if (wholeYear) copy(month = month.plusYears(1)) else copy(month = month.plusMonths(1))
    fun hasNext(current: YearMonth) = if (wholeYear) month.year < current.year else month < current
    fun isCurrent(current: YearMonth) = if (wholeYear) month.year == current.year else month == current
}

/**
 * Arrows for previous and next, a tappable title that opens the month picker,
 * a Month / Year switch and a "Back to now" chip.
 */
@Composable
fun PeriodSelector(
    period: Period,
    current: YearMonth,
    onChange: (Period) -> Unit,
    allowYear: Boolean = true,
) {
    var picker by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            RoundIcon(Icons.AutoMirrored.Outlined.KeyboardArrowLeft, "Previous", enabled = true) { onChange(period.previous()) }
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                Row(
                    Modifier.pressable { picker = true }.padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AnimatedContent(
                        targetState = period.label,
                        transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(120)) },
                        label = "period",
                    ) { label ->
                        Text(label, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
                    }
                    Spacer(Modifier.width(4.dp))
                    Icon(Icons.Outlined.KeyboardArrowDown, "Choose month", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
                }
            }
            RoundIcon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, "Next", enabled = period.hasNext(current)) { onChange(period.next()) }
        }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
            if (allowYear) {
                Segmented(
                    options = listOf("Month", "Year"),
                    selected = if (period.wholeYear) 1 else 0,
                    onSelect = { onChange(period.copy(wholeYear = it == 1)) },
                )
            }
            AnimatedVisibility(!period.isCurrent(current)) {
                Text(
                    if (period.wholeYear) "This year" else "This month",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .padding(start = 10.dp)
                        .pressable { onChange(Period(current, period.wholeYear)) }
                        .background(MaterialTheme.colorScheme.primaryContainer, Tally.ChipShape)
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                )
            }
        }
    }
    if (picker) {
        MonthPickerSheet(period, current, onPick = { onChange(it); picker = false }, onDismiss = { picker = false })
    }
}

@Composable
private fun RoundIcon(icon: ImageVector, description: String, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .size(40.dp)
            .alpha(if (enabled) 1f else 0.3f)
            .let { if (enabled) it.pressable(onClick) else it }
            .glass(CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, description, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(22.dp))
    }
}

/** Two or three options in a soft capsule with a sliding white thumb. */
@Composable
fun Segmented(options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(50)
    BoxWithConstraints(
        modifier
            .width((options.size * 88).dp)
            .height(38.dp)
            .glass(shape)
            .padding(3.dp),
    ) {
        val itemWidth = maxWidth / options.size
        val x by animateDpAsState(itemWidth * selected, tween(260), label = "thumb")
        Box(
            Modifier
                .offset(x = x)
                .width(itemWidth)
                .fillMaxHeight()
                .background(MaterialTheme.colorScheme.primaryContainer, shape),
        )
        Row(Modifier.fillMaxWidth()) {
            options.forEachIndexed { i, label ->
                Box(
                    Modifier.width(itemWidth).fillMaxHeight().pressable { onSelect(i) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        label,
                        style = MaterialTheme.typography.labelLarge,
                        color = if (i == selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun MonthPickerSheet(period: Period, current: YearMonth, onPick: (Period) -> Unit, onDismiss: () -> Unit) {
    var year by remember { mutableIntStateOf(period.month.year) }
    TallySheet(onDismiss) {
        Text("Choose a month", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(16.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            RoundIcon(Icons.AutoMirrored.Outlined.KeyboardArrowLeft, "Previous year", enabled = true) { year-- }
            AnimatedContent(
                targetState = year,
                transitionSpec = {
                    val dir = if (targetState > initialState) 1 else -1
                    (slideInHorizontally { it * dir / 3 } + fadeIn()) togetherWith (slideOutHorizontally { -it * dir / 3 } + fadeOut())
                },
                modifier = Modifier.weight(1f),
                label = "year",
            ) { y ->
                Text(y.toString(), style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
            }
            RoundIcon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, "Next year", enabled = year < current.year) { year++ }
        }
        Spacer(Modifier.height(16.dp))
        Month.entries.chunked(3).forEach { row ->
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { m ->
                    val ym = YearMonth.of(year, m)
                    val isSelected = !period.wholeYear && ym == period.month
                    val enabled = ym <= current
                    Box(
                        Modifier
                            .weight(1f)
                            .height(48.dp)
                            .alpha(if (enabled) 1f else 0.35f)
                            .let { if (enabled) it.pressable { onPick(Period(ym, false)) } else it }
                            .let {
                                if (isSelected) it.background(MaterialTheme.colorScheme.primary, RoundedCornerShape(14.dp))
                                else it.glass(RoundedCornerShape(14.dp))
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            m.getDisplayName(TextStyle.SHORT, Locale.ENGLISH),
                            style = MaterialTheme.typography.labelLarge,
                            color = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        SecondaryButton("See all of $year", { onPick(Period(YearMonth.of(year, if (year == current.year) current.monthValue else 12), true)) }, Modifier.fillMaxWidth())
    }
}
