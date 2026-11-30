package com.moonlight.android.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// Moonlight color palette — dark-first, same identity as the TV app
private val MoonlightDark = Color(0xFF0F0B1D)
private val MoonlightCard = Color(0xFF1B1533)
private val MoonlightAccent = Color(0xFF8B6CFF)
private val MoonlightAccent2 = Color(0xFF4F8CFF)
private val MoonlightText = Color(0xFFECE8FF)
private val MoonlightDim = Color(0xFFA49CC8)

private val DarkColorScheme = darkColorScheme(
    primary = MoonlightAccent,
    secondary = MoonlightAccent2,
    background = MoonlightDark,
    surface = MoonlightCard,
    onPrimary = MoonlightText,
    onSecondary = MoonlightText,
    onBackground = MoonlightText,
    onSurface = MoonlightText,
    outline = Color(0xFF2E2552),
    onSurfaceVariant = MoonlightDim,
)

private val LightColorScheme = lightColorScheme(
    primary = Color(0xFF5B3FCC),
    secondary = Color(0xFF2060CC),
    background = Color(0xFFF5F3FF),
    surface = Color(0xFFFFFFFF),
    onPrimary = Color.White,
    onSecondary = Color.White,
    onBackground = Color(0xFF1A1030),
    onSurface = Color(0xFF1A1030),
)

@Composable
fun MoonlightTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography(),
        content = content
    )
}
