package com.moonlight.android.service

import android.app.PendingIntent
import android.content.Intent
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.moonlight.android.data.AppPrefs
import com.moonlight.android.data.AudioFx
import com.moonlight.android.data.online.OnlineMusic
import com.moonlight.android.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Reprodução em segundo plano: arquivos locais, streams e YouTube Music, com
 * fade entre faixas (ver CrossfadeEngine) e equalizador (ver AudioFx).
 */
@androidx.annotation.OptIn(UnstableApi::class)
class MoonlightPlaybackService : MediaSessionService() {

    private lateinit var player: ExoPlayer
    private lateinit var mediaSession: MediaSession
    private lateinit var crossfade: CrossfadeEngine
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var retriedUri: String? = null

    override fun onCreate() {
        super.onCreate()
        player = buildPlayer(primary = true)
        val tail = buildPlayer(primary = false)
        // Mesma sessão de áudio nos dois: o equalizador vale também durante o fade.
        tail.audioSessionId = player.audioSessionId
        AudioFx.attach(this, player.audioSessionId)

        crossfade = CrossfadeEngine(player, tail).also { it.start() }
        scope.launch { AppPrefs(this@MoonlightPlaybackService).fadeSeconds.collect { crossfade.fadeMs = it * 1000L } }

        player.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                // Link do YouTube venceu: busca um novo e tenta mais uma vez.
                val uri = player.currentMediaItem?.mediaId ?: return
                if (!OnlineMusic.isOnline(uri) || retriedUri == uri) return
                retriedUri = uri
                OnlineMusic.invalidate(uri)
                player.prepare()
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying) retriedUri = null
            }
        })

        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        mediaSession = MediaSession.Builder(this, player)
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

    private fun buildPlayer(primary: Boolean): ExoPlayer {
        val http = DefaultHttpDataSource.Factory().setAllowCrossProtocolRedirects(true)
        val data = ResolvingDataSource.Factory(DefaultDataSource.Factory(this, http), OnlineMusic.resolver)
        return ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(this).setDataSourceFactory(data))
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                /* handleAudioFocus= */ primary
            )
            .setHandleAudioBecomingNoisy(primary)   // pausa ao tirar o fone
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession = mediaSession

    override fun onTaskRemoved(rootIntent: Intent?) {
        if (!player.playWhenReady || player.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        crossfade.release()
        AudioFx.release()
        mediaSession.release()
        player.release()
        super.onDestroy()
    }
}
