package com.moonlight.android.ui.viewmodel

import android.app.Application
import android.content.ComponentName
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import com.moonlight.android.data.LastFmApi
import com.moonlight.android.data.ListenBrainzApi
import com.moonlight.android.data.MoonlightDatabase
import com.moonlight.android.data.MusicHistoryRepository
import com.moonlight.android.data.ScrobbleConfig
import com.moonlight.android.data.ScrobbleSettings
import com.moonlight.android.data.online.OnlineTrack
import com.moonlight.android.service.MoonlightPlaybackService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

data class PlaybackState(
    val title: String = "",
    val artist: String = "",
    val albumArtUri: String? = null,
    val isPlaying: Boolean = false,
    val durationMs: Long = 0L,
    val isRadio: Boolean = false,       // rádio = live, sem seek
    val isLoading: Boolean = false,
    val shuffleEnabled: Boolean = false,
    val repeatMode: Int = Player.REPEAT_MODE_OFF,  // OFF, ONE ou ALL
    val uri: String = "",
    val error: String? = null,
) {
    val hasTrack: Boolean get() = uri.isNotBlank() || title.isNotBlank()
}

/** Item de fila. O mediaId carrega a URI, porque o MediaController pode descartá-la no caminho até o serviço. */
fun playableItem(uri: String, title: String, artist: String, artworkUri: String?): MediaItem =
    MediaItem.Builder()
        .setMediaId(uri)
        .setUri(uri)
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(title)
                .setArtist(artist)
                .setArtworkUri(artworkUri?.takeIf { it.isNotBlank() }?.let { android.net.Uri.parse(it) })
                .build()
        )
        .build()

fun OnlineTrack.toMediaItem(): MediaItem = playableItem(uri, title, artist, coverUrl)

/**
 * Singleton-like ViewModel que mantém o MediaController conectado ao MoonlightPlaybackService.
 * Compartilhado entre MusicScreen e PlayerScreen via viewModel() com escopo da Activity.
 */
class PlaybackViewModel(application: Application) : AndroidViewModel(application) {

    private val _state = MutableStateFlow(PlaybackState())
    val state: StateFlow<PlaybackState> = _state

    /** Separada de [state] de propósito: muda 4x por segundo e só a barra e a letra precisam dela. */
    private val _position = MutableStateFlow(0L)
    val position: StateFlow<Long> = _position

    /** Próximas da fila, para a seção "A seguir". */
    private val _upNext = MutableStateFlow<List<MediaItem>>(emptyList())
    val upNext: StateFlow<List<MediaItem>> = _upNext

    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var controller: MediaController? = null

    // Histórico de reprodução musical (não aplicável a rádio — sem faixa fixa).
    private val historyRepo: MusicHistoryRepository by lazy {
        MusicHistoryRepository(MoonlightDatabase.get(getApplication<Application>().applicationContext).musicHistoryDao())
    }

    private val scrobbleSettings: ScrobbleSettings by lazy {
        ScrobbleSettings(getApplication<Application>().applicationContext)
    }
    private var cachedScrobbleConfig: ScrobbleConfig = ScrobbleConfig()

    init {
        connectController()
        viewModelScope.launch { scrobbleSettings.config.collect { cachedScrobbleConfig = it } }
        // Posição 4x por segundo (letra sincronizada precisa); scrobble conta 1x por segundo.
        viewModelScope.launch {
            var ticks = 0
            while (true) {
                delay(250)
                val c = controller ?: continue
                if (c.isPlaying) {
                    _position.value = c.currentPosition
                    val d = c.duration.coerceAtLeast(0)
                    if (d != _state.value.durationMs) _state.value = _state.value.copy(durationMs = d)
                    if (++ticks % 4 == 0) advanceScrobbleTracker(_state.value)
                }
            }
        }
    }

    private fun connectController() {
        val ctx = getApplication<Application>().applicationContext
        val token = SessionToken(ctx,
            ComponentName(ctx, MoonlightPlaybackService::class.java))
        controllerFuture = MediaController.Builder(ctx, token).buildAsync()
        controllerFuture!!.addListener({
            controller = controllerFuture!!.get()
            controller?.addListener(playerListener)
            controller?.let { c ->
                val m = c.mediaMetadata
                _state.value = _state.value.copy(
                    shuffleEnabled = c.shuffleModeEnabled,
                    repeatMode = c.repeatMode,
                    title = m.title?.toString() ?: "",
                    artist = m.artist?.toString() ?: "",
                    albumArtUri = m.artworkUri?.toString(),
                    uri = c.currentMediaItem?.mediaId ?: "",
                    isPlaying = c.isPlaying,
                    durationMs = c.duration.coerceAtLeast(0)
                )
                _position.value = c.currentPosition
                refreshQueue()
                pending?.invoke(c)
                pending = null
            }
        }, ctx.mainExecutor)
    }

    // Toque dado antes de o serviço terminar de conectar: guarda e executa quando conectar.
    private var pending: ((MediaController) -> Unit)? = null
    private fun withController(action: (MediaController) -> Unit) {
        controller?.let(action) ?: run { pending = action }
    }

    private fun refreshQueue() {
        val c = controller ?: return
        val out = mutableListOf<MediaItem>()
        val t = c.currentTimeline
        var i = c.currentMediaItemIndex
        while (out.size < 20 && !t.isEmpty) {
            i = t.getNextWindowIndex(i, Player.REPEAT_MODE_OFF, c.shuffleModeEnabled)
            if (i == androidx.media3.common.C.INDEX_UNSET) break
            out += c.getMediaItemAt(i)
        }
        _upNext.value = out
    }

    /** Pula para uma faixa mostrada em "A seguir". */
    fun playFromQueue(item: MediaItem) = withController { c ->
        val i = (0 until c.mediaItemCount).firstOrNull { c.getMediaItemAt(it) == item }
            ?: (0 until c.mediaItemCount).firstOrNull { c.getMediaItemAt(it).mediaId == item.mediaId } ?: return@withController
        c.seekTo(i, 0L); c.play()
    }

    private val playerListener = object : Player.Listener {
        override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) = refreshQueue()
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val item = mediaItem ?: return
            _state.value = _state.value.copy(uri = item.mediaId, durationMs = 0, error = null)
            _position.value = 0
            refreshQueue()
            val m = item.mediaMetadata
            if (!_state.value.isRadio && item.mediaId.isNotBlank()) viewModelScope.launch {
                historyRepo.record(
                    title = m.title?.toString() ?: "", artist = m.artist?.toString() ?: "",
                    uri = item.mediaId, albumArtUri = m.artworkUri?.toString()
                )
            }
        }
        override fun onPlayerError(error: PlaybackException) {
            val cause = generateSequence<Throwable>(error) { it.cause }.last()
            _state.value = _state.value.copy(
                isLoading = false, isPlaying = false,
                error = cause.message?.take(140) ?: "Não consegui tocar esta faixa"
            )
        }
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _state.value = _state.value.copy(
                isPlaying = isPlaying, isLoading = _state.value.isLoading && !isPlaying,
                error = if (isPlaying) null else _state.value.error
            )
        }
        override fun onPlaybackStateChanged(state: Int) {
            _state.value = _state.value.copy(
                isLoading = state == Player.STATE_BUFFERING
            )
        }
        override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
            _state.value = _state.value.copy(shuffleEnabled = shuffleModeEnabled)
            refreshQueue()
        }
        override fun onRepeatModeChanged(repeatMode: Int) {
            _state.value = _state.value.copy(repeatMode = repeatMode)
        }
        override fun onMediaMetadataChanged(metadata: MediaMetadata) {
            val title = metadata.title?.toString() ?: ""
            val artist = metadata.artist?.toString() ?: ""
            _state.value = _state.value.copy(
                title = title,
                artist = artist,
                albumArtUri = metadata.artworkUri?.toString()
            )
            resetScrobbleTrackerIfNewTrack(
                title = title,
                artist = artist,
                album = metadata.albumTitle?.toString(),
                isRadio = _state.value.isRadio
            )
        }
    }

    /** Toca uma faixa só (local, stream, rádio ou YouTube Music). */
    fun play(uri: String, title: String, artist: String = "", albumArtUri: String? = null, isRadio: Boolean = false) {
        _state.value = _state.value.copy(isRadio = isRadio)
        start(listOf(playableItem(uri, title, artist, albumArtUri)), 0)
        resetScrobbleTrackerIfNewTrack(title = title, artist = artist, album = null, isRadio = isRadio)
    }

    /** Toca uma fila a partir de [startIndex]; o fade entre faixas depende de haver próxima. */
    fun playQueue(items: List<MediaItem>, startIndex: Int = 0) {
        if (items.isEmpty()) return
        _state.value = _state.value.copy(isRadio = false)
        start(items, startIndex)
    }

    private fun start(items: List<MediaItem>, index: Int) {
        val first = items[index]
        _state.value = _state.value.copy(
            title = first.mediaMetadata.title?.toString() ?: "",
            artist = first.mediaMetadata.artist?.toString() ?: "",
            albumArtUri = first.mediaMetadata.artworkUri?.toString(),
            uri = first.mediaId, isLoading = true, error = null, durationMs = 0
        )
        _position.value = 0
        withController { c ->
            c.setMediaItems(items, index, 0L)
            c.prepare()
            c.play()
        }
    }

    fun retry() = withController { it.prepare(); it.play() }

    fun togglePause() {
        val c = controller ?: return
        if (c.playerError != null) { retry(); return }
        if (c.isPlaying) c.pause() else c.play()
    }

    fun seekTo(positionMs: Long) {
        _position.value = positionMs
        controller?.seekTo(positionMs)
    }

    fun seekForward()  { controller?.seekForward() }
    fun seekBack()     { controller?.seekBack() }
    fun skipNext()     { controller?.seekToNextMediaItem() }
    fun skipPrev()     { controller?.seekToPreviousMediaItem() }
    fun stop()         { controller?.stop() }

    /** Alterna o modo embaralhar (recurso nativo do ExoPlayer/MediaController). */
    fun toggleShuffle() {
        val c = controller ?: return
        c.shuffleModeEnabled = !c.shuffleModeEnabled
    }

    fun setShuffleEnabled(enabled: Boolean) {
        withController { it.shuffleModeEnabled = enabled }
    }

    /** Alterna entre OFF -> ALL -> ONE -> OFF (recurso nativo do ExoPlayer/MediaController). */
    fun cycleRepeatMode() {
        val c = controller ?: return
        c.repeatMode = when (c.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
    }

    // ── Scrobble (Last.fm + ListenBrainz) ──────────────────────────────
    // Ver data/LastFmApi.kt, data/ListenBrainzApi.kt, data/ScrobbleSettings.kt
    // e docs/MOCHY_MUSIC_COMPARISON.md. Regra oficial de elegibilidade
    // (idêntica nas duas plataformas): a faixa precisa ter mais de 30s, e
    // ter sido efetivamente REPRODUZIDA (não cronômetro de parede — pausas
    // e buscas não contam) por pelo menos metade de sua duração ou 4
    // minutos, o que ocorrer primeiro.

    private data class ScrobbleTrack(
        val key: String,
        val title: String,
        val artist: String,
        val album: String?,
        val startedAtEpochSec: Long,
        var playedMs: Long = 0L,
        var submitted: Boolean = false
    )

    private var scrobbleTrack: ScrobbleTrack? = null

    private fun resetScrobbleTrackerIfNewTrack(title: String, artist: String, album: String?, isRadio: Boolean) {
        if (isRadio || title.isBlank()) {
            scrobbleTrack = null
            return
        }
        val key = "$title|$artist"
        if (scrobbleTrack?.key == key) return
        scrobbleTrack = ScrobbleTrack(
            key = key,
            title = title,
            artist = artist,
            album = album,
            startedAtEpochSec = System.currentTimeMillis() / 1000
        )
    }

    private fun advanceScrobbleTracker(state: PlaybackState) {
        val t = scrobbleTrack ?: return
        if (t.submitted || state.isRadio) return
        t.playedMs += 1000L
        val durationSec = state.durationMs / 1000
        if (durationSec <= 30) return  // regra oficial: faixa precisa ter mais de 30s
        val thresholdSec = minOf(durationSec / 2, 240L)
        if (t.playedMs / 1000 >= thresholdSec) {
            t.submitted = true
            submitScrobble(t)
        }
    }

    private fun submitScrobble(t: ScrobbleTrack) {
        val cfg = cachedScrobbleConfig
        if (!cfg.lastfmReady && !cfg.listenBrainzReady) return
        viewModelScope.launch(Dispatchers.IO) {
            if (cfg.lastfmReady) {
                runCatching {
                    LastFmApi.scrobble(
                        apiKey = cfg.lastfmApiKey,
                        apiSecret = cfg.lastfmApiSecret,
                        sessionKey = cfg.lastfmSessionKey!!,
                        artist = t.artist,
                        track = t.title,
                        album = t.album,
                        timestampSec = t.startedAtEpochSec
                    )
                }
            }
            if (cfg.listenBrainzReady) {
                runCatching {
                    ListenBrainzApi.submitListen(
                        token = cfg.listenBrainzToken!!,
                        artist = t.artist,
                        track = t.title,
                        album = t.album,
                        listenedAtSec = t.startedAtEpochSec
                    )
                }
            }
        }
    }

    override fun onCleared() {
        controller?.removeListener(playerListener)
        MediaController.releaseFuture(controllerFuture ?: return)
    }
}
