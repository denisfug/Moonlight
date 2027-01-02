package com.moonlight.android.ui.viewmodel

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.moonlight.android.data.AppPrefs
import com.moonlight.android.data.MoonlightDatabase
import com.moonlight.android.data.PlayerLook
import com.moonlight.android.data.PlayerStyle
import com.moonlight.android.data.PlaylistRepository
import com.moonlight.android.data.ThemeMode
import com.moonlight.android.data.online.CatalogCard
import com.moonlight.android.data.online.MusicCatalog
import com.moonlight.android.data.online.MusicShelf
import com.moonlight.android.data.online.MusicSources
import com.moonlight.android.data.PlaylistSync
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
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Chegou algo de outro app: abre a aba Buscar, onde aparece o andamento. */
object SharedText { val link = MutableStateFlow(false) }

data class SearchState(
    val loading: Boolean = false,
    val results: List<OnlineTrack> = emptyList(),
    val error: String? = null,
    val searched: String = "",
    val artists: List<CatalogCard> = emptyList(),
    /** Achados nas outras fontes ligadas na loja. */
    val others: List<MusicShelf> = emptyList()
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
                val artists = async { runCatching { MusicCatalog.searchArtists(q) }.getOrDefault(emptyList()) }
                val found = OnlineMusic.search(q)
                // Quase sempre é a primeira que se toca: já deixa o link dela pronto.
                found.firstOrNull()?.let { launch { OnlineMusic.prefetch(it.uri) } }
                SearchState(results = found, searched = q, artists = artists.await().take(3))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                SearchState(error = e.message ?: "Sem resposta do YouTube Music", searched = q)
            }
        }
        val wanted = searchJob
        viewModelScope.launch {
            val others = MusicSources.search(q, MoonlightDatabase.get(getApplication()).sourceDao().all().distinctBy { it.type to it.baseUrl })
            wanted?.join()
            // O YouTube fora do ar não esconde o que as outras acharam.
            if (_search.value.searched == q) _search.value = _search.value.copy(others = others)
        }
    }

    /** Texto vindo do botão Compartilhar de outro app. */
    fun onShared(text: String) {
        SharedText.link.value = true
        when {
            isPlaylistLink(text) -> importLink(Regex("https?://\\S+").find(text)?.value ?: text)
            SpotifyParser.parseTrack(text) != null -> work("Procurando a música...") { search(spotify.trackName(SpotifyParser.parseTrack(text)!!)); _message.value = null; null }
            else -> _message.value = "Só sei abrir link de música, playlist ou álbum do Spotify e playlist do YouTube"
        }
    }

    /** O .zip que o Spotify manda por e-mail. */
    fun importSpotifyData(file: Uri) = work("Lendo o arquivo do Spotify...") { com.moonlight.android.data.SpotifyData.bring(getApplication(), file) }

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

    /** Guarda um álbum ou playlist do catálogo nas playlists do app. */
    fun saveCollection(name: String, tracks: List<OnlineTrack>) = work("Salvando...") { save(OnlinePlaylist(name, tracks)) }

    fun consumeMessage() { _message.value = null }

    private suspend fun save(pl: OnlinePlaylist): String {
        if (pl.tracks.isEmpty()) return "\"${pl.name}\" está vazia"
        val id = playlistsRepo.findOrCreate(pl.name)
        val added = pl.tracks.count { playlistsRepo.addTrack(id, it.title, it.artist, it.uri, it.coverUrl) }
        if (pl.source.isNotBlank()) PlaylistSync.follow(getApplication(), id, pl.source, pl.tracks.map { it.uri })
        val follows = if (pl.source.isNotBlank()) ". O que mudar no YouTube muda aqui" else ""
        return (if (added == 0) "\"${pl.name}\" já estava importada" else "\"${pl.name}\": $added músicas em Playlists") + follows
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
    val autoMix = prefs.autoMix.stateIn(viewModelScope, SharingStarted.Eagerly, true)
    val glass = prefs.glass.stateIn(viewModelScope, SharingStarted.Eagerly, com.moonlight.android.data.BarGlass.BLUR)
    val look = prefs.look.stateIn(viewModelScope, SharingStarted.Eagerly, PlayerLook.of(PlayerStyle.RETRO))
    val intro: StateFlow<Boolean?> = prefs.intro.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val clip = prefs.clip.stateIn(viewModelScope, SharingStarted.Eagerly, false)
    fun setClip(on: Boolean) { viewModelScope.launch { prefs.setClip(on) } }
    fun setIntro(on: Boolean) { viewModelScope.launch { prefs.setIntro(on) } }
    fun setTheme(m: ThemeMode) { viewModelScope.launch { prefs.setTheme(m) } }
    fun setAutoMix(on: Boolean) { viewModelScope.launch { prefs.setAutoMix(on) } }
    fun setGlass(g: com.moonlight.android.data.BarGlass) { viewModelScope.launch { prefs.setGlass(g) } }
    fun glassTooSlow() { viewModelScope.launch { prefs.glassTooSlow() } }
    fun setLook(l: PlayerLook) { viewModelScope.launch { prefs.setLook(l) } }
}
