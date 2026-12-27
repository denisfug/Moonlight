package com.moonlight.android.data

import androidx.media3.common.C
import com.moonlight.android.service.QueueOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaylistSyncTest {
    private fun here(uri: String, synced: Boolean = true) = PlaylistItemEntity(playlistId = 1, title = uri, artist = "", uri = uri, synced = synced)
    private fun there(vararg u: String) = u.map { PlaylistSync.Track(it, it, "", null) }

    @Test fun `o que sai la sai aqui, menos o que a pessoa pos`() {
        val (add, drop) = PlaylistSync.plan(listOf(here("a"), here("b"), here("minha", false)), there("a", "c", "tirada"), setOf("tirada"), true)
        assertEquals(listOf("c"), add.map { it.uri }); assertEquals(listOf("b"), drop.map { it.uri })
    }

    @Test fun `resposta vazia ou cortada nao apaga nada`() {
        assertTrue(PlaylistSync.plan(listOf(here("a")), emptyList(), emptySet(), true).second.isEmpty())
        assertTrue(PlaylistSync.plan(listOf(here("a")), there("b"), emptySet(), false).second.isEmpty())
    }

    @Test fun `no aleatorio a fila toca logo depois`() {
        var o: androidx.media3.exoplayer.source.ShuffleOrder = QueueOrder().cloneAndInsert(0, 8)
        o = o.cloneAndInsert(4, 1); assertEquals(4, o.getNextIndex(3))
        o = o.cloneAndInsert(5, 1); assertEquals(5, o.getNextIndex(4)); assertEquals(10, o.length)
        val seen = generateSequence(o.firstIndex) { i -> o.getNextIndex(i).takeIf { it != C.INDEX_UNSET } }.toList()
        assertEquals((0 until 10).toList(), seen.sorted())
        assertEquals(9, o.cloneAndRemove(2, 3).length)
    }
}
