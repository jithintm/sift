package com.jithintm.sift.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp

/** A filled, rounded field with no outline or underline. */
@Composable
fun Field(value: String, change: (String) -> Unit, modifier: Modifier = Modifier.fillMaxWidth(), label: String? = null, hint: String? = null,
          secret: Boolean = false, keyboard: KeyboardOptions = KeyboardOptions.Default, note: String? = null, pill: Boolean = false,
          lead: @Composable (() -> Unit)? = null, trail: @Composable (() -> Unit)? = null, color: Color = MaterialTheme.colorScheme.surfaceContainerHighest) {
    TextField(
        value, change, modifier, singleLine = true,
        label = label?.let { { Text(it) } }, placeholder = hint?.let { { Text(it, maxLines = 1) } },
        leadingIcon = lead, trailingIcon = trail, supportingText = note?.let { { Text(it) } },
        visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None, keyboardOptions = keyboard,
        shape = if (pill) CircleShape else MaterialTheme.shapes.medium,
        colors = TextFieldDefaults.colors(focusedContainerColor = color, unfocusedContainerColor = color,
            focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent, disabledIndicatorColor = Color.Transparent),
    )
}

/** Input slides up from the bottom, with one large button. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Sheet(title: String, action: String, ready: Boolean, onAction: () -> Unit, close: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    ModalBottomSheet(close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest) {
        Column(Modifier.imePadding().padding(start = 20.dp, end = 20.dp, bottom = 16.dp), Arrangement.spacedBy(12.dp)) {
            Text(title, style = MaterialTheme.typography.headlineSmall)
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp), content = content)
            Button(onAction, Modifier.fillMaxWidth().height(56.dp), enabled = ready) { Text(action, style = MaterialTheme.typography.titleMedium) }
        }
    }
}
