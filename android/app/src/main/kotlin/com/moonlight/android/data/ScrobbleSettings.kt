package com.moonlight.android.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * Credenciais e estado de scrobble (Last.fm + ListenBrainz), persistidos em
 * DataStore. Ver data/LastFmApi.kt, data/ListenBrainzApi.kt e
 * docs/MOCHY_MUSIC_COMPARISON.md.
 *
 * Last.fm exige uma chave de API própria do desenvolvedor da aplicação
 * (como a YouTube Data API v3 já usada no projeto) — o usuário final cria a
 * sua em https://www.last.fm/api/account/create e cola aqui. O Moonlight
 * nunca guarda senha do Last.fm: a senha é usada uma única vez, na tela de
 * login, só para obter a session key via auth.getMobileSession (fluxo
 * oficial para apps móveis sem navegador embutido), e descartada em seguida.
 *
 * ListenBrainz é mais simples: usa só o "User Token" pessoal do usuário
 * (https://listenbrainz.org/profile/), sem registro de aplicação.
 */
data class ScrobbleConfig(
    val lastfmApiKey: String = "",
    val lastfmApiSecret: String = "",
    val lastfmSessionKey: String? = null,
    val lastfmUsername: String? = null,
    val lastfmEnabled: Boolean = false,
    val listenBrainzToken: String? = null,
    val listenBrainzEnabled: Boolean = false
) {
    val lastfmReady: Boolean get() =
        lastfmEnabled && lastfmApiKey.isNotBlank() && lastfmApiSecret.isNotBlank() && !lastfmSessionKey.isNullOrBlank()
    val listenBrainzReady: Boolean get() =
        listenBrainzEnabled && !listenBrainzToken.isNullOrBlank()
}

class ScrobbleSettings(private val context: Context) {
    private val keyLastfmApiKey = stringPreferencesKey("lastfm_api_key")
    private val keyLastfmApiSecret = stringPreferencesKey("lastfm_api_secret")
    private val keyLastfmSessionKey = stringPreferencesKey("lastfm_session_key")
    private val keyLastfmUsername = stringPreferencesKey("lastfm_username")
    private val keyLastfmEnabled = booleanPreferencesKey("lastfm_enabled")
    private val keyListenBrainzToken = stringPreferencesKey("listenbrainz_token")
    private val keyListenBrainzEnabled = booleanPreferencesKey("listenbrainz_enabled")

    val config: Flow<ScrobbleConfig> = context.moonlightSettingsDataStore.data.map { p ->
        ScrobbleConfig(
            lastfmApiKey = p[keyLastfmApiKey] ?: "",
            lastfmApiSecret = p[keyLastfmApiSecret] ?: "",
            lastfmSessionKey = p[keyLastfmSessionKey],
            lastfmUsername = p[keyLastfmUsername],
            lastfmEnabled = p[keyLastfmEnabled] ?: false,
            listenBrainzToken = p[keyListenBrainzToken],
            listenBrainzEnabled = p[keyListenBrainzEnabled] ?: false
        )
    }

    suspend fun setLastFmCredentials(apiKey: String, apiSecret: String) {
        context.moonlightSettingsDataStore.edit {
            it[keyLastfmApiKey] = apiKey
            it[keyLastfmApiSecret] = apiSecret
        }
    }

    suspend fun setLastFmSession(sessionKey: String, username: String) {
        context.moonlightSettingsDataStore.edit {
            it[keyLastfmSessionKey] = sessionKey
            it[keyLastfmUsername] = username
            it[keyLastfmEnabled] = true
        }
    }

    suspend fun clearLastFmSession() {
        context.moonlightSettingsDataStore.edit {
            it.remove(keyLastfmSessionKey)
            it.remove(keyLastfmUsername)
            it[keyLastfmEnabled] = false
        }
    }

    suspend fun setLastFmEnabled(enabled: Boolean) {
        context.moonlightSettingsDataStore.edit { it[keyLastfmEnabled] = enabled }
    }

    suspend fun setListenBrainzToken(token: String) {
        context.moonlightSettingsDataStore.edit {
            it[keyListenBrainzToken] = token
            it[keyListenBrainzEnabled] = true
        }
    }

    suspend fun setListenBrainzEnabled(enabled: Boolean) {
        context.moonlightSettingsDataStore.edit { it[keyListenBrainzEnabled] = enabled }
    }

    suspend fun clearListenBrainz() {
        context.moonlightSettingsDataStore.edit {
            it.remove(keyListenBrainzToken)
            it[keyListenBrainzEnabled] = false
        }
    }
}
