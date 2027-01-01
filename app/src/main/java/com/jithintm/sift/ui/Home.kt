package com.jithintm.sift.ui

import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.rememberLauncherForActivityResult
import android.os.Build
import android.Manifest
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PieChart
import androidx.compose.material.icons.filled.Luggage
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.jithintm.sift.core.*
import com.jithintm.sift.data.TOGETHER

val listPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 108.dp)
val listGap = Arrangement.spacedBy(10.dp)

@Composable
fun HomeScreen(model: AppModel, add: () -> Unit) {
    var switching by remember { mutableStateOf(false) }
    var arranging by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<com.jithintm.sift.data.Account?>(null) }
    renaming?.let { a -> AskText("Name this account", "Name", a.info.name, allowEmpty = true, save = { model.renameAccount(a, it) }) { renaming = null } }
    val view = model.view
    val today = model.today()
    val newFile = newInFolder(model)
    // Worked out once per change of the data, not on every redraw.
    val dues = remember(view, today) { view.cardDues.filter { !it.paid && !it.date.isBefore(today) } }
    val review = remember(view) { Insights.needsReview(view.items).size }
    val charged = remember(view, today, model.notDoubles) { com.jithintm.sift.extras.doubles(view, model.prefs).filter { !it.first.txn.date.isBefore(today.minusDays(45)) } }
    val free = remember(view, today) {
        view.free(today)?.let { Plan.setAside(it, Plan.goalsDue(view.goals, view.items, view.goalOf, today)) }
    }
    Column {
        Row(Modifier.fillMaxWidth().statusBarsPadding().heightIn(min = 68.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                Row(Modifier.combinedClickableOnce({ switching = true }), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                    Box(Modifier.size(44.dp).background(Ink, CircleShape), Alignment.Center) {
                        Text(model.viewName.take(1).uppercase(), color = heroColor, style = MaterialTheme.typography.titleMedium)
                    }
                    Text(model.viewName, style = MaterialTheme.typography.titleLarge)
                    Icon(Icons.Default.KeyboardArrowDown, "Switch profile")
                }
                if (switching) Panel("Profiles", { switching = false }) {
                    fun go(id: String) { model.show(id); switching = false }
                    model.profiles.forEach { p -> Option(p.name, { go(p.id) }, chosen = model.viewId == p.id) }
                    if (model.profiles.size > 1) Option("Together", { go(TOGETHER) }, sub = "All profiles added up", chosen = model.together)
                    Option("Manage profiles and sharing", { switching = false; model.open(Screen.Profiles) })
                }
            }
            Round({ model.open(Screen.Settings) }) { Icon(Icons.Default.Settings, "Settings") }
        }
        if (view.items.isEmpty()) {
            Welcome(model, add)
        } else
        LazyColumn(contentPadding = listPadding, verticalArrangement = listGap) {
            if (model.updater.release != null) item { UpdateCard(model) }
            item { Balance(model, add) { renaming = it } }
            // A charge to act on comes before the cards, whichever of them are hidden.
            items(charged.take(2), key = { "double" + it.key }) { d ->
                Box16(onClick = { model.open(Screen.Detail(d.first.id, listOf(d.first.id, d.second.id))) }) {
                    Label("Possible double charge")
                    Pair2("${d.first.payee} · twice on ${shortDay(d.first.txn.date)}", rupees(-d.first.txn.amount))
                    Soft("Not a duplicate", { model.notDouble(d.key) })
                }
            }
            if (!model.askedPinned && !model.pinned) item { PinQuestion(model) }
            HomeCards.order(model.homeOrder).filterNot { it in model.homeHidden }.forEach { card ->
                when (card) {
                    "accounts" -> {
                    if (view.accounts.size > 1) {
                        item {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                items(view.accounts, key = { it.key }) { a ->
                                    Box16(if (view.accounts.size == 1) Modifier.fillParentMaxWidth() else Modifier.width(220.dp), onClick = { model.account = a.key; model.tab(Screen.Spends) }) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Column(Modifier.weight(1f)) {
                                                Note(a.label)
                                                Text(rupees(a.balance), style = MaterialTheme.typography.titleLarge)
                                                Note("as of ${day(a.asOf)}")
                                            }
                                            IconButton({ renaming = a }) { Icon(Icons.Default.Edit, "Rename", tint = soft) }
                                        }
                                    }
                                }
                            }
                        }
                        item { SeeAll { model.account = null; model.open(Screen.Balance) } }
                    }
                    }
                    "month" -> item { MonthCard(model) }
                    "free" -> free?.let { f -> item { FreeCard(f, today) } }
                    "goals" -> item { GoalsCard(model) }
                    "worth" -> item { WorthCard(model) }
                    "dues" -> {
                    dues.forEach { due ->
                        item {
                            Box16(onClick = { model.open(Screen.Bills) }) {
                                Pair2("Card ··${due.digits} bill · due ${shortDay(due.date)}", rupees(due.amount))
                                val held = view.accounts.sumOf { it.balance }
                                if (view.accounts.isNotEmpty() && held < due.amount) Note("Your last known balance is ${rupees(held)}.", bad)
                            }
                        }
                    }
                    if (dues.isNotEmpty()) item { SeeAll { model.open(Screen.Bills) } }
                    }
                    "notices" -> {
                    view.coverage.due(today).take(2).forEach { (key, from) ->
                        item { Note("To add next: ${statementName(view, key)}, from ${day(from)}.", modifier = Modifier.combinedClickableOnce(add)) }
                    }
                    view.coverage.gaps().takeLast(2).forEach { gap ->
                        item { Note("No statement for ${day(gap.from)} to ${day(gap.to)}. Add it any time.", bad, Modifier.combinedClickableOnce(add)) }
                    }
                    newFile?.let { f -> item { Box16(onClick = { model.read(f.uri) }) { Pair2("New in your folder: ${f.name}", "Add ›") } } }
                    if (review > 0) item { Pill({ model.open(Screen.Review) }) { Text("$review to review") } }
                    }
                    "latest" -> {
                    item { Text("Latest", style = MaterialTheme.typography.titleMedium) }
                    item {
                        val latest = view.items.take(8)
                        if (model.grid) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { latest.chunked(2).forEach { pair -> TxnTiles(pair) { item -> model.open(Screen.Detail(item.id, latest.map { it.id })) } } }
                        else TxnGroup(latest) { item -> TxnRow(model, item) { model.open(Screen.Detail(item.id, latest.map { it.id })) } }
                    }
                    item { SeeAll { model.search = ""; model.tab(Screen.Spends) } }
                    }
                }
            }
            item { Box(Modifier.fillMaxWidth(), Alignment.Center) { Soft("Edit Home", { arranging = true }) } }
        }
    }
    if (arranging) HomeCardsPanel(model) { arranging = false }
}

@Composable
private fun FreeCard(free: Free, today: java.time.LocalDate) {
    val days = java.time.temporal.ChronoUnit.DAYS.between(today, free.until).coerceAtLeast(1)
    Box16 {
        Text("Free until salary, about ${shortDay(free.until)}", style = MaterialTheme.typography.labelLarge)
        Text(rupees(free.amount), style = MaterialTheme.typography.headlineMedium, color = if (free.amount < 0) bad else MaterialTheme.colorScheme.onSurface)
        if (free.amount > 0) Note("${rupees(free.amount / days)} a day for $days days")
        if (free.goals > 0) Note("${rupees(free.goals)} set aside for savings goals")
    }
}

@Composable
private fun GoalsCard(model: AppModel) {
    val view = model.view
    val payments = remember(view) { Goals.payments(view.goals, view.items, view.goalOf) }
    Box16(onClick = { model.open(Screen.Goals) }) {
        if (view.goals.isEmpty()) Pair2("Savings goals", "Add one ›")
        else {
            Label("Savings goals")
            view.goals.take(3).forEach { goal ->
                val saved = Goals.saved(goal, payments[goal.id].orEmpty())
                Meter(goal.name, "${rupees(saved)} of ${rupees(goal.target)}", saved.toFloat() / goal.target.coerceAtLeast(1), accent)
            }
            SeeAll { model.open(Screen.Goals) }
        }
    }
}

@Composable
private fun WorthCard(model: AppModel) {
    val view = model.view
    val today = model.today()
    val figure = remember(view, today) {
        val typed = NetWorth.on(view.worth, today).sumOf { if (it.loan) -it.value else it.value }
        val cards = view.cardDues.filter { !it.paid && !it.date.isBefore(today) }.sumOf { it.amount }
        view.accounts.sumOf { it.balance } + typed - cards
    }
    Box16(onClick = { model.open(Screen.Worth) }) {
        Pair2("Net worth", if (view.worth.isEmpty()) "Add what you own and owe ›" else "${rupees(figure)} ›")
    }
}

/** What a statement is for, from its account key. */
private fun statementName(view: com.jithintm.sift.data.View, key: String): String {
    val account = key.substringAfter('/')
    return when {
        account.startsWith(Cards.PREFIX) -> "card ··${account.substringAfter(':')} statement"
        account.startsWith("${GPay.WALLET}:") -> "your Google Pay statement"
        else -> "${view.accounts.firstOrNull { it.key == key }?.label ?: account.substringBefore(':')} statement"
    }
}

/** The balance on the theme's pastel, with the three things done from here underneath. */
@Composable
private fun Balance(model: AppModel, add: () -> Unit, rename: (com.jithintm.sift.data.Account) -> Unit) {
    val view = model.view
    Card(shape = MaterialTheme.shapes.extraLarge, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest)) {
        Column(Modifier.padding(6.dp)) {
            Surface(onClick = { if (view.accounts.isNotEmpty()) { model.account = null; model.open(Screen.Balance) } else add() },
                modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(26.dp), color = heroColor, contentColor = Ink) {
                Column(Modifier.padding(vertical = 22.dp, horizontal = 16.dp), Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally) {
                    Text("Total balance", style = MaterialTheme.typography.titleMedium)
                    // Google Pay and card statements carry no balance, and ₹0 would be a lie.
                    if (view.accounts.isEmpty()) Text("Add a bank statement to see it", style = MaterialTheme.typography.titleLarge)
                    else Text(rupees(view.accounts.sumOf { it.balance }), style = MaterialTheme.typography.displayMedium, maxLines = 1)
                    val only = view.accounts.singleOrNull()
                    Text(listOfNotNull(only?.label, "up to ${view.coverage.end?.let(::day) ?: "—"}").joinToString(" · "),
                        if (only != null) Modifier.combinedClickableOnce({ rename(only) }).padding(8.dp) else Modifier, style = MaterialTheme.typography.bodySmall)
                    Sparkline(view)
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 6.dp), Arrangement.SpaceEvenly) {
                RoundAction(Icons.Default.Add, "Add PDF", add)
                RoundAction(Icons.Default.PieChart, "Budgets") { model.open(Screen.Budgets) }
                RoundAction(Icons.Default.Luggage, "Trips") { model.open(Screen.Trips) }
            }
        }
    }
}

/** A round button with its name under it. */
@Composable
private fun RoundAction(icon: ImageVector, name: String, onClick: () -> Unit) {
    Column(Modifier.width(104.dp), Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally) {
        FilledTonalIconButton(onClick, Modifier.size(52.dp)) { Icon(icon, name) }
        Text(name, style = MaterialTheme.typography.labelLarge, color = soft, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
    }
}

/** The link at the bottom of a card that has a fuller screen. */
@Composable
private fun SeeAll(onClick: () -> Unit) =
    Text("See all ›", Modifier.combinedClickableOnce(onClick).padding(vertical = 4.dp), color = accent, style = MaterialTheme.typography.labelLarge)

@Composable
private fun MonthCard(model: AppModel) {
    val view = model.view
    if (view.coverage.end == null) return
    val today = model.today()
    val month = model.latestMonth()
    val totals = remember(view, month) { Insights.totals(view.items, view.coverage, month) }
    val limit = view.budgets["Total"]
    val outlook = remember(view, month, today) {
        Insights.outlook(view.items, view.coverage, view.recurring, limit, today)?.takeIf { java.time.YearMonth.from(it.asOf) == month }
    }
    Box16(onClick = { model.open(Screen.Budgets) }) {
        Text(monthName(month) + if (totals.cover == Cover.PARTIAL) " · so far" else "", style = MaterialTheme.typography.labelLarge)
        Row(verticalAlignment = Alignment.Bottom) {
            Text(rupees(totals.spent), Modifier.weight(1f), style = MaterialTheme.typography.headlineMedium)
            limit?.let { Note("budget ${rupees(it)}") }
        }
        if (limit != null) Bar(totals.budgeted.toFloat() / limit, if (totals.budgeted > limit) bad else MaterialTheme.colorScheme.secondary)
        outlook?.let { o ->
            Note("Month-end forecast ${rupees(o.forecast)}")
            val safe = o.safePerDay
            when {
                o.stale -> Note("Last statement ${day(o.asOf)}")
                safe != null -> Note("Safe to spend ${rupees(safe)} a day", MaterialTheme.colorScheme.secondary)
                else -> Note("Set a budget for a daily figure")
            }
        }
    }
}

/** The total balance over the covered days, as a small line. */
@Composable
private fun Sparkline(view: com.jithintm.sift.data.View) {
    val points = remember(view) {
        History.daily(view.items.filterNot { GPay.own(it.txn.account) }.map { it.txn.copy(account = it.accountKey) }).map { it.second }
    }
    if (points.size < 2) return
    val color = Ink
    Canvas(Modifier.padding(top = 8.dp).size(160.dp, 30.dp)) {
        val low = points.min()
        val span = (points.max() - low).coerceAtLeast(1)
        val path = Path()
        points.forEachIndexed { i, v ->
            val x = size.width * i / (points.size - 1)
            val y = size.height * (1 - (v - low).toFloat() / span)
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(path, color, style = Stroke(3.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
    }
}

/** Asked once, and answered either way for good. */
@Composable
private fun PinQuestion(model: AppModel) {
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { model.pin(it) }
    Box16 {
        Label("Keep this month in your notifications?")
        Note("Spend and balance, always one swipe away. Change it any time in Settings.")
        Chips {
            FilledTonalButton({ if (Build.VERSION.SDK_INT >= 33) ask.launch(Manifest.permission.POST_NOTIFICATIONS) else model.pin(true) }) { Text("Yes") }
            Soft("No thanks", { model.pin(false) })
        }
    }
}
