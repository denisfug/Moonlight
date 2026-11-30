package com.moonlight.android.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.net.HttpURLConnection
import java.net.URL

@Serializable
data class RadioStation(
    val stationuuid: String = "",
    val name: String = "",
    val country: String = "",
    val language: String = "",
    val tags: String = "",
    val url_resolved: String = "",
    val favicon: String = "",
    val votes: Int = 0,
    val codec: String = "",
    val bitrate: Int = 0
)

sealed class RadioState {
    object Loading : RadioState()
    data class Loaded(val stations: List<RadioStation>) : RadioState()
    data class Error(val message: String) : RadioState()
}

class RadioViewModel : ViewModel() {

    private val _state = MutableStateFlow<RadioState>(RadioState.Loading)
    val state: StateFlow<RadioState> = _state

    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query

    private val json = Json { ignoreUnknownKeys = true }

    // Radio Browser API base — round-robin DNS, no key required
    private val apiBase = "https://de1.api.radio-browser.info/json"

    init { loadTopStations() }

    fun loadTopStations() {
        viewModelScope.launch(Dispatchers.IO) {
            _state.value = RadioState.Loading
            try {
                val url = "$apiBase/stations/topvote/50?hidebroken=true&has_extended_info=false"
                val body = fetch(url)
                val stations = json.decodeFromString<List<RadioStation>>(body)
                _state.value = RadioState.Loaded(stations.filter { it.url_resolved.isNotBlank() })
            } catch (e: Exception) {
                _state.value = RadioState.Error(e.message ?: "Erro ao carregar estações")
            }
        }
    }

    fun search(q: String) {
        _query.value = q
        if (q.isBlank()) { loadTopStations(); return }
        viewModelScope.launch(Dispatchers.IO) {
            _state.value = RadioState.Loading
            try {
                val encoded = q.replace(" ", "%20")
                val url = "$apiBase/stations/search?name=$encoded&limit=50&hidebroken=true"
                val body = fetch(url)
                val stations = json.decodeFromString<List<RadioStation>>(body)
                _state.value = RadioState.Loaded(stations.filter { it.url_resolved.isNotBlank() })
            } catch (e: Exception) {
                _state.value = RadioState.Error(e.message ?: "Erro na busca")
            }
        }
    }

    private fun fetch(urlStr: String): String {
        val conn = URL(urlStr).openConnection() as HttpURLConnection
        conn.setRequestProperty("User-Agent", "MoonlightHB/Android")
        conn.connectTimeout = 8000
        conn.readTimeout = 8000
        return try { conn.inputStream.bufferedReader().readText() }
        finally { conn.disconnect() }
    }
}
