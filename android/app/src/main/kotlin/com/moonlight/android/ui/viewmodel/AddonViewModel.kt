package com.moonlight.android.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.moonlight.android.data.addon.AddonSourceEntity
import com.moonlight.android.data.addon.AddonSourceManager
import com.moonlight.android.data.addon.Stremio
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class AddonUiState(
    val adding: Boolean = false,
    val error: String? = null
)

class AddonViewModel(application: Application) : AndroidViewModel(application) {
    private val manager = AddonSourceManager.get(application)

    val sources: StateFlow<List<AddonSourceEntity>> = manager.sources
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _ui = MutableStateFlow(AddonUiState())
    val ui: StateFlow<AddonUiState> = _ui

    fun addByManifestUrl(url: String) {
        viewModelScope.launch {
            _ui.value = _ui.value.copy(adding = true, error = null)
            val result = manager.add(url)
            _ui.value = AddonUiState(
                adding = false,
                error = result.exceptionOrNull()?.message
            )
        }
    }

    fun remove(source: AddonSourceEntity) {
        viewModelScope.launch { manager.remove(source) }
    }

    fun setEnabled(source: AddonSourceEntity, enabled: Boolean) {
        viewModelScope.launch { manager.setEnabled(source, enabled) }
    }

    fun consumeError() {
        _ui.value = _ui.value.copy(error = null)
    }
}

data class CatalogUiState(
    val loading: Boolean = true,
    val rows: List<CatalogRow> = emptyList(),
    val error: String? = null
)

data class CatalogRow(
    val sourceId: Long,
    val sourceName: String,
    val catalog: Stremio.CatalogDecl,
    val items: List<Stremio.MetaPreview>
)

/** Carrega os catálogos reais de todas as fontes habilitadas para o tipo (movie/series). */
class CatalogViewModel(application: Application, private val type: String) : AndroidViewModel(application) {
    private val manager = AddonSourceManager.get(application)

    private val _state = MutableStateFlow(CatalogUiState())
    val state: StateFlow<CatalogUiState> = _state

    private var job: kotlinx.coroutines.Job? = null

    init {
        // Adicionou, ligou ou removeu uma fonte: os pôsteres aparecem sem precisar reabrir o app.
        viewModelScope.launch {
            manager.sources.map { l -> l.filter { it.enabled }.map { it.id } }.distinctUntilChanged().collect { reload() }
        }
    }

    fun reload() {
        job?.cancel()
        job = viewModelScope.launch {
            _state.value = CatalogUiState(loading = true)
            val catalogs = manager.browsableCatalogs(type)
            if (catalogs.isEmpty()) {
                _state.value = CatalogUiState(loading = false, rows = emptyList())
                return@launch
            }
            val rows = catalogs.mapNotNull { (source, decl) ->
                val items = manager.fetchCatalog(source, decl).getOrNull() ?: return@mapNotNull null
                if (items.isEmpty()) null else CatalogRow(source.id, source.name, decl, items)
            }
            _state.value = CatalogUiState(loading = false, rows = rows)
        }
    }

    class Factory(private val application: Application, private val type: String) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            CatalogViewModel(application, type) as T
    }
}
