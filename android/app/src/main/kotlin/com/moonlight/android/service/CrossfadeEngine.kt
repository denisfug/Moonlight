package com.moonlight.android.service

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Volumes (saindo, entrando) em t de 0 a 1. Potência constante: sem "buraco" no meio. */
fun crossfadeVolumes(t: Float): Pair<Float, Float> {
    val x = t.coerceIn(0f, 1f) * (PI.toFloat() / 2f)
    return cos(x) to sin(x)
}

/** Fade que cabe na faixa: nunca mais que um quarto dela. */
fun effectiveFadeMs(wantedMs: Long, durationMs: Long): Long =
    if (durationMs <= 0) 0 else minOf(wantedMs, durationMs / 4)

/**
 * Transição suave: a música atual abaixa enquanto a próxima sobe, tocando
 * juntas durante o fade.
 *
 * O player principal é o que a notificação e a tela controlam. Pouco antes do
 * fim, um segundo player já fica pronto no trecho final da faixa atual; na
 * hora do fade ele assume esse final e o principal pula para a próxima.
 */
@androidx.annotation.OptIn(UnstableApi::class)
class CrossfadeEngine(private val main: ExoPlayer, private val tail: ExoPlayer) : Player.Listener {
    var fadeMs: Long = 0L

    private val handler = Handler(Looper.getMainLooper())
    private var preparedFor: String? = null
    private var fading = false
    private var ownSkip = false
    private var elapsed = 0L
    private var fadeLen = 0L
    private var lastTick = 0L
    private var rampInLeft = 0L

    private val tick = object : Runnable {
        override fun run() {
            step()
            handler.postDelayed(this, if (fading || rampInLeft > 0) 30L else 120L)
        }
    }

    fun start() {
        main.addListener(this)
        lastTick = SystemClock.elapsedRealtime()
        handler.post(tick)
    }

    fun release() {
        handler.removeCallbacks(tick)
        main.removeListener(this)
        tail.release()
    }

    private fun step() {
        val now = SystemClock.elapsedRealtime()
        val dt = now - lastTick
        lastTick = now

        if (fading) {
            // Pausou no meio do fade: as duas pausam juntas.
            if (!main.playWhenReady) { tail.pause(); return }
            if (!tail.playWhenReady) tail.play()
            elapsed += dt
            val (out, _) = crossfadeVolumes(elapsed.toFloat() / fadeLen)
            tail.volume = out
            // A que entra só sobe enquanto toca de verdade (pode estar carregando da internet).
            if (main.isPlaying) rampInLeft = (rampInLeft - dt).coerceAtLeast(0)
            main.volume = crossfadeVolumes(1f - rampInLeft.toFloat() / fadeLen).second
            if (elapsed >= fadeLen) {
                clearTail()
                fading = false
                Log.i("Crossfade", "fim: volume=${main.volume} tocando=${main.isPlaying}")
            }
            return
        }
        if (rampInLeft > 0) {
            if (main.isPlaying) rampInLeft = (rampInLeft - dt).coerceAtLeast(0)
            main.volume = crossfadeVolumes(1f - rampInLeft.toFloat() / fadeLen.coerceAtLeast(1)).second
            return
        }

        val item = main.currentMediaItem ?: return
        val duration = main.duration
        if (fadeMs <= 0 || duration == C.TIME_UNSET || main.isCurrentMediaItemLive ||
            main.repeatMode == Player.REPEAT_MODE_ONE || !main.hasNextMediaItem()) return
        val fade = effectiveFadeMs(fadeMs, duration)
        val left = duration - main.currentPosition
        val key = "${main.currentMediaItemIndex}|${item.mediaId}"

        if (left <= fade + PREPARE_AHEAD_MS && preparedFor != key) {
            preparedFor = key
            tail.volume = 1f
            tail.playWhenReady = false
            tail.setMediaItem(item, (duration - fade).coerceAtLeast(0))
            tail.prepare()
        }
        if (main.isPlaying && left in 1..fade && preparedFor == key && tail.playbackState == Player.STATE_READY) {
            fadeLen = left.coerceAtLeast(300)
            elapsed = 0
            rampInLeft = fadeLen
            fading = true
            tail.play()
            main.volume = 0f
            ownSkip = true
            Log.i("Crossfade", "fade de ${fadeLen}ms")
            main.seekToNextMediaItem()
        }
    }

    override fun onMediaItemTransition(mediaItem: androidx.media3.common.MediaItem?, reason: Int) {
        if (ownSkip) { ownSkip = false; return }
        // Troca manual (ou faixa que acabou antes do fade ficar pronto): entra subindo, nunca seco.
        clearTail()
        fading = false
        if (fadeMs > 0 && mediaItem != null) {
            fadeLen = SOFT_START_MS
            rampInLeft = SOFT_START_MS
            main.volume = 0f
        } else {
            rampInLeft = 0
            main.volume = 1f
        }
    }

    override fun onPositionDiscontinuity(old: Player.PositionInfo, new: Player.PositionInfo, reason: Int) {
        // Arrastou a barra dentro da mesma faixa: o trecho preparado não vale mais.
        if (!fading && reason == Player.DISCONTINUITY_REASON_SEEK && old.mediaItemIndex == new.mediaItemIndex) clearTail()
    }

    private fun clearTail() {
        tail.stop()
        tail.clearMediaItems()
        preparedFor = null
    }

    private companion object {
        const val PREPARE_AHEAD_MS = 8000L
        const val SOFT_START_MS = 700L
    }
}
