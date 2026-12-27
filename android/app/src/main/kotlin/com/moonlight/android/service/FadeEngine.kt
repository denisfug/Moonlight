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
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Passagem entre faixas, uma de cada vez: a atual baixa até sumir, só então a
 * próxima começa, do zero até o volume cheio. As duas nunca tocam juntas.
 */
@androidx.annotation.OptIn(UnstableApi::class)
class FadeEngine(private val player: ExoPlayer, private val reader: LoudnessReader, private val scope: CoroutineScope) : Player.Listener {
    var enabled: Boolean = true

    private val handler = Handler(Looper.getMainLooper())
    private val heads = LruCache<String, Loudness>(30)
    private var planKey: String? = null
    private var plan: MixPlan? = null
    private var measuredKey: String? = null
    private var measuring: Job? = null
    private var riseMs = 0L       // duração da subida em curso; 0 = nenhuma
    private var risen = 0L
    private var ownSkip = false
    private var falling = false
    private var lastTick = 0L

    /** Volume pedido pela passagem entre faixas. O da pausa multiplica por cima. */
    private var base = 1f
        set(v) { field = v; push() }
    private var soft = 1f
    private var softTo = 1f
    private var onSilent: (() -> Unit)? = null
    /** Pausa pedida e ainda abaixando: para quem olha de fora já está pausada. */
    val hushing: Boolean get() = onSilent != null

    private fun push() { player.volume = base * soft * soft * (3 - 2 * soft) }

    /** Abaixa aos poucos e só então pausa de verdade. */
    fun softPause(pause: () -> Unit) {
        if (!player.isPlaying) { onSilent = null; pause(); return }
        onSilent = pause; softTo = 0f
        lastTick = SystemClock.elapsedRealtime()
        handler.removeCallbacks(tick); handler.post(tick)
    }

    /** Volta do silêncio subindo. No meio da pausa, só desiste dela. */
    fun softPlay() {
        onSilent = null; softTo = 1f
        if (!player.isPlaying) { soft = 0f; push() }
        lastTick = SystemClock.elapsedRealtime()
        handler.removeCallbacks(tick); handler.post(tick)
    }

    private fun soften(dt: Long) {
        if (soft == softTo) return
        if (softTo > soft) { if (player.isPlaying) soft = (soft + dt / SOFT_UP_MS).coerceAtMost(1f) }
        else soft = (soft - dt / SOFT_DOWN_MS).coerceAtLeast(0f)
        push()
        if (soft == 0f) onSilent?.let { onSilent = null; it() }
    }

    private val tick = object : Runnable {
        override fun run() {
            step()
            val left = plan?.let { it.outStartMs - player.currentPosition } ?: Long.MAX_VALUE
            handler.postDelayed(this, if (riseMs > 0 || soft != softTo || left < 400) 20L else 200L)
        }
    }

    fun start() {
        player.addListener(this)
        lastTick = SystemClock.elapsedRealtime()
        handler.post(tick)
    }

    fun release() {
        measuring?.cancel()
        handler.removeCallbacks(tick)
        player.removeListener(this)
    }

    private fun step() {
        val now = SystemClock.elapsedRealtime()
        val dt = now - lastTick
        lastTick = now
        soften(dt)
        if (riseMs > 0) {
            if (player.isPlaying) risen += dt     // carregando ou pausada: espera
            base = fadeUp(risen.toFloat() / riseMs)
            if (risen < riseMs) return
            riseMs = 0
            Log.i(TAG, "volume cheio")
        }

        val item = player.currentMediaItem ?: return
        val duration = player.duration
        val next = player.nextMediaItemIndex
        if (!enabled || duration == C.TIME_UNSET || player.isCurrentMediaItemLive ||
            player.repeatMode == Player.REPEAT_MODE_ONE || next == C.INDEX_UNSET) { plan = null; planKey = null; stopFalling(); return }
        val nextUri = player.getMediaItemAt(next).mediaId
        val key = "${player.currentMediaItemIndex}|${item.mediaId}|$next|$nextUri"
        if (planKey != key) { planKey = key; plan = MixPlanner.plan(duration, null, null) }
        val pos = player.currentPosition
        // Só mede perto do fim: medir no começo disputaria a internet com a música que está abrindo.
        if (measuredKey != key && !falling && player.isPlaying && duration - pos < MEASURE_AHEAD_MS) measure(key, item.mediaId, nextUri, duration)

        val p = plan ?: return
        if (pos < p.outStartMs) { stopFalling(); return }
        if (!player.isPlaying) return
        if (!falling) { falling = true; Log.i(TAG, "baixando em ${pos}ms de ${duration}ms, medida=${p.measured}") }
        // O volume segue a posição da música: pausar ou travar no meio não desencontra nada.
        val t = (pos - p.outStartMs).toFloat() / p.lengthMs
        base = fadeDown(t)
        if (t >= 1f) {
            falling = false
            ownSkip = true
            rise(RISE_MS)
            Log.i(TAG, "sumiu em ${pos}ms, próxima entra em ${p.inStartMs}ms")
            if (p.inStartMs > 0) player.seekTo(next, p.inStartMs) else player.seekToNextMediaItem()
        }
    }

    private fun rise(ms: Long) { riseMs = ms; risen = 0; base = 0f }

    /** Voltou a barra para antes do fim, desligou a opção ou tirou a próxima da fila. */
    private fun stopFalling() {
        if (falling) { falling = false; base = 1f }
    }

    private fun measure(key: String, uri: String, nextUri: String, duration: Long) {
        measuredKey = key
        measuring?.cancel()
        measuring = scope.launch {
            val measured = withContext(Dispatchers.IO) {
                val t = reader.read(uri, duration - TAIL_MS, TAIL_MS)
                val h = heads.get(nextUri) ?: reader.read(nextUri, 0, HEAD_MS)?.also { heads.put(nextUri, it) }
                MixPlanner.plan(duration, t, h)
            }
            if (planKey == key && !falling) plan = measured
        }
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        if (ownSkip) { ownSkip = false; return }
        falling = false
        // Troca na mão começa na hora, só sem o estalo; se a faixa acabou sozinha, sobe normal.
        if (enabled && mediaItem != null && reason != Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT)
            rise(if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) RISE_MS else TOUCH_MS)
        else { riseMs = 0; base = 1f }
    }

    private companion object {
        const val TAG = "Fade"
        const val SOFT_DOWN_MS = 480f
        const val SOFT_UP_MS = 380f
        const val RISE_MS = 1300L
        const val TOUCH_MS = 200L
        const val MEASURE_AHEAD_MS = 50_000L
        const val TAIL_MS = 30_000L
        const val HEAD_MS = 12_000L
    }
}
