package com.moonlight.android.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.moonlight.android.data.LibraryItem
import com.moonlight.android.data.LibraryRepository
import com.moonlight.android.data.MoonlightDatabase
import com.moonlight.android.data.addon.AddonSourceManager
import com.moonlight.android.data.addon.Stremio
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * Tela de detalhe de um item de catálogo (filme/série), alcançada a partir
 * do CatalogScreen. Busca o meta completo (sinopse, elenco, temporadas) via
 * o mesmo protocolo de addon já usado para o catálogo (Stremio.fetchMeta) e
 * liga Favoritar/Continuar assistindo de verdade ao LibraryRepository —
 * antes desta mudança nada gravava LibraryItem para filmes/séries (ver
 * docs/PRODUCT_REBUILD.md, Fase 1 item 4/5).
 */
data class MetaDetailUiState(
    val loading: Boolean = true,
    val meta: Stremio.MetaDetail? = null,
    val isFavorite: Boolean = false,
    val error: String? = null,
    val streamsLoading: Boolean = false,
    val playableStreams: List<Stremio.Stream> = emptyList(),
    val streamsChecked: Boolean = false
)

class MetaDetailViewModel(
    application: Application,
    private val sourceId: Long,
    private val type: String,
    private val itemId: String,
    private val fallbackName: String,
    private val fallbackPoster: String
) : AndroidViewModel(application) {

    private val manager = AddonSourceManager.get(application)
    private val dao = MoonlightDatabase.get(application).libraryDao()
    private val libraryRepo = LibraryRepository(dao)

    private val _state = MutableStateFlow(MetaDetailUiState())
    val state: StateFlow<MetaDetailUiState> = _state

    init {
        load()
    }

    private fun load() {
        viewModelScope.launch {
            _state.value = _state.value.copy(loading = true, error = null)
            val fav = dao.findFavorite(itemId) != null
            val result = manager.fetchMetaById(sourceId, type, itemId)
            result.fold(
                onSuccess = { meta -> _state.value = _state.value.copy(loading = false, meta = meta, isFavorite = fav) },
                onFailure = { e -> _state.value = _state.value.copy(loading = false, isFavorite = fav, error = e.message ?: "Falha ao buscar detalhes") }
            )
        }
    }

    /** Checa fontes de stream reproduzíveis de verdade (não finge "assistir"). */
    fun checkPlayableStreams() {
        viewModelScope.launch {
            _state.value = _state.value.copy(streamsLoading = true)
            val streams = manager.fetchPlayableStreams(type, itemId)
            _state.value = _state.value.copy(streamsLoading = false, streamsChecked = true, playableStreams = streams)
        }
    }

    fun toggleFavorite() {
        val meta = _state.value.meta
        val name = meta?.preview?.name ?: fallbackName
        val poster = meta?.preview?.poster ?: fallbackPoster
        viewModelScope.launch {
            libraryRepo.toggleFavorite(
                LibraryItem(id = itemId, type = type, name = name, poster = poster)
            )
            _state.value = _state.value.copy(isFavorite = !_state.value.isFavorite)
        }
    }

    /** Grava progresso real (chamado pelo VideoPlayerScreen ao sair/pausar). */
    fun saveProgress(videoId: String, positionMs: Long, durationMs: Long, season: Int = 0, episode: Int = 0) {
        val meta = _state.value.meta
        val name = meta?.preview?.name ?: fallbackName
        val poster = meta?.preview?.poster ?: fallbackPoster
        viewModelScope.launch {
            libraryRepo.updateProgress(
                LibraryItem(
                    id = itemId, type = type, name = name, poster = poster,
                    videoId = videoId, season = season, episode = episode,
                    positionMs = positionMs, durationMs = durationMs
                )
            )
        }
    }

    suspend fun lastProgress(videoId: String): LibraryItem? = dao.findProgress(itemId, videoId)

    class Factory(
        private val application: Application,
        private val sourceId: Long, private val type: String, private val itemId: String,
        private val fallbackName: String, private val fallbackPoster: String
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            MetaDetailViewModel(application, sourceId, type, itemId, fallbackName, fallbackPoster) as T
    }
}
