package com.moonlight.android.data

import com.moonlight.android.service.QueueMemory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QueueMemoryTest {
    @Test fun filaPequenaVoltaIgual() {
        val order = listOf(3, 0, 4, 1, 2)
        assertEquals(listOf(0, 1, 2, 3, 4) to order, QueueMemory.window(order, 4, 800))
    }

    @Test fun filaGrandeGuardaAAtualEAsProximasNaMesmaOrdem() {
        val order = (0 until 3000).shuffled(kotlin.random.Random(7))
        val now = order[1500]
        val (kept, played) = QueueMemory.window(order, now, 800)
        assertEquals(800, kept.size)
        assertTrue(now in kept)
        assertEquals(order.subList(1400, 2200), played.map { kept[it] })
    }

    @Test fun noFimDaFilaNaoPassaDoTamanho() {
        val (kept, _) = QueueMemory.window((0 until 1000).toList(), 999, 800)
        assertEquals((200 until 1000).toList(), kept)
    }
}
