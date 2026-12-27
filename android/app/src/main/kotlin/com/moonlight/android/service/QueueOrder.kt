package com.moonlight.android.service

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.source.ShuffleOrder

/**
 * Ordem do aleatório que respeita a fila: a música que a pessoa põe na fila toca logo
 * depois da anterior a ela. O padrão do ExoPlayer jogaria em qualquer lugar.
 */
@OptIn(UnstableApi::class)
class QueueOrder(private val order: List<Int> = emptyList()) : ShuffleOrder {
    override fun getLength() = order.size
    private fun step(index: Int, by: Int) = order.getOrNull(order.indexOf(index) + by) ?: C.INDEX_UNSET
    override fun getNextIndex(index: Int) = step(index, 1)
    override fun getPreviousIndex(index: Int) = step(index, -1)
    override fun getLastIndex() = order.lastOrNull() ?: C.INDEX_UNSET
    override fun getFirstIndex() = order.firstOrNull() ?: C.INDEX_UNSET
    override fun cloneAndInsert(insertionIndex: Int, insertionCount: Int): ShuffleOrder {
        val fresh = (insertionIndex until insertionIndex + insertionCount).toList()
        val old = order.map { if (it >= insertionIndex) it + insertionCount else it }
        return QueueOrder(when {
            order.isEmpty() -> fresh.shuffled()
            insertionIndex >= order.size -> old + fresh.shuffled()
            else -> { val at = old.indexOf(insertionIndex - 1) + 1; old.take(at) + fresh + old.drop(at) }
        })
    }
    override fun cloneAndRemove(indexFrom: Int, indexToExclusive: Int): ShuffleOrder =
        QueueOrder(order.filter { it < indexFrom || it >= indexToExclusive }.map { if (it >= indexToExclusive) it - (indexToExclusive - indexFrom) else it })
    override fun cloneAndClear(): ShuffleOrder = QueueOrder()
}
