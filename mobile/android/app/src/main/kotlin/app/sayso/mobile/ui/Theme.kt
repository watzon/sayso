package app.sayso.mobile.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.sayso.mobile.R

// The Sumi ink palette of the desktop app (internal/theme/ink.go).
private val WarmPaper = lightColorScheme(
    primary = Color(0xFF2D3C8C),
    onPrimary = Color(0xFFF7F4EE),
    primaryContainer = Color(0xFFDDE0EE),
    onPrimaryContainer = Color(0xFF1D1B18),
    secondary = Color(0xFF1D1B18),
    onSecondary = Color(0xFFF7F4EE),
    secondaryContainer = Color(0xFFE2DCD0),
    onSecondaryContainer = Color(0xFF1D1B18),
    background = Color(0xFFF7F4EE),
    onBackground = Color(0xFF1D1B18),
    surface = Color(0xFFF7F4EE),
    onSurface = Color(0xFF1D1B18),
    surfaceVariant = Color(0xFFE2DCD0),
    onSurfaceVariant = Color(0xFF6A655C),
    surfaceContainerLowest = Color(0xFFFFFEFB),
    surfaceContainerLow = Color(0xFFFCFAF6),
    surfaceContainer = Color(0xFFFCFAF6),
    surfaceContainerHigh = Color(0xFFE9E4DA),
    surfaceContainerHighest = Color(0xFFE2DCD0),
    outline = Color(0xFF8E887D),
    outlineVariant = Color(0xFFD8D1C4),
    error = Color(0xFF8E2F22),
    onError = Color(0xFFF7F4EE),
    errorContainer = Color(0xFFF3E7DC),
    onErrorContainer = Color(0xFF8E2F22),
)

private val CrispInk = darkColorScheme(
    primary = Color(0xFF8D9BE6),
    onPrimary = Color(0xFF201F1C),
    primaryContainer = Color(0xFF343540),
    onPrimaryContainer = Color(0xFFECE6DA),
    secondary = Color(0xFFECE6DA),
    onSecondary = Color(0xFF201F1C),
    secondaryContainer = Color(0xFF292825),
    onSecondaryContainer = Color(0xFFECE6DA),
    background = Color(0xFF201F1C),
    onBackground = Color(0xFFECE6DA),
    surface = Color(0xFF201F1C),
    onSurface = Color(0xFFECE6DA),
    surfaceVariant = Color(0xFF292825),
    onSurfaceVariant = Color(0xFFA39D91),
    surfaceContainerLowest = Color(0xFF141311),
    surfaceContainerLow = Color(0xFF292825),
    surfaceContainer = Color(0xFF292825),
    surfaceContainerHigh = Color(0xFF171614),
    surfaceContainerHighest = Color(0xFF34322E),
    outline = Color(0xFF7D776C),
    outlineVariant = Color(0xFF34322E),
    error = Color(0xFFE08A7C),
    onError = Color(0xFF201F1C),
    errorContainer = Color(0xFF3A2420),
    onErrorContainer = Color(0xFFE08A7C),
)

private val Sans = FontFamily(
    Font(R.font.instrumentsans_regular),
    Font(R.font.instrumentsans_medium, FontWeight.Medium),
    Font(R.font.instrumentsans_semibold, FontWeight.SemiBold),
    Font(R.font.instrumentsans_bold, FontWeight.Bold),
)
private val Display = FontFamily(
    Font(R.font.fraunces_medium, FontWeight.Medium),
    Font(R.font.fraunces_semibold, FontWeight.SemiBold),
)
internal val Mono = FontFamily(Font(R.font.ibmplexmono_medium, FontWeight.Medium))

private fun type(size: Int, line: Int, weight: FontWeight = FontWeight.Normal, family: FontFamily = Sans) =
    TextStyle(fontFamily = family, fontWeight = weight, fontSize = size.sp, lineHeight = line.sp,
        letterSpacing = if (family == Display) (-0.035).em else 0.sp)

private val PaperType = Typography(
    headlineLarge = type(34, 44, FontWeight.Medium, Display),
    headlineMedium = type(28, 36, FontWeight.Medium, Display),
    titleLarge = type(22, 29, FontWeight.Medium, Display),
    titleMedium = type(17, 22, FontWeight.SemiBold),
    titleSmall = type(16, 21, FontWeight.Medium),
    bodyLarge = type(16, 21),
    bodyMedium = type(15, 21),
    bodySmall = type(13, 17),
    labelLarge = type(15, 20, FontWeight.SemiBold),
    labelMedium = type(14, 18, FontWeight.SemiBold),
    labelSmall = type(13, 17, FontWeight.Medium),
)

@Composable
fun SaysoTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) CrispInk else WarmPaper, typography = PaperType, content = content)
}
