package com.moonlight.android.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * Persistência das configurações do equalizador (ligado/desligado + nível de
 * cada banda), para sobreviver ao fechar e reabrir o app. Ver
 * data/EqualizerController.kt e docs/MOCHY_MUSIC_COMPARISON.md.
 */
data class EqualizerPrefs(
    val enabled: Boolean = false,
    val levels: Map<Int, Int> = emptyMap()
)

class EqualizerSettings(private val context: Context) {
    private val keyEnabled = booleanPreferencesKey("eq_enabled")
    private val keyLevels = stringPreferencesKey("eq_levels") // "0:20,1:-50,2:0,..."

    val prefs: Flow<EqualizerPrefs> = context.moonlightSettingsDataStore.data.map { p ->
        EqualizerPrefs(
            enabled = p[keyEnabled] ?: false,
            levels = parseLevels(p[keyLevels])
        )
    }

    private fun parseLevels(raw: String?): Map<Int, Int> {
        if (raw.isNullOrBlank()) return emptyMap()
        return raw.split(",").mapNotNull { entry ->
            val parts = entry.split(":")
            if (parts.size != 2) return@mapNotNull null
            val idx = parts[0].toIntOrNull() ?: return@mapNotNull null
            val lvl = parts[1].toIntOrNull() ?: return@mapNotNull null
            idx to lvl
        }.toMap()
    }

    suspend fun setEnabled(enabled: Boolean) {
        context.moonlightSettingsDataStore.edit { it[keyEnabled] = enabled }
    }

    /** Atualiza o nível de uma banda, preservando as demais já salvas. */
    suspend fun setBandLevel(index: Int, levelMb: Int, currentLevels: Map<Int, Int>) {
        val updated = currentLevels + (index to levelMb)
        context.moonlightSettingsDataStore.edit {
            it[keyLevels] = updated.entries.joinToString(",") { e -> "${e.key}:${e.value}" }
        }
    }
}
