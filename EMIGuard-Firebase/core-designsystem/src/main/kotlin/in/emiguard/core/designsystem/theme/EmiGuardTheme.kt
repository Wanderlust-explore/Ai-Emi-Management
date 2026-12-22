package `in`.emiguard.core.designsystem.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import `in`.emiguard.core.model.ThemeMode

val LocalEmiGuardIsDark = staticCompositionLocalOf { false }

// EMIGuard Brand Palette — Premium Warm Orange & Neutral Charcoal
object EmiGuardColors {
    val OrangePrimary = Color(0xFFE65100)
    val OrangeBright = Color(0xFFFF7A1A)
    val OrangeSoft = Color(0xFFFFE5D0)
    val OrangeContainerDark = Color(0xFF4A2005)
    val OrangeOnContainerLight = Color(0xFF4A1800)

    val Charcoal950 = Color(0xFF0F1216)
    val Charcoal900 = Color(0xFF171B21)
    val Charcoal800 = Color(0xFF21262E)
    val Charcoal700 = Color(0xFF2E3540)
    val Charcoal600 = Color(0xFF434C5B)

    val Slate600 = Color(0xFF475569)
    val Slate500 = Color(0xFF64748B)
    val Slate400 = Color(0xFF94A3B8)
    val Slate300 = Color(0xFFCBD5E1)
    val Slate200 = Color(0xFFE2E8F0)
    val Slate100 = Color(0xFFF1F5F9)
    val SurfaceWarmLight = Color(0xFFF7F6F3)
    val SurfaceSubtleLight = Color(0xFFFCFBF9)

    // Semantic Status Colors — Light mode
    val StatusSuccess = Color(0xFF15803D)
    val StatusSuccessContainer = Color(0xFFDCFCE7)
    val StatusWarning = Color(0xFFB45309)
    val StatusWarningContainer = Color(0xFFFEF3C7)
    val StatusDanger = Color(0xFFB91C1C)
    val StatusDangerContainer = Color(0xFFFEE2E2)
    val StatusInfo = Color(0xFF0369A1)
    val StatusInfoContainer = Color(0xFFE0F2FE)

    // Semantic Status Colors — Dark mode (high-contrast, non-glaring)
    val StatusSuccessDark = Color(0xFF4ADE80)
    val StatusSuccessContainerDark = Color(0xFF0F2F1B)
    val StatusWarningDark = Color(0xFFFBBF24)
    val StatusWarningContainerDark = Color(0xFF332306)
    val StatusDangerDark = Color(0xFFF87171)
    val StatusDangerContainerDark = Color(0xFF3A1214)
    val StatusInfoDark = Color(0xFF38BDF8)
    val StatusInfoContainerDark = Color(0xFF0C273A)

    fun successPair(isDark: Boolean): Pair<Color, Color> =
        if (isDark) StatusSuccessContainerDark to StatusSuccessDark
        else StatusSuccessContainer to StatusSuccess

    fun warningPair(isDark: Boolean): Pair<Color, Color> =
        if (isDark) StatusWarningContainerDark to StatusWarningDark
        else StatusWarningContainer to StatusWarning

    fun dangerPair(isDark: Boolean): Pair<Color, Color> =
        if (isDark) StatusDangerContainerDark to StatusDangerDark
        else StatusDangerContainer to StatusDanger

    fun infoPair(isDark: Boolean): Pair<Color, Color> =
        if (isDark) StatusInfoContainerDark to StatusInfoDark
        else StatusInfoContainer to StatusInfo
}

private val LightColors = lightColorScheme(
    primary = EmiGuardColors.OrangePrimary,
    onPrimary = Color.White,
    primaryContainer = EmiGuardColors.OrangeSoft,
    onPrimaryContainer = EmiGuardColors.OrangeOnContainerLight,
    secondary = EmiGuardColors.Charcoal800,
    onSecondary = Color.White,
    secondaryContainer = EmiGuardColors.Slate200,
    onSecondaryContainer = EmiGuardColors.Charcoal950,
    background = EmiGuardColors.SurfaceWarmLight,
    onBackground = EmiGuardColors.Charcoal950,
    surface = Color.White,
    onSurface = EmiGuardColors.Charcoal950,
    surfaceVariant = EmiGuardColors.Slate100,
    onSurfaceVariant = EmiGuardColors.Slate500,
    outline = EmiGuardColors.Slate300,
    outlineVariant = EmiGuardColors.Slate200,
    error = EmiGuardColors.StatusDanger,
    errorContainer = EmiGuardColors.StatusDangerContainer,
    onError = Color.White,
    onErrorContainer = Color(0xFF7F1D1D)
)

private val DarkColors = darkColorScheme(
    primary = EmiGuardColors.OrangeBright,
    onPrimary = Color(0xFF2B0E00),
    primaryContainer = EmiGuardColors.OrangeContainerDark,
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
    onSurfaceVariant = EmiGuardColors.Slate400,
    outline = EmiGuardColors.Charcoal600,
    outlineVariant = EmiGuardColors.Charcoal700,
    error = EmiGuardColors.StatusDangerDark,
    errorContainer = EmiGuardColors.StatusDangerContainerDark,
    onError = Color(0xFF450A0A),
    onErrorContainer = Color(0xFFFECACA)
)

val EmiGuardTypography = Typography(
    displaySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 26.sp,
        lineHeight = 32.sp,
        letterSpacing = (-0.4).sp,
        fontFeatureSettings = "tnum"
    ),
    headlineMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 26.sp,
        letterSpacing = (-0.2).sp,
        fontFeatureSettings = "tnum"
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 18.sp,
        lineHeight = 24.sp,
        fontFeatureSettings = "tnum"
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        lineHeight = 21.sp,
        fontFeatureSettings = "tnum"
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 17.sp
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 13.sp,
        lineHeight = 18.sp,
        fontFeatureSettings = "tnum"
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        letterSpacing = 0.2.sp,
        fontFeatureSettings = "tnum"
    )
)

val EmiGuardShapes = Shapes(
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(10.dp),
    large = RoundedCornerShape(14.dp),
    extraLarge = RoundedCornerShape(20.dp)
)

object EmiGuardSpacing {
    val Xxs = 2.dp
    val Xs = 4.dp
    val Sm = 8.dp
    val Md = 12.dp
    val Lg = 16.dp
    val Xl = 24.dp
}

object EmiGuardRadius {
    val Sm = 6.dp
    val Md = 10.dp
    val Lg = 14.dp
    val Xl = 20.dp
}

object EmiGuardElevation {
    val None = 0.dp
    val Card = 1.dp
    val Raised = 3.dp
}

object EmiGuardSizes {
    val MinTouchTarget = 48.dp
    val InputHeight = 52.dp
    val IconSm = 16.dp
    val IconMd = 20.dp
    val IconLg = 24.dp
}

object EmiGuardMotion {
    const val FastMs = 150
    const val StandardMs = 240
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

    CompositionLocalProvider(LocalEmiGuardIsDark provides useDark) {
        MaterialTheme(
            colorScheme = if (useDark) DarkColors else LightColors,
            typography = EmiGuardTypography,
            shapes = EmiGuardShapes,
            content = content
        )
    }
}
