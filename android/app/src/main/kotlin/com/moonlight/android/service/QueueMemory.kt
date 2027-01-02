package com.moonlight.android.service

import android.content.Context
import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.moonlight.android.ui.viewmodel.playableItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Guarda a fila, a ordem do aleatório e o ponto da música, para o app voltar igual mesmo
 * depois de fechado ou de o Android encerrá-lo para liberar memória.
 */
@androidx.annotation.OptIn(UnstableApi::class)
class QueueMemory(context: Context, private val player: ExoPlayer, private val scope: CoroutineScope) : Player.Listener {
    private val file = File(context.filesDir, "fila.json")
    private val spot = context.getSharedPreferences("fila", Context.MODE_PRIVATE)
    private var job: Job? = null
    private var restoring = false
    private var ready = false
    /** Ligado ao fechar o app: a fila é esvaziada, e esse vazio não pode ir para o arquivo. */
    private var frozen = false

    fun start() {
        player.addListener(this)
        scope.launch { while (true) { delay(10_000); if (player.isPlaying) saveSpot() } }
    }

    override fun onTimelineChanged(timeline: Timeline, reason: Int) { if (reason == Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) later() }
    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) = later()
    override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) = later()
    override fun onRepeatModeChanged(repeatMode: Int) = later()
    override fun onPositionDiscontinuity(old: Player.PositionInfo, new: Player.PositionInfo, reason: Int) { if (reason == Player.DISCONTINUITY_REASON_SEEK) saveSpot() }
    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) { if (!playWhenReady) saveSpot() }

    private fun saveSpot() {
        val id = player.currentMediaItem?.mediaId ?: return
        if (frozen || !ready) return
        // Ainda sem carregar, a duração é desconhecida: vale a que já estava anotada.
        val length = player.duration.takeIf { it > 0 && !player.isCurrentMediaItemLive } ?: if (spot.getString("id", "") == id) spot.getLong("dur", 0) else 0
        spot.edit().putLong("dur", length).putString("id", id).putLong("pos", if (player.isCurrentMediaItemLive) 0 else player.currentPosition).apply()
    }

    private fun later() {
        if (frozen || !ready) return
        job?.cancel()
        job = scope.launch { delay(800); val s = snapshot() ?: return@launch; saveSpot(); withContext(Dispatchers.IO) { write(s) } }
    }

    private class Snap(val items: List<MediaItem>, val index: Int, val order: List<Int>, val shuffle: Boolean, val repeat: Int)

    private fun snapshot(): Snap? {
        val n = player.mediaItemCount
        if (n == 0) return null
        val t = player.currentTimeline
        val shuffle = player.shuffleModeEnabled
        val order = generateSequence(t.getFirstWindowIndex(shuffle)) { t.getNextWindowIndex(it, Player.REPEAT_MODE_OFF, shuffle) }.takeWhile { it != C.INDEX_UNSET }.take(n).toList()
        val (kept, played) = window(order, player.currentMediaItemIndex, MAX)
        return Snap(kept.map { player.getMediaItemAt(it) }, kept.indexOf(player.currentMediaItemIndex).coerceAtLeast(0), played, shuffle, player.repeatMode)
    }

    private fun write(s: Snap) = runCatching {
        val items = JSONArray()
        s.items.forEach { val m = it.mediaMetadata; items.put(JSONArray(listOf(it.mediaId, m.title?.toString().orEmpty(), m.artist?.toString().orEmpty(), m.artworkUri?.toString().orEmpty()))) }
        val tmp = File(file.path + ".tmp")
        tmp.writeText(JSONObject().put("items", items).put("index", s.index).put("order", JSONArray(s.order)).put("shuffle", s.shuffle).put("repeat", s.repeat).toString())
        tmp.renameTo(file)
    }.onFailure { Log.w("Moonlight", "fila não guardada", it) }

    /** Última gravação, na hora, e para de anotar. */
    fun freeze() {
        if (frozen) return
        job?.cancel()
        if (ready) { saveSpot(); snapshot()?.let(::write) }
        frozen = true
    }

    /** Põe de volta a fila guardada, pausada. Nada é baixado até a pessoa apertar tocar. */
    fun restore() {
        if (restoring || (ready && !frozen) || player.mediaItemCount > 0) { if (player.mediaItemCount > 0) { ready = true; frozen = false }; return }
        restoring = true
        scope.launch {
            try {
                val (o, items) = withContext(Dispatchers.IO) {
                    runCatching {
                        val o = JSONObject(file.readText())
                        val a = o.getJSONArray("items")
                        o to (0 until a.length()).map { i -> a.getJSONArray(i).let { playableItem(it.getString(0), it.getString(1), it.getString(2), it.getString(3)) } }
                    }.getOrNull()
                } ?: return@launch
                // Já escolheu outra música enquanto o arquivo era lido: vale a nova.
                if (items.isEmpty() || player.mediaItemCount > 0) return@launch
                val at = o.getInt("index").coerceIn(items.indices)
                val order = o.getJSONArray("order").let { a -> (0 until a.length()).map(a::getInt) }
                val pos = if (spot.getString("id", "") == items[at].mediaId) spot.getLong("pos", 0) else 0
                player.repeatMode = o.getInt("repeat")
                player.shuffleModeEnabled = o.getBoolean("shuffle")
                player.setMediaItems(items, at, pos)
                if (order.sorted() == items.indices.toList()) player.setShuffleOrder(QueueOrder(order))
            } finally {
                restoring = false; ready = true; frozen = false
                if (player.mediaItemCount > 0) later()
            }
        }
    }

    companion object {
        private const val MAX = 800

        /** Duração anotada da música que voltou pausada, para a barra já aparecer no lugar certo. */
        fun length(context: Context, id: String): Long =
            context.getSharedPreferences("fila", Context.MODE_PRIVATE).let { if (it.getString("id", "") == id) it.getLong("dur", 0) else 0 }

        /**
         * Parte da fila que vale guardar, a partir da [order] em que ela toca: um pouco do que já
         * passou e o que vem. Devolve os índices guardados e a ordem deles já renumerada.
         */
        fun window(order: List<Int>, current: Int, max: Int): Pair<List<Int>, List<Int>> {
            val from = if (order.size <= max) 0 else (order.indexOf(current) - max / 8).coerceIn(0, order.size - max)
            val part = order.subList(from, minOf(order.size, from + max))
            val kept = part.sorted()
            val place = HashMap<Int, Int>(kept.size * 2).also { m -> kept.forEachIndexed { i, v -> m[v] = i } }
            return kept to part.map { place.getValue(it) }
        }
    }
}
