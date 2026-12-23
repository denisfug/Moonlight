package com.moonlight.android.ui.viewmodel

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.moonlight.android.data.AppPrefs
import com.moonlight.android.data.MoonlightDatabase
import com.moonlight.android.data.PlaylistRepository
import com.moonlight.android.data.ThemeMode
import com.moonlight.android.data.online.OnlineMusic
import com.moonlight.android.data.online.OnlinePlaylist
import com.moonlight.android.data.online.OnlineTrack
import com.moonlight.android.data.online.SpotifyAccountInfo
import com.moonlight.android.data.online.SpotifyParser
import com.moonlight.android.data.online.SpotifyPlaylist
import com.moonlight.android.data.online.SpotifyRepository
import com.moonlight.android.data.online.isYouTubePlaylistLink
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class SearchState(
    val loading: Boolean = false,
    val results: List<OnlineTrack> = emptyList(),
    val error: String? = null,
    val searched: String = ""
)

/** Busca no YouTube Music, importação por link e conta Spotify. Vive na Activity. */
class OnlineViewModel(app: Application) : AndroidViewModel(app) {
    private val spotify = SpotifyRepository(app)
    private val playlistsRepo = PlaylistRepository(MoonlightDatabase.get(app).playlistDao())

    private val _search = MutableStateFlow(SearchState())
    val search: StateFlow<SearchState> = _search
    private var searchJob: Job? = null

    /** Aviso curto (importando, pronto, erro). */
    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message
    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy

    val spotifyAccount: StateFlow<SpotifyAccountInfo> = spotify.account
        .stateIn(viewModelScope, SharingStarted.Eagerly, SpotifyAccountInfo("", false, ""))
    private val _spotifyPlaylists = MutableStateFlow<List<SpotifyPlaylist>>(emptyList())
    val spotifyPlaylists: StateFlow<List<SpotifyPlaylist>> = _spotifyPlaylists

    fun search(query: String) {
        val q = query.trim()
        if (q.isBlank()) return
        if (isPlaylistLink(q)) { importLink(q); return }
        searchJob?.cancel()
        _search.value = SearchState(loading = true, searched = q)
        searchJob = viewModelScope.launch {
            _search.value = try {
                SearchState(results = OnlineMusic.search(q), searched = q)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                SearchState(error = e.message ?: "Sem resposta do YouTube Music", searched = q)
            }
        }
    }

    fun isPlaylistLink(text: String) = isYouTubePlaylistLink(text) || SpotifyParser.parseLink(text) != null

    /** Playlist do YouTube/YT Music ou playlist/álbum do Spotify, pelo link. */
    fun importLink(link: String) = work("Lendo o link...") {
        val pl = if (SpotifyParser.parseLink(link) != null) spotify.fromLink(link) else OnlineMusic.playlist(link)
        save(pl)
    }

    fun spotifyLogin(clientId: String, open: (Intent) -> Unit) = work(null) {
        open(spotify.loginIntent(clientId)); null
    }

    fun onSpotifyRedirect(uri: Uri) = work("Entrando no Spotify...") {
        spotify.finishLogin(uri)
        _spotifyPlaylists.value = spotify.playlists()
        "Spotify conectado"
    }

    fun loadSpotify() = work(null) { _spotifyPlaylists.value = spotify.playlists(); null }

    fun importSpotify(pl: SpotifyPlaylist) = work("Importando \"${pl.name}\"...") {
        save(OnlinePlaylist(pl.name, spotify.tracks(pl)))
    }

    fun disconnectSpotify() = work(null) {
        spotify.disconnect(); _spotifyPlaylists.value = emptyList(); "Spotify desconectado"
    }

    fun consumeMessage() { _message.value = null }

    private suspend fun save(pl: OnlinePlaylist): String {
        if (pl.tracks.isEmpty()) return "\"${pl.name}\" está vazia"
        val id = playlistsRepo.findOrCreate(pl.name)
        val added = pl.tracks.count { playlistsRepo.addTrack(id, it.title, it.artist, it.uri, it.coverUrl) }
        return if (added == 0) "\"${pl.name}\" já estava importada" else "\"${pl.name}\": $added músicas em Playlists"
    }

    private fun work(start: String?, block: suspend () -> String?) {
        viewModelScope.launch {
            _busy.value = true
            if (start != null) _message.value = start
            try {
                block()?.let { _message.value = it }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _message.value = e.message ?: "Algo deu errado"
            } finally {
                _busy.value = false
            }
        }
    }
}

class PrefsViewModel(app: Application) : AndroidViewModel(app) {
    private val prefs = AppPrefs(app)
    val theme: StateFlow<ThemeMode?> = prefs.theme.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val fade: StateFlow<Int> = prefs.fadeSeconds.stateIn(viewModelScope, SharingStarted.Eagerly, AppPrefs.DEFAULT_FADE)
    fun setTheme(m: ThemeMode) { viewModelScope.launch { prefs.setTheme(m) } }
    fun setFade(s: Int) { viewModelScope.launch { prefs.setFadeSeconds(s) } }
}
