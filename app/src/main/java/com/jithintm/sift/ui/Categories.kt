package com.jithintm.sift.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.jithintm.sift.core.*

/** Every category with its picture and group. Tap one to change either. */
@Composable
fun CategoriesScreen(model: AppModel) {
    val view = model.view
    var editing by remember { mutableStateOf<String?>(null) }
    var adding by remember { mutableStateOf(false) }
    var ordering by remember { mutableStateOf(false) }
    val grouped = view.categories.groupBy { view.custom[it].orEmpty() }.toSortedMap()
    Column(Modifier.fillMaxSize()) {
        Header("Categories", model) {
            Soft(if (ordering) "Done" else "Reorder", { ordering = !ordering })
            if (!ordering) Soft("+ New", { adding = true })
        }
        LazyColumn(contentPadding = listPadding, verticalArrangement = listGap) {
            item { Note(if (ordering) "Drag into the order you want to pick them in." else "Put categories in a group to budget and compare them together.") }
            if (ordering) item { Box16 { Reorder(view.categories, model::arrangeCategories) } }
            else grouped.forEach { (group, names) ->
                item(key = "group $group") {
                    Box16 {
                        if (grouped.size > 1) Label(group.ifEmpty { "No group" })
                        names.forEach { Option(it, { editing = it }, icon = categoryIcon(it)) }
                    }
                }
            }
        }
    }
    editing?.let { CategorySheet(model, it) { editing = null } }
    if (adding) AskText("New category", "Name", save = { name ->
        val clean = name.trim()
        if (clean.isNotEmpty() && view.categories.none { it.equals(clean, true) }) { model.saveCategory(clean, "", ""); editing = clean }
    }) { adding = false }
}

@Composable
private fun CategorySheet(model: AppModel, name: String, close: () -> Unit) {
    val view = model.view
    val group = view.custom[name].orEmpty()
    val picture = view.icons[name].orEmpty()
    var naming by remember { mutableStateOf(false) }
    // A group may not contain itself, directly or through another.
    val groups = (view.custom.values.filter { it.isNotEmpty() } + group).distinct()
        .filter { it.isNotEmpty() && name !in Groups.chain(it, view.custom) }.sorted()
    val options = listOf("None") + groups + "New group…"
    Panel(name, close) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Group", Modifier.weight(1f))
            Pick(group.ifEmpty { "None" }, options, title = "Group") {
                if (it == options.lastIndex) naming = true else model.saveCategory(name, if (it == 0) "" else options[it], picture)
            }
        }
        Label("Picture")
        pictures.entries.chunked(5).forEach { row ->
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
                row.forEach { (key, image) ->
                    val on = categoryIcon(name) == image
                    Surface({ model.saveCategory(name, group, key) }, Modifier.weight(1f).height(52.dp), shape = MaterialTheme.shapes.large,
                        color = if (on) heroColor else MaterialTheme.colorScheme.surfaceContainer, contentColor = if (on) Ink else MaterialTheme.colorScheme.onSurface) {
                        Box(contentAlignment = Alignment.Center) { Icon(image, key) }
                    }
                }
                repeat(5 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
        if (name !in Categories.builtIn) Soft("Remove category", { model.removeCategory(name); close() })
    }
    if (naming) AskText("New group", "Name", save = {
        val clean = it.trim()
        if (clean.isNotEmpty() && name !in Groups.chain(clean, view.custom)) model.saveCategory(name, clean, picture)
    }) { naming = false }
}

/** Which Home cards show, and in what order. */
@Composable
fun HomeCardsPanel(model: AppModel, close: () -> Unit) = Panel("Home cards", close) {
    val names = HomeCards.all.toMap()
    Reorder(HomeCards.order(model.homeOrder), model::arrangeHome, { key -> Flip(key !in model.homeHidden) { model.showCard(key, it) } }) { names.getValue(it) }
    Note("The balance always stays on top.")
}
