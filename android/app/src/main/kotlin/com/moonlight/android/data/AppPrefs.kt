package com.moonlight.android.data

import com.moonlight.android.ui.components.isTv
import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** Material da barra de baixo e do mini-player. */
enum class BarGlass(val label: String, val hint: String, val minSdk: Int) {
    SOLID("Normal", "Lisa, a mais leve", 26),
    BLUR("Desfocada", "O fundo aparece borrado", 31),
    LIQUID("Líquida", "Entorta o fundo na borda, como uma lente", 33)
}

enum class ThemeMode(val label: String) { LIGHT("Claro"), DARK("Escuro"), SYSTEM("Do sistema") }

/** Preferências gerais: tema, transição automática, vidro e visual do player. */
class AppPrefs(private val context: Context) {
    private val kTheme = stringPreferencesKey("theme_mode")
    private val kMix = booleanPreferencesKey("auto_mix")
    private val kGlass = booleanPreferencesKey("glass_blur")
    private val kBarGlass = stringPreferencesKey("bar_glass")
    private val kGlassSlow = booleanPreferencesKey("glass_too_slow")
    private val kIntro = booleanPreferencesKey("intro")
    private val kStyle = stringPreferencesKey("player_style")
    private val kCover = stringPreferencesKey("player_cover")
    private val kBar = stringPreferencesKey("player_bar")
    private val kClip = booleanPreferencesKey("player_clip")
    private val kBack = stringPreferencesKey("player_back")

    // Na sala, à noite, creme na tela inteira cansa.
    private val tv = context.isTv()

    val theme: Flow<ThemeMode> = context.moonlightSettingsDataStore.data.map { p ->
        ThemeMode.entries.firstOrNull { it.name == p[kTheme] } ?: if (tv) ThemeMode.DARK else ThemeMode.LIGHT
    }
    val autoMix: Flow<Boolean> = context.moonlightSettingsDataStore.data.map { it[kMix] ?: true }
    /** Sem escolha feita: desfocada, ou lisa se o aparelho não deu conta. */
    val glass: Flow<BarGlass> = context.moonlightSettingsDataStore.data.map { p ->
        BarGlass.entries.firstOrNull { it.name == p[kBarGlass] }
            ?: if (p[kGlass] ?: !(p[kGlassSlow] ?: false)) BarGlass.BLUR else BarGlass.SOLID
    }
    /** Clipe mudo no fundo do player. */
    val clip: Flow<Boolean> = context.moonlightSettingsDataStore.data.map { it[kClip] ?: true }
    val intro: Flow<Boolean> = context.moonlightSettingsDataStore.data.map { it[kIntro] ?: true }
    val look: Flow<PlayerLook> = context.moonlightSettingsDataStore.data.map { p ->
        val style = PlayerStyle.entries.firstOrNull { it.name == p[kStyle] } ?: PlayerStyle.RETRO
        PlayerLook(
            style,
            CoverShape.entries.firstOrNull { it.name == p[kCover] } ?: style.cover,
            BarShape.entries.firstOrNull { it.name == p[kBar] } ?: style.bar,
            BackdropKind.entries.firstOrNull { it.name == p[kBack] } ?: style.backdrop
        )
    }

    suspend fun setTheme(m: ThemeMode) { context.moonlightSettingsDataStore.edit { it[kTheme] = m.name } }
    suspend fun setAutoMix(on: Boolean) { context.moonlightSettingsDataStore.edit { it[kMix] = on } }
    suspend fun setClip(on: Boolean) { context.moonlightSettingsDataStore.edit { it[kClip] = on } }
    suspend fun setIntro(on: Boolean) { context.moonlightSettingsDataStore.edit { it[kIntro] = on } }
    /** O aparelho não deu conta do vidro. Uma escolha feita à mão continua valendo mais. */
    suspend fun glassTooSlow() { context.moonlightSettingsDataStore.edit { it[kGlassSlow] = true } }
    suspend fun setGlass(g: BarGlass) { context.moonlightSettingsDataStore.edit { it[kBarGlass] = g.name } }
    /** Trocar de estilo volta capa, barra e fundo para o padrão dele. */
    suspend fun setLook(l: PlayerLook) {
        context.moonlightSettingsDataStore.edit {
            it[kStyle] = l.style.name; it[kCover] = l.cover.name; it[kBar] = l.bar.name; it[kBack] = l.backdrop.name
        }
    }
}

enum class CoverShape(val label: String) { SQUARE("Reta"), ROUND("Arredondada"), CIRCLE("Redonda"), DISC("Disco girando") }
enum class BarShape(val label: String) { THIN("Fina"), THICK("Grossa"), WAVE("Onda") }
enum class BackdropKind(val label: String) { BLUR("Capa desfocada"), COLOR("Cor da capa"), PLAIN("Cor do app") }

enum class PlayerStyle(val label: String, val hint: String, val cover: CoverShape, val bar: BarShape, val backdrop: BackdropKind) {
    RETRO("Moonlight", "O visual do app", CoverShape.ROUND, BarShape.THIN, BackdropKind.BLUR),
    GLASS("Vidro", "Na linha do Apple Music", CoverShape.ROUND, BarShape.THICK, BackdropKind.BLUR),
    TONAL("Tonal", "Na linha do Google", CoverShape.ROUND, BarShape.WAVE, BackdropKind.COLOR),
    VINYL("Vinil", "Disco girando", CoverShape.DISC, BarShape.THIN, BackdropKind.COLOR),
    POSTER("Pôster", "Capa na tela toda", CoverShape.SQUARE, BarShape.THIN, BackdropKind.BLUR),
    LYRICS("Letra", "A letra em destaque", CoverShape.ROUND, BarShape.THIN, BackdropKind.BLUR)
}

data class PlayerLook(val style: PlayerStyle, val cover: CoverShape, val bar: BarShape, val backdrop: BackdropKind) {
    companion object { fun of(s: PlayerStyle) = PlayerLook(s, s.cover, s.bar, s.backdrop) }
}
