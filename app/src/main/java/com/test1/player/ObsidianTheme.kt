package com.test1.player

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp

/**
 * Obsidian's default dark look: neutral flat greys, a purple accent, small corner radii and
 * spacing in multiples of 4. Values follow the public Obsidian theme docs (base palette, semantic
 * surface / text colours, 4px spacing grid); they are close approximations, not pixel copies.
 */
internal object ObsColor {
    val bgPrimary = Color(0xFF1E1E1E)
    val bgSecondary = Color(0xFF262626)
    val bgModifierHover = Color(0xFF2F2F2F)
    val bgModifierActive = Color(0xFF363636)
    val border = Color(0xFF363636)
    val textNormal = Color(0xFFDADADA)
    val textMuted = Color(0xFFB3B3B3)
    val textFaint = Color(0xFF666666)
    val accent = Color(0xFF7F6DF2)
    val error = Color(0xFFFB464C)
}

internal val ObsShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(6.dp),
    medium = RoundedCornerShape(8.dp),
    large = RoundedCornerShape(8.dp),
    extraLarge = RoundedCornerShape(12.dp),
)

internal val ObsButtonShape = RoundedCornerShape(6.dp)
internal val ObsCardShape = RoundedCornerShape(8.dp)

internal fun obsidianScheme(accent: Color): ColorScheme {
    val onAccent = if (accent.luminance() > 0.5f) Color.Black else Color.White
    return darkColorScheme(
        primary = accent,
        onPrimary = onAccent,
        primaryContainer = lerp(ObsColor.bgModifierActive, accent, 0.30f),
        onPrimaryContainer = Color.White,
        secondaryContainer = lerp(ObsColor.bgModifierActive, accent, 0.18f),
        onSecondaryContainer = Color.White,
        background = ObsColor.bgPrimary,
        onBackground = ObsColor.textNormal,
        surface = ObsColor.bgPrimary,
        onSurface = ObsColor.textNormal,
        surfaceVariant = ObsColor.bgSecondary,
        onSurfaceVariant = ObsColor.textMuted,
        surfaceContainerLow = ObsColor.bgPrimary,
        surfaceContainer = ObsColor.bgSecondary,
        surfaceContainerHigh = ObsColor.bgSecondary,
        surfaceContainerHighest = ObsColor.bgModifierActive,
        outline = ObsColor.textFaint,
        outlineVariant = ObsColor.border,
        error = ObsColor.error,
    )
}
