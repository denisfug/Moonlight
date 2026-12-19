package com.moonlight.android.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Background audio/video playback service.
 * Keeps ExoPlayer alive when the user switches apps, navigates back, or locks the screen.
 * Receives MediaController commands from the UI via MediaSession.
 */
class MoonlightPlaybackService : MediaSessionService() {

    private lateinit var player: ExoPlayer
    private lateinit var mediaSession: MediaSession

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()

        player = ExoPlayer.Builder(this)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                /* handleAudioFocus= */ true
            )
            .setHandleAudioBecomingNoisy(true)   // pause on headphone unplug
            .build()

        // Expõe o audioSessionId (processo único com a UI) para o equalizador
        // nativo — ver ui/viewmodel/PlaybackViewModel.kt e data/EqualizerController.kt.
        player.addAnalyticsListener(object : AnalyticsListener {
            override fun onAudioSessionIdChanged(eventTime: AnalyticsListener.EventTime, audioSessionId: Int) {
                _audioSessionId.value = audioSessionId
            }
        })
        _audioSessionId.value = player.audioSessionId

        mediaSession = MediaSession.Builder(this, player)
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession = mediaSession

    override fun onDestroy() {
        mediaSession.release()
        player.release()
        super.onDestroy()
    }

    private fun createNotificationChannel() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                getString(com.moonlight.android.R.string.notification_channel_playback),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(com.moonlight.android.R.string.notification_channel_playback_desc)
            }
        )
    }

    companion object {
        const val CHANNEL_ID = "moonlight_playback"

        private val _audioSessionId = MutableStateFlow(C.AUDIO_SESSION_ID_UNSET)
        /** Id da sessão de áudio do ExoPlayer ativo — mesmo processo da UI. */
        val audioSessionId: StateFlow<Int> = _audioSessionId
    }
}
