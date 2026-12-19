package com.moonlight.android.data

import android.content.Context
import androidx.datastore.preferences.preferencesDataStore

/**
 * DataStore único de preferências do app (equalizador, scrobble, etc).
 * Nome do arquivo: "moonlight_settings".
 */
val Context.moonlightSettingsDataStore by preferencesDataStore(name = "moonlight_settings")
