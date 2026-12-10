package app.enervue.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Semantic colours used by charts and status indicators, independent of the Material scheme. */
@Immutable
data class EnergyColors(
    val solar: Color,
    val ac: Color,
    val expected: Color,
    val good: Color,
    val warning: Color,
    val critical: Color,
    val info: Color,
    val grid: Color,
    val heat: List<Color>,
)

private val DarkEnergy = EnergyColors(
    solar = Color(0xFFFFB300),
    ac = Color(0xFF38BDF8),
    expected = Color(0xFF8A9BBD),
    good = Color(0xFF22C55E),
    warning = Color(0xFFF59E0B),
    critical = Color(0xFFEF4444),
    info = Color(0xFF60A5FA),
    grid = Color(0xFFA78BFA),
    heat = listOf(Color(0xFF111A2E), Color(0xFF5B21B6), Color(0xFFEF4444), Color(0xFFFFB300), Color(0xFFFEF08A)),
)

private val LightEnergy = DarkEnergy.copy(
    solar = Color(0xFFE09400),
    ac = Color(0xFF0284C7),
    expected = Color(0xFF64748B),
    good = Color(0xFF16A34A),
    critical = Color(0xFFDC2626),
    grid = Color(0xFF7C3AED),
    heat = listOf(Color(0xFFEFF3FA), Color(0xFFC4B5FD), Color(0xFFF87171), Color(0xFFFBBF24), Color(0xFFFDE047)),
)

private val DarkScheme = darkColorScheme(
    primary = Color(0xFFFFB300),
    onPrimary = Color(0xFF241A00),
    primaryContainer = Color(0xFF3D2E00),
    onPrimaryContainer = Color(0xFFFFDF9E),
    secondary = Color(0xFF38BDF8),
    onSecondary = Color(0xFF00243A),
    secondaryContainer = Color(0xFF1C2B47),
    onSecondaryContainer = Color(0xFFD3E4FF),
    tertiary = Color(0xFF22C55E),
    background = Color(0xFF0A0F1C),
    onBackground = Color(0xFFE6ECF7),
    surface = Color(0xFF0A0F1C),
    onSurface = Color(0xFFE6ECF7),
    surfaceVariant = Color(0xFF1A2438),
    onSurfaceVariant = Color(0xFF9AAACB),
    surfaceContainerLowest = Color(0xFF070B15),
    surfaceContainerLow = Color(0xFF0F1626),
    surfaceContainer = Color(0xFF131B2E),
    surfaceContainerHigh = Color(0xFF192338),
    surfaceContainerHighest = Color(0xFF202B42),
    outline = Color(0xFF2B3A5A),
    outlineVariant = Color(0xFF1F2A40),
    error = Color(0xFFF87171),
)

private val LightScheme = lightColorScheme(
    primary = Color(0xFF8A5A00),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFDDA0),
    onPrimaryContainer = Color(0xFF2B1B00),
    secondary = Color(0xFF0369A1),
    tertiary = Color(0xFF15803D),
    background = Color(0xFFF7F8FC),
    surface = Color(0xFFF7F8FC),
    surfaceContainerLow = Color(0xFFF0F3F9),
    surfaceContainer = Color(0xFFFFFFFF),
    surfaceContainerHigh = Color(0xFFEAEFF7),
    surfaceContainerHighest = Color(0xFFE1E7F2),
    outlineVariant = Color(0xFFDCE2EE),
)

private val AppTypography = Typography().let { base ->
    base.copy(
        displaySmall = base.displaySmall.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.5).sp),
        headlineMedium = base.headlineMedium.copy(fontWeight = FontWeight.SemiBold),
        titleLarge = base.titleLarge.copy(fontWeight = FontWeight.SemiBold),
        titleMedium = base.titleMedium.copy(fontWeight = FontWeight.SemiBold),
        labelSmall = base.labelSmall.copy(letterSpacing = 0.6.sp),
    )
}

val NumberStyle = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum")

private val AppShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(26.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

val LocalEnergyColors = staticCompositionLocalOf { DarkEnergy }

object EnerVueTheme {
    val energy: EnergyColors
        @Composable get() = LocalEnergyColors.current
}

@Composable
fun EnerVueTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val scheme: ColorScheme = if (darkTheme) DarkScheme else LightScheme
    androidx.compose.runtime.CompositionLocalProvider(LocalEnergyColors provides if (darkTheme) DarkEnergy else LightEnergy) {
        MaterialTheme(colorScheme = scheme, typography = AppTypography, shapes = AppShapes, content = content)
    }
}
