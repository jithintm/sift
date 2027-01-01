package com.jithintm.sift.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.jithintm.sift.core.*

private val ranges = listOf("1M" to 1L, "3M" to 3L, "6M" to 6L, "1Y" to 12L, "All" to 0L)

/** The balance over time, for as long a stretch as is picked. Touch the line to read a day. */
@Composable
fun BalanceScreen(model: AppModel) {
    val view = model.view
    var range by rememberSaveable { mutableStateOf(3L) }
    val txns = view.items.filterNot { GPay.own(it.txn.account) }.filter { model.account == null || it.accountKey == model.account }
        .map { it.txn.copy(account = it.accountKey) }
    val all = remember(view, model.account) { History.daily(txns) }
    val end = all.lastOrNull()?.first
    val gaps = remember(view, model.account) { History.gaps(txns, view.coverage::covered) }
    val from = if (range == 0L || end == null) all.firstOrNull()?.first else end.minusMonths(range).plusDays(1)
    val shown = all.filter { from != null && !it.first.isBefore(from) }
    var picked by remember(range, model.account) { mutableStateOf<Int?>(null) }
    val moved = txns.filter { t -> shown.isNotEmpty() && !t.date.isBefore(shown.first().first) }

    Column(Modifier.fillMaxSize()) {
        Header("Balance", model)
        LazyColumn(contentPadding = listPadding, verticalArrangement = listGap) {
            item { AccountChips(model) }
            item { Chips { ranges.forEach { (label, months) -> Choice(label, range == months) { range = months } } } }
            if (shown.isEmpty()) item { Note("Add a bank statement to see your balance over time.") }
            else {
                val at = picked?.coerceIn(shown.indices) ?: shown.lastIndex
                item {
                    Box16 {
                        Label(day(shown[at].first) + if (shown[at].first in gaps) " · no statement" else "")
                        Text(rupees(shown[at].second), style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.ExtraBold)
                        val high = shown.maxOf { it.second }
                        val low = shown.minOf { it.second }
                        Note("Highest ${rupees(high)}")
                        Line(shown.map { it.second }, shown.map { it.first !in gaps }, picked) { picked = it }
                        Note("Lowest ${rupees(low)}")
                        Row(Modifier.fillMaxWidth()) {
                            Note(day(shown.first().first), modifier = Modifier.weight(1f))
                            Text(day(shown.last().first), color = soft, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.End)
                        }
                    }
                }
                item {
                    val opening = shown.first().second - moved.filter { it.date == shown.first().first }.sumOf { it.amount }
                    val change = shown.last().second - opening
                    // What changed in days no statement covers, so the lines still add up.
                    val unseen = change - moved.sumOf { it.amount }
                    Box16 {
                        Pair2("At the start", rupees(opening))
                        Pair2("Money in", rupees(moved.filter { it.amount > 0 }.sumOf { it.amount }), inColor)
                        Pair2("Money out", rupees(-moved.filter { it.amount < 0 }.sumOf { it.amount }))
                        if (unseen != 0L) Pair2("Not in your statements", (if (unseen > 0) "+" else "") + rupees(unseen))
                        Pair2("Change", (if (change > 0) "+" else "") + rupees(change), if (change < 0) bad else inColor)
                    }
                }
                if (range != 0L && all.first().first.isAfter(from)) item { Note("Your statements start on ${day(all.first().first)}.") }
            }
        }
    }
}

@Composable
private fun Line(points: List<Long>, known: List<Boolean>, picked: Int?, pick: (Int) -> Unit) {
    val color = accent
    val mark = MaterialTheme.colorScheme.onSurfaceVariant
    fun index(x: Float, width: Int) = (x / width * (points.size - 1) + 0.5f).toInt().coerceIn(points.indices)
    Canvas(Modifier.fillMaxWidth().height(200.dp).padding(vertical = 4.dp)
        .pointerInput(points.size) { detectTapGestures { pick(index(it.x, size.width)) } }
        .pointerInput(points.size) { detectHorizontalDragGestures { change, _ -> pick(index(change.position.x, size.width)) } }) {
        val low = points.min()
        val span = (points.max() - low).coerceAtLeast(1)
        fun at(i: Int) = Offset(if (points.size == 1) size.width else size.width * i / (points.size - 1), size.height * (1 - (points[i] - low).toFloat() / span))
        val path = Path()
        // No line across days without a statement.
        points.indices.forEach { i -> if (i == 0 || !known[i] || !known[i - 1]) path.moveTo(at(i).x, at(i).y) else path.lineTo(at(i).x, at(i).y) }
        drawPath(path, color, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
        val i = picked?.coerceIn(points.indices) ?: points.lastIndex
        if (picked != null) drawLine(mark, Offset(at(i).x, 0f), Offset(at(i).x, size.height), 1.dp.toPx())
        drawCircle(color, 5.dp.toPx(), at(i))
    }
}
