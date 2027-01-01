package com.jithintm.sift.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jithintm.sift.core.*

/** Rounded bars with a label under each, the [marked] one in full colour. */
@Composable
fun Columns(values: List<Long>, labels: List<String>, marked: Int) {
    val most = values.maxOrNull()?.coerceAtLeast(1) ?: 1
    val ink = MaterialTheme.colorScheme.onSurface
    Row(Modifier.fillMaxWidth().height(120.dp), Arrangement.spacedBy(8.dp), Alignment.Bottom) {
        values.forEachIndexed { i, v ->
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.fillMaxWidth().height(if (v > 0) (96f * v / most).coerceAtLeast(4f).dp else 2.dp)
                    .background(if (i == marked) ink else ink.copy(alpha = 0.18f), RoundedCornerShape(8.dp)))
                Text(labels[i], color = soft, fontSize = 11.sp, maxLines = 1)
            }
        }
    }
}

/** Everything about one category or one place: how much, how often, and the payments themselves. */
@Composable
fun SubjectScreen(model: AppModel, name: String, place: Boolean) {
    val view = model.view
    val items = model.items.filter { it.spend > 0 && if (place) it.payee == name else name in Groups.chain(it.category, view.custom) }
    val month = model.month
    val months = (5L downTo 0L).map { month.minusMonths(it) }
    val spent = months.map { m -> items.filter { it.month == m }.sumOf { it.spend } }
    Column(Modifier.fillMaxSize()) {
        Header(name, model) { MonthStep(model) }
        LazyColumn(Modifier.fillMaxSize().swipeMonths(model), contentPadding = listPadding, verticalArrangement = listGap) {
            if (items.isEmpty()) { item { Note("Nothing spent here yet.") }; return@LazyColumn }
            item {
                Box16 {
                    Label(monthName(month))
                    Text(rupees(spent.last()), style = MaterialTheme.typography.headlineMedium)
                    Columns(spent, months.map { it.month.name.take(3).lowercase().replaceFirstChar(Char::uppercase) }, months.lastIndex)
                }
            }
            item {
                val biggest = items.maxBy { it.spend }
                Box16 {
                    Label("All time")
                    Pair2("Total", rupees(items.sumOf { it.spend }))
                    Pair2("Payments", "${items.size}")
                    Pair2("Usual payment", rupees(items.map { it.spend }.sorted()[items.size / 2]))
                    Pair2("Biggest · ${shortDay(biggest.txn.date)}", rupees(biggest.spend)) { model.open(Screen.Detail(biggest.id, listOf(biggest.id))) }
                }
            }
            if (!place) {
                val places = Insights.byPayee(items).take(5)
                item { Box16 { Label("Top places"); places.forEach { (p, total, n) -> Pair2("$p · $n", rupees(total)) { model.open(Screen.Subject(p, true)) } } } }
            }
            item {
                val latest = items.take(30)
                TxnGroup(latest) { item -> TxnRow(model, item) { model.open(Screen.Detail(item.id, latest.map { it.id })) } }
            }
        }
    }
}
