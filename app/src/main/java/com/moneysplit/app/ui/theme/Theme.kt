package com.moneysplit.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle

object BrandColors {
    val Bg = Color(0xFFF7F6F2)
    val Surface = Color(0xFFFFFFFF)
    val SurfaceMuted = Color(0xFFEFECE6)
    val Border = Color(0xFFE5E1D8)
    val BorderStrong = Color(0xFFD3CEC2)

    val Text = Color(0xFF18181B)
    val TextSecondary = Color(0xFF52525B)
    // Scurito da #71717A (circa 4,5:1 sullo sfondo) a ~6:1 per la leggibilità (U2)
    val TextMuted = Color(0xFF5B5B64)

    val Primary = Color(0xFF0F766E)
    val PrimaryDark = Color(0xFF115E59)
    val PrimaryLight = Color(0xFFCCFBF1)
    val PrimarySoft = Color(0xFFF0FDFA)

    val Income = Color(0xFF059669)
    val IncomeSoft = Color(0xFFECFDF5)
    val IncomeBorder = Color(0xFFA7F3D0)
    val IncomeHighlight = Color(0xFF6EE7B7)

    val Expense = Color(0xFFDC2626)
    val ExpenseSoft = Color(0xFFFEF2F2)
    val ExpenseBorder = Color(0xFFFECACA)

    /** Solo per sfondi, barre e icone: come colore di testo usa [WarningText] (contrasto). */
    val Warning = Color(0xFFD97706)
    val WarningSoft = Color(0xFFFFFBEB)
    val WarningText = Color(0xFF92400E)
    val WarningBorder = Color(0xFFFDE68A)

    val Accent = Color(0xFF2563EB)
    val AccentSoft = Color(0xFFEFF6FF)
    val AccentBorder = Color(0xFFBFDBFE)

    // Interruttore spento (BrandSwitch)
    val SwitchTrackOff = Color(0xFFD6D3CC)
    val SwitchBorderOff = Color(0xFF8E8A80)
}

fun TextStyle.tabular(): TextStyle = copy(fontFeatureSettings = "tnum")

fun parseHexColor(hex: String?, fallback: Color = BrandColors.TextMuted): Color {
    if (hex.isNullOrBlank()) return fallback
    return try {
        val clean = hex.trim().removePrefix("#")
        val argb = when (clean.length) {
            6 -> (0xFF000000L or clean.toLong(16)).toInt()
            8 -> clean.toLong(16).toInt()
            else -> return fallback
        }
        Color(argb)
    } catch (_: Exception) {
        fallback
    }
}

private val LightColors = lightColorScheme(
    primary = BrandColors.Primary,
    onPrimary = Color.White,
    primaryContainer = BrandColors.PrimarySoft,
    onPrimaryContainer = BrandColors.PrimaryDark,
    secondary = BrandColors.Accent,
    onSecondary = Color.White,
    secondaryContainer = BrandColors.AccentSoft,
    background = BrandColors.Bg,
    onBackground = BrandColors.Text,
    surface = BrandColors.Surface,
    onSurface = BrandColors.Text,
    surfaceVariant = BrandColors.SurfaceMuted,
    onSurfaceVariant = BrandColors.TextSecondary,
    outline = BrandColors.Border,
    outlineVariant = BrandColors.BorderStrong,
    error = BrandColors.Expense,
    errorContainer = BrandColors.ExpenseSoft
)

@Composable
fun MoneysplitTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = LightColors,
        typography = Typography(),
        content = content
    )
}
