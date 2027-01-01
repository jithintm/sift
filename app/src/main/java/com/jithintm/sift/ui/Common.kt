package com.jithintm.sift.ui

import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.background
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jithintm.sift.core.*
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter

private val dayFormat = DateTimeFormatter.ofPattern("d MMM yyyy")
private val shortFormat = DateTimeFormatter.ofPattern("d MMM")
private val monthFormat = DateTimeFormatter.ofPattern("MMMM yyyy")
fun day(d: LocalDate): String = d.format(dayFormat)
fun shortDay(d: LocalDate): String = d.format(shortFormat)
/** Swiping left shows the next month and right the one before. Rows that scroll sideways keep their own swipe. */
fun Modifier.swipeMonths(model: AppModel, on: Boolean = true): Modifier = if (!on) this else pointerInput(model) {
    var moved = 0f
    detectHorizontalDragGestures(
        onDragStart = { moved = 0f },
        onDragEnd = {
            if (moved > 64.dp.toPx()) model.month = model.month.minusMonths(1)
            else if (moved < -64.dp.toPx()) model.month = model.month.plusMonths(1)
        },
    ) { change, by -> change.consume(); moved += by }
}

/** By day, then by time where one is known. */
val latestFirst: Comparator<Item> = compareByDescending<Item> { it.txn.date }.thenByDescending { it.txn.time }

fun monthName(m: YearMonth): String = m.format(monthFormat)

val soft @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant
val accent @Composable get() = MaterialTheme.colorScheme.primary
val bad @Composable get() = MaterialTheme.colorScheme.error
val isDark @Composable get() = MaterialTheme.colorScheme.background.red < 0.5f
/** Money in, invested and out, told apart by colour and always labelled. */
val inColor @Composable get() = Color(if (isDark) 0xFF3FA53F else 0xFF008300)
val investColor @Composable get() = Color(if (isDark) 0xFF3987E5 else 0xFF2A78D6)
val outColor @Composable get() = Color(if (isDark) 0xFFE66767 else 0xFFE34948)

@Composable
fun Box16(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, color: Color? = null, content: @Composable ColumnScope.() -> Unit) {
    val colors = CardDefaults.cardColors(containerColor = color ?: MaterialTheme.colorScheme.surfaceContainerLowest)
    val body: @Composable ColumnScope.() -> Unit = { Column(Modifier.padding(16.dp), Arrangement.spacedBy(8.dp), content = content) }
    if (onClick == null) Card(modifier.fillMaxWidth(), MaterialTheme.shapes.large, colors, content = body)
    else Card(onClick, modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, colors = colors, content = body)
}

@Composable
fun Label(text: String) = Text(text, color = soft, style = MaterialTheme.typography.labelLarge)

@Composable
fun Note(text: String, color: Color = soft, modifier: Modifier = Modifier) = Text(text, modifier, color = color, style = MaterialTheme.typography.bodySmall)

@Composable
fun Pair2(name: String, value: String, color: Color = MaterialTheme.colorScheme.onSurface, onClick: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().then(if (onClick != null) Modifier.combinedClickableOnce(onClick).heightIn(min = 40.dp) else Modifier.heightIn(min = 24.dp)),
        verticalAlignment = Alignment.CenterVertically) {
        Text(name, Modifier.weight(1f).padding(end = 8.dp), color = soft, maxLines = 2)
        Text(value, color = color, fontWeight = FontWeight.SemiBold, maxLines = 2)
    }
}

@OptIn(ExperimentalFoundationApi::class)
fun Modifier.combinedClickableOnce(onClick: () -> Unit, onLong: (() -> Unit)? = null) = combinedClickable(onClick = onClick, onLongClick = onLong)

@Composable
fun Chips(content: @Composable RowScope.() -> Unit) =
    Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp), Alignment.CenterVertically, content)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun Choice(text: String, on: Boolean, quiet: Boolean = false, onClick: () -> Unit) = ToggleButton(on, { onClick() },
    colors = ToggleButtonDefaults.colors(containerColor = if (quiet) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.surfaceContainerLowest)) { Text(text, maxLines = 1) }

@Composable
fun Pill(onClick: () -> Unit, label: @Composable () -> Unit) = FilledTonalButton(onClick, contentPadding = PaddingValues(horizontal = 16.dp),
    colors = ButtonDefaults.filledTonalButtonColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest)) { label() }

@Composable
fun Tag(text: String) = Surface(shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.surfaceVariant) {
    Text(text, Modifier.padding(horizontal = 10.dp, vertical = 4.dp), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
}

/** A round white button. */
@Composable
fun Round(onClick: () -> Unit, content: @Composable () -> Unit) =
    Surface(onClick = onClick, shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerLowest, modifier = Modifier.size(44.dp)) {
        Box(contentAlignment = Alignment.Center) { content() }
    }

@Composable
fun Header(title: String, model: AppModel? = null, sub: String? = null, onTitle: (() -> Unit)? = null, actions: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().statusBarsPadding().heightIn(min = 68.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        if (model != null) { Round({ model.back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }; Spacer(Modifier.width(12.dp)) }
        Column(Modifier.weight(1f).then(if (onTitle != null) Modifier.combinedClickableOnce(onTitle) else Modifier)) {
            // A title that opens something says so with an arrow.
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.headlineSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (onTitle != null) Icon(Icons.Default.KeyboardArrowDown, "Pick a month")
            }
            sub?.let { Note(it) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically, content = actions)
    }
}

@Composable
fun MonthStep(model: AppModel, named: Boolean = false) = Row(verticalAlignment = Alignment.CenterVertically) {
    var picking by remember { mutableStateOf(false) }
    IconButton({ model.month = model.month.minusMonths(1) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Previous month") }
    if (named) TextButton({ picking = true }, contentPadding = PaddingValues(horizontal = 4.dp)) {
        Text(model.month.format(java.time.format.DateTimeFormatter.ofPattern("MMM yyyy")), color = MaterialTheme.colorScheme.onSurface, maxLines = 1)
        Icon(Icons.Default.KeyboardArrowDown, "Pick a month", Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurface)
    }
    if (picking) MonthPicker(model) { picking = false }
    IconButton({ model.month = model.month.plusMonths(1) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Next month") }
}

@Composable
fun AccountChips(model: AppModel) {
    if (model.view.accounts.size < 2) return
    Chips {
        Choice("All accounts", model.account == null) { model.account = null }
        model.view.accounts.forEach { a -> Choice(a.label, model.account == a.key) { model.account = a.key } }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun Bar(fraction: Float, color: Color) = LinearProgressIndicator({ fraction.coerceIn(0f, 1f) }, Modifier.fillMaxWidth().height(6.dp), color = color,
    trackColor = MaterialTheme.colorScheme.surfaceVariant, drawStopIndicator = {})

@Composable
fun Meter(name: String, value: String, fraction: Float, color: Color = accent, note: String? = null, onClick: (() -> Unit)? = null) {
    Column(Modifier.fillMaxWidth().then(if (onClick != null) Modifier.combinedClickableOnce(onClick) else Modifier), Arrangement.spacedBy(5.dp)) {
        Row {
            Text(name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(value, fontWeight = FontWeight.SemiBold)
        }
        Bar(fraction, color)
        note?.let { Note(it) }
    }
}

/** One payment: its category as a picture, who and when, and how much. Sits inside a [TxnGroup]. */
@Composable
fun TxnRow(model: AppModel, item: Item, selected: Boolean = false, dated: Boolean = true, onLong: (() -> Unit)? = null, onClick: () -> Unit) {
    val t = item.txn
    Row(Modifier.fillMaxWidth().background(if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
        .combinedClickableOnce(onClick, onLong).padding(horizontal = 14.dp, vertical = if (model.compact) 6.dp else 10.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        CategoryBadge(item.category, if (model.compact) 32.dp else 46.dp)
        Column(Modifier.weight(1f), Arrangement.spacedBy(if (model.compact) 0.dp else 2.dp)) {
            Text(item.payee, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Note("${if (dated) "${shortDay(t.date)} · " else ""}${if (t.time >= 0) "${clockTime(t.time)} · " else ""}${if (item.skipped) "Skipped" else item.category}${if (item.category == Categories.LENT) item.shares.joinToString { " to ${it.person}" } else if (item.shares.isNotEmpty()) " · split" else ""} · ${t.account.substringBefore(':').let { when (it) { GPay.WALLET -> "UPI Lite"; GPay.CARD, "CARD" -> "Card"; else -> it } }}")
        }
        Text((if (t.amount > 0) "+" else "−") + rupees(kotlin.math.abs(t.amount), t.amount % 100 != 0L), color = if (t.amount > 0) inColor else MaterialTheme.colorScheme.onSurface,
            style = MaterialTheme.typography.titleMedium, maxLines = 1)
    }
}

/** Two payments side by side, for the grid view. A tile carries its own date, so there are no date lines. */
@Composable
fun TxnTiles(pair: List<Item>, selected: Set<String> = emptySet(), onLong: ((Item) -> Unit)? = null, onClick: (Item) -> Unit) {
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), Arrangement.spacedBy(8.dp)) {
        pair.forEach { item ->
            val t = item.txn
            Card(Modifier.weight(1f).fillMaxHeight(), MaterialTheme.shapes.large,
                CardDefaults.cardColors(containerColor = if (item.id in selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLowest)) {
                Column(Modifier.fillMaxSize().combinedClickableOnce({ onClick(item) }, onLong?.let { { it(item) } }).padding(14.dp), Arrangement.spacedBy(2.dp)) {
                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                        CategoryBadge(item.category, 36.dp)
                        Note(shortDay(t.date))
                    }
                    Text(item.payee, Modifier.padding(top = 6.dp), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text((if (t.amount > 0) "+" else "−") + rupees(kotlin.math.abs(t.amount), t.amount % 100 != 0L), color = if (t.amount > 0) inColor else MaterialTheme.colorScheme.onSurface,
                        style = MaterialTheme.typography.titleMedium, maxLines = 1)
                    Note(if (item.skipped) "Skipped" else item.category)
                }
            }
        }
        if (pair.size == 1) Spacer(Modifier.weight(1f))
    }
}

/**
 * Payments that belong together, on one card with a hairline between them. Groups stacked with no
 * gap read as one sheet when only the [first] and [last] are rounded.
 */
@Composable
fun TxnGroup(items: List<Item>, first: Boolean = true, last: Boolean = true, head: (@Composable () -> Unit)? = null, row: @Composable (Item) -> Unit) {
    val round = MaterialTheme.shapes.large
    val flat = CornerSize(0.dp)
    val shape = round.copy(topStart = if (first) round.topStart else flat, topEnd = if (first) round.topEnd else flat,
        bottomStart = if (last) round.bottomStart else flat, bottomEnd = if (last) round.bottomEnd else flat)
    val line = @Composable { HorizontalDivider(Modifier.padding(horizontal = 14.dp), color = MaterialTheme.colorScheme.surfaceContainer) }
    Card(Modifier.fillMaxWidth(), shape, CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest)) {
        if (!first) line()
        head?.invoke()
        items.forEachIndexed { i, item ->
            if (i > 0) line()
            row(item)
        }
    }
}

/** A run of payments in a list, in whichever view is chosen: tiles, or rows on one sheet. */
fun LazyListScope.payments(model: AppModel, list: List<Item>, dated: Boolean = true) {
    val open = { item: Item -> model.open(Screen.Detail(item.id, list.map { it.id })) }
    if (model.grid) items(list.chunked(2)) { pair -> TxnTiles(pair) { open(it) } }
    else if (list.isNotEmpty()) item { TxnGroup(list) { item -> TxnRow(model, item, dated = dated) { open(item) } } }
}

@Composable
fun AskText(title: String, label: String, start: String = "", number: Boolean = false, secret: Boolean = false, allowEmpty: Boolean = false,
            valid: (String) -> Boolean = { true }, note: String? = null, save: (String) -> Unit, close: () -> Unit) {
    var text by remember { mutableStateOf(start) }
    Sheet(title, "Save", (allowEmpty || text.isNotBlank()) && valid(text.trim()), { save(text.trim()); close() }, close) {
        note?.let { Text(it) }
        Field(text, { text = it }, label = label, secret = secret, keyboard = KeyboardOptions(keyboardType = if (number) KeyboardType.Decimal else KeyboardType.Text))
    }
}

/** The pastel headline card; its text is always ink. */
@Composable
fun OnHero(content: @Composable ColumnScope.() -> Unit) = Surface(Modifier.fillMaxWidth(), MaterialTheme.shapes.extraLarge, heroColor, Ink) {
    Column(Modifier.padding(20.dp), Arrangement.spacedBy(8.dp), content = content)
}

/** Any month of any year there is data for; months without a statement are faint. */
@Composable
fun MonthPicker(model: AppModel, close: () -> Unit) {
    var year by remember { mutableIntStateOf(model.month.year) }
    val first = model.view.coverage.start?.year ?: year
    val last = maxOf(model.view.coverage.end?.year ?: year, model.today().year)
    Panel("Go to month", close) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton({ year-- }, enabled = year > first) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Previous year") }
            Text("$year", Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Center, style = MaterialTheme.typography.titleLarge)
            IconButton({ year++ }, enabled = year < last) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Next year") }
        }
        (1..12).chunked(3).forEach { row ->
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
                row.forEach { n ->
                    val month = java.time.YearMonth.of(year, n)
                    val chosen = month == model.month
                    FilledTonalButton({ model.month = month; close() }, Modifier.weight(1f).height(48.dp),
                        colors = if (chosen) ButtonDefaults.buttonColors() else ButtonDefaults.filledTonalButtonColors()) {
                        Text(month.format(java.time.format.DateTimeFormatter.ofPattern("MMM")),
                            color = if (!chosen && model.view.coverage.month(month) == com.jithintm.sift.core.Cover.NONE) soft.copy(alpha = 0.5f) else androidx.compose.ui.graphics.Color.Unspecified)
                    }
                }
            }
        }
    }
}
