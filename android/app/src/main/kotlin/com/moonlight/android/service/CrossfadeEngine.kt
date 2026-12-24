package com.moonlight.android.service

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.util.LruCache
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Transição automática: a atual abaixa enquanto a próxima sobe, tocando juntas.
 * O MixPlanner escolhe o momento a partir do áudio das duas.
 *
 * O player principal é o que a notificação e a tela controlam. Pouco antes, um
 * segundo player fica pronto no trecho final da faixa atual; na hora da
 * passagem ele assume esse final e o principal pula para a próxima.
 */
@androidx.annotation.OptIn(UnstableApi::class)
class CrossfadeEngine(
    private val main: ExoPlayer, private val tail: ExoPlayer,
    private val reader: LoudnessReader, private val scope: CoroutineScope
) : Player.Listener {
    var enabled: Boolean = true

    private val handler = Handler(Looper.getMainLooper())
    private val heads = LruCache<String, Loudness>(30)
    private var planKey: String? = null
    private var plan: MixPlan? = null
    private var planning: Job? = null
    private var tailReadyFor: String? = null
    private var fading = false
    private var ownSkip = false
    private var elapsed = 0L
    private var length = 1L
    private var softIn = 0L
    private var lastTick = 0L
    private var lastLog = 0L

    private val tick = object : Runnable {
        override fun run() {
            step()
            val left = plan?.let { it.outStartMs - main.currentPosition } ?: Long.MAX_VALUE
            handler.postDelayed(this, if (fading || softIn > 0) 30L else if (left in 0..600) 20L else 200L)
        }
    }

    fun start() {
        main.addListener(this)
        lastTick = SystemClock.elapsedRealtime()
        handler.post(tick)
    }

    fun release() {
        planning?.cancel()
        handler.removeCallbacks(tick)
        main.removeListener(this)
        tail.release()
        _mixing.value = false
    }

    private fun step() {
        val now = SystemClock.elapsedRealtime()
        val dt = now - lastTick
        lastTick = now
        if (fading) { fadeStep(dt); return }
        if (softIn > 0) {
            if (main.isPlaying) softIn = (softIn - dt).coerceAtLeast(0)
            main.volume = crossfadeVolumes(1f - softIn.toFloat() / SOFT_START_MS).second
            return
        }

        val item = main.currentMediaItem ?: return
        val duration = main.duration
        val nextIndex = main.nextMediaItemIndex
        if (!enabled || duration == C.TIME_UNSET || main.isCurrentMediaItemLive ||
            main.repeatMode == Player.REPEAT_MODE_ONE || nextIndex == C.INDEX_UNSET) return
        val next = main.getMediaItemAt(nextIndex)
        val key = "${main.currentMediaItemIndex}|${item.mediaId}|$nextIndex|${next.mediaId}"
        if (planKey != key) makePlan(key, item.mediaId, next.mediaId, duration)

        val p = plan ?: return
        val pos = main.currentPosition
        if (pos >= p.outStartMs - PREPARE_AHEAD_MS && pos < p.outStartMs && tailReadyFor != key) {
            tailReadyFor = key
            tail.volume = 1f
            tail.playWhenReady = false
            tail.setMediaItem(item, p.outStartMs)
            tail.prepare()
        }
        if (main.isPlaying && pos >= p.outStartMs && pos < duration - 700 && tailReadyFor == key && tail.playbackState == Player.STATE_READY) {
            // Se o segundo player demorou a ficar pronto, entra no ponto certo mesmo atrasado.
            if (pos - p.outStartMs > 150) tail.seekTo(pos)
            length = minOf(p.lengthMs, duration - pos).coerceAtLeast(600)
            elapsed = 0
            fading = true
            _mixing.value = true
            tail.play()
            main.volume = 0f
            ownSkip = true
            Log.i(TAG, "passagem em ${pos}ms de ${duration}ms, ${length}ms, próxima entra em ${p.inStartMs}ms, medida=${p.measured}")
            if (p.inStartMs > 0) main.seekTo(nextIndex, p.inStartMs) else main.seekToNextMediaItem()
        }
    }

    private fun fadeStep(dt: Long) {
        // Pausou no meio: as duas pausam juntas.
        if (!main.playWhenReady) { tail.pause(); return }
        if (!tail.playWhenReady) tail.play()
        // Enquanto a próxima ainda carrega da internet, a atual segue no volume dela.
        val tailOver = tail.playbackState == Player.STATE_ENDED
        if (main.isPlaying || tailOver) elapsed += if (tailOver) dt * 4 else dt
        val (out, inn) = crossfadeVolumes(elapsed.toFloat() / length)
        tail.volume = out
        main.volume = inn
        if (elapsed - lastLog > 1000 || elapsed < lastLog) {
            lastLog = elapsed
            Log.i(TAG, "saindo %.2f  entrando %.2f".format(out, inn))
        }
        if (elapsed >= length) {
            main.volume = 1f
            endFade()
            Log.i(TAG, "fim: tocando=${main.isPlaying}")
        }
    }

    private fun makePlan(key: String, uri: String, nextUri: String, duration: Long) {
        planKey = key
        plan = MixPlanner.plan(duration, null, null)   // vale até a medição terminar
        planning?.cancel()
        planning = scope.launch {
            val measured = withContext(Dispatchers.IO) {
                val t = reader.read(uri, duration - TAIL_MS, TAIL_MS)
                val h = heads.get(nextUri) ?: reader.read(nextUri, 0, HEAD_MS)?.also { heads.put(nextUri, it) }
                MixPlanner.plan(duration, t, h)
            }
            if (planKey == key && !fading && tailReadyFor != key) plan = measured
        }
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        if (ownSkip) { ownSkip = false; return }
        endFade()
        // Pulou na mão: a próxima entra subindo, nunca seca.
        if (enabled && mediaItem != null && reason != Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT) {
            softIn = SOFT_START_MS
            main.volume = 0f
        } else {
            softIn = 0
            main.volume = 1f
        }
    }

    override fun onPositionDiscontinuity(old: Player.PositionInfo, new: Player.PositionInfo, reason: Int) {
        // Arrastou a barra: o trecho preparado não vale mais.
        if (!fading && reason == Player.DISCONTINUITY_REASON_SEEK && old.mediaItemIndex == new.mediaItemIndex) endFade()
    }

    private fun endFade() {
        tail.stop()
        tail.clearMediaItems()
        tailReadyFor = null
        fading = false
        lastLog = 0
        _mixing.value = false
    }

    companion object {
        private const val TAG = "Crossfade"
        private const val PREPARE_AHEAD_MS = 8000L
        private const val SOFT_START_MS = 700L
        private const val TAIL_MS = 30_000L
        private const val HEAD_MS = 12_000L

        private val _mixing = MutableStateFlow(false)
        /** Verdadeiro enquanto duas músicas tocam juntas; o player mostra isso. */
        val mixing: StateFlow<Boolean> = _mixing
    }
}
