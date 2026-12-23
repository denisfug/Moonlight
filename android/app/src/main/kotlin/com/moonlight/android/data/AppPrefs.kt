package com.moonlight.android.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

enum class ThemeMode(val label: String) { LIGHT("Claro"), DARK("Escuro"), SYSTEM("Do sistema") }

/** Preferências gerais: tema e duração do fade entre músicas. */
class AppPrefs(private val context: Context) {
    private val kTheme = stringPreferencesKey("theme_mode")
    private val kFade = intPreferencesKey("crossfade_seconds")

    val theme: Flow<ThemeMode> = context.moonlightSettingsDataStore.data.map { p ->
        ThemeMode.entries.firstOrNull { it.name == p[kTheme] } ?: ThemeMode.LIGHT
    }
    val fadeSeconds: Flow<Int> = context.moonlightSettingsDataStore.data.map { it[kFade] ?: DEFAULT_FADE }

    suspend fun setTheme(m: ThemeMode) { context.moonlightSettingsDataStore.edit { it[kTheme] = m.name } }
    suspend fun setFadeSeconds(s: Int) { context.moonlightSettingsDataStore.edit { it[kFade] = s.coerceIn(0, MAX_FADE) } }

    companion object {
        const val DEFAULT_FADE = 5
        const val MAX_FADE = 12
    }
}
