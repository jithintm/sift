package com.jithintm.sift.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jithintm.sift.core.*

/** Under a name field: people already on file who match, or a note that this is someone new. */
@Composable
fun KnownPeople(known: List<String>, typed: String, pick: (String) -> Unit) {
    val name = typed.trim()
    if (known.isEmpty()) return
    val found = Names.suggest(known, name)
    val same = Names.canonical(known, name) in known
    if (found.isNotEmpty()) Chips { found.take(12).forEach { p -> Choice(p, p.equals(name, true)) { pick(p) } } }
    if (name.isNotEmpty() && !same) Note(if (found.isEmpty()) "New person: $name" else "Tap a name above if you mean them. Otherwise \u201c$name\u201d is saved as a new person.")
}

/** Asks who the money went to. */
@Composable
fun LendSheet(model: AppModel, ids: Collection<String>, close: () -> Unit, done: () -> Unit = {}) {
    var name by remember { mutableStateOf("") }
    Sheet("Lent to", "Save loan", name.isNotBlank(), { model.lend(ids, Names.canonical(model.people, name)); done(); close() }, close) {
        Field(name, { name = it }, label = "Friend's name")
        KnownPeople(model.people, name) { name = it }
        Note("It won't count as spending. It shows under Owes me until it is paid back.")
    }
}

/** Categories as big targets, the ones used most first. */
@Composable
fun Tiles(names: List<String>, chosen: String = "", pick: (String) -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    val across = if (LocalDensity.current.fontScale > 1.1f) 3 else 4
    names.chunked(across).forEach { row ->
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            row.forEach { name ->
                Surface({ pick(name) }, Modifier.weight(1f).height(68.dp), shape = MaterialTheme.shapes.large,
                    color = if (name == chosen) heroColor else MaterialTheme.colorScheme.surfaceContainer,
                    contentColor = if (name == chosen) Ink else MaterialTheme.colorScheme.onSurface) {
                    Column(Modifier.padding(4.dp), Arrangement.Center, Alignment.CenterHorizontally) {
                        Icon(categoryIcon(name), null)
                        Spacer(Modifier.height(4.dp))
                        Text(if (name == Categories.LENT) "Lent to friend" else name, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, maxLines = 2, lineHeight = 13.sp, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            repeat(across - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

/** Payments to one place are grouped by themselves; ones that don't belong can be unticked.
 *  One payee at a time: a single tap sorts all their payments and moves on. */
@Composable
fun ReviewScreen(model: AppModel) {
    var remember by rememberSaveable { mutableStateOf(true) }
    var lending by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    // Taken out of a group by hand: each of these is then asked about on its own.
    var apart by rememberSaveable { mutableStateOf(setOf<String>()) }
    var unticked by rememberSaveable { mutableStateOf(setOf<String>()) }
    var all by rememberSaveable { mutableStateOf(false) }
    val groups = Insights.needsReview(model.view.items)
        .groupBy { Triple(it.profile, it.payee, if (it.id in apart) it.id else "") }.values.toList()
    // Repeating payees first, then the biggest sums.
    val queue = groups.sortedWith(compareByDescending<List<Item>> { it.size > 1 }.thenByDescending { g -> g.sumOf { -it.txn.amount } })
    val group = queue.firstOrNull()
    val ticked = group.orEmpty().filter { it.id !in unticked }
    fun moveOn() {
        apart = apart + group.orEmpty().filter { it.id in unticked }.map { it.id }
        unticked = emptySet()
        all = false
    }
    val used = model.view.items.filter { it.txn.amount < 0 }.groupingBy { it.category }.eachCount()
    val names = listOf(Categories.LENT) + model.view.categories
        .filter { it !in setOf(Categories.LENT, Categories.SELF, Categories.REPAID, Categories.OTHER, Categories.TRANSFERS, "Salary", "Interest") }
        // Most used first, until an order of your own is set.
        .let { list -> if (model.view.categoryOrder.isEmpty()) list.sortedByDescending { used[it] ?: 0 } else list } + listOf(Categories.TRANSFERS, Categories.SELF, Categories.OTHER)

    val scroll = rememberScrollState()
    LaunchedEffect(group?.firstOrNull()?.id) { scroll.scrollTo(0) }

    Column(Modifier.fillMaxSize()) {
        Header("To review", model, if (group == null) null else "${groups.size} left")
        Column(Modifier.weight(1f).verticalScroll(scroll).padding(listPadding), listGap) {
            if (group == null) {
                Text("All sorted.", style = MaterialTheme.typography.titleLarge)
                val skipped = model.view.items.filter { it.skipped }.map { it.id }
                if (skipped.isNotEmpty()) {
                    Note("You skipped ${skipped.size}. They are marked Skipped under Spends.")
                    Soft("Review skipped again", { model.unskip(skipped) })
                }
                return@Column
            }
            val first = group.first()
            // A new card starts with "always" on again.
            LaunchedEffect(first.id) { remember = true }
            val repeats = model.view.recurring.any { it.payee == first.payee }
            OnHero {
                if (repeats || group.size > 1) Text(if (repeats) "REPEATS · ${group.size} HERE" else "${group.size} PAYMENTS", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(first.payee, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    IconButton({ renaming = true }) { Icon(Icons.Default.Edit, "Rename ${first.payee}") }
                }
                Text(rupees(ticked.sumOf { -it.txn.amount }), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.ExtraBold)
                (if (all) group else group.take(3)).forEach { i ->
                    Row(Modifier.fillMaxWidth().height(44.dp).clickable { model.open(Screen.Detail(i.id, group.map { it.id })) }, verticalAlignment = Alignment.CenterVertically) {
                        if (group.size > 1) Tick(i.id !in unticked, { on -> unticked = if (on) unticked - i.id else unticked + i.id }, "Include", onHero = true)
                        Text(day(i.txn.date), Modifier.weight(1f))
                        Text(rupees(-i.txn.amount, true), fontWeight = FontWeight.SemiBold)
                    }
                }
                if (group.size > 3) TextButton({ all = !all }) { Text(if (all) "Show fewer" else "Show all ${group.size}", color = Ink) }
                Text(first.txn.narration, style = MaterialTheme.typography.bodySmall, color = Color(0xFF3C4844), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (ticked.size < group.size) Note("Unticked payments are left alone and asked about one by one.")
            else Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Always for this payee", Modifier.weight(1f))
                Flip(remember) { remember = it }
            }
            Tiles(names) { category ->
                if (category == Categories.LENT) { if (ticked.isNotEmpty()) lending = true }
                else if (ticked.isNotEmpty()) {
                    // A rule for the payee would also catch the unticked ones.
                    model.setCategory(ticked.map { it.id }, category, remember && ticked.size == group.size)
                    moveOn()
                }
            }
        }
        // Outside the scrolling part, so that a long card never pushes these off the screen.
        if (group != null) Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp), Arrangement.spacedBy(10.dp)) {
            val first = group.first()
            Soft({ model.open(Screen.Detail(first.id, group.map { it.id })) }, Modifier.weight(1f).height(52.dp)) { Text("Details") }
            Button({ model.skip(ticked.map { it.id }); moveOn() }, Modifier.weight(1f).height(52.dp), enabled = ticked.isNotEmpty()) { Text("Skip ›") }
        }
    }
    if (renaming && group != null) AskText("Name for ${group.first().payee}", "Name", group.first().payee, allowEmpty = true,
        save = { model.rename(group.first(), it) }) { renaming = false }
    if (lending && group != null) LendSheet(model, ticked.map { it.id }, { lending = false }, ::moveOn)
}
