package com.moonlight.android.ui.viewmodel

import android.app.Application
import androidx.compose.runtime.Stable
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

    /** Loja: um toque adiciona. [storeProblem] guarda qual não entrou e por quê. */
    var storeBusy by mutableStateOf<String?>(null); private set
    var storeProblem by mutableStateOf<Pair<String, String>?>(null); private set
    fun install(link: String) {
        if (storeBusy != null) return
        storeBusy = link; storeProblem = null
        viewModelScope.launch {
            val r = manager.add(link)
            if (!r.ok) storeProblem = link to r.error
            storeBusy = null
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
    val shelves: List<CatalogShelf> = emptyList(),
    /** Resultado da busca nos addons; nulo = sem busca. */
    val found: List<CatalogShelf>? = null,
    val searching: Boolean = false,
    /** Recomendações pelo que a pessoa viu. */
    val picks: List<com.moonlight.android.data.addon.FilmPick> = emptyList()
)

/**
 * Uma prateleira. [items] nulo = ainda não carregou, vazio = o addon não tem nada.
 * O lugar dela na tela existe desde o começo, então nada muda de posição quando chega.
 */
@Stable
class CatalogShelf(val key: String, val source: AddonSourceEntity, val catalog: Stremio.CatalogDecl, first: List<Stremio.MetaPreview>? = null) {
    var items by mutableStateOf(first)
    internal var asked = first != null
}

/** Catálogos de todas as fontes ligadas para o tipo (movie/series), carregados conforme a pessoa rola. */
class CatalogViewModel(application: Application, private val type: String) : AndroidViewModel(application) {
    private val manager = AddonSourceManager.get(application)
    private val _state = MutableStateFlow(CatalogUiState())
    val state: StateFlow<CatalogUiState> = _state
    private val gate = Semaphore(4)
    private var fresh = false
    private var job: kotlinx.coroutines.Job? = null
    private var searchJob: kotlinx.coroutines.Job? = null

    init {
        // Adicionou, ligou ou removeu uma fonte: os pôsteres aparecem sem precisar reabrir o app.
        viewModelScope.launch {
            manager.sources.map { l -> l.filter { it.enabled }.map { it.id } }.distinctUntilChanged().collect { reload() }
        }
    }

    fun reload(fresh: Boolean = false) {
        job?.cancel()
        this.fresh = fresh
        job = viewModelScope.launch {
            val list = manager.browsableCatalogs(type).map { (s, c) -> CatalogShelf("${s.id}/${c.id}", s, c) }.distinctBy { it.key }
            _state.value = _state.value.copy(loading = false, shelves = list)
            recommend()
        }
    }

    private val taste = com.moonlight.android.data.addon.FilmTaste(manager, com.moonlight.android.data.MoonlightDatabase.get(application).libraryDao())
    private suspend fun recommend() {
        val found = try { taste.picks(type) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { return }
        _state.value = _state.value.copy(picks = found)
    }

    /** Chamado quando a prateleira entra na tela. */
    fun want(shelf: CatalogShelf) {
        if (shelf.asked) return
        shelf.asked = true
        viewModelScope.launch { shelf.items = load(shelf.source, shelf.catalog, emptyList()) }
    }

    private suspend fun load(s: AddonSourceEntity, c: Stremio.CatalogDecl, extra: List<Pair<String, String>>) =
        gate.withPermit { withTimeoutOrNull(20_000) { manager.fetchCatalog(s, c, fresh && extra.isEmpty(), extra).getOrNull() } }
            .orEmpty().distinctBy { it.id }.take(MAX_CARDS)

    /** Procura nos próprios addons, não só no que já está na tela. */
    fun search(text: String) {
        searchJob?.cancel()
        val q = text.trim()
        if (q.length < 2) { _state.value = _state.value.copy(found = null, searching = false); return }
        _state.value = _state.value.copy(searching = true)
        searchJob = viewModelScope.launch {
            delay(450)
            val hits = manager.searchableCatalogs(type).map { (s, c) ->
                async { CatalogShelf("busca/${s.id}/${c.id}", s, c, load(s, c, listOf("search" to q))) }
            }.awaitAll().filter { !it.items.isNullOrEmpty() }.distinctBy { it.key }
            _state.value = _state.value.copy(found = hits, searching = false)
        }
    }

    private companion object { const val MAX_CARDS = 60 }

    class Factory(private val application: Application, private val type: String) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            CatalogViewModel(application, type) as T
    }
}
