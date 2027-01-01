package com.jithintm.sift.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import com.jithintm.sift.core.*

private val digits = KeyboardOptions(keyboardType = KeyboardType.Decimal)
private fun typed(paise: Long) = "${paise / 100}"

@Composable
fun WhatIfScreen(model: AppModel) {
    val view = model.view
    val today = model.today()
    val base = remember(view) { WhatIf.base(view.items, view.coverage, today) }
    var income by rememberSaveable(model.viewId) { mutableStateOf(base?.let { typed(it.income) } ?: "") }
    var spend by rememberSaveable(model.viewId) { mutableStateOf(base?.let { typed(it.spend) } ?: "") }
    var raise by rememberSaveable { mutableStateOf("") }
    var percent by rememberSaveable { mutableStateOf(false) }
    var emi by rememberSaveable { mutableStateOf("") }
    var picked by rememberSaveable(model.viewId) { mutableStateOf("") }
    var becomes by rememberSaveable(model.viewId) { mutableStateOf("") }
    val bills = view.recurring
    val bill = bills.firstOrNull { "${it.account}|${it.payee}" == picked }

    val earns = parseMoney(income) ?: 0
    val spends = parseMoney(spend) ?: 0
    val more = if (percent) Math.round(earns * (raise.trim().toDoubleOrNull() ?: 0.0) / 100) else parseMoney(raise) ?: 0
    val changed = listOfNotNull(bill?.let { b -> parseMoney(becomes)?.let { WhatIf.monthly(b.amount, b.every) to WhatIf.monthly(it, b.every) } })
    val now = WhatIf.left(earns, spends)
    val after = WhatIf.left(earns, spends, more, parseMoney(emi) ?: 0, changed)
    val payments = Goals.payments(view.goals, view.items, view.goalOf)
    val goals = view.goals.sumOf { g ->
        val saved = Goals.saved(g, payments[g.id].orEmpty())
        if (saved >= g.target) 0L else Goals.needed(g, saved, today) ?: g.monthly
    }

    Column(Modifier.fillMaxSize()) {
        Header("What if", model)
        LazyColumn(contentPadding = listPadding, verticalArrangement = listGap) {
            item {
                Box16 {
                    Label("Left each month")
                    Text(rupees(after), style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.ExtraBold,
                        color = if (after < 0) bad else MaterialTheme.colorScheme.onSurface)
                    if (after != now) {
                        Pair2("Now", rupees(now))
                        Pair2("Over a year", (if (after > now) "+" else "−") + rupees(kotlin.math.abs(after - now) * 12), if (after > now) accent else bad)
                    }
                    if (after < 0) Note("You would spend more than comes in.", bad)
                    if (goals > 0) {
                        Pair2("Your goals need", rupees(goals))
                        Note(if (after >= goals) "They still fit." else "Short by ${rupees(goals - after.coerceAtLeast(0))} a month.", if (after >= goals) accent else bad)
                    }
                    Note("Only a sum to try out. Nothing is saved.")
                }
            }
            item {
                Box16 {
                    Label("A usual month")
                    Field(income, { income = it }, label = "Comes in, rupees", keyboard = digits)
                    Field(spend, { spend = it }, label = "Spent, rupees", keyboard = digits)
                    Note(base?.let { b -> "From ${b.months.reversed().joinToString { monthName(it) }}. Change them if you like." }
                        ?: "No fully covered month yet, so type your own.")
                }
            }
            item {
                Box16 {
                    Label("A raise")
                    Chips { Choice("Rupees", !percent) { percent = false; raise = "" }; Choice("Percent", percent) { percent = true; raise = "" } }
                    Field(raise, { raise = it }, label = if (percent) "Percent of what comes in" else "Rupees more a month", keyboard = digits)
                }
            }
            item {
                Box16 {
                    Label("A new EMI")
                    Field(emi, { emi = it }, label = "Rupees a month", keyboard = digits)
                }
            }
            if (bills.isNotEmpty()) item {
                Box16 {
                    Label("A repeating payment changes")
                    Pick(bill?.payee ?: "Choose one, such as rent", bills.map { "${it.payee} · ${rupees(it.amount)} every ${it.every.label}" }) {
                        picked = "${bills[it].account}|${bills[it].payee}"; becomes = ""
                    }
                    bill?.let { Field(becomes, { s -> becomes = s }, label = "New amount every ${it.every.label}, 0 if it stops", keyboard = digits) }
                }
            }
        }
    }
}
