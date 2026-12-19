package com.moonlight.android.ui.viewmodel

import android.app.Application
import android.content.ComponentName
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import com.moonlight.android.data.EqualizerController
import com.moonlight.android.data.MoonlightDatabase
import com.moonlight.android.data.MusicHistoryRepository
import com.moonlight.android.service.MoonlightPlaybackService
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

data class PlaybackState(
    val title: String = "",
    val artist: String = "",
    val albumArtUri: String? = null,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val isRadio: Boolean = false,       // rádio = live, sem seek
    val isLoading: Boolean = false,
)

/**
 * Singleton-like ViewModel que mantém o MediaController conectado ao MoonlightPlaybackService.
 * Compartilhado entre MusicScreen, RadioScreen e PlayerScreen via viewModel() com escopo da Activity.
 */
class PlaybackViewModel(application: Application) : AndroidViewModel(application) {

    private val _state = MutableStateFlow(PlaybackState())
    val state: StateFlow<PlaybackState> = _state

    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var controller: MediaController? = null

    // Histórico de reprodução musical (não aplicável a rádio — sem faixa fixa).
    private val historyRepo: MusicHistoryRepository by lazy {
        MusicHistoryRepository(MoonlightDatabase.get(getApplication<Application>().applicationContext).musicHistoryDao())
    }

    init {
        connectController()
        // Poll position a cada segundo enquanto tocando
        viewModelScope.launch {
            while (true) {
                delay(1000)
                val c = controller ?: continue
                if (c.isPlaying) {
                    _state.value = _state.value.copy(
                        positionMs = c.currentPosition,
                        durationMs = c.duration.coerceAtLeast(0)
                    )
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
        }, ctx.mainExecutor)
    }

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _state.value = _state.value.copy(isPlaying = isPlaying, isLoading = false)
        }
        override fun onPlaybackStateChanged(state: Int) {
            _state.value = _state.value.copy(
                isLoading = state == Player.STATE_BUFFERING
            )
        }
        override fun onMediaMetadataChanged(metadata: MediaMetadata) {
            _state.value = _state.value.copy(
                title = metadata.title?.toString() ?: "",
                artist = metadata.artist?.toString() ?: "",
                albumArtUri = metadata.artworkUri?.toString()
            )
        }
    }

    /** Toca uma faixa local ou URL de rádio/stream. */
    fun play(uri: String, title: String, artist: String = "", albumArtUri: String? = null, isRadio: Boolean = false) {
        val c = controller ?: return
        val mediaItem = MediaItem.Builder()
            .setUri(uri)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setArtist(artist)
                    .setArtworkUri(albumArtUri?.let { android.net.Uri.parse(it) })
                    .build()
            )
            .build()
        c.setMediaItem(mediaItem)
        c.prepare()
        c.play()
        _state.value = PlaybackState(
            title = title,
            artist = artist,
            albumArtUri = albumArtUri,
            isPlaying = true,
            isRadio = isRadio,
            isLoading = true
        )
        if (!isRadio) {
            viewModelScope.launch {
                historyRepo.record(title = title, artist = artist, uri = uri, albumArtUri = albumArtUri)
            }
        }
    }

    /** Toca uma lista de faixas (álbum / playlist). */
    fun playQueue(items: List<MediaItem>, startIndex: Int = 0) {
        val c = controller ?: return
        c.setMediaItems(items, startIndex, 0L)
        c.prepare()
        c.play()
        _state.value = _state.value.copy(isPlaying = true, isLoading = true)
    }

    fun togglePause() {
        val c = controller ?: return
        if (c.isPlaying) c.pause() else c.play()
    }

    fun seekTo(positionMs: Long) {
        controller?.seekTo(positionMs)
    }

    fun seekForward()  { controller?.seekForward() }
    fun seekBack()     { controller?.seekBack() }
    fun skipNext()     { controller?.seekToNextMediaItem() }
    fun skipPrev()     { controller?.seekToPreviousMediaItem() }
    fun stop()         { controller?.stop() }

    // ── Equalizador nativo (android.media.audiofx.Equalizer) ──────────
    // Ver data/EqualizerController.kt e docs/MOCHY_MUSIC_COMPARISON.md.
    // Sem persistência entre reinícios do app ainda (próximo passo).

    private var equalizer: EqualizerController? = null

    private val _eqBands = MutableStateFlow<List<EqualizerController.Band>>(emptyList())
    val eqBands: StateFlow<List<EqualizerController.Band>> = _eqBands

    private val _eqEnabled = MutableStateFlow(false)
    val eqEnabled: StateFlow<Boolean> = _eqEnabled

    var eqLevelRangeMb: Pair<Int, Int> = 0 to 0
        private set

    /** Garante um EqualizerController válido para o audioSessionId atual (recria se mudou). */
    private fun ensureEqualizer(): EqualizerController? {
        // MediaController (Media3 session) não expõe audioSessionId — o id vem do
        // ExoPlayer real dentro do MoonlightPlaybackService, no mesmo processo.
        val sessionId = MoonlightPlaybackService.audioSessionId.value
        if (sessionId == 0 || sessionId == androidx.media3.common.C.AUDIO_SESSION_ID_UNSET) return null
        if (equalizer == null || equalizer?.sessionId != sessionId) {
            equalizer?.release()
            equalizer = runCatching { EqualizerController(sessionId) }.getOrNull()
        }
        return equalizer
    }

    /** Chamar ao abrir a UI do equalizador — popula o estado atual (ou vazio se indisponível). */
    fun refreshEqualizer() {
        val eq = ensureEqualizer()
        if (eq == null) {
            _eqBands.value = emptyList()
            return
        }
        eqLevelRangeMb = eq.levelRangeMb
        _eqBands.value = eq.bands()
        _eqEnabled.value = eq.enabled
    }

    fun setEqualizerBand(index: Int, levelMb: Int) {
        val eq = ensureEqualizer() ?: return
        eq.setBandLevel(index, levelMb)
        _eqBands.value = eq.bands()
    }

    fun setEqualizerEnabled(enabled: Boolean) {
        val eq = ensureEqualizer() ?: return
        eq.enabled = enabled
        _eqEnabled.value = enabled
    }

    override fun onCleared() {
        equalizer?.release()
        controller?.removeListener(playerListener)
        MediaController.releaseFuture(controllerFuture ?: return)
    }
}
