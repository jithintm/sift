package com.jithintm.sift.ui

import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jithintm.sift.core.*
import java.time.LocalDate
import java.util.UUID

private val number = KeyboardOptions(keyboardType = KeyboardType.Decimal)
private fun plain(paise: Long) = if (paise == 0L) "" else "${paise / 100}"

@Composable
fun GoalsScreen(model: AppModel) {
    val view = model.view
    var editing by remember { mutableStateOf<Goal?>(null) }
    var adding by remember { mutableStateOf(false) }
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    val payments = Goals.payments(view.goals, view.items, view.goalOf)
    val today = model.today()
    Column(Modifier.fillMaxSize()) {
        Header("Savings goals", model) { Soft({ adding = true }) { Text("+ New") } }
        LazyColumn(contentPadding = listPadding, verticalArrangement = listGap) {
            if (view.goals.isEmpty()) item { Note("Name something to save for. Mark payments towards it, or pick a repeating payment that fills it by itself.") }
            items(view.goals, key = { it.id }) { goal ->
                val mine = payments[goal.id].orEmpty()
                val saved = Goals.saved(goal, mine)
                Box16(onClick = { open = if (open == goal.id) null else goal.id }) {
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(goal.name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Note("${(saved * 100 / goal.target.coerceAtLeast(1))}%")
                    }
                    Meter("${rupees(saved)} of ${rupees(goal.target)}", "", saved.toFloat() / goal.target.coerceAtLeast(1), accent)
                    Goals.needed(goal, saved, today)?.let { Note(if (saved >= goal.target) "Reached" else "${rupees(it)} a month to reach it by ${monthName(java.time.YearMonth.from(goal.by!!))}") }
                    if (goal.monthly > 0) {
                        val month = java.time.YearMonth.from(view.coverage.end ?: today)
                        Note("${rupees(mine.filter { it.month == month }.sumOf { -it.txn.amount })} of ${rupees(goal.monthly)} in ${monthName(month)}")
                    }
                    if (open == goal.id) {
                        mine.sortedByDescending { it.txn.date }.take(20).forEach { p -> Pair2("${shortDay(p.txn.date)} · ${p.payee}", rupees(-p.txn.amount)) { model.open(Screen.Detail(p.id, listOf(p.id))) } }
                        Soft({ editing = goal }) { Text("Edit") }
                    }
                }
            }
        }
    }
    if (adding) GoalSheet(model, null) { adding = false }
    editing?.let { GoalSheet(model, it) { editing = null } }
}

@Composable
private fun GoalSheet(model: AppModel, goal: Goal?, close: () -> Unit) {
    var name by remember { mutableStateOf(goal?.name.orEmpty()) }
    var target by remember { mutableStateOf(plain(goal?.target ?: 0)) }
    var start by remember { mutableStateOf(plain(goal?.start ?: 0)) }
    var monthly by remember { mutableStateOf(plain(goal?.monthly ?: 0)) }
    var by by remember { mutableStateOf(goal?.by) }
    var payees by remember { mutableStateOf(goal?.payees.orEmpty()) }
    var picking by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    // In Together, a new goal is shared only if asked.
    val linked = if (model.together) model.profiles.filter { it.id in model.hub.profiles } else emptyList()
    val unshared = model.profiles.firstOrNull { it.id !in model.hub.profiles }
    var keepIn by remember { mutableStateOf(if (model.together) (unshared ?: model.profiles.firstOrNull())?.id else null) }
    val taken = model.view.goals.filter { it.id != goal?.id }.flatMap { it.payees }.toSet()
    val repeating = (model.view.recurring.map { it.payee }.distinct() + payees).distinct().filter { it !in taken }
    val money = parseMoney(target)
    Sheet(if (goal == null) "New goal" else "Edit goal", "Save", name.isNotBlank() && money != null && money > 0, {
        model.saveGoal(Goal(goal?.id ?: UUID.randomUUID().toString(), name.trim(), money!!, by, parseMoney(monthly) ?: 0, parseMoney(start) ?: 0,
            payees, goal?.since ?: model.today()), keepIn)
        close()
    }, close) {
        Field(name, { name = it }, label = "What for")
        Field(target, { target = it }, label = "Target, rupees", keyboard = number)
        Field(start, { start = it }, label = "Saved already, rupees", keyboard = number)
        Field(monthly, { monthly = it }, label = "Planned each month, rupees", keyboard = number)
        Chips {
            Soft({ picking = true }) { Text(by?.let { "By ${day(it)}" } ?: "Pick a target date") }
            if (by != null) Soft({ by = null }) { Text("No date") }
        }
        if (repeating.isNotEmpty()) {
            Label("Repeating payments that fill it from now on")
            Chips { repeating.forEach { p -> Choice(p, p in payees) { payees = if (p in payees) payees - p else payees + p } } }
        }
        if (goal == null && linked.isNotEmpty()) {
            Label("Share with")
            Chips {
                unshared?.let { p -> Choice("No one", keepIn == p.id) { keepIn = p.id } }
                linked.forEach { p -> Choice("Who has ${p.name}", keepIn == p.id) { keepIn = p.id } }
            }
            if (keepIn != unshared?.id) Note("They see the goal. Payments count for them only from profiles you both have.")
        }
        goal?.let { g -> linked.firstOrNull { it.id == model.holds(Kind.GOAL, g.id) }?.let { Note("Shared with those who have ${it.name}.") } }
        if (goal != null) Soft({ deleting = true }) { Text("Delete goal") }
    }
    if (picking) DatesSheet(by ?: model.today(), by ?: model.today(), { from, _ -> by = from }) { picking = false }
    if (deleting && goal != null) Ask("Delete ${goal.name}?", "Only the goal is removed. Its payments stay.", "Delete", { model.deleteGoal(goal.id); close() }) { deleting = false }
}

@Composable
fun WorthScreen(model: AppModel) {
    val view = model.view
    var editing by remember { mutableStateOf<Worth?>(null) }
    var adding by remember { mutableStateOf(false) }
    val today = model.today()
    val typed = NetWorth.on(view.worth, today).sortedByDescending { it.value }
    val bank = view.accounts.sumOf { it.balance }
    val cards = view.cardDues.filter { !it.paid && !it.date.isBefore(today) }.sumOf { it.amount }
    val net = bank + typed.sumOf { if (it.loan) -it.value else it.value } - cards
    val history = NetWorth.history(view.items.filterNot { GPay.own(it.txn.account) }.map { it.txn.copy(account = it.accountKey) }, view.worth, java.time.YearMonth.from(today), 12)
    Column(Modifier.fillMaxSize()) {
        Header("Net worth", model) { Soft({ adding = true }) { Text("+ Add") } }
        LazyColumn(contentPadding = listPadding, verticalArrangement = listGap) {
            item {
                Box16 {
                    Label("Today, from what is known")
                    Text(rupees(net), style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.ExtraBold)
                    Pair2("Bank balances", rupees(bank))
                    if (cards > 0) Pair2("Card bills due", "−${rupees(cards)}")
                    if (history.size > 1) {
                        Trend(history.map { it.net })
                        Row { Note(monthName(history.first().month), modifier = Modifier.weight(1f)); Note(monthName(history.last().month)) }
                    }
                }
            }
            listOf(false to "What you own", true to "What you owe").forEach { (loan, title) ->
                val rows = typed.filter { it.loan == loan }
                if (rows.isNotEmpty()) item {
                    Box16 {
                        Pair2(title, rupees(rows.sumOf { it.value }))
                        rows.forEach { w -> Pair2("${w.name} · ${shortDay(w.day)}", rupees(w.value), onClick = { editing = w }) }
                    }
                }
            }
            item { Note("Bank balances come from your statements. Everything else is what you type, so update it now and then.") }
        }
    }
    if (adding) WorthSheet(model, null) { adding = false }
    editing?.let { WorthSheet(model, it) { editing = null } }
}

@Composable
private fun WorthSheet(model: AppModel, old: Worth?, close: () -> Unit) {
    var name by remember { mutableStateOf(old?.name.orEmpty()) }
    var value by remember { mutableStateOf(plain(old?.value ?: 0)) }
    var loan by remember { mutableStateOf(old?.loan ?: false) }
    var deleting by remember { mutableStateOf(false) }
    val money = parseMoney(value)
    Sheet(if (old == null) "Add an asset or loan" else "Update ${old.name}", "Save", name.isNotBlank() && money != null, {
        model.saveWorth(Worth(name.trim().replace("|", " "), model.today(), money!!, loan)); close()
    }, close) {
        if (old == null) {
            Chips { Choice("I own it", !loan) { loan = false }; Choice("I owe it", loan) { loan = true } }
            Field(name, { name = it }, label = "Name, such as PPF or car loan")
        }
        Field(value, { value = it }, label = "Worth today, rupees", keyboard = number)
        // EMIs paid to a lender named in the loan. Part of each is interest, so the value is left for you to set.
        if (old != null && old.loan) {
            val words = old.name.lowercase().split(" ").filter { it.length >= 4 && it != "loan" }
            val paid = model.view.items.filter { i -> i.category == "EMI & loans" && i.txn.date.isAfter(old.day) && words.any { it in i.payee.lowercase() } }
            if (paid.isNotEmpty()) Note("${rupees(paid.sumOf { -it.txn.amount })} in EMIs since you set this on ${shortDay(old.day)}. Part of that is interest, so check your loan statement.")
        }
        if (old != null) Soft({ deleting = true }) { Text("Delete, with its history") }
    }
    if (deleting && old != null) Ask("Delete ${old.name}?", "Its history goes with it.", "Delete", { model.deleteWorth(old.name); close() }) { deleting = false }
}

@Composable
private fun Trend(points: List<Long>) {
    val color = accent
    Canvas(Modifier.fillMaxWidth().height(96.dp).padding(vertical = 6.dp)) {
        val low = points.min()
        val span = (points.max() - low).coerceAtLeast(1)
        fun at(i: Int) = Offset(size.width * i / (points.size - 1), size.height * (1 - (points[i] - low).toFloat() / span))
        val path = Path()
        points.indices.forEach { i -> if (i == 0) path.moveTo(at(i).x, at(i).y) else path.lineTo(at(i).x, at(i).y) }
        drawPath(path, color, style = Stroke(2.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round))
        drawCircle(color, 5.dp.toPx(), at(points.lastIndex))
    }
}

/** What came in, and in one bar how much of it was spent, invested or saved. */
@Composable
fun FlowChart(flow: Flow) {
    val invested = flow.to.firstOrNull { it.first == "Invested" }?.second ?: 0L
    val saved = flow.to.firstOrNull { it.first == "Saved" }?.second ?: 0L
    val drawn = flow.from.firstOrNull { it.first == "From savings" }?.second ?: 0L
    val parts = listOf(Triple("Spent", flow.total - invested - saved, MaterialTheme.colorScheme.onSurface),
        Triple("Invested", invested, investColor), Triple("Saved", saved, inColor)).filter { it.second > 0 }
    Text(rupees(flow.total - drawn), style = MaterialTheme.typography.headlineMedium)
    Note(if (flow.from.size - (if (drawn > 0) 1 else 0) == 1) "came in from ${flow.from.first().first}" else "came in")
    Row(Modifier.fillMaxWidth().height(20.dp).clip(RoundedCornerShape(10.dp)), Arrangement.spacedBy(2.dp)) {
        parts.forEach { (_, value, color) -> Box(Modifier.weight(value.toFloat()).fillMaxHeight().background(color)) }
    }
    parts.forEach { (name, value, color) ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(10.dp).background(color, CircleShape))
            Text(name, Modifier.weight(1f).padding(start = 8.dp), color = soft)
            Text("${(value * 100 + flow.total / 2) / flow.total}%", Modifier.padding(end = 12.dp), color = soft, style = MaterialTheme.typography.bodySmall)
            Text(rupees(value), fontWeight = FontWeight.SemiBold)
        }
    }
    if (drawn > 0) Note("${rupees(drawn)} of it came out of savings.", bad)
}
