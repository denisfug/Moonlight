package com.moonlight.android.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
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

    fun create(name: String) {
        if (name.isBlank()) return
        viewModelScope.launch { repo.create(name.trim()) }
    }

    fun delete(playlistId: Long) {
        viewModelScope.launch { repo.delete(playlistId) }
    }

    fun addTrack(playlistId: Long, playlistName: String, title: String, artist: String, uri: String, albumArtUri: String?) {
        viewModelScope.launch {
            val added = repo.addTrack(playlistId, title, artist, uri, albumArtUri)
            _lastMessage.value = if (added) "Adicionado a \"$playlistName\"" else "Já está em \"$playlistName\""
        }
    }

    fun removeItem(itemId: Long) {
        viewModelScope.launch { repo.removeItem(itemId) }
    }

    fun consumeMessage() {
        _lastMessage.value = null
    }
}
