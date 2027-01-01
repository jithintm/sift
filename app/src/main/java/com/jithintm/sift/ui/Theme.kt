package com.jithintm.sift.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.jithintm.sift.R

/** A theme is one pastel: a pale [wash] behind the screen, the [hero] card, and a deep [accent] for links. */
class Palette(val name: String, val wash: Color, val hero: Color, val accent: Color, val accentDark: Color)

val palettes = listOf(
    Palette("Mint", Color(0xFFD6F1E4), Color(0xFFC3F1D8), Color(0xFF0F6B4A), Color(0xFF9BE4C0)),
    Palette("Sky", Color(0xFFDCEAFB), Color(0xFFCCE2FF), Color(0xFF1F5591), Color(0xFFAACDF8)),
    Palette("Lemon", Color(0xFFEFF2CC), Color(0xFFF6FB92), Color(0xFF5A5800), Color(0xFFE3E87A)),
    Palette("Lilac", Color(0xFFE8E2FA), Color(0xFFDDD2FF), Color(0xFF4E3A99), Color(0xFFC9B8FF)),
    Palette("Peach", Color(0xFFFCE5DA), Color(0xFFFFD9C7), Color(0xFF9A3F1F), Color(0xFFFFB59B)),
    Palette("Rose", Color(0xFFFBE3EC), Color(0xFFFFD1E0), Color(0xFF9C2B5C), Color(0xFFF5A8C6)),
    Palette("Aqua", Color(0xFFD9F1F2), Color(0xFFC2EEF0), Color(0xFF0B6670), Color(0xFF93DDE2)),
    Palette("Stone", Color(0xFFE6EAE9), Color(0xFFDFE5E3), Color(0xFF3F4B47), Color(0xFFC3CEC9)),
)

val Ink = Color(0xFF111614)

private val LocalPalette = staticCompositionLocalOf { palettes[0] }
val heroColor @Composable get() = LocalPalette.current.hero
val washColor @Composable get() = MaterialTheme.colorScheme.background.let { if (it.red < 0.5f) lerp(it, LocalPalette.current.accentDark, 0.14f) else LocalPalette.current.wash }

@OptIn(ExperimentalTextApi::class)
private val jakarta = FontFamily(
    listOf(400, 500, 600, 700, 800).map { Font(R.font.jakarta, FontWeight(it), variationSettings = FontVariation.Settings(FontVariation.weight(it))) },
)

private fun type(): Typography {
    val t = Typography()
    fun TextStyle.j(w: FontWeight? = null) = copy(fontFamily = jakarta, fontWeight = w ?: fontWeight)
    return Typography(
        displayLarge = t.displayLarge.j(FontWeight.Bold), displayMedium = t.displayMedium.j(FontWeight.Bold), displaySmall = t.displaySmall.j(FontWeight.Bold),
        headlineLarge = t.headlineLarge.j(FontWeight.Bold), headlineMedium = t.headlineMedium.j(FontWeight.Bold), headlineSmall = t.headlineSmall.j(FontWeight.Bold),
        titleLarge = t.titleLarge.j(FontWeight.Bold), titleMedium = t.titleMedium.j(FontWeight.SemiBold), titleSmall = t.titleSmall.j(),
        bodyLarge = t.bodyLarge.j(), bodyMedium = t.bodyMedium.j(), bodySmall = t.bodySmall.j(),
        labelLarge = t.labelLarge.j(FontWeight.SemiBold), labelMedium = t.labelMedium.j(), labelSmall = t.labelSmall.j(),
    )
}

/** Near-black for actions, white cards, and one pastel for colour. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SiftTheme(dark: String, palette: Int, content: @Composable () -> Unit) {
    val isDark = dark == "dark" || (dark == "system" && isSystemInDarkTheme())
    val p = palettes[palette.coerceIn(palettes.indices)]
    val page = if (isDark) Color(0xFF0D100F) else Color(0xFFF3F5F4)
    val card = if (isDark) Color(0xFF191E1C) else Color.White
    val soft1 = if (isDark) Color(0xFF242A28) else Color(0xFFEDF0EF)
    val text = if (isDark) Color(0xFFECEFEE) else Ink
    val muted = if (isDark) Color(0xFFA9B2AF) else Color(0xFF5C6663)
    val action = if (isDark) Color(0xFFECEFEE) else Ink
    val onAction = if (isDark) Ink else Color.White
    val accent = if (isDark) p.accentDark else p.accent
    val tinted = lerp(card, p.hero, if (isDark) 0.22f else 0.65f)
    val start = if (isDark) darkColorScheme() else lightColorScheme()
    CompositionLocalProvider(LocalPalette provides p) {
        MaterialExpressiveTheme(
            colorScheme = start.copy(
                primary = action, onPrimary = onAction, primaryContainer = tinted, onPrimaryContainer = text,
                secondary = accent, onSecondary = onAction, secondaryContainer = soft1, onSecondaryContainer = text,
                tertiary = accent, tertiaryContainer = tinted, onTertiaryContainer = text,
                background = page, onBackground = text, surface = page, onSurface = text,
                surfaceVariant = soft1, onSurfaceVariant = muted, outline = muted, outlineVariant = soft1,
                surfaceContainerLowest = card, surfaceContainerLow = card, surfaceContainer = card,
                surfaceContainerHigh = card, surfaceContainerHighest = soft1, inversePrimary = p.hero,
            ),
            motionScheme = MotionScheme.expressive(),
            shapes = Shapes(small = RoundedCornerShape(14.dp), medium = RoundedCornerShape(18.dp), large = RoundedCornerShape(24.dp), extraLarge = RoundedCornerShape(32.dp)),
            typography = type(),
            content = content,
        )
    }
}
