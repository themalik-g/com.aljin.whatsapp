package com.aljin.whatsapp.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

object WaColors {
    val Bg = Color(0xFF0B141A)
    val Surface = Color(0xFF1F2C34)
    val SurfaceVariant = Color(0xFF233138)
    val Emerald = Color(0xFF21C063)
    val EmeraldDark = Color(0xFF103629)
    val BubbleOut = Color(0xFF005C4B)
    val BubbleIn = Color(0xFF202C33)
    val TextPrimary = Color(0xFFE9EDEF)
    val TextSecondary = Color(0xFF8696A0)
    val ReadTick = Color(0xFF53BDEB)
    val GhostBadge = Color(0xFFFFB74D)
    val PeekBadge = Color(0xFFCE93D8)
    val Danger = Color(0xFFEF5350)
    val Divider = Color(0xFF222E35)
}

private val WaDarkScheme = darkColorScheme(
    primary = WaColors.Emerald,
    onPrimary = Color(0xFF002117),
    secondary = WaColors.EmeraldDark,
    background = WaColors.Bg,
    onBackground = WaColors.TextPrimary,
    surface = WaColors.Surface,
    onSurface = WaColors.TextPrimary,
    surfaceVariant = WaColors.SurfaceVariant,
    onSurfaceVariant = WaColors.TextSecondary,
    error = WaColors.Danger
)

@Composable
fun AlJinTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = WaDarkScheme,
        content = content
    )
}
