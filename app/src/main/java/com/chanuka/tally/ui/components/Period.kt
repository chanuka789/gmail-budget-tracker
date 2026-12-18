package com.chanuka.tally.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chanuka.tally.ui.theme.LocalReduceMotion
import com.chanuka.tally.ui.theme.LocalTallyColors
import com.chanuka.tally.ui.theme.Lucide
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
 * The design's period row: "December 2026" with a small arrow (opens the month picker)
 * on the left, and the Month / Year switch on the right.
 */
@Composable
fun PeriodSelector(
    period: Period,
    current: YearMonth,
    onChange: (Period) -> Unit,
    allowYear: Boolean = true,
    modifier: Modifier = Modifier,
) {
    var picker by remember { mutableStateOf(false) }
    val c = LocalTallyColors.current
    val reduce = LocalReduceMotion.current
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.weight(1f).clip(Tally.ChipShape).pressable { picker = true }.padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AnimatedContent(
                targetState = period,
                transitionSpec = {
                    if (reduce) fadeIn(tween(0)) togetherWith fadeOut(tween(0))
                    else {
                        val dir = if (targetState.month > initialState.month) 1 else -1
                        (slideInVertically(tween(260)) { it * dir / 2 } + fadeIn(tween(220))) togetherWith (slideOutVertically(tween(200)) { -it * dir / 2 } + fadeOut(tween(160)))
                    }
                },
                label = "period",
            ) { p ->
                Text(p.label, style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.sp), color = c.ink)
            }
            Spacer(Modifier.width(6.dp))
            Icon(Lucide.ChevronDown, "Choose month", tint = c.ink, modifier = Modifier.size(16.dp))
        }
        if (allowYear) {
            Segmented(
                options = listOf("Month", "Year"),
                selected = if (period.wholeYear) 1 else 0,
                onSelect = { onChange(period.copy(wholeYear = it == 1)) },
                itemWidth = 76.dp,
            )
        }
    }
    if (picker) {
        MonthPickerSheet(period, current, onPick = { onChange(it); picker = false }, onDismiss = { picker = false })
    }
}

/**
 * The design's switch between two to four options: a soft sunken track with a white thumb that slides.
 * With no [itemWidth] it fills the width it is given.
 */
@Composable
fun Segmented(options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier, itemWidth: Dp? = null) {
    val c = LocalTallyColors.current
    val reduce = LocalReduceMotion.current
    val shape = RoundedCornerShape(30.dp)
    BoxWithConstraints(
        modifier
            .let { if (itemWidth != null) it.width(itemWidth * options.size + 6.dp) else it.fillMaxWidth() }
            .height(42.dp)
            .clip(shape)
            .background(c.segTrack)
            .border(1.dp, Brush.verticalGradient(listOf(Color.Black.copy(alpha = if (c.isDark) 0.2f else 0.05f), Color.White.copy(alpha = if (c.isDark) 0.06f else 0.66f))), shape)
            .padding(3.dp),
    ) {
        val w = maxWidth / options.size
        val x by animateDpAsState(w * selected, tween(if (reduce) 0 else 280, easing = FastOutSlowInEasing), label = "thumb")
        Box(
            Modifier.offset(x = x).width(w).fillMaxHeight()
                .shadow(if (c.isDark) 0.dp else 4.dp, RoundedCornerShape(25.dp), ambientColor = Color(0x296A4833), spotColor = Color(0x296A4833))
                .background(c.segOn, RoundedCornerShape(25.dp)),
        )
        Row(Modifier.fillMaxWidth()) {
            options.forEachIndexed { i, label ->
                Box(Modifier.width(w).fillMaxHeight().clip(RoundedCornerShape(25.dp)).pressable { onSelect(i) }, contentAlignment = Alignment.Center) {
                    Text(
                        label,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (i == selected) c.accent else c.soft,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun MonthPickerSheet(period: Period, current: YearMonth, onPick: (Period) -> Unit, onDismiss: () -> Unit) {
    var year by remember { mutableIntStateOf(period.month.year) }
    val c = LocalTallyColors.current
    TallySheet(onDismiss, title = "Choose a month") {
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            CircleButton(Lucide.ChevronLeft, "Previous year", { year-- }, size = 40.dp)
            AnimatedContent(
                targetState = year,
                transitionSpec = {
                    val dir = if (targetState > initialState) 1 else -1
                    (slideInHorizontally { it * dir / 3 } + fadeIn()) togetherWith (slideOutHorizontally { -it * dir / 3 } + fadeOut())
                },
                modifier = Modifier.weight(1f),
                label = "year",
            ) { y ->
                Text(y.toString(), style = MaterialTheme.typography.titleLarge, color = c.ink, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
            }
            CircleButton(Lucide.ChevronRight, "Next year", { year++ }, size = 40.dp, enabled = year < current.year)
        }
        Spacer(Modifier.height(14.dp))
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
                            .let {
                                if (isSelected) it.clip(Tally.FieldShape).background(Brush.linearGradient(listOf(c.emberLight, c.ember)))
                                else it.glass(Tally.FieldShape, strong = true, elevation = 4.dp).clip(Tally.FieldShape)
                            }
                            .pressable(enabled = enabled) { onPick(Period(ym, false)) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            m.getDisplayName(TextStyle.SHORT, Locale.ENGLISH),
                            style = MaterialTheme.typography.labelMedium.copy(fontSize = 14.sp),
                            color = if (isSelected) Color.White else c.ink,
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (!period.isCurrent(current)) SecondaryButton(if (period.wholeYear) "This year" else "This month", { onPick(Period(current, period.wholeYear)) }, Modifier.weight(1f))
            SecondaryButton("All of $year", { onPick(Period(YearMonth.of(year, if (year == current.year) current.monthValue else 12), true)) }, Modifier.weight(1f))
        }
    }
}
