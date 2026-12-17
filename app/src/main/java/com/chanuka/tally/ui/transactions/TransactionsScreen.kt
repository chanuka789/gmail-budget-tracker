package com.chanuka.tally.ui.transactions

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.chanuka.tally.data.SampleData
import com.chanuka.tally.ui.components.TallyCard
import com.chanuka.tally.ui.home.PurchaseRow
import java.time.format.DateTimeFormatter

private val dayHeader = DateTimeFormatter.ofPattern("EEEE, d MMMM")

@Composable
fun TransactionsScreen() {
    val byDay = SampleData.purchases.groupBy { it.date }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize().widthIn(max = 640.dp).align(Alignment.TopCenter),
            contentPadding = PaddingValues(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { Text("Transactions", style = MaterialTheme.typography.headlineMedium) }
            byDay.forEach { (date, items) ->
                item(key = date.toString()) {
                    Text(
                        date.format(dayHeader),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
                item(key = "$date-list") {
                    TallyCard {
                        items.forEachIndexed { i, p ->
                            if (i > 0) Spacer(Modifier.height(14.dp))
                            PurchaseRow(p)
                        }
                    }
                }
            }
        }
    }
}
