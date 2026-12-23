package com.moonlight.android.ui.theme

import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import com.moonlight.android.R

// Títulos em Alfa Slab One (OFL), corpo em Outfit.
val SlabFamily = FontFamily(Font(R.font.alfa_slab_one, FontWeight.Normal))
private val OutfitFamily = FontFamily(
    Font(R.font.outfit_regular, FontWeight.Normal),
    Font(R.font.outfit_bold, FontWeight.Bold)
)

private val MoonlightTypography = Typography().let { b ->
    fun androidx.compose.ui.text.TextStyle.slab() = copy(fontFamily = SlabFamily, fontWeight = FontWeight.Normal)
    fun androidx.compose.ui.text.TextStyle.body() = copy(fontFamily = OutfitFamily)
    fun androidx.compose.ui.text.TextStyle.bold() = copy(fontFamily = OutfitFamily, fontWeight = FontWeight.Bold)
    Typography(
        displayLarge = b.displayLarge.slab(), displayMedium = b.displayMedium.slab(), displaySmall = b.displaySmall.slab(),
        headlineLarge = b.headlineLarge.slab(), headlineMedium = b.headlineMedium.slab(), headlineSmall = b.headlineSmall.slab(),
        titleLarge = b.titleLarge.slab(), titleMedium = b.titleMedium.bold(), titleSmall = b.titleSmall.bold(),
        bodyLarge = b.bodyLarge.body(), bodyMedium = b.bodyMedium.body(), bodySmall = b.bodySmall.body(),
        labelLarge = b.labelLarge.bold(), labelMedium = b.labelMedium.body(), labelSmall = b.labelSmall.body()
    )
}

private val Navy = Color(0xFF14284B)
private val Cream = Color(0xFFFDF0D5)
val Yellow = Color(0xFFF9C04E)
val Periwinkle = Color(0xFFB4C6F5)
val Pink = Color(0xFFF9AFC3)

/** Cores da linguagem visual: papel creme, contorno marinho e sombra dura. */
@Immutable
data class RetroColors(
    val paper: Color,      // fundo da tela
    val card: Color,       // fundo dos cards
    val ink: Color,        // contorno e texto
    val inkSoft: Color,    // texto secundário
    val shadow: Color,     // sombra dura
    val glass: Color,      // tinta por cima do blur
    val dark: Boolean
)

private val LightRetro = RetroColors(Cream, Color(0xFFFFFBF1), Navy, Color(0xFF52617F), Navy, Color(0xB3FFFBF1), false)
private val DarkRetro = RetroColors(Color(0xFF0F1D36), Color(0xFF1A2D51), Cream, Color(0xFFB6C2DC), Color(0xFF060D1B), Color(0xA6182A4C), true)

val LocalRetro = staticCompositionLocalOf { LightRetro }
/** Tinta sempre marinho, para usar por cima de amarelo, azul e rosa nos dois temas. */
val OnColor = Navy

@Composable
fun MoonlightTheme(darkTheme: Boolean, content: @Composable () -> Unit) {
    val r = if (darkTheme) DarkRetro else LightRetro
    val base = if (darkTheme) darkColorScheme() else lightColorScheme()
    val scheme = base.copy(
        primary = if (darkTheme) Yellow else Navy,
        onPrimary = if (darkTheme) Navy else Cream,
        primaryContainer = Yellow, onPrimaryContainer = Navy,
        secondary = Periwinkle, onSecondary = Navy,
        secondaryContainer = Periwinkle, onSecondaryContainer = Navy,
        tertiary = Pink, onTertiary = Navy,
        background = r.paper, onBackground = r.ink,
        surface = r.paper, onSurface = r.ink,
        surfaceVariant = r.card, onSurfaceVariant = r.inkSoft,
        surfaceTint = Color.Transparent,
        surfaceContainer = r.card, surfaceContainerLow = r.card, surfaceContainerHigh = r.card,
        surfaceContainerHighest = r.card, surfaceContainerLowest = r.paper,
        outline = r.ink.copy(alpha = 0.6f), outlineVariant = r.ink.copy(alpha = 0.18f)
    )
    CompositionLocalProvider(LocalRetro provides r) {
        MaterialTheme(colorScheme = scheme, typography = MoonlightTypography, content = content)
    }
}
