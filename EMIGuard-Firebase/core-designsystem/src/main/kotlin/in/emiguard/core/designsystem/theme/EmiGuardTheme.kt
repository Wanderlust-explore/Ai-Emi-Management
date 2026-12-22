package `in`.emiguard.core.designsystem.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import `in`.emiguard.core.model.ThemeMode

// EMIGuard Brand Palette — Premium Orange & Charcoal
object EmiGuardColors {
    val OrangePrimary = Color(0xFFE65100)
    val OrangeBright = Color(0xFFFF6D00)
    val OrangeSoft = Color(0xFFFFE0B2)
    val Charcoal950 = Color(0xFF101317)
    val Charcoal900 = Color(0xFF171B21)
    val Charcoal800 = Color(0xFF22272F)
    val Charcoal700 = Color(0xFF323944)
    val Slate500 = Color(0xFF64748B)
    val Slate300 = Color(0xFFCBD5E1)
    val Slate100 = Color(0xFFF1F5F9)
    val SurfaceWarmLight = Color(0xFFF8F7F5)

    // Semantic Status Colors
    val StatusSuccess = Color(0xFF15803D)
    val StatusSuccessContainer = Color(0xFFDCFCE7)
    val StatusWarning = Color(0xFFB45309)
    val StatusWarningContainer = Color(0xFFFEF3C7)
    val StatusDanger = Color(0xFFB91C1C)
    val StatusDangerContainer = Color(0xFFFEE2E2)
    val StatusInfo = Color(0xFF0369A1)
    val StatusInfoContainer = Color(0xFFE0F2FE)
}

private val LightColors = lightColorScheme(
    primary = EmiGuardColors.OrangePrimary,
    onPrimary = Color.White,
    primaryContainer = EmiGuardColors.OrangeSoft,
    onPrimaryContainer = Color(0xFF4A1800),
    secondary = EmiGuardColors.Charcoal800,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE5E7EB),
    onSecondaryContainer = EmiGuardColors.Charcoal950,
    background = EmiGuardColors.SurfaceWarmLight,
    onBackground = EmiGuardColors.Charcoal950,
    surface = Color.White,
    onSurface = EmiGuardColors.Charcoal950,
    surfaceVariant = EmiGuardColors.Slate100,
    onSurfaceVariant = EmiGuardColors.Slate500,
    outline = EmiGuardColors.Slate300,
    error = EmiGuardColors.StatusDanger,
    errorContainer = EmiGuardColors.StatusDangerContainer,
    onError = Color.White,
    onErrorContainer = Color(0xFF7F1D1D)
)

private val DarkColors = darkColorScheme(
    primary = EmiGuardColors.OrangeBright,
    onPrimary = Color(0xFF2B0E00),
    primaryContainer = Color(0xFF5A2100),
    onPrimaryContainer = EmiGuardColors.OrangeSoft,
    secondary = Color(0xFFD1D5DB),
    onSecondary = EmiGuardColors.Charcoal950,
    secondaryContainer = EmiGuardColors.Charcoal700,
    onSecondaryContainer = Color.White,
    background = EmiGuardColors.Charcoal950,
    onBackground = Color(0xFFF3F4F6),
    surface = EmiGuardColors.Charcoal900,
    onSurface = Color(0xFFF3F4F6),
    surfaceVariant = EmiGuardColors.Charcoal800,
    onSurfaceVariant = Color(0xFF9CA3AF),
    outline = Color(0xFF3F4754),
    error = Color(0xFFF87171),
    errorContainer = Color(0xFF450A0A),
    onError = Color(0xFF450A0A),
    onErrorContainer = Color(0xFFFECACA)
)

val EmiGuardTypography = Typography(
    displaySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 28.sp,
        lineHeight = 34.sp,
        letterSpacing = (-0.5).sp,
        fontFeatureSettings = "tnum"
    ),
    headlineMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 22.sp,
        lineHeight = 28.sp,
        fontFeatureSettings = "tnum"
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 13.sp,
        lineHeight = 18.sp
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        letterSpacing = 0.2.sp
    )
)

val EmiGuardShapes = Shapes(
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(24.dp)
)

object EmiGuardSpacing {
    val Xs = 4.dp
    val Sm = 8.dp
    val Md = 12.dp
    val Lg = 16.dp
    val Xl = 24.dp
}

@Composable
fun EmiGuardTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    content: @Composable () -> Unit
) {
    val useDark = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }

    MaterialTheme(
        colorScheme = if (useDark) DarkColors else LightColors,
        typography = EmiGuardTypography,
        shapes = EmiGuardShapes,
        content = content
    )
}
