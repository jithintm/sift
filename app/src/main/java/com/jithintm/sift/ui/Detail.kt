package com.jithintm.sift.ui

import android.content.Intent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.jithintm.sift.core.*

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DetailScreen(model: AppModel, screen: Screen.Detail) {
    val item = model.item(screen.id) ?: run { LaunchedEffect(Unit) { model.back() }; return }
    val t = item.txn
    val at = screen.list.indexOf(screen.id)
    fun step(by: Int) { screen.list.getOrNull(at + by)?.let { model.back(); model.open(Screen.Detail(it, screen.list)) } }
    var always by remember(item.id) { mutableStateOf(false) }
    var note by remember(item.id, item.note) { mutableStateOf(item.note) }
    var tagging by remember(item.id) { mutableStateOf(false) }
    var renaming by remember(item.id) { mutableStateOf(false) }
    var splitting by remember(item.id) { mutableStateOf(false) }
    var lending by remember(item.id) { mutableStateOf(false) }
    var refunding by remember(item.id) { mutableStateOf(false) }
    // Read the newest text on the way out, not the state that existed when the screen opened.
    val latest by rememberUpdatedState(note)
    DisposableEffect(item.id) { onDispose { model.setNote(item.id, latest.trim()) } }

    Column(Modifier.fillMaxSize()) {
        Header("Payment", model) {
            IconButton({ step(-1) }, enabled = at > 0) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Previous payment") }
            IconButton({ step(1) }, enabled = at >= 0 && at < screen.list.lastIndex) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Next payment") }
        }
        Column(Modifier.verticalScroll(rememberScrollState()).imePadding().padding(listPadding), listGap) {
            Box16 {
                Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
                    Text((if (t.amount > 0) "+ " else "− ") + rupees(kotlin.math.abs(t.amount), true),
                        style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.ExtraBold, color = if (t.amount > 0) inColor else MaterialTheme.colorScheme.onSurface)
                    Text(item.payee, color = soft)
                    Pick(item.category, model.view.categories, title = "Category") {
                        val c = model.view.categories[it]
                        if (c == Categories.LENT && t.amount < 0) lending = true else model.setCategory(listOf(item.id), c, always)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Tick(always, { always = it }, "Use for every payment")
                        Note("Use the category every time for ${item.payee}")
                    }
                }
            }
            Box16 {
                Pair2(if (t.amount > 0) "Received in" else "Paid from", model.view.accounts.firstOrNull { it.key == item.accountKey }?.label ?: when (t.account.substringBefore(':')) { GPay.WALLET -> "UPI Lite"; GPay.CARD -> "Card, via Google Pay"; else -> t.account })
                Pair2("On", day(t.date) + if (t.time >= 0) ", ${clockTime(t.time)}" else "")
                // Google Pay gives no balance.
                if (!GPay.own(t.account)) Pair2("Balance after", rupees(t.balance, true))
                Note(t.narration)
                if (t.ref.isNotEmpty()) Note("Ref ${t.ref}")
            }
            if (t.amount < 0 && item.category == Categories.LENT) Box16 {
                Label("Loan")
                item.shares.forEach { s ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Tick(s.paid, { model.setPaid(s, it) }, "Paid")
                        Text("${s.person} ${rupees(s.amount, true)}" + if (s.paid) " · paid back" else " · owes", Modifier.weight(1f))
                    }
                }
                Soft("Not a loan", { model.setCategory(listOf(item.id), Categories.OTHER) })
            } else if (t.amount < 0) Box16 {
                Label("Split")
                item.shares.forEach { s ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Tick(s.paid, { model.setPaid(s, it) }, "Paid")
                        Text("${s.person} ${rupees(s.amount, true)}" + if (s.paid) " · paid" else " · owes", Modifier.weight(1f))
                        IconButton({ model.removeShare(s) }) { Icon(Icons.Default.Close, "Remove ${s.person}") }
                    }
                }
                if (item.shares.isNotEmpty()) Pair2("Your share", rupees(item.spend, true))
                Chips {
                    FilledTonalButton({ splitting = true }) { Text("Split with people") }
                    FilledTonalButton({ lending = true }) { Text("Lent to a friend") }
                }
            }
            Box16 {
                if (t.amount < 0) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) { Text("Outside budget"); Note("Still counts as spent") }
                        Flip(item.outside) { model.setOutside(listOf(item.id), it) }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Trip or event", Modifier.weight(1f))
                        val trips = model.view.trips
                        Pick(item.trip?.name ?: "None", listOf("None") + trips.map { it.name }) { model.setTrip(listOf(item.id), if (it == 0) null else trips[it - 1].id) }
                    }
                    if (item.refunded > 0) Pair2("Refunded", rupees(item.refunded, true), inColor)
                    if (item.covered > 0) Pair2("Card payments listed one by one", rupees(item.covered, true))
                } else {
                    val of = item.refundOf?.let(model::item)
                    if (of != null) {
                        Pair2("Refund for", "${of.payee} · ${shortDay(of.txn.date)}")
                        Soft("Unlink", { model.linkRefund(item.id, null) })
                    } else FilledTonalButton({ refunding = true }) { Text("This is a refund for…") }
                }
            }
            Box16 {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item.tags.forEach { tag -> InputChip(false, { model.removeTag(item.id, tag) }, { Text("#$tag") }, shape = CircleShape,
                        trailingIcon = { Icon(Icons.Default.Close, "Remove tag", Modifier.size(16.dp)) }) }
                    Pill({ tagging = true }, { Text("+ tag") })
                }
                Field(note, { note = it }, label = "Note")
                if (note.trim() != item.note) Button({ model.setNote(item.id, note.trim()) }) { Text("Save note") }
            }
            Soft("Rename “${item.payee}”", { renaming = true })
        }
    }
    if (tagging) AskText("Add a tag", "Tag", save = { model.addTag(listOf(item.id), it) }) { tagging = false }
    if (renaming) AskText("Name for ${item.payee}", "Name", item.payee, allowEmpty = true, save = { model.rename(item, it) }) { renaming = false }
    if (lending) LendSheet(model, listOf(item.id), { lending = false })
    if (splitting) SplitDialog(item, model.people, { model.addShares(item, it) }) { splitting = false }
    if (refunding) {
        val options = Insights.refundCandidates(item, model.view.items)
        Panel("Which payment came back?", { refunding = false }) {
            if (options.isEmpty()) Text("No earlier payment of this size or more was found.")
            options.forEach { o -> Option(o.payee, { model.linkRefund(item.id, o.id); refunding = false }, sub = day(o.txn.date), trailing = rupees(-o.txn.amount)) }
        }
    }
}

/** Add people to a payment, sharing it equally or with a typed amount each. */
@Composable
private fun SplitDialog(item: Item, known: List<String>, save: (List<Pair<String, Long>>) -> Unit, close: () -> Unit) {
    var names by remember { mutableStateOf("") }
    var amount by remember { mutableStateOf("") }
    val total = -item.txn.amount
    val taken = item.shares.sumOf { it.amount }
    val people = names.split(",").map { Names.canonical(known, it) }.filter { it.isNotEmpty() }.distinctBy { it.lowercase() }
    val each = if (amount.isBlank()) { if (people.isEmpty()) 0 else (total - taken) / (people.size + 1) } else parseMoney(amount) ?: 0
    val fits = people.isNotEmpty() && each > 0 && taken + each * people.size <= total
    Sheet("Split ${rupees(total)}", "Save split", fits, { save(people.map { it to each }); close() }, close) {
        Field(names, { names = it }, label = "Names, separated by commas")
        // Suggestions are for the name being typed, the one after the last comma.
        val before = names.substringBeforeLast(',', "").split(",").map { it.trim() }.filter { it.isNotEmpty() }
        KnownPeople(known.filter { k -> before.none { it.equals(k, true) } }, names.substringAfterLast(',')) { names = (before + it).joinToString(", ") + ", " }
        Field(amount, { amount = it }, label = "Amount each", hint = "Empty = equal, with you")
        if (people.isNotEmpty()) Text(if (fits) "Each owes ${rupees(each, true)}" else "That is more than the payment.", color = if (fits) MaterialTheme.colorScheme.onSurface else bad)
    }
}

/** Opens the share sheet; nothing is sent until the user picks an app and sends it. */
fun reminderIntent(debt: Debt): Intent {
    val lines = debt.shares.filter { !it.second.paid }
        .joinToString("\n") { (item, share) -> "${rupees(share.amount, true)} ${if (item.category == Categories.LENT) "lent" else "for ${item.payee}"} on ${day(item.txn.date)}" }
    return Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "Hi ${debt.person}, you owe me ${rupees(debt.owed, true)}:\n$lines")
}
