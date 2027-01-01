package com.jithintm.sift.ui

import kotlin.math.roundToInt
import androidx.compose.ui.zIndex
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.VerticalAlignTop
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** Rows dragged into order by their handle, or sent to the top. */
@Composable
fun Reorder(keys: List<String>, move: (List<String>) -> Unit, trail: @Composable (String) -> Unit = {}, label: (String) -> String = { it }) {
    val order by rememberUpdatedState(keys)
    val save by rememberUpdatedState(move)
    val step = with(LocalDensity.current) { 56.dp.toPx() }
    fun shift(key: String, to: Int) = save(order.toMutableList().apply { remove(key); add(to.coerceIn(0, size), key) })
    Column {
        keys.forEach { key ->
            key(key) {
                var dragged by remember { mutableFloatStateOf(0f) }
                var held by remember { mutableStateOf(false) }
                Box(Modifier.zIndex(if (held) 1f else 0f)) {
                    Row(Modifier.fillMaxWidth().height(56.dp).graphicsLayer { translationY = dragged }
                        .background(if (held) MaterialTheme.colorScheme.surfaceContainer else Color.Transparent, MaterialTheme.shapes.medium),
                        verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.DragHandle, null, Modifier.size(48.dp).padding(12.dp), tint = soft)
                        Text(label(key), Modifier.weight(1f).padding(start = 4.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        IconButton({ shift(key, 0) }, enabled = keys.first() != key) { Icon(Icons.Default.VerticalAlignTop, "Move ${label(key)} to the top") }
                        trail(key)
                    }
                    // The touch target stays put while the row moves, so the finger is read steadily.
                    Box(Modifier.align(Alignment.CenterStart).size(48.dp).semantics { contentDescription = "Drag ${label(key)}" }.pointerInput(Unit) {
                        fun end(drop: Boolean) {
                            val rows = (dragged / step).roundToInt()
                            held = false; dragged = 0f
                            if (drop && rows != 0) shift(key, order.indexOf(key) + rows)
                        }
                        detectVerticalDragGestures(onDragStart = { held = true }, onDragEnd = { end(true) }, onDragCancel = { end(false) }) { change, amount ->
                            change.consume()
                            dragged += amount
                        }
                    })
                }
            }
        }
    }
}
