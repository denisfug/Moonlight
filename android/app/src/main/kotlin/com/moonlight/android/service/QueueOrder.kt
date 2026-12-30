package com.moonlight.android.service

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.source.ShuffleOrder
import kotlin.random.Random

/**
 * Ordem do aleatório. A que o ExoPlayer sorteia começa num ponto qualquer dela: o que
 * ficou antes nunca toca. Aqui a atual é sempre a primeira ([smart]) e o que a pessoa
 * põe na fila toca logo depois da anterior a ela.
 */
@OptIn(UnstableApi::class)
class QueueOrder(val order: List<Int> = emptyList()) : ShuffleOrder {
    private val place = IntArray(order.size).also { p -> order.forEachIndexed { at, i -> p[i] = at } }
    private fun step(index: Int, by: Int) = place.getOrNull(index)?.let { order.getOrNull(it + by) } ?: C.INDEX_UNSET
    override fun getLength() = order.size
    override fun getNextIndex(index: Int) = step(index, 1)
    override fun getPreviousIndex(index: Int) = step(index, -1)
    override fun getLastIndex() = order.lastOrNull() ?: C.INDEX_UNSET
    override fun getFirstIndex() = order.firstOrNull() ?: C.INDEX_UNSET
    override fun cloneAndInsert(insertionIndex: Int, insertionCount: Int): ShuffleOrder {
        val fresh = (insertionIndex until insertionIndex + insertionCount).toList()
        if (order.isEmpty()) return QueueOrder(fresh.shuffled())
        val old = order.map { if (it >= insertionIndex) it + insertionCount else it }
        val at = old.indexOf(insertionIndex - 1) + 1
        return QueueOrder(old.take(at) + fresh + old.drop(at))
    }
    override fun cloneAndRemove(indexFrom: Int, indexToExclusive: Int): ShuffleOrder =
        QueueOrder(order.filter { it < indexFrom || it >= indexToExclusive }.map { if (it >= indexToExclusive) it - (indexToExclusive - indexFrom) else it })
    override fun cloneAndClear(): ShuffleOrder = QueueOrder()

    companion object {
        /**
         * Sorteio que soa sorteado: a atual primeiro e todas as outras depois, com as músicas de
         * cada artista espalhadas pela lista (o acaso puro junta três seguidas) e as que
         * tocaram há pouco deixadas para o fim.
         */
        fun smart(artists: List<String>, current: Int, heard: (Int) -> Boolean, random: Random = Random.Default): List<Int> {
            val (old, fresh) = artists.indices.filter { it != current }.partition(heard)
            val out = (spread(fresh, artists, random) + spread(old, artists, random)).toMutableList()
            // Começar pelo mesmo artista que está tocando também parece defeito.
            val now = artists.getOrNull(current)
            if (out.isNotEmpty() && artists[out[0]] == now) {
                val other = out.take(fresh.size.coerceAtLeast(1)).indexOfFirst { artists[it] != now }
                if (other > 0) out.add(0, out.removeAt(other))
            }
            return if (current in artists.indices) listOf(current) + out else out
        }

        private fun spread(items: List<Int>, artists: List<String>, random: Random): List<Int> =
            items.groupBy { artists[it] }.values.flatMap { group ->
                val gap = 1.0 / group.size
                val start = random.nextDouble() * gap
                group.shuffled(random).mapIndexed { i, item -> (start + i * gap + random.nextDouble() * gap * 0.3) to item }
            }.sortedBy { it.first }.map { it.second }
    }
}
