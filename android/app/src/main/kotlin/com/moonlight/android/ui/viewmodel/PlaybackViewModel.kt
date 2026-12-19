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
import com.moonlight.android.data.EqualizerPrefs
import com.moonlight.android.data.EqualizerSettings
import com.moonlight.android.data.LastFmApi
import com.moonlight.android.data.ListenBrainzApi
import com.moonlight.android.data.MoonlightDatabase
import com.moonlight.android.data.MusicHistoryRepository
import com.moonlight.android.data.ScrobbleConfig
import com.moonlight.android.data.ScrobbleSettings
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
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val isRadio: Boolean = false,       // rádio = live, sem seek
    val isLoading: Boolean = false,
    val shuffleEnabled: Boolean = false,
    val repeatMode: Int = Player.REPEAT_MODE_OFF,  // OFF, ONE ou ALL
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

    // Persistência do equalizador e configuração de scrobble (DataStore).
    private val equalizerSettings: EqualizerSettings by lazy {
        EqualizerSettings(getApplication<Application>().applicationContext)
    }
    private val scrobbleSettings: ScrobbleSettings by lazy {
        ScrobbleSettings(getApplication<Application>().applicationContext)
    }
    private var cachedEqPrefs: EqualizerPrefs = EqualizerPrefs()
    private var cachedScrobbleConfig: ScrobbleConfig = ScrobbleConfig()

    init {
        connectController()
        viewModelScope.launch { equalizerSettings.prefs.collect { cachedEqPrefs = it } }
        viewModelScope.launch { scrobbleSettings.config.collect { cachedScrobbleConfig = it } }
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
                    advanceScrobbleTracker(_state.value)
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
                _state.value = _state.value.copy(
                    shuffleEnabled = c.shuffleModeEnabled,
                    repeatMode = c.repeatMode
                )
            }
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
        override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
            _state.value = _state.value.copy(shuffleEnabled = shuffleModeEnabled)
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
        resetScrobbleTrackerIfNewTrack(title = title, artist = artist, album = null, isRadio = isRadio)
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

    /** Alterna o modo embaralhar (recurso nativo do ExoPlayer/MediaController). */
    fun toggleShuffle() {
        val c = controller ?: return
        c.shuffleModeEnabled = !c.shuffleModeEnabled
    }

    fun setShuffleEnabled(enabled: Boolean) {
        controller?.shuffleModeEnabled = enabled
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
            // Reaplica as configurações salvas (DataStore) ao criar um novo controller.
            equalizer?.let { eq ->
                eq.enabled = cachedEqPrefs.enabled
                cachedEqPrefs.levels.forEach { (idx, lvl) ->
                    runCatching { eq.setBandLevel(idx, lvl) }
                }
            }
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
        val snapshot = cachedEqPrefs.levels
        viewModelScope.launch { equalizerSettings.setBandLevel(index, levelMb, snapshot) }
    }

    fun setEqualizerEnabled(enabled: Boolean) {
        val eq = ensureEqualizer() ?: return
        eq.enabled = enabled
        _eqEnabled.value = enabled
        viewModelScope.launch { equalizerSettings.setEnabled(enabled) }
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
        equalizer?.release()
        controller?.removeListener(playerListener)
        MediaController.releaseFuture(controllerFuture ?: return)
    }
}
