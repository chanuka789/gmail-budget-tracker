package com.chanuka.tally.ui.home

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.chanuka.tally.data.SampleData
import com.chanuka.tally.domain.BudgetUse
import com.chanuka.tally.domain.Purchase
import com.chanuka.tally.domain.budgetUse
import com.chanuka.tally.domain.changeVsLastMonth
import com.chanuka.tally.domain.formatQar
import com.chanuka.tally.domain.summarize
import com.chanuka.tally.ui.components.AnimatedAmount
import com.chanuka.tally.ui.components.MerchantBadge
import com.chanuka.tally.ui.components.SectionTitle
import com.chanuka.tally.ui.components.TallyCard
import com.chanuka.tally.ui.components.color
import com.chanuka.tally.ui.theme.Negative
import com.chanuka.tally.ui.theme.Positive
import com.chanuka.tally.ui.theme.Warning
import kotlinx.coroutines.launch
import java.time.YearMonth
import java.time.format.DateTimeFormatter

private val monthFormat = DateTimeFormatter.ofPattern("MMMM yyyy")
private val dayFormat = DateTimeFormatter.ofPattern("d MMM")

@Composable
fun HomeScreen(onSeeAll: () -> Unit) {
    val today = SampleData.today
    val purchases = SampleData.purchases
    val month = YearMonth.from(today)
    val summary = remember(purchases) { summarize(purchases, month) }
    val change = remember(purchases) { changeVsLastMonth(purchases, today) }
    val budgets = remember(summary) { budgetUse(summary, SampleData.budgets) }
    val recent = remember(purchases) { purchases.take(5) }

    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize().widthIn(max = 640.dp).align(Alignment.TopCenter),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 24.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item {
                Column {
                    Text("Tally", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    Text(month.format(monthFormat), style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.onBackground)
                }
            }
            item {
                TallyCard {
                    Text("Spent this month", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(4.dp))
                    AnimatedAmount(summary.total, MaterialTheme.typography.displayMedium)
                    if (change != null) {
                        Spacer(Modifier.height(12.dp))
                        ChangeChip(change)
                    }
                }
            }
            item {
                TallyCard {
                    Text("Where it went", style = MaterialTheme.typography.titleLarge)
                    Spacer(Modifier.height(16.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        DonutChart(summary.byCategory)
                        Spacer(Modifier.width(20.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            summary.byCategory.take(6).forEach { ct ->
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(Modifier.size(10.dp).background(ct.category.color, CircleShape))
                                    Spacer(Modifier.width(8.dp))
                                    Text(ct.category.label, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f, fill = false))
                                }
                            }
                        }
                    }
                }
            }
            if (budgets.isNotEmpty()) {
                item {
                    TallyCard {
                        Text("Budgets", style = MaterialTheme.typography.titleLarge)
                        Spacer(Modifier.height(12.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            budgets.forEach { BudgetBar(it) }
                        }
                    }
                }
            }
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SectionTitle("Recent", Modifier.weight(1f))
                    TextButton(onClick = onSeeAll) { Text("See all") }
                }
            }
            item {
                TallyCard {
                    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        recent.forEach { PurchaseRow(it) }
                    }
                }
            }
            item {
                Text(
                    "Sample data for now. Your real receipts appear after Gmail is connected.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        ExtendedFloatingActionButton(
            onClick = { scope.launch { snackbar.showSnackbar("Adding cash spends comes in a later step") } },
            icon = { Icon(Icons.Filled.Add, contentDescription = null) },
            text = { Text("Add cash") },
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier.align(Alignment.BottomEnd).padding(20.dp),
        )
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = 88.dp))
    }
}

@Composable
private fun ChangeChip(percent: Int) {
    val up = percent > 0
    val tint = if (up) Negative else Positive
    Row(
        Modifier
            .background(tint.copy(alpha = 0.12f), RoundedCornerShape(50))
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(if (up) Icons.Outlined.ArrowUpward else Icons.Outlined.ArrowDownward, null, tint = tint, modifier = Modifier.size(14.dp))
        Spacer(Modifier.width(4.dp))
        Text(
            "${kotlin.math.abs(percent)}% vs same days last month",
            style = MaterialTheme.typography.labelMedium,
            color = tint,
        )
    }
}

@Composable
private fun BudgetBar(use: BudgetUse) {
    var started by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { started = true }
    val fill by animateFloatAsState(
        targetValue = if (started) use.fraction.coerceIn(0f, 1f) else 0f,
        animationSpec = tween(900, easing = FastOutSlowInEasing),
        label = "budget",
    )
    val barColor: Color = when {
        use.fraction >= 1f -> Negative
        use.fraction >= 0.8f -> Warning
        else -> use.category.color
    }
    Column {
        Row(Modifier.fillMaxWidth()) {
            Text(use.category.label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Text(
                "${formatQar(use.spent)} of ${formatQar(use.limit)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(6.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .height(8.dp)
                .background(MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(50)),
        ) {
            Box(
                Modifier
                    .fillMaxWidth(fill)
                    .height(8.dp)
                    .background(barColor, RoundedCornerShape(50)),
            )
        }
    }
}

@Composable
fun PurchaseRow(p: Purchase, onClick: (() -> Unit)? = null) {
    Row(
        modifier = Modifier.fillMaxWidth().let { if (onClick != null) it.clickable(onClick = onClick) else it },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MerchantBadge(p.merchant, p.category)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(p.merchant, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                "${p.category.label} · ${p.date.format(dayFormat)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(formatQar(p.amount), style = MaterialTheme.typography.titleSmall)
    }
}
