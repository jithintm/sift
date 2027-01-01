package com.jithintm.sift.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.jithintm.sift.core.*
import java.time.LocalDate
import java.util.UUID

@Composable
fun TripsScreen(model: AppModel) {
    var adding by remember { mutableStateOf(false) }
    val trips = remember(model.view) { model.view.trips.sortedByDescending { it.from } }
    // Spent per trip, summed once rather than filtering every payment for each row.
    val spentBy = remember(model.view) { model.view.items.mapNotNull { i -> i.trip?.let { it.id to i.spend } }.groupBy({ it.first }, { it.second }).mapValues { it.value.sum() } }
    Column(Modifier.fillMaxSize()) {
        Header("Trips and events", model) { Soft("+ New", { adding = true }) }
        LazyColumn(contentPadding = listPadding, verticalArrangement = listGap) {
            if (model.view.trips.isEmpty()) item { Note("Make one for a holiday, a wedding or a house move, then add payments to it.") }
            items(trips, key = { it.id }) { trip ->
                val spent = spentBy[trip.id] ?: 0L
                Box16(onClick = { model.open(Screen.Trip(trip.id)) }) {
                    Meter(trip.name, rupees(spent) + if (trip.budget > 0) " / ${rupees(trip.budget)}" else "",
                        if (trip.budget > 0) spent.toFloat() / trip.budget else 0f, if (trip.budget in 1 until spent) bad else accent,
                        listOfNotNull(trip.from?.let(::day), trip.to?.let(::day)).joinToString(" – ").ifEmpty { null })
                }
            }
        }
    }
    if (adding) TripDialog(model, null) { adding = false }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TripDialog(model: AppModel, trip: Trip?, close: () -> Unit) {
    var name by remember { mutableStateOf(trip?.name ?: "") }
    var budget by remember { mutableStateOf(trip?.budget?.takeIf { it > 0 }?.let { (it / 100).toString() } ?: "") }
    var inBudget by remember { mutableStateOf(trip?.inBudget ?: false) }
    var from by remember { mutableStateOf(trip?.from) }
    var to by remember { mutableStateOf(trip?.to) }
    var picking by remember { mutableStateOf(false) }
    Sheet(if (trip == null) "New trip or event" else "Edit", "Save", name.isNotBlank(),
        { model.saveTrip(Trip(trip?.id ?: UUID.randomUUID().toString(), name.trim(), from, to, parseMoney(budget) ?: 0, inBudget)); close() }, close) {
        Field(name, { name = it }, label = "Name")
        Field(budget, { budget = it }, label = "Budget in rupees, optional")
        Option(if (from == null) "Dates, optional" else "${day(from!!)} – ${day(to ?: from!!)}", { picking = true })
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Count inside monthly budgets", Modifier.weight(1f))
            Flip(inBudget) { inBudget = it }
        }
    }
    if (picking) DatesSheet(from, to, { a, b -> from = a; to = b }) { picking = false }
}

@Composable
fun TripScreen(model: AppModel, id: String) {
    val trip = model.view.trips.firstOrNull { it.id == id } ?: run { LaunchedEffect(Unit) { model.back() }; return }
    var editing by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
    var splitting by remember { mutableStateOf(false) }
    val items = remember(model.view, id) { model.view.items.filter { it.trip?.id == id } }
    val suggestions = remember(model.view, id) { Insights.tripSuggestions(trip, model.view.items) }
    val spent = items.sumOf { it.spend }
    Column(Modifier.fillMaxSize()) {
        Header(trip.name, model, listOfNotNull(trip.from?.let(::shortDay), trip.to?.let(::shortDay)).joinToString(" – ").ifEmpty { null }) {
            Soft("Edit", { editing = true })
            Soft("Delete", { deleting = true })
        }
        LazyColumn(contentPadding = listPadding, verticalArrangement = listGap) {
            item {
                Box16 {
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(rupees(spent), Modifier.weight(1f), style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.ExtraBold)
                        if (trip.budget > 0) Note("of ${rupees(trip.budget)}")
                    }
                    if (trip.budget > 0) Meter("", "", spent.toFloat() / trip.budget, if (spent > trip.budget) bad else accent)
                    Note(if (trip.inBudget) "Counted inside your monthly budgets" else "Outside your monthly budgets")
                }
            }
            if (model.together) item {
                Box16 {
                    Label("Who paid")
                    model.profiles.forEach { p -> Pair2(p.name, rupees(items.filter { it.profile == p.id }.sumOf { -it.txn.amount - it.refunded })) }
                }
            }
            if (suggestions.isNotEmpty()) item {
                Box16 {
                    Label("${suggestions.size} payments in these dates")
                    suggestions.take(10).forEach { s -> Pair2("${shortDay(s.txn.date)} · ${s.payee} · ${rupees(s.spend)}", "Add", accent) { model.setTrip(listOf(s.id), id) } }
                    Soft("Add all", { model.setTrip(suggestions.map { it.id }, id) })
                }
            }
            item {
                Chips {
                    FilledTonalButton({ adding = true }) { Text("Add other payments") }
                    if (items.any { it.shares.isEmpty() && it.spend > 0 }) FilledTonalButton({ splitting = true }) { Text("Split the trip") }
                }
            }
            payments(model, items)
            item { Note("Cash spent shows only as the ATM withdrawal.") }
        }
    }
    if (editing) TripDialog(model, trip) { editing = false }
    if (splitting) TripSplit(model, items.filter { it.shares.isEmpty() && it.spend > 0 }) { splitting = false }
    if (deleting) Ask("Delete ${trip.name}?", "The payments stay; only the trip is removed.", "Delete", { model.deleteTrip(id) }) { deleting = false }
    if (adding) {
        val options = model.view.items.filter { it.trip == null && it.spend > 0 }.take(200)
        Panel("Add payments", { adding = false }) {
            if (options.isEmpty()) Text("Every payment is already on a trip.")
            options.forEach { o -> Option(o.payee, { model.setTrip(listOf(o.id), id) }, sub = day(o.txn.date), trailing = "Add ${rupees(o.spend)}") }
        }
    }
}

/** Splits everything on a trip at once, equally. */
@Composable
private fun TripSplit(model: AppModel, items: List<Item>, close: () -> Unit) {
    var names by remember { mutableStateOf("") }
    val known = model.people
    val people = names.split(",").map { Names.canonical(known, it) }.filter { it.isNotEmpty() }.distinctBy { it.lowercase() }
    val each = items.sumOf { it.spend / (people.size + 1) }
    Sheet("Split the trip", "Split ${items.size} payments", people.isNotEmpty(), { model.splitAll(items, people); close() }, close) {
        Field(names, { names = it }, label = "Names, separated by commas")
        val before = names.substringBeforeLast(',', "").split(",").map { it.trim() }.filter { it.isNotEmpty() }
        KnownPeople(known.filter { k -> before.none { it.equals(k, true) } }, names.substringAfterLast(',')) { names = (before + it).joinToString(", ") + ", " }
        if (people.isNotEmpty()) Text("Each owes ${rupees(each, true)} · your part ${rupees(items.sumOf { it.spend } - each * people.size, true)}")
        Note("Covers only what you paid, and leaves payments already split as they are. Send reminders from Owes me.")
    }
}
