package com.jithintm.sift.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlin.math.abs

/** What just changed, with a way back. Swipe it sideways or down, or close it. */
@Composable
fun UndoBar(data: SnackbarData, modifier: Modifier = Modifier) = key(data) {
    val drag = remember { Animatable(Offset.Zero, Offset.VectorConverter) }
    val scope = rememberCoroutineScope()
    Surface(
        modifier.padding(horizontal = 16.dp).fillMaxWidth().widthIn(max = 480.dp)
            .graphicsLayer {
                translationX = drag.value.x
                translationY = drag.value.y
                alpha = (1f - (abs(drag.value.x) / size.width + drag.value.y / size.height / 3)).coerceIn(0f, 1f)
            }
            .pointerInput(data) {
                detectDragGestures(
                    onDragEnd = {
                        if (abs(drag.value.x) > size.width / 4 || drag.value.y > size.height / 2) data.dismiss()
                        else scope.launch { drag.animateTo(Offset.Zero) }
                    },
                    onDragCancel = { scope.launch { drag.animateTo(Offset.Zero) } },
                ) { change, by ->
                    change.consume()
                    val to = drag.value + by
                    scope.launch { drag.snapTo(Offset(to.x, to.y.coerceAtLeast(0f))) }
                }
            }
            .semantics { liveRegion = LiveRegionMode.Polite },
        shape = CircleShape, color = MaterialTheme.colorScheme.inverseSurface,
        contentColor = MaterialTheme.colorScheme.inverseOnSurface, shadowElevation = 6.dp,
    ) {
        Row(Modifier.heightIn(min = 60.dp).padding(start = 22.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(data.visuals.message, Modifier.weight(1f).padding(vertical = 8.dp), fontWeight = FontWeight.SemiBold,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            data.visuals.actionLabel?.let { label ->
                Button({ data.performAction() }, colors = ButtonDefaults.buttonColors(containerColor = heroColor, contentColor = Ink)) { Text(label) }
            }
            IconButton({ data.dismiss() }) { Icon(Icons.Default.Close, "Close") }
        }
    }
}
