package com.jithintm.sift.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jithintm.sift.core.*
import java.time.LocalDate
import kotlin.math.abs

/** 85000_00 -> "85k", for the small figures under a date. */
fun short(paise: Long): String {
    val r = abs(paise) / 100
    return when {
        r >= 100_000 -> "%.1fL".format(r / 100_000.0)
        r >= 1_000 -> "%.1fk".format(r / 1000.0).replace(".0k", "k")
        else -> r.toString()
    }
}

@Composable
fun CalendarScreen(model: AppModel) {
    val view = model.view
    val month = model.month
    var picked by rememberSaveable { mutableStateOf<java.time.LocalDate?>(null) }
    // A day picked in another month no longer counts.
    val chosen = picked?.takeIf { java.time.YearMonth.from(it) == month }
        ?: view.coverage.end?.takeIf { java.time.YearMonth.from(it) == month } ?: month.atDay(1)
    val byDay = model.items.filter { it.month == month }.groupBy { it.txn.date }
    val billDays = Insights.bills(view.recurring, view.coverage, month, model.today()).groupBy { it.date }
    val accounts = view.accounts.map { it.key }.filter { model.account == null || it == model.account }
    fun hasData(d: LocalDate) = accounts.any { key -> view.coverage.covered(key, d) }

    Column(Modifier.fillMaxSize()) {
        var jumping by remember { mutableStateOf(false) }
        if (jumping) MonthPicker(model) { jumping = false }
        Header(month.format(java.time.format.DateTimeFormatter.ofPattern("MMM yyyy")), onTitle = { jumping = true }) {
            Soft("Bills", { model.open(Screen.Bills) })
            MonthStep(model)
        }
        LazyColumn(Modifier.fillMaxSize().swipeMonths(model), contentPadding = listPadding, verticalArrangement = listGap) {
            item { AccountChips(model) }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row { "MTWTFSS".forEach { Text(it.toString(), Modifier.weight(1f), textAlign = TextAlign.Center, color = soft, fontSize = 11.sp) } }
                    val blanks = month.atDay(1).dayOfWeek.value - 1
                    (List(blanks) { null } + (1..month.lengthOfMonth()).map { month.atDay(it) }).chunked(7).forEach { week ->
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            week.forEach { d ->
                                if (d == null) Spacer(Modifier.weight(1f)) else {
                                    val list = byDay[d].orEmpty()
                                    val spent = list.sumOf { it.spend }
                                    val income = list.sumOf { it.income }
                                    val label = buildList {
                                        add(d.format(java.time.format.DateTimeFormatter.ofPattern("d MMMM")))
                                        if (spent > 0) add("spent ${rupees(spent)}")
                                        if (income > 0) add("received ${rupees(income)}")
                                        if (d in billDays) add("bill due")
                                        if (!hasData(d)) add("no statement")
                                    }.joinToString(", ")
                                    Surface(
                                        onClick = { picked = d }, shape = RoundedCornerShape(8.dp),
                                        modifier = Modifier.weight(1f).heightIn(min = 54.dp).semantics { contentDescription = label },
                                        color = when {
                                            d == chosen -> MaterialTheme.colorScheme.primaryContainer
                                            !hasData(d) -> MaterialTheme.colorScheme.surfaceContainerHighest
                                            else -> MaterialTheme.colorScheme.surfaceContainerLowest
                                        },
                                        border = BorderStroke(1.dp, if (d == chosen) accent else MaterialTheme.colorScheme.outlineVariant),
                                    ) {
                                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                                            Text(d.dayOfMonth.toString() + if (d in billDays) " •" else "", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = if (hasData(d)) MaterialTheme.colorScheme.onSurface else soft)
                                            if (spent > 0) Text(short(spent), fontSize = 10.sp, color = outColor, maxLines = 1)
                                            if (income > 0) Text("+" + short(income), fontSize = 10.sp, color = inColor, maxLines = 1)
                                        }
                                    }
                                }
                            }
                            repeat(7 - week.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
            item { Note("Red: spent · green: money in · dot: bill. Grey days have no statement.") }
            val list = byDay[chosen].orEmpty().sortedWith(latestFirst)
            item {
                Row {
                    Text(day(chosen), Modifier.weight(1f), fontWeight = FontWeight.Bold)
                    Note(if (!hasData(chosen)) "No data" else "Spent ${rupees(list.sumOf { it.spend })}")
                }
            }
            items(billDays[chosen].orEmpty().filter { it.due != Due.PAID }) { b -> BillCard(model, b) }
            // The day is named above, so the rows leave it out.
            payments(model, list, dated = false)
        }
    }
}

@Composable
private fun BillCard(model: AppModel, bill: Bill, onLong: (() -> Unit)? = null) {
    val r = model.view.recurring.firstOrNull { it.payee == bill.payee && it.amount == bill.amount }
    Box16(Modifier.combinedClickableOnce({ model.open(Screen.Subject(bill.payee, true)) }, onLong)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(bill.payee, fontWeight = FontWeight.SemiBold)
                Note("${day(bill.date)}" + (r?.let { " · every ${it.every.label}" } ?: ""))
                if (r?.dearer == true) Note("Price went up from ${rupees(r.usual)}", bad)
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(rupees(bill.amount), fontWeight = FontWeight.Bold)
                Note(
                    when (bill.due) { Due.PAID -> "Paid"; Due.UPCOMING -> "Upcoming"; Due.OVERDUE -> "Not paid"; Due.UNKNOWN -> "Upload to check" },
                    when (bill.due) { Due.PAID -> inColor; Due.UPCOMING -> investColor; Due.OVERDUE -> bad; Due.UNKNOWN -> soft },
                )
            }
        }
    }
}

@Composable
fun BillsScreen(model: AppModel) {
    val view = model.view
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var removing by remember { mutableStateOf<String?>(null) }
    val today = model.today()
    val months = (-1L..1L).map { java.time.YearMonth.from(today).plusMonths(it) }
    val bills = months.flatMap { Insights.bills(view.recurring, view.coverage, it, today) }
    val shown = bills.filter {
        when (tab) {
            0 -> it.due == Due.UPCOMING && !it.date.isAfter(today.plusDays(45))
            1 -> it.due == Due.OVERDUE || it.due == Due.UNKNOWN && it.date.isAfter(today.minusDays(45))
            else -> it.due == Due.PAID
        }
    }.sortedBy { if (tab == 0) it.date.toEpochDay() else -it.date.toEpochDay() }
    Column(Modifier.fillMaxSize()) {
        Header("Bills and repeats", model)
        LazyColumn(contentPadding = listPadding, verticalArrangement = listGap) {
            items(view.cardDues.filter { !it.paid && !it.date.isBefore(today) }, key = { it.account }) { due ->
                Box16 { Pair2("Card ··${due.digits} bill · due ${shortDay(due.date)}", rupees(due.amount)) }
            }
            item { Chips { listOf("Upcoming", "Overdue", "Paid").forEachIndexed { i, s -> Choice(s, tab == i) { tab = i } } } }
            if (view.recurring.isEmpty()) item { Note("Payments that repeat appear here after two or three months of statements.") }
            else if (shown.isEmpty()) item { Note("Nothing here.") }
            items(shown) { b -> BillCard(model, b) { removing = b.payee } }
            if (shown.isNotEmpty()) item { Note("Long-press a bill to remove it if it is not one. Dates are estimated from past payments.") }
        }
    }
    removing?.let { p -> Ask("Not a bill?", "Stop treating $p as a repeating payment.", "Remove", { model.notABill(p) }) { removing = null } }
}
