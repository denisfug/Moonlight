package com.moonlight.android.data

/** Uma linha de letra sincronizada, com o instante em que deve aparecer. */
data class LyricLine(val timeMs: Long, val text: String)

/**
 * Parser do formato LRC (`[mm:ss.xx] texto`) — formato de arquivo de texto
 * público e antigo (não é propriedade de nenhum projeto), usado por players
 * de música há décadas. Implementação própria, sem depender de biblioteca
 * externa nem de código de terceiros.
 */
object LrcParser {
    private val lineRegex = Regex("""^\[(\d{1,2}):(\d{2})(?:\.(\d{1,3}))?]\s?(.*)$""")

    fun parse(lrc: String): List<LyricLine> {
        val lines = mutableListOf<LyricLine>()
        for (raw in lrc.lineSplitToList()) {
            val m = lineRegex.find(raw.trim()) ?: continue
            // Grupo 3 (fração) é opcional — nunca usar destructured/!! aqui,
            // pois um grupo opcional nao-casado vem como null, nao "".
            val minutes = m.groupValues.getOrNull(1)?.toLongOrNull() ?: continue
            val seconds = m.groupValues.getOrNull(2)?.toLongOrNull() ?: continue
            val fracStr = m.groups[3]?.value.orEmpty()
            val frac = if (fracStr.isEmpty()) 0L else {
                // ".xx" (centésimos) ou ".xxx" (milésimos) — normaliza para ms.
                fracStr.padEnd(3, '0').take(3).toLongOrNull() ?: 0L
            }
            val text = m.groupValues.getOrNull(4).orEmpty()
            val timeMs = minutes * 60_000L + seconds * 1_000L + frac
            lines.add(LyricLine(timeMs, text))
        }
        return lines.sortedBy { it.timeMs }
    }

    private fun String.lineSplitToList(): List<String> = this.split("\n", "\r\n")

    /** Índice da linha ativa para a posição atual de reprodução, ou -1 se nenhuma. */
    fun activeLineIndex(lines: List<LyricLine>, positionMs: Long): Int {
        var idx = -1
        for (i in lines.indices) {
            if (lines[i].timeMs <= positionMs) idx = i else break
        }
        return idx
    }
}
