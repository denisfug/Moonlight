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
import com.moonlight.android.data.online.OnlineTrack
import com.moonlight.android.data.online.Vibe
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

    init {
        connectController()
        // Posição 4x por segundo: a letra sincronizada precisa.
        viewModelScope.launch {
            while (true) {
                delay(250)
                val c = controller ?: continue
                if (c.isPlaying) {
                    _position.value = c.currentPosition
                    val d = c.duration.coerceAtLeast(0)
                    if (d != _state.value.durationMs) _state.value = _state.value.copy(durationMs = d)
                }
            }
        }
    }

    /** Música que voltou pausada ainda não foi carregada: a duração vem da anotada. */
    private fun length(c: MediaController): Long =
        if (c.playbackState != Player.STATE_IDLE) c.duration.coerceAtLeast(0)
        else com.moonlight.android.service.QueueMemory.length(getApplication(), c.currentMediaItem?.mediaId.orEmpty())

    private var cleared = false
    private var tries = 0
    private fun connectController() {
        val ctx = getApplication<Application>().applicationContext
        val token = SessionToken(ctx,
            ComponentName(ctx, MoonlightPlaybackService::class.java))
        controllerFuture = MediaController.Builder(ctx, token).buildAsync()
        controllerFuture!!.addListener({
            // Cancelada (app fechando) ou recusada pelo sistema: tentar de novo, nunca derrubar o app.
            controller = runCatching { controllerFuture!!.get() }.getOrElse {
                if (!cleared && tries++ < 3) viewModelScope.launch { delay(800); connectController() }
                null
            }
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
                    durationMs = length(c)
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

    /** Quantas a pessoa pôs na fila e ainda não tocaram: a próxima entra depois delas. */
    private var queued = 0
    private var lastIndex = 0

    /** Toca depois da atual, na ordem em que foi pedido. */
    fun enqueue(item: MediaItem) = withController { c ->
        if (c.mediaItemCount == 0) playQueue(listOf(item))
        else { c.addMediaItem((c.currentMediaItemIndex + 1 + queued).coerceAtMost(c.mediaItemCount), item); queued++ }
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
            val index = controller?.currentMediaItemIndex ?: 0
            queued = if (index == lastIndex + 1) (queued - 1).coerceAtLeast(0) else 0
            lastIndex = index
            val item = mediaItem ?: return
            _state.value = _state.value.copy(uri = item.mediaId, durationMs = controller?.let(::length) ?: 0, error = null)
            // Não é sempre zero: a fila guardada volta no meio da música.
            _position.value = controller?.currentPosition?.coerceAtLeast(0) ?: 0
            refreshQueue()
        }
        override fun onPlayerError(error: PlaybackException) {
            val cause = generateSequence<Throwable>(error) { it.cause }.last()
            _state.value = _state.value.copy(
                isLoading = false, isPlaying = false,
                error = when {
                    "Response code: 4" in cause.message.orEmpty() -> "O link desta música foi recusado. Pegando outro..."
                    else -> cause.message?.take(140) ?: "Não consegui tocar esta faixa"
                }
            )
        }
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (isPlaying && android.os.SystemClock.elapsedRealtime() < hush) return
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
        }
    }

    /** Toca uma faixa só (local, stream, rádio ou YouTube Music). */
    fun play(uri: String, title: String, artist: String = "", albumArtUri: String? = null, isRadio: Boolean = false) {
        _state.value = _state.value.copy(isRadio = isRadio)
        start(listOf(playableItem(uri, title, artist, albumArtUri)), 0)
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
        queued = 0; lastIndex = index
        withController { c ->
            c.setMediaItems(items, index, 0L)
            c.prepare()
            c.play()
        }
    }

    private val _finding = MutableStateFlow(false)
    val finding: StateFlow<Boolean> = _finding

    /** Troca o que vem depois da atual por músicas na mesma vibe dela. */
    fun playSimilar() {
        val s = _state.value
        if (_finding.value || !s.hasTrack || s.isRadio) return
        _finding.value = true
        viewModelScope.launch {
            val list = Vibe.like(s.uri, s.title, s.artist, setOf(s.uri)).take(25)
            _finding.value = false
            val c = controller ?: return@launch
            if (list.isEmpty()) { _state.value = _state.value.copy(error = "Não achei parecidas agora. Confira a internet."); return@launch }
            if (c.currentMediaItem?.mediaId != s.uri) return@launch
            c.shuffleModeEnabled = false
            c.removeMediaItems(c.currentMediaItemIndex + 1, c.mediaItemCount)
            c.addMediaItems(list.map { it.toMediaItem() })
            queued = 0
        }
    }

    /** Aleatório inteligente: nova sequência na vibe do gosto da pessoa. [local] cobre quem está sem internet. */
    fun smartShuffle(local: List<LocalTrack>, onReady: (Boolean) -> Unit) {
        if (_finding.value) return
        _finding.value = true
        viewModelScope.launch {
            val spare = local.map { com.moonlight.android.data.Loved(it.title, it.artist, it.uri.toString(), it.albumArtUri?.toString()) }
            val list = runCatching { com.moonlight.android.data.ForYou.shuffle(getApplication(), spare) }.getOrDefault(emptyList())
            _finding.value = false
            if (list.isNotEmpty()) { setShuffleEnabled(false); playQueue(list.map { it.toMediaItem() }) }
            else if (local.isNotEmpty()) { setShuffleEnabled(true); playQueue(local.map { it.toMediaItem() }, local.indices.random()) }
            onReady(list.isNotEmpty() || local.isNotEmpty())
        }
    }

    fun retry() = withController { it.prepare(); it.play() }

    private var hush = 0L

    fun pause() { controller?.pause() }

    fun togglePause() {
        val c = controller ?: return
        if (c.playerError != null) { retry(); return }
        // O botão muda na hora; o som some aos poucos no serviço.
        if (_state.value.isPlaying) {
            hush = android.os.SystemClock.elapsedRealtime() + 900
            _state.value = _state.value.copy(isPlaying = false); c.pause()
        } else {
            hush = 0
            if (c.isPlaying) _state.value = _state.value.copy(isPlaying = true)
            c.play()
        }
    }

    fun seekTo(positionMs: Long) {
        _position.value = positionMs
        controller?.seekTo(positionMs)
    }

    /** Quanto da música já está guardado à frente; o fim da faixa conta como folga. */
    fun ahead(): Long { val c = controller ?: return 0; return if (c.duration > 0 && c.bufferedPosition >= c.duration - 1500) Long.MAX_VALUE else c.totalBufferedDuration }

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

    override fun onCleared() {
        cleared = true
        controller?.removeListener(playerListener)
        MediaController.releaseFuture(controllerFuture ?: return)
    }
}
