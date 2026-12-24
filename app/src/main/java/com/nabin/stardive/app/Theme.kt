package com.nabin.stardive.app

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** Liquid Glass palette: aurora gradient behind translucent glass cards. */
object Glass {
    val accentBlue = Color(0xFF0A84FF)
    val accentCyan = Color(0xFF32D6E8)
    val accentViolet = Color(0xFF7C5CFF)
    val dangerRed = Color(0xFFFF3B30)

    fun backgroundGradient(dark: Boolean): List<Color> = if (dark) {
        listOf(Color(0xFF070B1E), Color(0xFF101736), Color(0xFF06222B))
    } else {
        listOf(Color(0xFFEAF2FF), Color(0xFFF3EFFF), Color(0xFFE4FBF4))
    }

    fun card(dark: Boolean): Color =
        if (dark) Color.White.copy(alpha = 0.08f) else Color.White.copy(alpha = 0.55f)

    fun cardBorder(dark: Boolean): Color =
        if (dark) Color.White.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.8f)

    fun bubble(dark: Boolean): Color =
        if (dark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.05f)
}

@Composable
fun StardiveTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val scheme = if (dark) {
        darkColorScheme(
            primary = Glass.accentBlue,
            secondary = Glass.accentCyan,
            tertiary = Glass.accentViolet,
            background = Color(0xFF070B1E),
            surface = Color(0xFF121A38),
            onBackground = Color.White,
            onSurface = Color.White
        )
    } else {
        lightColorScheme(
            primary = Glass.accentBlue,
            secondary = Color(0xFF0E9BB5),
            tertiary = Glass.accentViolet,
            background = Color(0xFFEAF2FF),
            surface = Color.White,
            onBackground = Color(0xFF10142B),
            onSurface = Color(0xFF10142B)
        )
    }
    MaterialTheme(colorScheme = scheme, content = content)
}
