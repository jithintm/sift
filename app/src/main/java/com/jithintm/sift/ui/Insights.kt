package com.jithintm.sift.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jithintm.sift.core.*
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import kotlin.math.abs

private class Period(val label: String, val spent: Long, val income: Long, val invested: Long, val cover: Cover)

@Composable
fun InsightsScreen(model: AppModel) {
    val view = model.view
    val items = model.items
    var yearly by rememberSaveable { mutableStateOf(false) }
    val month = model.month
    val periods = remember(view, model.account, month, yearly) {
        if (!yearly) (5 downTo 0).map { back ->
            val m = month.minusMonths(back.toLong())
            val t = Insights.totals(items, view.coverage, m)
            Period(m.format(DateTimeFormatter.ofPattern("MMM")), t.spent, t.income, t.invested, t.cover)
        } else (3 downTo 0).map { back ->
            val year = month.year - back
            val all = (1..12).map { Insights.totals(items, view.coverage, YearMonth.of(year, it)) }
            val cover = if (all.all { it.cover == Cover.NONE }) Cover.NONE else if (all.all { it.cover == Cover.FULL }) Cover.FULL else Cover.PARTIAL
            Period(year.toString(), all.sumOf { it.spent }, all.sumOf { it.income }, all.sumOf { it.invested }, cover)
        }
    }
    var chosen by rememberSaveable(yearly, month) { mutableStateOf(periods.lastIndex) }
    val period = periods[chosen.coerceIn(periods.indices)]
    val shown = remember(view, model.account, month, yearly, period) { items.filter { if (yearly) it.month.year.toString() == period.label else it.month == month } }
    val categories = remember(shown) { Insights.byCategory(shown) }
    var byGroup by rememberSaveable { mutableStateOf(false) }
    val groups = remember(categories, view.custom) { categories.groupBy { Groups.top(it.first, view.custom) }.map { (group, list) -> group to list }.sortedByDescending { g -> g.second.sumOf { it.second } } }
    var everything by rememberSaveable { mutableStateOf(false) }
    val hasGroups = remember(categories, view.custom) { categories.any { Groups.top(it.first, view.custom) != it.first } }
    val flow = remember(shown) { Flow.of(shown) }

    Column(Modifier.fillMaxSize()) {
        Header("Insights") { MonthStep(model, named = true) }
        LazyColumn(Modifier.fillMaxSize().swipeMonths(model), contentPadding = listPadding, verticalArrangement = listGap) {
            item {
                Chips {
                    Choice("Cash flow", true) {}
                    Pill({ model.open(Screen.Recap) }, { Text("Recap") })
                    Pill({ model.open(Screen.Leaks) }, { Text("Leaks") })
                    Pill({ model.open(Screen.Budgets) }, { Text("Budgets") })
                    Pill({ model.open(Screen.Goals) }, { Text("Goals") })
                    Pill({ model.open(Screen.WhatIf) }, { Text("What if") })
                    Pill({ model.open(Screen.Trips) }, { Text("Trips") })
                }
            }
            item { AccountChips(model) }
            item { Chips { Choice("By month", !yearly) { yearly = false }; Choice("By year", yearly) { yearly = true } } }
            item {
                Box16 {
                    listOf(Triple("In", period.income, inColor), Triple("Invested", period.invested, investColor), Triple("Out", period.spent, outColor)).forEach { (name, v, c) ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(name, Modifier.weight(1f), color = c, fontWeight = FontWeight.Bold)
                            Text(if (period.cover == Cover.NONE) "—" else rupees(v), style = MaterialTheme.typography.titleLarge, maxLines = 1)
                        }
                    }
                }
            }
            item {
                Box16 {
                    val left = period.income - period.spent - period.invested
                    Text(
                        if (period.cover == Cover.NONE) "No statements for this period"
                        else (if (left >= 0) "Saved ${rupees(left)}" else "Spent ${rupees(-left)} more than came in") +
                            (if (period.cover == Cover.PARTIAL) " (part of the period)" else ""),
                        fontWeight = FontWeight.SemiBold,
                    )
                    CashFlow(periods, chosen) { chosen = it }
                    Row { periods.forEach { Text(it.label + if (it.cover == Cover.PARTIAL) "*" else "", Modifier.weight(1f), textAlign = TextAlign.Center, color = soft, fontSize = 11.sp) } }
                    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally)) {
                        Text("● In", color = inColor, fontSize = 12.sp); Text("● Invested", color = investColor, fontSize = 12.sp); Text("● Out", color = outColor, fontSize = 12.sp)
                    }
                    Note("Tap a point to read it. * only partly covered by statements; gaps have no line.")
                }
            }
            item {
                if (period.cover != Cover.NONE && flow.total > 0) Box16 {
                    Label("Money flow · " + if (yearly) period.label else monthName(month))
                    FlowChart(flow)
                }
            }
            if (categories.isNotEmpty()) item {
                Box16 {
                    Label("Where it went")
                    if (hasGroups) Chips { Choice("Categories", !byGroup) { byGroup = false }; Choice("Groups", byGroup) { byGroup = true } }
                    if (hasGroups && byGroup) groups.forEach { (group, list) ->
                        val sum = list.sumOf { it.second }
                        Meter(group, rupees(sum), sum.toFloat() / groups.first().second.sumOf { it.second }) { model.open(Screen.Subject(group, false)) }
                        if (list.singleOrNull()?.first != group) Note(list.joinToString(" · ") { "${it.first} ${rupees(it.second)}" })
                    } else {
                        categories.take(if (everything) categories.size else 6).forEach { (name, v) ->
                            Meter(name, rupees(v), v.toFloat() / categories.first().second) { model.open(Screen.Subject(name, false)) }
                        }
                        if (categories.size > 6) Soft(if (everything) "Show fewer" else "Show all ${categories.size}", { everything = !everything })
                    }
                }
            }
        }
    }
}

/** Three lines on one scale. Periods with no statements break the line rather than drop to zero. */
@Composable
private fun CashFlow(periods: List<Period>, chosen: Int, choose: (Int) -> Unit) {
    val series = listOf(periods.map { it.income } to inColor, periods.map { it.invested } to investColor, periods.map { it.spent } to outColor)
    val grid = MaterialTheme.colorScheme.outlineVariant
    val top = periods.maxOf { maxOf(it.income, it.spent, it.invested) }.coerceAtLeast(1)
    Note("up to ${rupees(top)}")
    Box {
        Canvas(Modifier.fillMaxWidth().height(160.dp)) {
            val slot = size.width / periods.size
            fun point(i: Int, v: Long) = Offset(slot * i + slot / 2, 6.dp.toPx() + (size.height - 12.dp.toPx()) * (1 - v.toFloat() / top))
            for (g in 0..3) drawLine(grid, Offset(0f, size.height * g / 3), Offset(size.width, size.height * g / 3))
            drawLine(grid, Offset(point(chosen, 0).x, 0f), Offset(point(chosen, 0).x, size.height), 2.dp.toPx())
            series.forEach { (values, color) ->
                values.forEachIndexed { i, v ->
                    if (periods[i].cover == Cover.NONE) return@forEachIndexed
                    if (i > 0 && periods[i - 1].cover != Cover.NONE) drawLine(color, point(i - 1, values[i - 1]), point(i, v), 2.dp.toPx())
                    drawCircle(color, 4.dp.toPx(), point(i, v))
                }
            }
        }
        Row(Modifier.matchParentSize()) { periods.indices.forEach { i -> Box(Modifier.weight(1f).fillMaxHeight().combinedClickableOnce({ choose(i) })) } }
    }
}

@Composable
fun RecapScreen(model: AppModel) {
    val view = model.view
    val month = model.month
    val items = remember(view, model.account, month) { model.items.filter { it.month == month } }
    val now = remember(view, model.account, month) { Insights.totals(model.items, view.coverage, month) }
    val before = remember(view, model.account, month) { Insights.totals(model.items, view.coverage, month.minusMonths(1)) }
    // A partly covered month would make every change look like a fall, so only whole months are compared.
    val comparable = now.cover == Cover.FULL && before.cover == Cover.FULL
    val changes = remember(view, model.account, month) {
        val old = Insights.byCategory(model.items.filter { it.month == month.minusMonths(1) }).toMap()
        val new = Insights.byCategory(items).toMap()
        (old.keys + new.keys).map { it to (new[it] ?: 0) - (old[it] ?: 0) }.filter { it.second != 0L }.sortedByDescending { abs(it.second) }.take(5)
    }
    val payees = remember(items) { Insights.byPayee(items).take(5) }
    val dearer = remember(view) { view.recurring.filter { it.dearer } }
    val unusual = remember(view, model.account, month) { Insights.unusual(model.items).filter { it.month == month } }
    val tags = remember(items) { items.flatMap { i -> i.tags.map { it to i.spend } }.groupBy({ it.first }, { it.second }).map { it.key to it.value.sum() }.filter { it.second > 0 }.sortedByDescending { it.second }.take(10) }
    val goals = remember(view) {
        val payments = Goals.payments(view.goals, view.items, view.goalOf)
        view.goals.map { it to Goals.saved(it, payments[it.id].orEmpty()) }
    }
    val trips = remember(view, month) {
        val spent = view.items.mapNotNull { i -> i.trip?.let { it.id to i.spend } }.groupBy({ it.first }, { it.second }).mapValues { it.value.sum() }
        view.trips.mapNotNull { t ->
            val from = t.from ?: return@mapNotNull null
            if (YearMonth.from(from).isAfter(month) || YearMonth.from(t.to ?: from).isBefore(month)) null else t to (spent[t.id] ?: 0L)
        }
    }
    val biggest = remember(items) { items.filter { it.spend > 0 }.sortedByDescending { it.spend }.take(3) }
    val repeats = remember(view) { view.recurring.map { it to it.amount * it.every.perYear }.sortedByDescending { it.second } }
    Column(Modifier.fillMaxSize()) {
        Header("Recap", model) { MonthStep(model, named = true) }
        LazyColumn(Modifier.fillMaxSize().swipeMonths(model), contentPadding = listPadding, verticalArrangement = listGap) {
            // Card and Google Pay statements are not counted as coverage, so a month can have payments and still show no statement.
            if (now.cover == Cover.NONE && items.isEmpty()) { item { Note("No statements for this month.") }; return@LazyColumn }
            item {
                Box16 {
                    Text("You spent ${rupees(now.spent)}, received ${rupees(now.income)} and invested ${rupees(now.invested)}", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                    if (comparable && before.spent > 0) Note("${abs(now.spent - before.spent) * 100 / before.spent}% ${if (now.spent <= before.spent) "less" else "more"} than the month before", if (now.spent <= before.spent) inColor else bad)
                    else Note(if (now.cover != Cover.FULL) "Bank statements do not fully cover this month, so it is not compared." else "The month before is not fully covered, so there is no comparison.")
                }
            }
            if (comparable && changes.isNotEmpty()) item { Box16 { Label("What changed"); changes.forEach { (c, d) -> Pair2(c, (if (d > 0) "▲ " else "▼ ") + rupees(abs(d)), if (d > 0) bad else inColor) { model.open(Screen.Subject(c, false)) } } } }
            if (payees.isNotEmpty()) item {
                Box16 { Label("Top places"); payees.forEach { (p, total, n) -> Pair2("$p · $n", rupees(total)) { model.open(Screen.Subject(p, true)) } } }
            }
            if (goals.isNotEmpty()) item {
                Box16 {
                    Label("Savings goals")
                    goals.take(3).forEach { (g, saved) -> Meter(g.name, "${rupees(saved)} / ${rupees(g.target)}", if (g.target > 0) saved.toFloat() / g.target else 0f) }
                }
            }
            if (trips.isNotEmpty()) item {
                Box16 {
                    Label("Trips")
                    trips.forEach { (t, spent) ->
                        Meter(t.name, rupees(spent) + if (t.budget > 0) " / ${rupees(t.budget)}" else "", if (t.budget > 0) spent.toFloat() / t.budget else 0f,
                            if (t.budget in 1 until spent) bad else accent) { model.open(Screen.Trip(t.id)) }
                    }
                }
            }
            item {
                // Patterns need more than one month to show, so three are looked at.
                val habits = remember(view, model.account, month) { Habits.of(model.items.filter { it.month > month.minusMonths(3) && it.month <= month }) }
                val perDay = remember(view, model.account, month) {
                    val accounts = view.accounts.map { it.key }
                    Habits.perDay(model.items, month) { day -> accounts.any { view.coverage.covered(it, day) } }
                }
                if (perDay != null || habits.busiest != null || habits.time != null) Box16 {
                    Label("Your habits")
                    perDay?.let { Pair2("A day this month, everything in", rupees(it)) }
                    habits.busiest?.let {
                        Note("You pay most often on ${it.name.lowercase().replaceFirstChar(Char::uppercase)}s.")
                        Columns(habits.weekdays, listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"), it.value - 1)
                    }
                    habits.time?.let { (part, share) -> Note("$share% of timed payments are $part.") }
                    Note("Days and times: last three months, without rent and loan instalments.")
                }
            }
            if (biggest.isNotEmpty()) item {
                Box16 { Label("Biggest payments"); biggest.forEach { i -> Pair2("${i.payee} · ${shortDay(i.txn.date)}", rupees(i.spend)) { model.open(Screen.Detail(i.id, biggest.map { it.id })) } } }
            }
            if (repeats.isNotEmpty()) item {
                Box16 {
                    Label("Repeating payments, a year")
                    Text(rupees(repeats.sumOf { it.second }), style = MaterialTheme.typography.headlineMedium)
                    repeats.take(5).forEach { (r, year) -> Pair2("${r.payee} · every ${r.every.label}", rupees(year)) { model.open(Screen.Subject(r.payee, true)) } }
                }
            }
            if (dearer.isNotEmpty() || unusual.isNotEmpty()) item {
                Box16 {
                    Label("Watch out")
                    dearer.forEach { d -> Pair2("${d.payee} price rose", "${rupees(d.usual)} → ${rupees(d.amount)}") { model.open(Screen.Subject(d.payee, true)) } }
                    unusual.take(5).forEach { i -> Pair2("Unusually large: ${i.payee}", rupees(i.spend)) { model.open(Screen.Detail(i.id, listOf(i.id))) } }
                }
            }
            if (tags.isNotEmpty()) item { Box16 { Label("By tag"); tags.forEach { (tag, v) -> Pair2("#$tag", rupees(v)) { model.search = tag; model.tab(Screen.Spends) } } } }
        }
    }
}

@Composable
fun BudgetsScreen(model: AppModel) {
    val view = model.view
    val month = model.month
    var editing by remember { mutableStateOf<String?>(null) }
    var flexible by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    val items = view.items.filter { it.month == month }
    val totals = Insights.totals(view.items, view.coverage, month)
    val outlook = Insights.outlook(view.items, view.coverage, view.recurring, view.budgets["Total"], model.today())?.takeIf { YearMonth.from(it.asOf) == month }
    fun used(name: String) = if (name == "Total") totals.budgeted else Insights.used(items, name, view.custom)
    val names = (view.groups + view.categories).filter { it !in Categories.ignored && it !in setOf("Salary", "Interest", Categories.INVEST) }
    val set = names.filter { it in view.budgets }
    val unset = names.filter { it !in view.budgets && used(it) > 0 }
    val outside = items.filter { it.spend > 0 && it.spend != it.budgeted }
    @Composable fun meter(name: String, label: String) {
        val carried = view.carry(name, month)
        val limit = view.budgets.getValue(name) + carried
        val u = used(name)
        val color = if (u > limit) bad else if (u * 5 >= limit * 4) androidx.compose.ui.graphics.Color(0xFFB26B00) else accent
        Meter(if (carried > 0) "$label · ${rupees(carried)} carried over" else label, "${rupees(u)} / ${rupees(limit)}", u.toFloat() / limit, color,
            if (u > limit) "${rupees(u - limit)} over" else if (u * 5 >= limit * 4) "Close to the limit" else null) { editing = name }
    }
    Column(Modifier.fillMaxSize()) {
        Header("Budgets", model) { MonthStep(model, named = true) }
        LazyColumn(Modifier.fillMaxSize().swipeMonths(model), contentPadding = listPadding, verticalArrangement = listGap) {
            if (totals.cover != Cover.FULL) item { Note(if (totals.cover == Cover.NONE) "No statements for ${monthName(month)}." else "${monthName(month)} is only partly covered by statements.") }
            item { Chips { Choice("By category", !flexible) { flexible = false }; Choice("Flexible", flexible) { flexible = true } } }
            if (flexible) flexibleBudget(model, month, names) { editing = "Total" }
            if (!flexible) item {
                Box16 {
                    Label("All spending")
                    if ("Total" in view.budgets) meter("Total", "This month")
                    else FilledTonalButton({ editing = "Total" }) { Text("Set a monthly budget · ${rupees(totals.budgeted)} spent") }
                    outlook?.let {
                        Pair2("Month-end forecast", rupees(it.forecast))
                        Pair2("Bills still due", rupees(it.billsLeft))
                        it.safePerDay?.let { s -> Pair2("Safe to spend per day", rupees(s), accent) }
                        Note("As of ${day(it.asOf)}" + if (it.stale) ". Upload a newer statement for today's figures." else "")
                    }
                }
            }
            if (!flexible && set.isNotEmpty()) item { Box16 { set.forEach { meter(it, view.custom[it]?.takeIf(String::isNotEmpty)?.let { p -> "$p / $it" } ?: it) } } }
            if (!flexible) item {
                Box16 {
                    Label("Set a category limit")
                    unset.forEach { Option(it, { editing = it }, icon = knownIcon(it), trailing = "${rupees(used(it))} spent") }
                    Pick("Choose category", names) { editing = names[it] }
                }
            }
            if (outside.isNotEmpty()) item {
                Box16 {
                    Pair2("Outside budget", rupees(outside.sumOf { it.spend - it.budgeted }))
                    outside.forEach { i -> Pair2("${i.payee}${i.trip?.let { " · ${it.name}" } ?: ""}", rupees(i.spend)) { model.open(Screen.Detail(i.id, outside.map { it.id })) } }
                    Note("Counts as spent, not against limits.")
                }
            }
        }
    }
    editing?.let { name -> BudgetSheet(model, name, view.budgets[name], name in view.rolls, { limit, roll, share -> model.setBudget(name, limit, roll, share) }) { editing = null } }
}

/** A month's limit, and whether what is left of it moves on. */
@Composable
private fun BudgetSheet(model: AppModel, name: String, limit: Long?, rolls: Boolean, save: (Long?, Boolean, String?) -> Unit, close: () -> Unit) {
    val shared = model.view.sharedBudgets[name]
    val linked = if (model.together || shared != null) model.profiles.filter { it.id in model.hub.profiles } else emptyList()
    var share by remember { mutableStateOf(shared?.profile) }
    var text by remember { mutableStateOf(limit?.let { (it / 100).toString() } ?: "") }
    var roll by remember { mutableStateOf(rolls) }
    val typed = text.trim()
    Sheet(if (name == "Total") "Monthly budget" else "Budget for $name", "Save", typed.isEmpty() || parseMoney(typed) != null,
        { save(parseMoney(typed)?.takeIf { it > 0 }, roll, share); close() }, close) {
        Field(text, { text = it }, label = "Rupees a month, empty to remove",
            keyboard = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal))
        if (name != "Total") Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Carry unused money over")
                Note("Added to next month, once statements cover the whole month.")
            }
            Flip(roll) { roll = it }
        }
        if (linked.isNotEmpty()) {
            Label("Share with")
            Chips {
                Choice("No one", share == null) { share = null }
                linked.forEach { p -> Choice("Who has ${p.name}", share == p.id) { share = p.id } }
            }
            linked.firstOrNull { it.id == share }?.let { p ->
                val others = model.hub.profiles[p.id]?.cloud?.emails?.values?.filter { it != model.hub.me?.email }.orEmpty()
                Note(if (others.isEmpty()) "No one else has joined ${p.name} yet." else "Seen by ${others.joinToString()}.")
            }
            if (shared != null && share != shared.profile) Note("Saving this removes it for the people who see it now.")
        }
        if (shared != null && shared.covers.isNotEmpty() && shared.covers.toSet() != model.profiles.map { it.id }.toSet())
            Note("The phones hold different profiles, so each may count a different amount.")
    }
}

/** Fixed costs set aside, leaving one figure for everything else. */
private fun androidx.compose.foundation.lazy.LazyListScope.flexibleBudget(model: AppModel, month: YearMonth, names: List<String>, setBudget: () -> Unit) {
    val view = model.view
    val budget = view.budgets["Total"]
    if (budget == null) {
        item { Box16 { Text("A flexible budget starts from a monthly budget."); FilledTonalButton(setBudget) { Text("Set a monthly budget") } } }
        return
    }
    val flex = Plan.flex(budget, month, view.items, view.recurring, view.coverage, view.fixed)
    item {
        Box16 {
            Label("Free to spend")
            Text(rupees(flex.free), style = MaterialTheme.typography.headlineLarge, color = if (flex.free < 0) bad else MaterialTheme.colorScheme.onSurface)
            Pair2("Monthly budget", rupees(flex.budget), onClick = setBudget)
            Pair2("Fixed costs paid", rupees(flex.fixedPaid))
            Pair2("Fixed costs still due", rupees(flex.fixedDue))
            Pair2("Everything else spent", rupees(flex.spent))
        }
    }
    item {
        Box16 {
            Label("Fixed costs")
            Note("Repeating bills are always fixed. Add whole categories here.")
            names.filter { it in view.fixed }.forEach { name ->
                Row(verticalAlignment = Alignment.CenterVertically) { Text(name, Modifier.weight(1f)); Soft({ model.setFixed(name, false) }) { Text("Remove") } }
            }
            val others = names.filter { it !in view.fixed }
            Pick("Add a category", others) { model.setFixed(others[it], true) }
        }
    }
}
