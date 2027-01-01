package com.jithintm.sift.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.LocalDate

// The app's own controls: everything that pops up slides from the bottom, and everything tappable is large and rounded.

/** A sheet for reading or choosing; it has no action button of its own. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Panel(title: String, close: () -> Unit, stays: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    ModalBottomSheet(close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true, confirmValueChange = { !stays || it != SheetValue.Hidden }),
        sheetGesturesEnabled = !stays, dragHandle = if (stays) null else ({ BottomSheetDefaults.DragHandle() }),
        properties = ModalBottomSheetProperties(shouldDismissOnBackPress = !stays, shouldDismissOnClickOutside = !stays),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest) {
        Column(Modifier.imePadding().padding(top = if (stays) 20.dp else 0.dp).padding(start = 20.dp, end = 20.dp, bottom = 16.dp), Arrangement.spacedBy(12.dp)) {
            Text(title, style = MaterialTheme.typography.headlineSmall)
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp), content = content)
        }
    }
}

/** One row of a sheet or a card. */
@Composable
fun Option(title: String, onClick: () -> Unit, sub: String? = null, icon: ImageVector? = null, chosen: Boolean = false, trailing: String? = null, enabled: Boolean = true) {
    Surface(onClick, Modifier.fillMaxWidth(), enabled = enabled, shape = MaterialTheme.shapes.large,
        color = if (chosen) heroColor else MaterialTheme.colorScheme.surfaceContainer,
        contentColor = if (chosen) Ink else MaterialTheme.colorScheme.onSurface) {
        Row(Modifier.heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 8.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
            icon?.let { Icon(it, null, Modifier.size(22.dp)) }
            Column(Modifier.weight(1f)) {
                Text(title, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                sub?.let { Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 2) }
            }
            trailing?.let { Text(it, style = MaterialTheme.typography.labelLarge) }
            if (chosen) Icon(Icons.Default.Check, "Chosen")
            else if (trailing == null) Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = soft)
        }
    }
}

/** A pill showing what is chosen; tapping it opens the choices in a sheet. */
@Composable
fun Pick(label: String, options: List<String>, modifier: Modifier = Modifier, title: String = "Choose", onPick: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        Soft({ open = true }) {
            Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Icon(Icons.Default.KeyboardArrowDown, null, Modifier.padding(start = 4.dp).size(18.dp))
        }
    }
    if (open) Panel(title, { open = false }) {
        // Categories have pictures, so they are quicker to find as a grid.
        if (options.count { knownIcon(it) != null } > 6) Tiles(options, label) { onPick(options.indexOf(it)); open = false }
        else options.forEachIndexed { i, o -> Option(o, { onPick(i); open = false }, chosen = o == label) }
    }
}

/** The quiet button, used wherever a bare text link would be. */
@Composable
fun Soft(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) =
    FilledTonalButton(onClick, modifier.heightIn(min = 44.dp), enabled, contentPadding = PaddingValues(horizontal = 18.dp),
        colors = ButtonDefaults.filledTonalButtonColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            contentColor = MaterialTheme.colorScheme.onSurface), content = content)

@Composable
fun Soft(text: String, onClick: () -> Unit, enabled: Boolean = true) = Soft(onClick, enabled = enabled) { Text(text, maxLines = 1) }

/** A round tick, in place of a square checkbox. */
@Composable
fun Tick(on: Boolean, change: (Boolean) -> Unit, label: String, onHero: Boolean = false) {
    val ink = if (onHero) Ink else MaterialTheme.colorScheme.primary
    Box(Modifier.size(44.dp).clip(CircleShape).toggleable(on, role = Role.Checkbox, onValueChange = change), Alignment.Center) {
        Box(Modifier.size(26.dp).background(if (on) ink else Color.Transparent, CircleShape)
            .border(2.dp, if (on) ink else ink.copy(alpha = 0.35f), CircleShape), Alignment.Center) {
            if (on) Icon(Icons.Default.Check, label, Modifier.size(16.dp), tint = if (onHero) Color.White else MaterialTheme.colorScheme.onPrimary)
        }
    }
}

/** A switch that also shows a tick when on, so the state doesn't rest on colour. */
@Composable
fun Flip(on: Boolean, change: (Boolean) -> Unit) = Switch(on, change,
    thumbContent = if (on) ({ Icon(Icons.Default.Check, null, Modifier.size(16.dp)) }) else null)

/** Confirming something that can't be taken back. */
@Composable
fun Ask(title: String, text: String, action: String, onYes: () -> Unit, close: () -> Unit) = Panel(title, close) {
    Text(text, color = soft)
    Spacer(Modifier.height(6.dp))
    Button({ onYes(); close() }, Modifier.fillMaxWidth().height(56.dp),
        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError)) { Text(action) }
    Soft(close, Modifier.fillMaxWidth().height(52.dp)) { Text("Cancel") }
}

@Composable
fun Message(title: String, text: String, close: () -> Unit) = Panel(title, close) {
    Text(text)
    Spacer(Modifier.height(6.dp))
    Button(close, Modifier.fillMaxWidth().height(56.dp)) { Text("OK") }
}

/** A range of days, with the common ranges one tap away. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DatesSheet(from: LocalDate?, to: LocalDate?, done: (LocalDate, LocalDate) -> Unit, presets: (@Composable () -> Unit)? = null, close: () -> Unit) {
    fun millis(d: LocalDate?) = d?.let { it.toEpochDay() * 86_400_000 }
    val range = rememberDateRangePickerState(millis(from), millis(to), initialDisplayedMonthMillis = millis((from ?: LocalDate.now().minusMonths(1)).withDayOfMonth(1)))
    fun day(ms: Long) = LocalDate.ofEpochDay(ms / 86_400_000)
    val start = range.selectedStartDateMillis
    Sheet("Dates", "Apply", start != null, {
        val first = day(start!!)
        done(first, range.selectedEndDateMillis?.let(::day) ?: first); close()
    }, close) {
        val today = LocalDate.now()
        val month = today.withDayOfMonth(1)
        if (presets != null) presets() else Chips {
            Soft("This month", { done(month, today); close() })
            Soft("Last month", { done(month.minusMonths(1), month.minusDays(1)); close() })
            Soft("Last 3 months", { done(month.minusMonths(3), today); close() })
        }
        DateRangePicker(range, Modifier.height(420.dp), title = null, headline = null, showModeToggle = false,
            colors = DatePickerDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest))
    }
}
