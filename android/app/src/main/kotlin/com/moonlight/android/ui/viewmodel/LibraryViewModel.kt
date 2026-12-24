package com.moonlight.android.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.moonlight.android.data.LibraryItem
import com.moonlight.android.data.LibraryRepository
import com.moonlight.android.data.MoonlightDatabase
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

/**
 * Antes desta mudança (Fase 1, item 5), esta ViewModel só lia os 3 Flows do
 * Room; nada no app gravava LibraryItem, então Favoritos/Continuar/Histórico
 * ficavam sempre vazios para Filmes/Séries (ver docs/PRODUCT_REBUILD.md,
 * item 4). Agora delega para LibraryRepository (que já existia em Library.kt,
 * pronto e com toggleFavorite/updateProgress, mas nunca era instanciado por
 * nenhuma tela) para expor um caminho de escrita real para
 * MetaDetailScreen/VideoPlayerScreen.
 */
class LibraryViewModel(application: Application) : AndroidViewModel(application) {

    private val db = MoonlightDatabase.get(application)
    private val dao = db.libraryDao()
    private val repo = LibraryRepository(dao)

    init { viewModelScope.launch { dao.dropCopies() } }

    val favorites: Flow<List<LibraryItem>> = repo.favorites
    val continueWatching: Flow<List<LibraryItem>> = repo.continueWatching
    val history: Flow<List<LibraryItem>> = repo.history

    fun toggleFavorite(item: LibraryItem) {
        viewModelScope.launch { repo.toggleFavorite(item) }
    }

    fun updateProgress(item: LibraryItem) {
        viewModelScope.launch { repo.updateProgress(item) }
    }

    suspend fun isFavorite(id: String): Boolean = dao.findFavorite(id) != null

    suspend fun lastProgress(id: String, videoId: String): LibraryItem? = dao.findProgress(id, videoId)
}
