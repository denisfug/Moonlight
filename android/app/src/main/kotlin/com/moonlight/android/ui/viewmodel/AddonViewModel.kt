package com.moonlight.android.ui.viewmodel

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.moonlight.android.data.addon.AddonSourceEntity
import com.moonlight.android.data.addon.AddonSourceManager
import com.moonlight.android.data.addon.Stremio
import com.moonlight.android.data.addon.AddResult
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class AddonUiState(
    val adding: Boolean = false,
    val results: List<AddResult> = emptyList()
)

/** Links de addon que chegam de fora: o botão Install dos sites abre o app com um stremio://. */
object AddonInbox { val link = MutableStateFlow<String?>(null) }

class AddonViewModel(application: Application) : AndroidViewModel(application) {
    private val manager = AddonSourceManager.get(application)

    val sources: StateFlow<List<AddonSourceEntity>> = manager.sources
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _ui = MutableStateFlow(AddonUiState())
    val ui: StateFlow<AddonUiState> = _ui

    /** Estado do Compose, e não fluxo: um campo de texto que atualiza atrasado perde letras. */
    var draft by mutableStateOf("")

    /** Junta ao que já estava no campo, para ir copiando vários. */
    fun paste(text: String) {
        val now = draft.trimEnd()
        val all = if (now.isBlank()) text.trim() else now + "\n" + text.trim()
        draft = all + "\n"
        _ui.value = _ui.value.copy(results = emptyList())
    }

    /** Adiciona todos os links do texto ao mesmo tempo. Os que falharem ficam no campo. */
    fun addAll(text: String = draft) {
        if (_ui.value.adding) return
        val links = Stremio.linksIn(text)
        if (links.isEmpty()) {
            _ui.value = _ui.value.copy(results = listOf(AddResult(text.trim().take(40), error = "não achei nenhum link nesse texto.")))
            return
        }
        viewModelScope.launch {
            _ui.value = _ui.value.copy(adding = true, results = emptyList())
            val gate = Semaphore(6)
            val done = links.map { async { gate.withPermit { manager.add(it) } } }.awaitAll()
            if (text == draft) draft = done.filter { !it.ok }.joinToString("\n") { it.link }
            _ui.value = AddonUiState(results = done)
        }
    }

    fun remove(source: AddonSourceEntity) {
        viewModelScope.launch { manager.remove(source) }
    }

    fun setEnabled(source: AddonSourceEntity, enabled: Boolean) {
        viewModelScope.launch { manager.setEnabled(source, enabled) }
    }

    fun describe(s: AddonSourceEntity): Stremio.Manifest? = manager.manifestOf(s)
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

    fun reload(fresh: Boolean = false) {
        job?.cancel()
        job = viewModelScope.launch {
            _state.value = _state.value.copy(loading = _state.value.rows.isEmpty() || fresh)
            val catalogs = manager.browsableCatalogs(type)
            if (catalogs.isEmpty()) {
                _state.value = CatalogUiState(loading = false, rows = emptyList())
                return@launch
            }
            // Todas as fontes ao mesmo tempo; cada prateleira aparece assim que chega, na ordem certa.
            val got = arrayOfNulls<CatalogRow>(catalogs.size)
            val gate = Semaphore(6)
            // Junta o que chegou e desenha no máximo 3 vezes por segundo, não uma vez por prateleira.
            val painter = launch {
                var shown = 0
                while (true) {
                    delay(330)
                    val rows = got.filterNotNull()
                    if (rows.size > shown) { shown = rows.size; _state.value = CatalogUiState(loading = false, rows = rows) }
                }
            }
            catalogs.mapIndexed { i, (source, decl) ->
                launch {
                    val items = gate.withPermit { withTimeoutOrNull(20_000) { manager.fetchCatalog(source, decl, fresh).getOrNull() } }
                    if (!items.isNullOrEmpty()) got[i] = CatalogRow(source.id, source.name, decl, items.distinctBy { it.id })
                }
            }.joinAll()
            painter.cancel()
            _state.value = CatalogUiState(loading = false, rows = got.filterNotNull())
        }
    }

    class Factory(private val application: Application, private val type: String) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            CatalogViewModel(application, type) as T
    }
}
