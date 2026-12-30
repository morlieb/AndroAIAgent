package de.androaiagent.app.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 2026 Material 3 Expressive "Obsidian Aurora" Design Tokens
 * High-contrast AMOLED dark palette tuned for modern flagship OLED displays.
 */
object AmoledColors {
    val Background = Color(0xFF03060C)
    val Surface = Color(0xFF0A111F)
    val SurfaceElevated = Color(0xFF111B30)
    val SurfaceBright = Color(0xFF1A2844)
    val Border = Color(0xFF1E3050)
    val BorderGlow = Color(0xFF2B4C7E)

    val Cyan = Color(0xFF38BDF8)
    val CyanDark = Color(0xFF0284C7)
    val Indigo = Color(0xFF818CF8)
    val Violet = Color(0xFFA78BFA)
    val Emerald = Color(0xFF34D399)
    val Amber = Color(0xFFFBBF24)
    val Crimson = Color(0xFFFB7185)

    val TextPrimary = Color(0xFFF8FAFC)
    val TextSecondary = Color(0xFFCBD5E1)
    val TextMuted = Color(0xFF8A9CB8)

    val AuroraBrush: Brush
        get() = Brush.linearGradient(
            listOf(Color(0xFF0F2948), Color(0xFF141B38), Color(0xFF0B1424))
        )

    val AccentGradient: Brush
        get() = Brush.linearGradient(
            listOf(Cyan, Indigo)
        )

    val UserBubbleGradient: Brush
        get() = Brush.linearGradient(
            listOf(Color(0xFF0E4168), Color(0xFF1C2D63))
        )
}

private val AndroAIAgentDarkScheme = darkColorScheme(
    primary = AmoledColors.Cyan,
    onPrimary = Color(0xFF031525),
    primaryContainer = Color(0xFF0C3554),
    onPrimaryContainer = Color(0xFFE0F2FE),
    secondary = AmoledColors.Indigo,
    onSecondary = Color(0xFF0B0E26),
    secondaryContainer = Color(0xFF1E2248),
    onSecondaryContainer = Color(0xFFE0E7FF),
    tertiary = AmoledColors.Emerald,
    onTertiary = Color(0xFF042217),
    background = AmoledColors.Background,
    onBackground = AmoledColors.TextPrimary,
    surface = AmoledColors.Surface,
    onSurface = AmoledColors.TextPrimary,
    surfaceVariant = AmoledColors.SurfaceElevated,
    onSurfaceVariant = AmoledColors.TextMuted,
    surfaceContainerLowest = AmoledColors.Background,
    surfaceContainerLow = AmoledColors.Surface,
    surfaceContainer = AmoledColors.SurfaceElevated,
    surfaceContainerHigh = AmoledColors.SurfaceBright,
    inverseSurface = Color(0xFF16243E),
    inverseOnSurface = AmoledColors.TextPrimary,
    inversePrimary = AmoledColors.Cyan,
    error = AmoledColors.Crimson,
    outline = AmoledColors.Border,
    outlineVariant = Color(0xFF15223B)
)

private val AppTypography = Typography(
    headlineSmall = TextStyle(fontSize = 23.sp, lineHeight = 29.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.4).sp, color = AmoledColors.TextPrimary),
    titleLarge = TextStyle(fontSize = 19.sp, lineHeight = 25.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.25).sp, color = AmoledColors.TextPrimary),
    titleMedium = TextStyle(fontSize = 15.5.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.1).sp, color = AmoledColors.TextPrimary),
    bodyLarge = TextStyle(fontSize = 15.sp, lineHeight = 22.5.sp, color = AmoledColors.TextPrimary),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.5.sp, color = AmoledColors.TextPrimary),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 16.5.sp, color = AmoledColors.TextMuted),
    labelMedium = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.2.sp),
    labelSmall = TextStyle(fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.2.sp)
)

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun AndroAIAgentTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = AndroAIAgentDarkScheme,
        typography = AppTypography,
        shapes = AppShapes,
        content = content
    )
}
