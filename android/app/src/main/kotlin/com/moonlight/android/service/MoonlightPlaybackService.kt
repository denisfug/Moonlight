package com.moonlight.android.service

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.DefaultAudioTrackBufferSizeProvider
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.moonlight.android.R
import com.moonlight.android.data.AppPrefs
import com.moonlight.android.data.AudioFx
import com.moonlight.android.data.MoonlightDatabase
import com.moonlight.android.data.online.Vibe
import com.moonlight.android.data.online.OnlineMusic
import com.moonlight.android.data.online.SteadySource
import com.moonlight.android.ui.components.isTv
import com.moonlight.android.ui.viewmodel.toMediaItem
import com.moonlight.android.ui.MainActivity
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Reprodução em segundo plano: arquivos locais, streams e YouTube Music, com
 * passagem suave entre faixas (ver FadeEngine) e equalizador (ver AudioFx).
 */
@androidx.annotation.OptIn(UnstableApi::class)
class MoonlightPlaybackService : MediaSessionService() {

    private lateinit var player: ExoPlayer
    private lateinit var mediaSession: MediaSession
    private lateinit var fade: FadeEngine
    private lateinit var log: ListenLog
    private lateinit var memory: QueueMemory
    /** Pessoa fechou o app: a partir daqui a notificação pode sair. */
    private var closing = false
    private val tv by lazy { isTv() }
    // Um pedido que falha aqui nunca pode derrubar a música nem o app.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate + CoroutineExceptionHandler { _, e -> Log.w("Moonlight", "serviço", e) })
    private var retries = 0
    private var lastFail = 0L
    private var skipped = 0

    override fun onCreate() {
        super.onCreate()
        player = buildPlayer()
        AudioFx.attach(this, player.audioSessionId)

        scope.launch { OnlineMusic.warmUp() }
        scope.launch {
            val old = MoonlightDatabase.get(applicationContext).musicHistoryDao().since(System.currentTimeMillis() - 6 * 60 * 60 * 1000L)
            old.forEach { heard.putIfAbsent(it.uri, Vibe.song(it.title)) }
        }
        scope.launch { com.moonlight.android.data.Taste.loved(applicationContext) }
        fade = FadeEngine(player, LoudnessReader(applicationContext, dataSource()), scope).also { it.start() }
        player.setShuffleOrder(QueueOrder())
        log = ListenLog(applicationContext, player, scope).also { it.start() }
        memory = QueueMemory(applicationContext, player, scope).also { it.start(); it.restore() }
        scope.launch { AppPrefs(this@MoonlightPlaybackService).autoMix.collect { fade.enabled = it } }

        player.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                // Link vencido ou recusado: pega outro e continua do mesmo ponto. Se nem
                // assim tocar, passa para a próxima em vez de parar tudo.
                val uri = player.currentMediaItem?.mediaId ?: return
                Log.w("OnlineMusic", "parou em ${player.currentPosition} ms, tentativa $retries: ${generateSequence<Throwable>(error) { it.cause }.last().message}")
                if (!OnlineMusic.isOnline(uri)) return
                val now = android.os.SystemClock.elapsedRealtime()
                if (now - lastFail > 60_000) retries = 0
                lastFail = now
                if (retries < 3) {
                    retries++
                    OnlineMusic.invalidate(uri)
                    player.prepare()
                } else if (skipped < 2 && player.hasNextMediaItem()) {
                    skipped++
                    player.seekToNextMediaItem()
                    player.prepare()
                    player.play()
                }
            }

            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_BUFFERING && player.currentPosition > 1000) Log.w("OnlineMusic", "esperando som em ${player.currentPosition} ms")
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                retries = 0
                mediaItem?.let { heard[it.mediaId] = Vibe.song(it.mediaMetadata.title?.toString().orEmpty()) }
                if (player.playWhenReady) keepQueueGoing()
            }

            // Já ao escolher: a fila aparece pronta enquanto a primeira ainda carrega.
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) { if (playWhenReady) keepQueueGoing() }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying) { skipped = 0; keepQueueGoing(); prefetchNext() }
            }
        })

        // A luazinha do app na barra do celular, no lugar do ícone padrão.
        setMediaNotificationProvider(DefaultMediaNotificationProvider.Builder(this).build().apply { setSmallIcon(R.drawable.ic_notification) })
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        // Os botões do app, da notificação e do fone passam por aqui: pausa e volta suaves.
        val gentle = object : androidx.media3.common.ForwardingPlayer(player) {
            override fun pause() = fade.softPause { super.pause() }
            override fun play() { closing = false; if (playbackState == Player.STATE_IDLE && mediaItemCount > 0) prepare(); fade.softPlay(); super.play() }
            override fun setPlayWhenReady(playWhenReady: Boolean) { if (playWhenReady) play() else pause() }
            override fun getPlayWhenReady() = super.getPlayWhenReady() && !fade.hushing
            override fun isPlaying() = super.isPlaying() && !fade.hushing
            override fun setMediaItems(mediaItems: MutableList<MediaItem>, startIndex: Int, startPositionMs: Long) { super.setMediaItems(mediaItems, startIndex, startPositionMs); reshuffle() }
            override fun setMediaItems(mediaItems: MutableList<MediaItem>, resetPosition: Boolean) { super.setMediaItems(mediaItems, resetPosition); reshuffle() }
            override fun setShuffleModeEnabled(shuffleModeEnabled: Boolean) {
                if (shuffleModeEnabled && !player.shuffleModeEnabled) reshuffle(true)
                super.setShuffleModeEnabled(shuffleModeEnabled)
            }
        }
        mediaSession = MediaSession.Builder(this, gentle)
            .setSessionActivity(open)
            .setCallback(object : MediaSession.Callback {
                // O MediaController pode chegar aqui sem a URI; o mediaId sempre a carrega.
                override fun onAddMediaItems(
                    mediaSession: MediaSession,
                    controller: MediaSession.ControllerInfo,
                    mediaItems: MutableList<MediaItem>
                ): ListenableFuture<MutableList<MediaItem>> = Futures.immediateFuture(
                    mediaItems.map {
                        if (it.localConfiguration == null) it.buildUpon().setUri(it.mediaId).build() else it
                    }.toMutableList()
                )
            })
            .build()
    }

    /** Com a atual já tocando, deixa pronto o link da próxima. */
    private fun prefetchNext() {
        val i = player.nextMediaItemIndex
        if (i != C.INDEX_UNSET) player.getMediaItemAt(i).mediaId.let { scope.launch { OnlineMusic.prefetch(it) } }
    }

    /** O que tocou nas últimas horas: vai para o fim do aleatório e fica fora das parecidas. mediaId → nome limpo. */
    private val heard = LinkedHashMap<String, String>()

    /** Sorteia de novo a partir da atual. Nada fica para trás: todas as outras vêm depois. */
    private fun reshuffle(force: Boolean = false) {
        val n = player.mediaItemCount
        if (n < 2 || !(force || player.shuffleModeEnabled)) return
        val items = (0 until n).map { player.getMediaItemAt(it) }
        player.setShuffleOrder(QueueOrder(QueueOrder.smart(items.map { it.mediaMetadata.artist?.toString().orEmpty() }, player.currentMediaItemIndex, { items[it].mediaId in heard })))
    }

    /** Quantas ainda vêm, contando no máximo até [max]. */
    private fun left(max: Int): Int {
        val t = player.currentTimeline
        var i = player.currentMediaItemIndex
        for (n in 0 until max) { i = if (t.isEmpty) C.INDEX_UNSET else t.getNextWindowIndex(i, Player.REPEAT_MODE_OFF, player.shuffleModeEnabled); if (i == C.INDEX_UNSET) return n }
        return max
    }

    /** Fila no fim: acrescenta músicas na mesma vibe da atual, para o som (e a transição) não acabar. */
    private var looking = false
    private fun keepQueueGoing() {
        val item = player.currentMediaItem ?: return
        val m = item.mediaMetadata
        val artist = m.artist?.toString().orEmpty()
        if (looking || player.repeatMode != Player.REPEAT_MODE_OFF || player.isCurrentMediaItemLive || artist.startsWith("Ao vivo") || left(2) >= 2) return
        looking = true
        scope.launch {
            try {
                val have = (0 until player.mediaItemCount).map { player.getMediaItemAt(it) }
                val more = Vibe.like(item.mediaId, m.title?.toString().orEmpty(), artist, have.map { it.mediaId }.toSet() + heard.keys,
                    have.map { Vibe.song(it.mediaMetadata.title?.toString().orEmpty()) }.toSet() + heard.values).take(20)
                if (more.isEmpty() || player.currentMediaItem?.mediaId != item.mediaId) return@launch
                val t = player.currentTimeline
                val order = generateSequence(t.getFirstWindowIndex(true)) { i -> t.getNextWindowIndex(i, Player.REPEAT_MODE_OFF, true) }.takeWhile { it != C.INDEX_UNSET }.toList()
                val n = player.mediaItemCount
                player.addMediaItems(more.map { it.toMediaItem() })
                // No aleatório elas também entram no fim, da mais parecida para a menos.
                if (order.size == n) player.setShuffleOrder(QueueOrder(order + (n until n + more.size)))
                prefetchNext()
            } finally { looking = false }
        }
    }

    private fun dataSource() = DefaultDataSource.Factory(this, SteadySource.Factory(DefaultHttpDataSource.Factory().setAllowCrossProtocolRedirects(true)))

    /** Um segundo ou mais de som já entregue ao aparelho: com outros apps pesando o processador, não picota. */
    private fun renderers() = object : DefaultRenderersFactory(this) {
        override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean): AudioSink =
            DefaultAudioSink.Builder(context).setEnableFloatOutput(enableFloatOutput).setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                .setAudioTrackBufferSizeProvider(DefaultAudioTrackBufferSizeProvider.Builder().setMinPcmBufferDurationUs(1_000_000).setMaxPcmBufferDurationUs(2_000_000).build()).build()
    }

    private fun buildPlayer(): ExoPlayer {
        return ExoPlayer.Builder(this, renderers())
            .setMediaSourceFactory(DefaultMediaSourceFactory(this).setDataSourceFactory(dataSource()))
            // Começa com meio segundo carregado (o padrão espera 2,5 s) e guarda até
            // 4 min à frente: a música inteira desce e a próxima já entra na fila.
            // Se faltar no meio, junta 5 s antes de voltar, para não parar de novo logo depois.
            .setLoadControl(DefaultLoadControl.Builder().setBufferDurationsMs(60_000, 240_000, 500, 5_000).build())
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                /* handleAudioFocus= */ true
            )
            .setHandleAudioBecomingNoisy(true)   // pausa ao tirar o fone
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession {
        // App reaberto antes de este serviço terminar de sair: a fila volta do arquivo.
        if (closing) { closing = false; memory.restore() }
        return mediaSession
    }

    /**
     * Pausada, a música segue na barra do celular: sem isto o Android tira o serviço do
     * primeiro plano na hora, encerra o app logo depois e a fila some. Na TV nada fica por trás.
     */
    override fun onUpdateNotification(session: MediaSession, startInForegroundRequired: Boolean) =
        super.onUpdateNotification(session, startInForegroundRequired || (!tv && !closing && player.mediaItemCount > 0))

    /** Fechou o app nos recentes: guarda onde estava, para e tira a notificação. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        memory.freeze()
        closing = true
        player.pause()
        player.clearMediaItems()
        stopSelf()
    }

    override fun onDestroy() {
        log.stop()
        memory.freeze()
        scope.cancel()
        fade.release()
        AudioFx.release()
        mediaSession.release()
        player.release()
        super.onDestroy()
    }
}
