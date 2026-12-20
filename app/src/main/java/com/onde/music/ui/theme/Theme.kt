package com.onde.music.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

val Bg = Color(0xFF09090D)
val Surface1 = Color(0xFF14141B)
val Surface2 = Color(0xFF1E1E27)
val Surface3 = Color(0xFF282833)
val TextHi = Color(0xFFF4F4F7)
val TextLo = Color(0xFF9D9DAD)
val Positive = Color(0xFF34D399)
val Negative = Color(0xFFF87171)

data class AccentOption(val name: String, val color: Color)

val Accents = listOf(
    AccentOption("Violet", Color(0xFFA48BFF)),
    AccentOption("Menthe", Color(0xFF2EE59D)),
    AccentOption("Corail", Color(0xFFFF7A6B)),
    AccentOption("Océan", Color(0xFF4DA3FF)),
    AccentOption("Rose", Color(0xFFFF5FA2)),
    AccentOption("Soleil", Color(0xFFFFC145)),
    AccentOption("Lagon", Color(0xFF2FD3C7)),
)

private val base = Typography()

// Chiffres tabulaires : évite le « saut » des durées/stats qui défilent.
private const val TNUM = "tnum"

val OndeTypography = Typography(
    displayLarge = base.displayLarge.copy(fontWeight = FontWeight.Bold, letterSpacing = (-1.5).sp, fontFeatureSettings = TNUM),
    displayMedium = base.displayMedium.copy(fontWeight = FontWeight.Bold, letterSpacing = (-1.2).sp, fontFeatureSettings = TNUM),
    displaySmall = base.displaySmall.copy(fontWeight = FontWeight.Bold, letterSpacing = (-1).sp, fontFeatureSettings = TNUM),
    headlineLarge = base.headlineLarge.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.8).sp),
    headlineMedium = base.headlineMedium.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.6).sp),
    headlineSmall = base.headlineSmall.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.4).sp),
    titleLarge = base.titleLarge.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.2).sp, fontFeatureSettings = TNUM),
    titleMedium = base.titleMedium.copy(fontWeight = FontWeight.SemiBold, fontFeatureSettings = TNUM),
    titleSmall = base.titleSmall.copy(fontWeight = FontWeight.SemiBold),
    bodyLarge = base.bodyLarge,
    bodyMedium = base.bodyMedium,
    bodySmall = base.bodySmall,
    labelLarge = base.labelLarge.copy(fontWeight = FontWeight.SemiBold, fontFeatureSettings = TNUM),
    labelMedium = base.labelMedium.copy(fontWeight = FontWeight.SemiBold, fontFeatureSettings = TNUM),
    labelSmall = base.labelSmall.copy(fontWeight = FontWeight.SemiBold, fontFeatureSettings = TNUM),
)

@Composable
fun OndeTheme(accent: Color, content: @Composable () -> Unit) {
    val onAccent = if (accent.luminance() > 0.45f) Color(0xFF0A0A0F) else Color.White
    val scheme = darkColorScheme(
        primary = accent,
        onPrimary = onAccent,
        primaryContainer = accent.copy(alpha = 0.22f).compositeOver(Surface1),
        onPrimaryContainer = TextHi,
        secondary = accent,
        onSecondary = onAccent,
        secondaryContainer = Surface3,
        onSecondaryContainer = TextHi,
        tertiary = accent,
        background = Bg,
        onBackground = TextHi,
        surface = Bg,
        onSurface = TextHi,
        surfaceVariant = Surface2,
        onSurfaceVariant = TextLo,
        surfaceContainerLowest = Bg,
        surfaceContainerLow = Surface1,
        surfaceContainer = Surface1,
        surfaceContainerHigh = Surface2,
        surfaceContainerHighest = Surface3,
        outline = Color(0xFF3A3A48),
        outlineVariant = Color(0xFF2A2A35),
        inverseSurface = TextHi,
        inverseOnSurface = Bg,
        error = Negative,
    )
    MaterialTheme(
        colorScheme = scheme,
        typography = OndeTypography,
        shapes = Shapes(
            small = RoundedCornerShape(12.dp),
            medium = RoundedCornerShape(16.dp),
            large = RoundedCornerShape(24.dp),
            extraLarge = RoundedCornerShape(28.dp),
        ),
        content = content,
    )
}
