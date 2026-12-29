package id.mototrack.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object MotoColors {
    val Background = Color(0xFF0B1120)
    val Surface = Color(0xFF131C31)
    val SurfaceElevated = Color(0xFF1B2742)
    val SurfaceBorder = Color(0xFF283552)
    val PrimaryOrange = Color(0xFFF97316)
    val PrimaryOrangeDark = Color(0xFFEA580C)
    val Emerald = Color(0xFF10B981)
    val Cyan = Color(0xFF06B6D4)
    val Amber = Color(0xFFF59E0B)
    val Red = Color(0xFFEF4444)
    val Blue = Color(0xFF3B82F6)
    val Violet = Color(0xFF8B5CF6)
    val TextPrimary = Color(0xFFF8FAFC)
    val TextSecondary = Color(0xFF94A3B8)
    val TextMuted = Color(0xFF64748B)
}

private val DarkColorScheme = darkColorScheme(
    primary = MotoColors.PrimaryOrange,
    onPrimary = Color.White,
    secondary = MotoColors.Emerald,
    onSecondary = Color(0xFF042F2E),
    tertiary = MotoColors.Cyan,
    background = MotoColors.Background,
    onBackground = MotoColors.TextPrimary,
    surface = MotoColors.Surface,
    onSurface = MotoColors.TextPrimary,
    surfaceVariant = MotoColors.SurfaceElevated,
    onSurfaceVariant = MotoColors.TextSecondary,
    error = MotoColors.Red,
    onError = Color.White,
    outline = MotoColors.SurfaceBorder
)

private val MotoTypography = Typography(
    displayLarge = TextStyle(fontSize = 48.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-1).sp, fontFeatureSettings = "tnum"),
    headlineMedium = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.2).sp),
    titleLarge = TextStyle(fontSize = 18.sp, fontWeight = FontWeight.Bold),
    titleMedium = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Normal),
    bodyMedium = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Normal),
    labelLarge = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
    labelMedium = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Medium)
)

@Composable
fun MotoTrackTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = DarkColorScheme,
        typography = MotoTypography,
        content = content
    )
}
