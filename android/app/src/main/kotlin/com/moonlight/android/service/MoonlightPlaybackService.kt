package com.moonlight.android.service

import android.app.PendingIntent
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
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.moonlight.android.R
import com.moonlight.android.data.AppPrefs
import com.moonlight.android.data.AudioFx
import com.moonlight.android.data.online.MusicCatalog
import com.moonlight.android.data.online.OnlineMusic
import com.moonlight.android.ui.viewmodel.toMediaItem
import com.moonlight.android.ui.MainActivity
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
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var retries = 0
    private var lastFail = 0L
    private var skipped = 0

    override fun onCreate() {
        super.onCreate()
        player = buildPlayer()
        AudioFx.attach(this, player.audioSessionId)

        scope.launch { OnlineMusic.warmUp() }
        fade = FadeEngine(player, LoudnessReader(applicationContext, dataSource()), scope).also { it.start() }
        player.setShuffleOrder(QueueOrder())
        log = ListenLog(applicationContext, player, scope).also { it.start() }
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

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) { retries = 0 }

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
            override fun play() { fade.softPlay(); super.play() }
            override fun setPlayWhenReady(playWhenReady: Boolean) { if (playWhenReady) play() else pause() }
            override fun getPlayWhenReady() = super.getPlayWhenReady() && !fade.hushing
            override fun isPlaying() = super.isPlaying() && !fade.hushing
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

    /** Última música online da fila: acrescenta parecidas, para o som (e a transição) não acabar. */
    private var radioFor: String? = null
    private fun keepQueueGoing() {
        val uri = player.currentMediaItem?.mediaId ?: return
        if (player.hasNextMediaItem() || player.repeatMode != Player.REPEAT_MODE_OFF || !OnlineMusic.isOnline(uri) || radioFor == uri) return
        val id = OnlineMusic.videoIdOf(uri) ?: return
        radioFor = uri
        scope.launch {
            val more = runCatching { MusicCatalog.radio(id) }.getOrNull().orEmpty()
            val have = (0 until player.mediaItemCount).map { player.getMediaItemAt(it).mediaId }.toSet()
            if (player.currentMediaItem?.mediaId == uri)
                player.addMediaItems(more.filter { it.uri !in have }.take(25).map { it.toMediaItem() })
        }
    }

    private fun dataSource() = ResolvingDataSource.Factory(
        DefaultDataSource.Factory(this, DefaultHttpDataSource.Factory().setAllowCrossProtocolRedirects(true)), OnlineMusic.resolver
    )

    private fun buildPlayer(): ExoPlayer {
        return ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(this).setDataSourceFactory(dataSource()))
            // Começa com meio segundo carregado (o padrão espera 2,5 s) e guarda até
            // 4 min à frente: a música inteira desce e a próxima já entra na fila.
            .setLoadControl(DefaultLoadControl.Builder().setBufferDurationsMs(60_000, 240_000, 500, 1_500).build())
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

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession = mediaSession

    override fun onTaskRemoved(rootIntent: Intent?) {
        if (!player.playWhenReady || player.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        log.stop()
        scope.cancel()
        fade.release()
        AudioFx.release()
        mediaSession.release()
        player.release()
        super.onDestroy()
    }
}
