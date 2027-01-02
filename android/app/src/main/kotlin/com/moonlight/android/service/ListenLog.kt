package com.moonlight.android.service

import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import com.moonlight.android.data.LastFmApi
import com.moonlight.android.data.ListenBrainzApi
import com.moonlight.android.data.MoonlightDatabase
import com.moonlight.android.data.MusicHistoryEntry
import com.moonlight.android.data.ScrobbleSettings
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Anota o que toca e por quanto tempo: histórico e retrospectiva do app, e envio ao
 * Last.fm e ListenBrainz. Mora no serviço para valer também com o app fechado.
 */
class ListenLog(private val context: Context, private val player: Player, private val scope: CoroutineScope) : Player.Listener {
    private class Now(val title: String, val artist: String, val album: String?, val row: Deferred<Long>) {
        val startedAt = System.currentTimeMillis() / 1000
        var ms = 0L
        var sent = false
    }

    private val dao = MoonlightDatabase.get(context).musicHistoryDao()
    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, e -> android.util.Log.w("Moonlight", "histórico", e) })
    private var now: Now? = null

    fun start() {
        player.addListener(this)
        scope.launch {
            while (true) {
                delay(1000)
                val n = now ?: continue
                if (!player.isPlaying) continue
                n.ms += 1000
                if (n.ms % 15_000 == 0L) save(n)
                // Regra do Last.fm e do ListenBrainz: mais de 30 s de faixa, e metade dela (ou 4 minutos) ouvida.
                val length = player.duration
                if (!n.sent && length > 30_000 && !player.isCurrentMediaItemLive && n.ms >= minOf(length / 2, 240_000)) { n.sent = true; send(n) }
            }
        }
    }

    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) { if (playWhenReady && now == null) begin(player.currentMediaItem) }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        now?.let(::save)
        now = null
        // Fila que voltou pausada ao abrir o app ainda não é música ouvida.
        if (player.playWhenReady) begin(mediaItem)
    }

    private fun begin(mediaItem: MediaItem?) {
        val m = mediaItem?.mediaMetadata
        val title = m?.title?.toString().orEmpty()
        now = if (mediaItem == null || title.isBlank()) null else {
            val e = MusicHistoryEntry(title = title, artist = m?.artist?.toString().orEmpty(), uri = mediaItem.mediaId,
                albumArtUri = m?.artworkUri?.toString(), playedAt = System.currentTimeMillis(), listenedMs = 0)
            Now(title, e.artist, m?.albumTitle?.toString(), io.async { dao.insert(e) })
        }
    }

    fun stop() { now?.let(::save); now = null }

    private fun save(n: Now) { val ms = n.ms; io.launch { dao.setListened(n.row.await(), ms) } }

    private fun send(n: Now) {
        io.launch {
            val c = ScrobbleSettings(context).config.first()
            if (c.lastfmReady) runCatching {
                LastFmApi.scrobble(apiKey = c.lastfmApiKey, apiSecret = c.lastfmApiSecret, sessionKey = c.lastfmSessionKey!!,
                    artist = n.artist, track = n.title, album = n.album, timestampSec = n.startedAt)
            }
            if (c.listenBrainzReady) runCatching {
                ListenBrainzApi.submitListen(token = c.listenBrainzToken!!, artist = n.artist, track = n.title, album = n.album, listenedAtSec = n.startedAt)
            }
        }
    }
}
