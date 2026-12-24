package com.moonlight.android.service

/** Volume do áudio ao longo do tempo: um valor (RMS, 0 a 1) a cada [stepMs], a partir de [startMs]. */
class Loudness(val startMs: Long, val stepMs: Long, val rms: FloatArray)

/** Onde a atual começa a sair, quanto dura a descida e de onde a próxima entra. */
data class MixPlan(val outStartMs: Long, val lengthMs: Long, val inStartMs: Long, val measured: Boolean)

/** Volume da que sai, t de 0 a 1. Ao quadrado porque o ouvido percebe o volume em escala logarítmica: assim a queda soa constante. */
fun fadeDown(t: Float): Float { val x = 1f - t.coerceIn(0f, 1f); return x * x }

/** Volume da que entra. */
fun fadeUp(t: Float): Float { val x = t.coerceIn(0f, 1f); return x * x * (3f - 2f * x) }

/**
 * Onde a música começa a baixar. São sempre os 2 últimos segundos que se ouvem:
 * silêncio no fim do arquivo não conta, e silêncio no começo da próxima é pulado.
 */
object MixPlanner {
    private const val FADE_MS = 2000L

    fun plan(durationMs: Long, tail: Loudness?, head: Loudness?): MixPlan? {
        if (durationMs < 12_000) return null
        var end = durationMs - 150
        val r = tail?.rms
        if (r != null && r.size > 20) {
            val loud = r.sorted()[(r.size * 0.8f).toInt()]
            val last = r.indexOfLast { it > maxOf(loud * 0.04f, 0.0015f) }
            if (loud > 0.002f && last > 0) end = minOf(end, tail.startMs + (last + 1) * tail.stepMs)
        }
        end = end.coerceAtLeast(durationMs / 2 + FADE_MS)
        return MixPlan(end - FADE_MS, FADE_MS, entry(head), tail != null)
    }

    private fun entry(head: Loudness?): Long {
        val r = head?.rms ?: return 0
        val peak = r.maxOrNull() ?: return 0
        if (peak < 0.002f) return 0
        val ms = r.indexOfFirst { it > peak * 0.05f } * head.stepMs - 100
        return if (ms < 400) 0 else minOf(ms, 10_000)
    }
}
