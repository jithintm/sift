package com.jithintm.sift.ui

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.jithintm.sift.R

/** [alias] is the launcher entry in the manifest that carries this icon. */
private class AppIcon(val alias: String, val name: String, val back: Long, val front: Int)

private val appIcons = listOf(
    AppIcon("MainActivity", "Stack", 0xFF111318, R.drawable.ic_fore),
    AppIcon("Icon_mint", "Mint", 0xFFC3F1D8, R.drawable.ic_fore_mint),
    AppIcon("Icon_lilac", "Lilac", 0xFFDDD2FF, R.drawable.ic_fore_lilac),
    AppIcon("Icon_lemon", "Lemon", 0xFFF6FB92, R.drawable.ic_fore_lemon),
    AppIcon("Icon_sunset", "Sunset", 0xFF111318, R.drawable.ic_fore_sunset),
    AppIcon("Icon_paper", "Paper", 0xFFFFFFFF, R.drawable.ic_fore_paper),
    AppIcon("Icon_rings", "Rings", 0xFF111318, R.drawable.ic_fore_rings),
    AppIcon("Icon_bars", "Bars", 0xFF111318, R.drawable.ic_fore_bars),
)

private fun Context.entry(icon: AppIcon) = ComponentName(this, "com.jithintm.sift.ui.${icon.alias}")

private fun Context.usesIcon(icon: AppIcon) = when (packageManager.getComponentEnabledSetting(entry(icon))) {
    PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
    PackageManager.COMPONENT_ENABLED_STATE_DEFAULT -> icon === appIcons[0]
    else -> false
}

/** The new entry goes on before the old goes off, so there is always one to tap. */
private fun Context.useIcon(chosen: AppIcon) {
    (listOf(chosen) + appIcons.filter { it !== chosen }).forEach {
        packageManager.setComponentEnabledSetting(entry(it),
            if (it === chosen) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            PackageManager.DONT_KILL_APP)
    }
}

@Composable
private fun Swatches(count: Int, item: @Composable (Int) -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
    (0 until count).chunked(4).forEach { row ->
        Row {
            row.forEach { Box(Modifier.weight(1f), Alignment.TopCenter) { item(it) } }
            repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

@Composable
private fun Swatch(name: String, chosen: Boolean, pick: () -> Unit, face: @Composable BoxScope.() -> Unit) {
    Column(Modifier.combinedClickableOnce(pick), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(Modifier.size(56.dp).border(2.dp, if (chosen) MaterialTheme.colorScheme.onSurface else Color.Transparent, CircleShape).padding(4.dp).clip(CircleShape),
            Alignment.Center, content = face)
        Text(name, style = MaterialTheme.typography.labelMedium, color = if (chosen) MaterialTheme.colorScheme.onSurface else soft, textAlign = TextAlign.Center)
    }
}

@Composable
fun ThemePicker(current: Int, pick: (Int) -> Unit) = Swatches(palettes.size) { i ->
    Swatch(palettes[i].name, i == current, { pick(i) }) {
        Box(Modifier.fillMaxSize().background(palettes[i].hero), Alignment.Center) { if (i == current) Icon(Icons.Default.Check, null, tint = Ink) }
    }
}

@Composable
fun IconPicker() {
    val context = LocalContext.current
    var current by remember { mutableStateOf(appIcons.indexOfFirst(context::usesIcon)) }
    Swatches(appIcons.size) { i ->
        val icon = appIcons[i]
        Swatch(icon.name, i == current, { context.useIcon(icon); current = i }) {
            Box(Modifier.fillMaxSize().background(Color(icon.back)))
            // Launchers crop an icon to its middle, so the preview does too.
            Image(painterResource(icon.front), null, Modifier.requiredSize(72.dp))
        }
    }
}
