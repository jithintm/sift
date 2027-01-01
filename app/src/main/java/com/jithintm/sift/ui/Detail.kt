package com.jithintm.sift.ui

import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.foundation.clickable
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
    var more by remember(item.id) { mutableStateOf(item.outside || item.trip != null || Goals.payments(model.view.goals, listOf(item), model.view.goalOf).isNotEmpty()) }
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
                    Text(item.payee + if (t.amount < 0) " ›" else "", color = soft, modifier = if (t.amount < 0) Modifier.clickable { model.open(Screen.Subject(item.payee, true)) } else Modifier)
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
                Pair2(if (t.amount > 0) "Received in" else "Paid from", model.view.accounts.firstOrNull { it.key == item.accountKey }?.label ?: when (t.account.substringBefore(':')) { GPay.WALLET -> "UPI Lite"; GPay.CARD -> "Card, via Google Pay"; "CARD" -> "Card ··${t.account.substringAfter(':')}"; else -> t.account }, onClick = if (t.amount < 0) ({ model.account = item.accountKey; model.tab(Screen.Spends) }) else null)
                Pair2("On", day(t.date) + if (t.time >= 0) ", ${clockTime(t.time)}" else "")
                // Google Pay gives no balance.
                if (!GPay.own(t.account)) Pair2("Balance after", rupees(t.balance, true))
                Note(t.narration)
                if (t.ref.isNotEmpty()) Note("Ref ${t.ref}")
            }
            val charged = remember(model.view, model.notDoubles) { com.jithintm.sift.extras.doubles(model.view, model.prefs) }
            charged.firstOrNull { it.first.id == item.id || it.second.id == item.id }?.let { d ->
                Box16 {
                    Label("Possible double charge")
                    Note("${rupees(-t.amount)} to ${item.payee} appears twice on ${day(t.date)}. Check with them or your bank.")
                    Soft("Not a duplicate", { model.notDouble(d.key) })
                }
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
                if (item.payee in model.view.splitRules) Note("Payments to ${item.payee} are split automatically.")
                Chips {
                    FilledTonalButton({ splitting = true }) { Text(if (item.shares.any { !it.paid }) "Change split" else "Split with people") }
                    FilledTonalButton({ lending = true }) { Text("Lent to a friend") }
                }
            }
            if (t.amount < 0) Box16 {
                Soft(if (more) "Less" else "More", { more = !more })
                if (more) {
                    if (model.view.goals.isNotEmpty()) {
                        val goals = model.view.goals
                        val current = Goals.payments(goals, listOf(item), model.view.goalOf).keys.firstOrNull()
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Savings goal", Modifier.weight(1f), color = soft)
                            Pick(goals.firstOrNull { it.id == current }?.name ?: "None", listOf("None") + goals.map { it.name }, title = "Savings goal") {
                                model.setGoal(item, if (it == 0) "" else goals[it - 1].id)
                            }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) { Text("Expecting a refund"); Note(if (item.refunded > 0) "Money has come back for this" else "Listed under Money leaks until it comes") }
                        Flip(item.awaiting) { model.expectRefund(item, it) }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) { Text("Outside budget"); Note("Still counts as spent") }
                        Flip(item.outside) { model.setOutside(listOf(item.id), it) }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Trip or event", Modifier.weight(1f))
                        val trips = model.view.trips
                        Pick(item.trip?.name ?: "None", listOf("None") + trips.map { it.name }) { model.setTrip(listOf(item.id), if (it == 0) null else trips[it - 1].id) }
                    }
                    item.trip?.let { trip -> Soft("Open ${trip.name}", { model.open(Screen.Trip(trip.id)) }) }
                }
            }
            if (t.amount > 0 || item.refunded > 0 || item.covered > 0) Box16 {
                if (t.amount < 0) {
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
    if (splitting) SplitDialog(item, model.people, model.view.splitRules[item.payee], { shares, repeat -> model.setShares(item, shares, repeat) }) { splitting = false }
    if (refunding) {
        val options = Insights.refundCandidates(item, model.view.items)
        Panel("Which payment came back?", { refunding = false }) {
            if (options.isEmpty()) Text("No earlier payment of this size or more was found.")
            options.forEach { o -> Option(o.payee, { model.linkRefund(item.id, o.id); refunding = false }, sub = day(o.txn.date), trailing = rupees(-o.txn.amount)) }
        }
    }
}

/** Add people to a payment, sharing it equally or with a typed amount each. */
/** Who shares a payment and how much each owes. Opening it again changes what is not yet paid back. */
@Composable
private fun SplitDialog(item: Item, known: List<String>, rule: SplitRule?, save: (List<Pair<String, Long>>, SplitRule?) -> Unit, close: () -> Unit) {
    var repeats by remember { mutableStateOf(rule != null) }
    val owing = item.shares.filter { !it.paid }
    val total = -item.txn.amount
    val open = (total - item.shares.filter { it.paid }.sumOf { it.amount } - item.refunded - item.covered).coerceAtLeast(0)
    fun plain(paise: Long) = "${paise / 100}" + if (paise % 100 != 0L) ".${(paise % 100).toString().padStart(2, '0')}" else ""
    var names by remember { mutableStateOf(owing.joinToString("") { "${it.person}, " }) }
    var mode by remember { mutableStateOf(if (owing.isEmpty()) Split.Mode.EQUAL else Split.Mode.AMOUNT) }
    var typed by remember { mutableStateOf(owing.associate { it.person to plain(it.amount) }) }
    val people = names.split(",").map { Names.canonical(known, it) }.filter { it.isNotEmpty() }.distinctBy { it.lowercase() }
    // Someone added after the fields were filled starts with an equal part.
    val values = Split.start(open, people, mode) + typed
    val shares = Split.shares(open, people, mode, values)
    Sheet(if (owing.isEmpty()) "Split ${rupees(total)}" else "Change split of ${rupees(total)}", "Save split", shares != null, {
        save(shares!!, if (repeats) SplitRule(item.payee, mode, people, if (mode == Split.Mode.EQUAL) emptyMap() else values, rule?.since ?: item.txn.date) else null)
        close()
    }, close) {
        Field(names, { names = it }, label = "Names, separated by commas")
        // Suggestions are for the name being typed, the one after the last comma.
        val before = names.substringBeforeLast(',', "").split(",").map { it.trim() }.filter { it.isNotEmpty() }
        KnownPeople(known.filter { k -> before.none { it.equals(k, true) } }, names.substringAfterLast(',')) { names = (before + it).joinToString(", ") + ", " }
        if (people.isNotEmpty()) {
            Chips {
                listOf(Split.Mode.EQUAL to "Equally", Split.Mode.PERCENT to "By percent", Split.Mode.AMOUNT to "By amount").forEach { (m, label) ->
                    Choice(label, mode == m) {
                        if (mode != m) {
                            // What is on screen carries over into the new way of typing it.
                            typed = shares.orEmpty().associate { (person, amount) ->
                                person to if (m == Split.Mode.PERCENT) Split.percent(amount, open) else plain(amount)
                            }
                            mode = m
                        }
                    }
                }
            }
            if (mode != Split.Mode.EQUAL) people.forEach { person ->
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(person, fontWeight = FontWeight.SemiBold, maxLines = 1)
                        if (mode == Split.Mode.PERCENT) shares?.firstOrNull { it.first == person }?.let { Note(rupees(it.second, true)) }
                    }
                    Field(values[person].orEmpty(), { typed = typed + (person to it) }, Modifier.width(132.dp),
                        label = if (mode == Split.Mode.PERCENT) "%" else "₹", keyboard = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                }
            }
            if (shares == null) Text(if (mode == Split.Mode.PERCENT) "The percentages must be above 0 and add up to 100 or less." else "That is more than the payment, or an amount is missing.", color = bad)
            else {
                val mine = open - shares.sumOf { it.second }
                Text((if (mode == Split.Mode.EQUAL) "Each owes ${rupees(shares.first().second, true)} · " else "") +
                    "Your part ${rupees(mine, true)}" + if (mode == Split.Mode.PERCENT) " (${(mine * 100 + open / 2) / open}%)" else "")
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Repeat for ${item.payee}")
                    Note("Later payments there are split the same way.")
                }
                Flip(repeats) { repeats = it }
            }
        }
    }
}
