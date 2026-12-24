package com.moonlight.android.service

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Volume do áudio ao longo do tempo: um valor (RMS, 0 a 1) a cada [stepMs], a partir de [startMs]. */
class Loudness(val startMs: Long, val stepMs: Long, val rms: FloatArray)

/** Onde a atual começa a sair, quanto dura a passagem e de onde a próxima entra. */
data class MixPlan(val outStartMs: Long, val lengthMs: Long, val inStartMs: Long, val measured: Boolean)

/** Volumes (saindo, entrando) em t de 0 a 1. Potência constante: sem "buraco" no meio. */
fun crossfadeVolumes(t: Float): Pair<Float, Float> {
    val x = t.coerceIn(0f, 1f) * (PI.toFloat() / 2f)
    return cos(x) to sin(x)
}

/**
 * Transição automática. Em vez de um número fixo de segundos, escuta o fim da
 * música que sai e o começo da que entra:
 *  - silêncio no fim não conta como música (era o que "comia" o fade antes);
 *  - se ela já termina sumindo, a próxima entra assim que ela começa a cair;
 *  - se termina de uma vez, o app faz a descida nos últimos 8 segundos;
 *  - silêncio no começo da próxima é pulado.
 */
object MixPlanner {
    private const val DEFAULT_MS = 8000L
    private const val MIN_MS = 5000L
    private const val MAX_MS = 12000L

    fun plan(durationMs: Long, tail: Loudness?, head: Loudness?): MixPlan? {
        if (durationMs < 12_000) return null
        val cap = durationMs / 4
        var end = durationMs - 150
        var len = DEFAULT_MS
        val r = tail?.rms
        if (r != null && r.size > 20) {
            val loud = r.sorted()[(r.size * 0.8f).toInt()]
            if (loud > 0.002f) {
                val last = r.indexOfLast { it > maxOf(loud * 0.04f, 0.0015f) }
                if (last > 0) {
                    end = minOf(end, tail.startMs + (last + 1) * tail.stepMs)
                    // Última vez em que a média de ~1 s ainda estava em volume de música.
                    val w = (1000 / tail.stepMs).toInt().coerceAtLeast(1)
                    var drop = last
                    while (drop > w && average(r, drop - w, drop) < loud * 0.5f) drop--
                    val natural = (last - drop) * tail.stepMs
                    len = if (natural >= 2500) natural.coerceIn(MIN_MS, MAX_MS) else DEFAULT_MS
                }
            }
        }
        len = minOf(len, cap)
        val start = (end - len).coerceAtLeast(durationMs / 2)
        return MixPlan(start, len, entry(head), tail != null)
    }

    private fun entry(head: Loudness?): Long {
        val r = head?.rms ?: return 0
        val peak = r.maxOrNull() ?: return 0
        if (peak < 0.002f) return 0
        val ms = r.indexOfFirst { it > peak * 0.05f } * head.stepMs - 100
        return if (ms < 400) 0 else minOf(ms, 10_000)
    }

    private fun average(a: FloatArray, from: Int, to: Int): Float {
        var s = 0f
        for (i in from until to) s += a[i]
        return s / (to - from)
    }
}
