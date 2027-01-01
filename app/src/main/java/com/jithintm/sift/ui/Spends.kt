package com.jithintm.sift.ui

import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.jithintm.sift.core.*

/** Actions on several payments at once. */
@Composable
fun BulkBar(model: AppModel, ids: Set<String>, done: () -> Unit) {
    var tagging by remember { mutableStateOf(false) }
    var lending by remember { mutableStateOf(false) }
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 12.dp).navigationBarsPadding(), Arrangement.spacedBy(4.dp)) {
            Label("${ids.size} selected")
            Chips {
                Pick("Category", model.view.categories, title = "Category") { val c = model.view.categories[it]; if (c == Categories.LENT) lending = true else { model.setCategory(ids, c); done() } }
                FilledTonalButton({ lending = true }) { Text("Lent") }
                FilledTonalButton({ tagging = true }) { Text("Tag") }
                FilledTonalButton({ model.setOutside(ids, true); done() }) { Text("Outside budget") }
                if (model.view.trips.isNotEmpty()) Pick("Trip", model.view.trips.map { it.name }) { model.setTrip(ids, model.view.trips[it].id); done() }
                FilledTonalButton({ model.markReviewed(ids); done() }) { Text("Mark checked") }
                Soft("Cancel", done)
            }
        }
    }
    if (lending) LendSheet(model, ids, { lending = false }, done)
    if (tagging) AskText("Add a tag", "Tag", save = { model.addTag(ids, it); done() }) { tagging = false }
}

/** "500", "500-900", ">500" or "<900" in rupees. */
private fun amountFilter(text: String): ((Long) -> Boolean)? {
    val t = text.replace(" ", "").replace("₹", "")
    fun p(s: String) = parseMoney(s)
    return when {
        t.startsWith(">") -> p(t.drop(1))?.let { m -> { v: Long -> v >= m } }
        t.startsWith("<") -> p(t.drop(1))?.let { m -> { v: Long -> v <= m } }
        "-" in t -> { val a = p(t.substringBefore("-")); val b = p(t.substringAfter("-")); if (a != null && b != null) ({ v: Long -> v in a..b }) else null }
        else -> p(t)?.let { m -> { v: Long -> v == m } }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SpendsScreen(model: AppModel) {
    var allTime by rememberSaveable { mutableStateOf(false) }
    var direction by rememberSaveable { mutableIntStateOf(0) }
    var onlySkipped by rememberSaveable { mutableStateOf(false) }
    var filtering by remember { mutableStateOf(false) }
    // Set when turning on Skipped had to widen the period, so that it is said out loud.
    var notice by remember { mutableStateOf<String?>(null) }
    var picking by remember { mutableStateOf(false) }
    var dates by rememberSaveable { mutableStateOf<Pair<java.time.LocalDate, java.time.LocalDate>?>(null) }
    var selected by remember { mutableStateOf(setOf<String>()) }
    BackHandler(selected.isNotEmpty()) { selected = emptySet() }
    val inSelection = selected.isNotEmpty()
    DisposableEffect(inSelection) {
        model.selecting = inSelection
        onDispose { model.selecting = false }
    }

    val term = model.search.trim().removePrefix("#")
    val amount = amountFilter(term)
    fun inPeriod(i: Item) = dates?.let { !i.txn.date.isBefore(it.first) && !i.txn.date.isAfter(it.second) } ?: (allTime || i.month == model.month)
    val list = model.items.filter { i ->
        inPeriod(i) && (!onlySkipped || i.skipped) && (direction == 0 || (direction == 1) == (i.txn.amount > 0)) && (term.isEmpty() ||
            amount?.invoke(kotlin.math.abs(i.txn.amount)) == true || i.category.equals(term, true) ||
            listOf(i.payee, i.txn.narration, i.note, i.trip?.name.orEmpty()).any { it.contains(term, true) } || i.tags.any { it.contains(term, true) })
    }.sortedWith(latestFirst)
    val filters = listOf(direction != 0, onlySkipped, model.account != null).count { it }
    Column(Modifier.fillMaxSize()) {
        Header("Transactions") { Soft(if (selected.isEmpty()) "Select all" else "Clear", { selected = if (selected.isEmpty()) list.map { it.id }.toSet() else emptySet() }) }
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp), Arrangement.spacedBy(2.dp)) {
            Field(model.search, { model.search = it }, hint = "Name, tag, amount, 500-900", pill = true, color = MaterialTheme.colorScheme.surfaceContainerLowest,
                lead = { Icon(Icons.Default.Search, null) }, trail = { if (model.search.isNotEmpty()) IconButton({ model.search = "" }) { Icon(Icons.Default.Close, "Clear search") } })
            Chips {
                // One button for the period, always showing what is picked.
                Soft({ picking = true; notice = null }) {
                    Text(dates?.let { "${shortDay(it.first)} – ${shortDay(it.second)}" } ?: if (allTime) "All time" else monthName(model.month), maxLines = 1)
                    Icon(Icons.Default.KeyboardArrowDown, "Change period", Modifier.padding(start = 4.dp).size(18.dp))
                }
                Soft({ filtering = true }) { Text(if (filters == 0) "Filter" else "Filter · $filters", maxLines = 1) }
            }
            Row(Modifier.fillMaxWidth()) {
                if (!allTime && dates == null) MonthStep(model)
                Note("${list.size} found · spent ${rupees(list.sumOf { it.spend })}", modifier = Modifier.weight(1f).padding(top = 14.dp))
            }
            notice?.let { Note(it) }
        }
        val days = remember(list) { list.groupBy { it.txn.date }.toList() }
        LazyColumn(Modifier.weight(1f).fillMaxWidth().swipeMonths(model, !allTime && dates == null), contentPadding = listPadding, verticalArrangement = if (model.grid) Arrangement.spacedBy(8.dp) else Arrangement.Top) {
            fun toggle(id: String) { selected = if (id in selected) selected - id else selected + id }
            fun open(item: Item) { if (selected.isEmpty()) model.open(Screen.Detail(item.id, list.map { it.id })) else toggle(item.id) }
            if (model.grid) items(list.chunked(2), key = { it.first().id }) { pair -> TxnTiles(pair, selected, { toggle(it.id) }) { open(it) } }
            else            // One sheet, with a small date line where the day changes.
            itemsIndexed(days, key = { _, d -> d.first.toEpochDay() }) { at, (date, payments) ->
                TxnGroup(payments, first = at == 0, last = at == days.lastIndex, head = {
                    Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = if (model.compact) 6.dp else 10.dp)) {
                        Text(day(date), Modifier.weight(1f), color = soft, style = MaterialTheme.typography.labelMedium)
                        // A single payment already shows its own amount.
                        val spent = payments.sumOf { it.spend }
                        if (payments.size > 1 && spent > 0) Text(rupees(spent), color = soft, style = MaterialTheme.typography.labelMedium)
                    }
                }) { item ->
                    TxnRow(model, item, item.id in selected, dated = false, onLong = { toggle(item.id) }) { open(item) }
                }
            }
        }
        if (selected.isNotEmpty()) BulkBar(model, selected) { selected = emptySet() }
    }
    if (filtering) Panel("Filter", { filtering = false }) {
        Label("Show")
        Chips {
            Choice("Incoming", direction == 1, quiet = true) { direction = if (direction == 1) 0 else 1 }
            Choice("Outgoing", direction == 2, quiet = true) { direction = if (direction == 2) 0 else 2 }
        }
        if (onlySkipped || model.items.any { it.skipped }) Chips {
            Choice("Skipped", onlySkipped, quiet = true, onClick = {
                onlySkipped = !onlySkipped
                notice = null
                // Only widen the period when nothing skipped is in it, and say so.
                if (onlySkipped && model.items.none { it.skipped && inPeriod(it) }) {
                    allTime = true; dates = null
                    notice = "Nothing skipped in this period, so showing all time."
                }
            })
        }
        if (model.view.accounts.size > 1) {
            Label("Account")
            AccountChips(model)
        }
        Button({ filtering = false }, Modifier.fillMaxWidth().height(56.dp)) { Text("Show ${list.size} found") }
    }
    if (picking) DatesSheet(dates?.first, dates?.second, { a, b -> dates = a to b }, close = { picking = false }, presets = {
        val today = java.time.LocalDate.now()
        fun range(from: java.time.LocalDate) { dates = from to today; picking = false }
        fun month(m: java.time.YearMonth) { model.month = m; allTime = false; dates = null; picking = false }
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Soft("Last 7 days", { range(today.minusDays(6)) })
            Soft("Last 30 days", { range(today.minusDays(29)) })
            Soft("Last 3 months", { range(today.minusMonths(3)) })
            Soft("This month", { month(java.time.YearMonth.from(today)) })
            Soft("Last month", { month(java.time.YearMonth.from(today).minusMonths(1)) })
            Soft("This year", { range(today.withDayOfYear(1)) })
            Soft("All time", { allTime = true; dates = null; picking = false })
        }
    })
}
