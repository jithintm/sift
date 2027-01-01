package com.jithintm.sift.ui

import android.content.Intent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.jithintm.sift.core.*

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OwesScreen(model: AppModel) {
    val context = LocalContext.current
    val everyone = Insights.debts(model.view.items)
    var settled by rememberSaveable { mutableStateOf(false) }
    val debts = if (settled) everyone else everyone.filter { it.owed > 0 }
    val matches = Insights.repayments(model.view.items)
    var expanded by rememberSaveable { mutableStateOf<String?>(null) }
    var paying by remember { mutableStateOf<Debt?>(null) }
    var choosing by remember { mutableStateOf(false) }
    var lent by remember { mutableStateOf<String?>(null) }
    var merging by remember { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxSize()) {
        Header("Owes me") { Soft("+ Loan", { choosing = true }) }
        LazyColumn(contentPadding = listPadding, verticalArrangement = listGap) {
            if (debts.isEmpty()) item { Note("Nobody owes you anything. Open a payment to split it or mark it as lent.") }
            else item { Box16 { Label("You are owed"); Text(rupees(debts.sumOf { it.owed }, true), style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.ExtraBold) } }
            items(matches, key = { "m" + it.credit.id }) { m ->
                Box16 {
                    Label("Looks like a repayment")
                    Text("${rupees(m.amount, true)} from ${m.person} on ${shortDay(m.credit.txn.date)}", fontWeight = FontWeight.SemiBold)
                    Chips {
                        Button({ debts.firstOrNull { it.person == m.person }?.let { model.repay(it, m.amount, m.credit.id) } }) { Text("Yes, mark paid") }
                        FilledTonalButton({ model.markReviewed(listOf(m.credit.id)) }) { Text("No") }
                    }
                }
            }
            items(debts, key = { it.person.lowercase() }) { debt ->
                Box16(onClick = { expanded = if (expanded == debt.person) null else debt.person }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(debt.person, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        if (debt.owed == 0L) Text("All settled", color = inColor) else Text(rupees(debt.owed, true), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.ExtraBold)
                    }
                    if (expanded == debt.person) {
                        debt.shares.forEach { (item, share) ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Tick(share.paid, { model.setPaid(share, it) }, "Paid")
                                Text("${if (item.category == Categories.LENT) "Loan" else item.payee} · ${shortDay(item.txn.date)}", Modifier.weight(1f).combinedClickableOnce({ model.open(Screen.Detail(item.id, listOf(item.id))) }))
                                Text(rupees(share.amount, true))
                            }
                        }
                        if (debt.owed > 0) FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Soft("Part payment", { paying = debt })
                            Soft("Paid everything", { model.repay(debt, debt.owed) })
                            if (everyone.size > 1) Soft("Merge", { merging = debt.person })
                            Soft("Send bill", { context.startActivity(com.jithintm.sift.extras.billIntent(context, debt, model.prefs.upiId, model.today())) })
                        }
                    } else if (debt.owed > 0) Note("${debt.shares.count { !it.second.paid }} unpaid ›")
                }
            }
            // Paid up people stay out of the way, but can be looked up.
            val done = everyone.count { it.owed <= 0 }
            if (done > 0) item { Soft({ settled = !settled }) { Text(if (settled) "Hide settled" else "Show settled · $done") } }
        }
    }
    if (choosing) {
        // A loan is always one of the payments on a statement.
        var find by remember { mutableStateOf("") }
        val payments = model.view.items.filter { i ->
            i.txn.amount < 0 && i.category != Categories.LENT &&
                (find.isBlank() || i.payee.contains(find.trim(), true) || rupees(-i.txn.amount).contains(find.trim()))
        }.take(30)
        Sheet("Which payment was the loan?", "Cancel", true, { choosing = false }, { choosing = false }) {
            Field(find, { find = it }, hint = "Name or amount", pill = true)
            if (payments.isNotEmpty()) TxnGroup(payments) { i -> TxnRow(model, i) { lent = i.id; choosing = false } }
        }
    }
    merging?.let { from ->
        Panel("$from is the same person as…", { merging = null }) {
            everyone.filter { it.person != from }.forEach { other -> Option(other.person, { model.mergePeople(from, other.person); merging = null }) }
        }
    }
    lent?.let { id -> LendSheet(model, listOf(id), { lent = null }) }
    paying?.let { debt ->
        AskText("Payment from ${debt.person}", "Rupees, up to ${rupees(debt.owed, true)}", number = true,
            valid = { s -> parseMoney(s)?.let { it in 1..debt.owed } == true }, save = { model.repay(debt, parseMoney(it)!!) }) { paying = null }
    }
}
