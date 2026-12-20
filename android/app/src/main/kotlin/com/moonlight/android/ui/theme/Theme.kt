package com.moonlight.android.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import com.moonlight.android.R

// Outfit — a mesma fonte do Desktop/PS4 (assets/fonts/Outfit-*.ttf), copiada
// para res/font/ para bater com a identidade visual do app de TV.
private val OutfitFamily = FontFamily(
    Font(R.font.outfit_regular, FontWeight.Normal),
    Font(R.font.outfit_bold, FontWeight.Bold)
)

private val MoonlightTypography = Typography().let { base ->
    Typography(
        displayLarge = base.displayLarge.copy(fontFamily = OutfitFamily),
        displayMedium = base.displayMedium.copy(fontFamily = OutfitFamily),
        displaySmall = base.displaySmall.copy(fontFamily = OutfitFamily),
        headlineLarge = base.headlineLarge.copy(fontFamily = OutfitFamily),
        headlineMedium = base.headlineMedium.copy(fontFamily = OutfitFamily),
        headlineSmall = base.headlineSmall.copy(fontFamily = OutfitFamily),
        titleLarge = base.titleLarge.copy(fontFamily = OutfitFamily),
        titleMedium = base.titleMedium.copy(fontFamily = OutfitFamily),
        titleSmall = base.titleSmall.copy(fontFamily = OutfitFamily),
        bodyLarge = base.bodyLarge.copy(fontFamily = OutfitFamily),
        bodyMedium = base.bodyMedium.copy(fontFamily = OutfitFamily),
        bodySmall = base.bodySmall.copy(fontFamily = OutfitFamily),
        labelLarge = base.labelLarge.copy(fontFamily = OutfitFamily),
        labelMedium = base.labelMedium.copy(fontFamily = OutfitFamily),
        labelSmall = base.labelSmall.copy(fontFamily = OutfitFamily)
    )
}

// Paleta espacial — EXATAMENTE os mesmos hex de src/ui/theme.hpp (Desktop/PS4,
// "Frente C+F: paleta espacial + assinatura sonora original"). Antes deste
// ajuste o Android usava uma paleta aproximada mais antiga, sem o vermelho de
// destaque (Rocket Red) — por isso parecia "não ter mudado" comparado ao PS4.
// internal (não mais private): a nova direção visual de UI (chips/cards
// coloridos em Screens.kt) referencia esses tokens diretamente em vez de
// duplicar valores hex soltos no meio da tela.
internal val MoonlightSpaceBlack = Color(0xFF0A0A14)   // theme::dark::Bg
internal val MoonlightDeepPurple = Color(0xFF1A0A2E)   // theme::dark::BgCard
internal val MoonlightMidPurple  = Color(0xFF231038)   // theme::dark::BgSurface
internal val MoonlightLilac     = Color(0xFF9B6DFF)    // theme::dark::Highlight / BorderFoc
internal val MoonlightRocketRed = Color(0xFFE8213A)    // theme::dark::Accent
internal val MoonlightLunarWhite = Color(0xFFF0EEF8)   // theme::dark::Text
internal val MoonlightStardust  = Color(0xFFB4AAD2)    // theme::dark::TextSub

private val DarkColorScheme = darkColorScheme(
    primary = MoonlightRocketRed,
    secondary = MoonlightLilac,
    background = MoonlightSpaceBlack,
    surface = MoonlightDeepPurple,
    surfaceVariant = MoonlightMidPurple,
    onPrimary = MoonlightLunarWhite,
    onSecondary = MoonlightSpaceBlack,
    onBackground = MoonlightLunarWhite,
    onSurface = MoonlightLunarWhite,
    outline = MoonlightLilac.copy(alpha = 0.3f),
    onSurfaceVariant = MoonlightStardust,
)

// Tema claro: mesmos tokens de src/ui/theme.hpp (namespace light).
private val LightColorScheme = lightColorScheme(
    primary = Color(0xFFE8213A),
    secondary = Color(0xFF9B6DFF),
    background = Color(0xFFF5F3FF),
    surface = Color(0xFFFFFFFF),
    onPrimary = Color.White,
    onSecondary = Color.White,
    onBackground = Color(0xFF0F0C1E),
    onSurface = Color(0xFF0F0C1E),
)

@Composable
fun MoonlightTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    MaterialTheme(
        colorScheme = colorScheme,
        typography = MoonlightTypography,
        content = content
    )
}
