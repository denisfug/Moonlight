package com.moonlight.android.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.moonlight.android.data.MochyImport
import com.moonlight.android.data.MoonlightDatabase
import com.moonlight.android.data.PlaylistItemEntity
import com.moonlight.android.data.PlaylistRepository
import com.moonlight.android.data.PlaylistWithCount
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Ver data/Playlist.kt e docs/MOCHY_MUSIC_COMPARISON.md. */
class PlaylistViewModel(application: Application) : AndroidViewModel(application) {
    private val repo = PlaylistRepository(MoonlightDatabase.get(application).playlistDao())

    val playlists: StateFlow<List<PlaylistWithCount>> = repo.playlists
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _lastMessage = MutableStateFlow<String?>(null)
    val lastMessage: StateFlow<String?> = _lastMessage

    fun itemsOf(playlistId: Long): Flow<List<PlaylistItemEntity>> = repo.itemsOf(playlistId)

    fun create(name: String, about: String = "") {
        if (name.isBlank()) return
        viewModelScope.launch { repo.create(name.trim(), about.trim()) }
    }

    fun delete(playlistId: Long) {
        viewModelScope.launch { repo.delete(playlistId) }
    }

    fun edit(playlistId: Long, name: String, about: String) {
        viewModelScope.launch { repo.edit(playlistId, name, about) }
    }

    fun addTrack(playlistId: Long, playlistName: String, title: String, artist: String, uri: String, albumArtUri: String?) {
        viewModelScope.launch {
            val added = repo.addTrack(playlistId, title, artist, uri, albumArtUri)
            if (added) com.moonlight.android.data.PlaylistSync.push(getApplication(), playlistId)
            _lastMessage.value = if (added) "Adicionado a \"$playlistName\"" else "Já está em \"$playlistName\""
        }
    }

    fun removeItem(item: PlaylistItemEntity) {
        viewModelScope.launch { repo.removeItem(item); com.moonlight.android.data.PlaylistSync.took(getApplication(), item) }
    }

    fun putBack(item: PlaylistItemEntity) {
        viewModelScope.launch {
            repo.putBack(com.moonlight.android.data.PlaylistSync.back(getApplication(), item))
            com.moonlight.android.data.PlaylistSync.push(getApplication(), item.playlistId)
        }
    }

    /** Cria no YouTube uma playlist que só existe aqui. */
    fun export(playlistId: Long) {
        _lastMessage.value = "Criando no YouTube..."
        viewModelScope.launch { com.moonlight.android.data.PlaylistSync.export(getApplication(), playlistId)?.let { _lastMessage.value = it } }
    }

    /** Confere a playlist no YouTube ao abrir. Sem internet, fica como está. */
    fun sync(playlistId: Long) {
        viewModelScope.launch {
            val c = runCatching { com.moonlight.android.data.PlaylistSync.one(getApplication(), playlistId) }.getOrNull() ?: return@launch
            if (c.added + c.removed > 0) _lastMessage.value = listOfNotNull(
                if (c.removed > 0) "${c.removed} saíram" else null, if (c.added > 0) "${c.added} entraram" else null
            ).joinToString(" e ") + ", igual no YouTube"
        }
    }

    /** Move a faixa no índice [index] uma posição para cima (-1) ou para baixo (+1). */
    fun moveItem(items: List<PlaylistItemEntity>, index: Int, delta: Int) {
        val target = index + delta
        if (index !in items.indices || target !in items.indices) return
        val a = items[index]
        val b = items[target]
        viewModelScope.launch { repo.swapPositions(a, b) }
    }

    fun consumeMessage() {
        _lastMessage.value = null
    }

    /** Traz as playlists de um arquivo do Mochy Music. Escolher o mesmo arquivo de novo não duplica nada. */
    fun importFromMochy(file: android.net.Uri) {
        viewModelScope.launch {
            val playlists = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching { getApplication<android.app.Application>().contentResolver.openInputStream(file)!!.use { MochyImport.parse(it.readBytes().decodeToString()) } }.getOrDefault(emptyList())
            }
            if (playlists.isEmpty()) {
                _lastMessage.value = "Esse arquivo não tem playlists do Mochy"
                return@launch
            }
            val result = MochyImport.importInto(repo, playlists)
            _lastMessage.value = "Importado: ${result.tracksAdded} faixas novas em ${result.playlistsCreated} playlists" +
                if (result.tracksSkipped > 0) " (${result.tracksSkipped} já existiam)" else ""
        }
    }
}
