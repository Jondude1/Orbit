package com.jondude1.orbit.ui

import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.jondude1.orbit.data.Kind

object OrbitColors {
    // Deep navy night sky, lit by soft colored glows behind frosted glass.
    val bg = Color(0xFF0A0F1F)
    val bgTop = Color(0xFF121A33)
    val surface = Color(0xFF151C33)
    val surfaceHigh = Color(0xFF1D2542)
    val surfaceHighest = Color(0xFF273052)
    val amber = Color(0xFFFFB547)
    val periwinkle = Color(0xFF8C9BFF)
    val teal = Color(0xFF4FD1C5)
    val pink = Color(0xFFF59AC0)
    val text = Color(0xFFEEF0FA)
    val muted = Color(0xFFA3AAC8)
    val danger = Color(0xFFFF7A7A)
    val green = Color(0xFF7FD17A)
    val orange = Color(0xFFFF8F5A)
    val sky = Color(0xFF6EC1FF)
    val lemon = Color(0xFFE6D35C)

    // Frosted glass: a faint white fill with a thin light edge.
    val glassTop = Color.White.copy(alpha = 0.10f)
    val glassBottom = Color.White.copy(alpha = 0.04f)
    val glassEdge = Color.White.copy(alpha = 0.16f)
    val glassEdgeFaint = Color.White.copy(alpha = 0.05f)
    val glassSelected = Color.White.copy(alpha = 0.14f)

    // The glows behind everything.
    val glowOrange = Color(0xFFFF8A2B)
    val glowBlue = Color(0xFF3D7BFF)
    val glowGold = Color(0xFFFFC53D)
    val glowViolet = Color(0xFF7B61FF)

    fun kind(k: Kind): Color = when (k) {
        Kind.APP -> periwinkle
        Kind.PROJECT -> teal
        Kind.THOUGHT -> amber
        Kind.LEARN -> pink
        Kind.HOUSE -> green
        Kind.BUILD -> orange
        Kind.FIX -> lemon
        Kind.GEAR -> sky
    }

    /** The bright two-tone fill of a pinned card, light at the top and deeper at the bottom. */
    fun card(k: Kind): Pair<Color, Color> = when (k) {
        Kind.APP -> Color(0xFF9EA9FF) to Color(0xFF6672F0)
        Kind.PROJECT -> Color(0xFF6FE3D6) to Color(0xFF22A99B)
        Kind.THOUGHT -> Color(0xFFFFC35C) to Color(0xFFFF8A2B)
        Kind.LEARN -> Color(0xFFFFB3D2) to Color(0xFFE4669C)
        Kind.HOUSE -> Color(0xFF9BE58F) to Color(0xFF4DB55A)
        Kind.BUILD -> Color(0xFFFFB07A) to Color(0xFFFF6A3D)
        Kind.FIX -> Color(0xFFFFE680) to Color(0xFFFFC53D)
        Kind.GEAR -> Color(0xFF8FCBFF) to Color(0xFF3D7BFF)
    }

    /** Text on a pinned card: dark on the light colors, white on the deep blues. */
    fun onCard(k: Kind): Color = when (k) {
        Kind.GEAR, Kind.APP -> Color.White
        else -> Color(0xFF1B1530)
    }
}

private val scheme = darkColorScheme(
    primary = OrbitColors.amber,
    onPrimary = Color(0xFF2B1A00),
    primaryContainer = Color(0xFF4A3510),
    onPrimaryContainer = Color(0xFFFFDDB0),
    secondary = OrbitColors.periwinkle,
    onSecondary = Color(0xFF111A5A),
    secondaryContainer = Color(0xFF2C3570),
    onSecondaryContainer = Color(0xFFDDE1FF),
    tertiary = OrbitColors.teal,
    background = OrbitColors.bg,
    onBackground = OrbitColors.text,
    surface = OrbitColors.bg,
    onSurface = OrbitColors.text,
    surfaceVariant = OrbitColors.surfaceHigh,
    onSurfaceVariant = OrbitColors.muted,
    surfaceContainerLowest = OrbitColors.bg,
    surfaceContainerLow = OrbitColors.surface,
    surfaceContainer = OrbitColors.surface,
    surfaceContainerHigh = OrbitColors.surfaceHigh,
    surfaceContainerHighest = OrbitColors.surfaceHighest,
    outline = Color(0xFF4A5378),
    outlineVariant = Color(0x29FFFFFF),
    error = OrbitColors.danger,
)

private val base = Typography()
private val type = base.copy(
    headlineMedium = base.headlineMedium.copy(fontWeight = FontWeight.SemiBold),
    headlineSmall = base.headlineSmall.copy(fontWeight = FontWeight.SemiBold, lineHeight = 34.sp),
    titleLarge = base.titleLarge.copy(fontWeight = FontWeight.SemiBold),
    titleMedium = base.titleMedium.copy(fontWeight = FontWeight.SemiBold),
    bodyLarge = base.bodyLarge.copy(fontSize = 17.sp, lineHeight = 26.sp),
    labelSmall = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.6.sp),
)

@Composable
fun OrbitTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = scheme, typography = type) {
        // Glass panels have no Surface under them, so light text is the default everywhere.
        CompositionLocalProvider(LocalContentColor provides OrbitColors.text, content = content)
    }
}
