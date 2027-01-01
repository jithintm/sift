package com.jithintm.sift.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import com.jithintm.sift.core.*
import java.time.temporal.ChronoUnit

/** Money that may be slipping away: double charges, refunds not back, fees, autopays and rising prices. */
@Composable
fun LeaksScreen(model: AppModel) {
    val view = model.view
    val today = model.today()
    val end = view.coverage.end ?: today
    val doubled = remember(view, model.notDoubles) { com.jithintm.sift.extras.doubles(view, model.prefs) }
    val waiting = remember(view) { Leaks.waiting(view.items) }
    val fees = remember(view) { Leaks.fees(view.items, end) }
    val autopays = remember(view) { Leaks.autopays(view.recurring, view.items, end) }
    val creep = remember(view) { Leaks.creep(view.recurring, view.items, end) }
    fun open(item: Item) = model.open(Screen.Detail(item.id, listOf(item.id)))
    Column(Modifier.fillMaxSize()) {
        Header("Money leaks", model)
        LazyColumn(contentPadding = listPadding, verticalArrangement = listGap) {
            if (doubled.isNotEmpty()) item {
                Box16 {
                    Label("Possible double charges")
                    doubled.take(20).forEach { d ->
                        Pair2("${d.first.payee} · ${day(d.first.txn.date)}", "2 × ${rupees(-d.first.txn.amount)}") {
                            model.open(Screen.Detail(d.first.id, listOf(d.first.id, d.second.id)))
                        }
                    }
                }
            }
            item {
                Box16 {
                    Label("Waiting for refunds")
                    if (waiting.isEmpty()) Note("Returned something? Open the payment, tap More and turn on Expecting a refund.")
                    waiting.forEach { i ->
                        val days = ChronoUnit.DAYS.between(i.txn.date, today)
                        Pair2("${i.payee} · paid $days days ago", rupees(-i.txn.amount)) { open(i) }
                        Leaks.candidates(i, view.items).forEach { c ->
                            Soft("This is it: ${rupees(c.txn.amount)} from ${c.payee}, ${shortDay(c.txn.date)}", { model.linkRefund(c.id, i.id) })
                        }
                    }
                    if (waiting.isNotEmpty() && end.isBefore(today)) Note("Statements go up to ${day(end)}. A refund since then shows after the next one.")
                }
            }
            if (fees.isNotEmpty()) item {
                Box16 {
                    Label("Bank fees and charges, last 12 months")
                    Text(rupees(fees.sumOf { it.total }, true), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.ExtraBold)
                    fees.take(12).forEach { f -> Pair2("${f.payee} · ${f.times}×", rupees(f.total, true)) { model.open(Screen.Subject(f.payee, true)) } }
                }
            }
            if (autopays.isNotEmpty()) item {
                Box16 {
                    Label("Autopays seen in your statements")
                    Text("${rupees(autopays.sumOf { it.yearly })} a year", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.ExtraBold)
                    autopays.forEach { a -> Pair2("${a.payee} · every ${a.every.label}", rupees(a.amount)) { model.open(Screen.Subject(a.payee, true)) } }
                }
            }
            if (creep.isNotEmpty()) item {
                Box16 {
                    Label("Got dearer")
                    creep.take(12).forEach { c ->
                        Pair2(c.payee + (c.yearly?.let { " · ${rupees(it)} more a year" } ?: " · usual visit"), "${rupees(c.before)} → ${rupees(c.now)}") {
                            model.open(Screen.Subject(c.payee, true))
                        }
                    }
                }
            }
            if (doubled.isEmpty() && fees.isEmpty() && autopays.isEmpty() && creep.isEmpty())
                item { Note("No double charges, bank fees, autopays or price rises found in what you've added.") }
        }
    }
}
