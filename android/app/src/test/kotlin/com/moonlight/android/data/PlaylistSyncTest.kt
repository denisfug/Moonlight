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

    @Test fun `aleatorio comeca na atual e toca todas`() {
        val artists = List(60) { "Artista ${it % 6}" }
        repeat(200) { n ->
            val o = QueueOrder.smart(artists, n % 60, { it < 10 }, kotlin.random.Random(n))
            assertEquals(n % 60, o.first()); assertEquals((0 until 60).toList(), o.sorted())
            assertTrue("ouvidas no fim", o.drop(1).takeLast(9).all { it < 10 })
            val fresh = o.dropLast(10)
            assertTrue("seguidas demais", fresh.zipWithNext().count { (a, b) -> artists[a] == artists[b] } <= 12)
            assertTrue(fresh.windowed(3).none { w -> w.map { artists[it] }.distinct().size == 1 })
        }
    }

    @Test fun `parecidas sem repetir a musica nem o artista`() {
        fun t(n: String, a: String) = com.moonlight.android.data.online.OnlineTrack(n, a, "youtube:$n$a", null)
        val got = com.moonlight.android.data.online.Vibe.pick(listOf(
            t("Recomeçar (Ao Vivo)", "Outra"), t("Tanto Faz", "Tim Bernardes"), t("Mistério", "Tim Bernardes"), t("Nu", "O Terno"), t("Nu - Remaster", "O Terno"),
            t("Volta", "O Terno"), t("Melhor", "O Terno"), t("Atrás", "O Terno"), t("Ouvida", "Rubel")), "Recomeçar", "Tim Bernardes", emptySet(), setOf("ouvida")).map { it.title }
        assertEquals(listOf("Nu", "Tanto Faz", "Volta", "Mistério", "Melhor"), got)
    }

    @Test fun `retrospectiva so no fim do mes e geral na virada`() {
        fun at(y: Int, m: Int, d: Int) = RecapSeason.now(java.time.LocalDate.of(y, m, d)).map { it.name }
        assertEquals(emptyList<String>(), at(2026, 11, 28)); assertEquals(listOf("novembro"), at(2026, 11, 29)); assertEquals(listOf("novembro"), at(2026, 12, 2)); assertEquals(emptyList<String>(), at(2026, 12, 3))
        assertEquals(listOf("fevereiro"), at(2027, 2, 27)); assertEquals(listOf("2026", "dezembro"), at(2026, 12, 30)); assertEquals(listOf("2026", "dezembro"), at(2027, 1, 7)); assertEquals(emptyList<String>(), at(2027, 1, 8))
    }
}
