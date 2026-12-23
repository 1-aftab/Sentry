package com.aesterisks.sentry.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.material3.LocalTextStyle
import com.aesterisks.sentry.R

/**
 * Sentry's palette: near-black #0B0B0D canvas, off-white #F4F4F6 text,
 * #A3A3AD secondary. Purple is used only for selection (active tab, checked
 * controls); red only for End call / destructive warnings. No light theme.
 */
object Ink {
    val bg = Color(0xFF0B0B0D)
    val surface = Color(0xFF0B0B0D)
    val card = Color(0xFF16161A)
    val cardBorder = Color(0xFF26262C)
    val divider = Color(0xFF1E1E24)
    val fill = Color(0xFF1A1A1F)

    val text = Color(0xFFF4F4F6)
    val text2 = Color(0xFFA3A3AD)

    /** Selection accent only: active tab, checked switches, selected chips. */
    val accent = Color(0xFF7A5CFF)
    val onAccent = Color(0xFFFFFFFF)

    val success = Color(0xFF4ADE80)
    val warning = Color(0xFFFBBF24)
    val danger = Color(0xFFF0455C)

    val userBubble = Color(0xFF1A1A1F)
    val aiBubble = Color(0xFF131317)
}

/** Manrope — the app's single typeface (regular / semibold / bold). */
object SentryType {
    val manrope = FontFamily(
        Font(R.font.manrope_regular, FontWeight.Normal),
        Font(R.font.manrope_semibold, FontWeight.Medium),
        Font(R.font.manrope_semibold, FontWeight.SemiBold),
        Font(R.font.manrope_bold, FontWeight.Bold),
    )
}

private val SentryColors = darkColorScheme(
    primary = Ink.accent,
    onPrimary = Ink.onAccent,
    secondary = Ink.accent,
    onSecondary = Ink.onAccent,
    background = Ink.bg,
    onBackground = Ink.text,
    surface = Ink.card,
    onSurface = Ink.text,
    surfaceVariant = Ink.userBubble,
    onSurfaceVariant = Ink.text2,
    outline = Ink.cardBorder,
    outlineVariant = Ink.divider,
    error = Ink.danger,
    onError = Color.White,
)

private val SentryTypography = Typography(
    bodyLarge = TextStyle(fontSize = 15.5.sp, lineHeight = 21.sp, fontFamily = SentryType.manrope),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 19.sp, fontFamily = SentryType.manrope),
    titleLarge = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.SemiBold, fontFamily = SentryType.manrope),
    titleMedium = TextStyle(fontSize = 16.5.sp, fontWeight = FontWeight.SemiBold, fontFamily = SentryType.manrope),
    labelLarge = TextStyle(fontSize = 14.5.sp, fontWeight = FontWeight.Medium, fontFamily = SentryType.manrope),
)

@Composable
fun SentryTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = SentryColors,
        typography = SentryTypography,
    ) {
        // Every Text() that doesn't set its own family inherits Manrope,
        // while per-call fontSize/fontWeight overrides still apply.
        CompositionLocalProvider(
            LocalTextStyle provides LocalTextStyle.current.copy(fontFamily = SentryType.manrope),
        ) {
            content()
        }
    }
}
