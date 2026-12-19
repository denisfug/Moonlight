package com.moonlight.android.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.moonlight.android.data.LastFmApi
import com.moonlight.android.data.LastFmResult
import com.moonlight.android.data.ListenBrainzApi
import com.moonlight.android.data.ScrobbleConfig
import com.moonlight.android.data.ScrobbleSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class ScrobbleUiState(
    val busy: Boolean = false,
    val lastMessage: String? = null
)

/** Ver data/ScrobbleSettings.kt, data/LastFmApi.kt, data/ListenBrainzApi.kt. */
class ScrobbleViewModel(application: Application) : AndroidViewModel(application) {
    private val settings = ScrobbleSettings(application)

    val config: StateFlow<ScrobbleConfig> = settings.config
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), ScrobbleConfig())

    private val _ui = MutableStateFlow(ScrobbleUiState())
    val ui: StateFlow<ScrobbleUiState> = _ui

    /** Login Last.fm via auth.getMobileSession — senha usada uma única vez, nunca salva. */
    fun loginLastFm(apiKey: String, apiSecret: String, username: String, password: String) {
        if (apiKey.isBlank() || apiSecret.isBlank() || username.isBlank() || password.isBlank()) {
            _ui.value = _ui.value.copy(lastMessage = "Preencha API key, secret, usuário e senha.")
            return
        }
        viewModelScope.launch {
            _ui.value = _ui.value.copy(busy = true)
            settings.setLastFmCredentials(apiKey, apiSecret)
            when (val r = LastFmApi.getMobileSession(apiKey, apiSecret, username, password)) {
                is LastFmResult.Success -> {
                    settings.setLastFmSession(r.value.sessionKey, r.value.username)
                    _ui.value = ScrobbleUiState(busy = false, lastMessage = "Conectado ao Last.fm como ${r.value.username}.")
                }
                is LastFmResult.Failure -> {
                    _ui.value = ScrobbleUiState(busy = false, lastMessage = "Falha no login Last.fm: ${r.message}")
                }
            }
        }
    }

    fun setLastFmEnabled(enabled: Boolean) {
        viewModelScope.launch { settings.setLastFmEnabled(enabled) }
    }

    fun logoutLastFm() {
        viewModelScope.launch {
            settings.clearLastFmSession()
            _ui.value = _ui.value.copy(lastMessage = "Desconectado do Last.fm.")
        }
    }

    /** Salva e valida o User Token do ListenBrainz (https://listenbrainz.org/profile/). */
    fun saveListenBrainzToken(token: String) {
        if (token.isBlank()) {
            _ui.value = _ui.value.copy(lastMessage = "Informe o User Token do ListenBrainz.")
            return
        }
        viewModelScope.launch {
            _ui.value = _ui.value.copy(busy = true)
            val valid = ListenBrainzApi.validateToken(token)
            if (valid) {
                settings.setListenBrainzToken(token)
                _ui.value = ScrobbleUiState(busy = false, lastMessage = "ListenBrainz conectado.")
            } else {
                _ui.value = ScrobbleUiState(busy = false, lastMessage = "Token do ListenBrainz inválido ou rede indisponível.")
            }
        }
    }

    fun setListenBrainzEnabled(enabled: Boolean) {
        viewModelScope.launch { settings.setListenBrainzEnabled(enabled) }
    }

    fun logoutListenBrainz() {
        viewModelScope.launch {
            settings.clearListenBrainz()
            _ui.value = _ui.value.copy(lastMessage = "ListenBrainz desconectado.")
        }
    }

    fun consumeMessage() {
        _ui.value = _ui.value.copy(lastMessage = null)
    }
}
