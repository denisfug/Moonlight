package com.moonlight.android.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.moonlight.android.data.LrcParser
import com.moonlight.android.data.LyricLine
import com.moonlight.android.data.LyricsApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

sealed class LyricsState {
    object Idle : LyricsState()
    object Loading : LyricsState()
    data class Synced(val lines: List<LyricLine>) : LyricsState()
    data class PlainOnly(val text: String) : LyricsState()
    object NotFound : LyricsState()
}

/**
 * Busca letras (LRCLIB) para a faixa em reprodução. Ver
 * docs/MOCHY_MUSIC_COMPARISON.md para a decisão de licença — API pública,
 * sem autenticação, implementação própria.
 */
class LyricsViewModel(
    private val api: LyricsApi = LyricsApi()
) : ViewModel() {

    private val _state = MutableStateFlow<LyricsState>(LyricsState.Idle)
    val state: StateFlow<LyricsState> = _state

    // Evita reconsultar a mesma faixa repetidamente (ex: a cada recomposição).
    private var lastQueryKey: String? = null

    fun loadFor(title: String, artist: String, durationMs: Long) {
        if (title.isBlank()) {
            _state.value = LyricsState.Idle
            lastQueryKey = null
            return
        }
        val key = "$title|$artist"
        if (key == lastQueryKey) return
        lastQueryKey = key
        _state.value = LyricsState.Loading
        viewModelScope.launch {
            val durationSec = if (durationMs > 0) (durationMs / 1000).toInt() else null
            val result = api.get(trackName = title, artistName = artist, durationSec = durationSec)
            _state.value = when {
                result == null -> LyricsState.NotFound
                result.instrumental -> LyricsState.PlainOnly("(faixa instrumental)")
                !result.syncedLyrics.isNullOrBlank() -> LyricsState.Synced(LrcParser.parse(result.syncedLyrics))
                !result.plainLyrics.isNullOrBlank() -> LyricsState.PlainOnly(result.plainLyrics)
                else -> LyricsState.NotFound
            }
        }
    }
}
