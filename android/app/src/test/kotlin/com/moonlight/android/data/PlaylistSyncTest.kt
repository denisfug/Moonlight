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

    private fun t(n: String, a: String) = com.moonlight.android.data.online.OnlineTrack(n, a, "youtube:$n$a", null)
    private val vibe = com.moonlight.android.data.online.Vibe

    @Test fun `parecidas na ordem do YouTube, sem outra versao da mesma`() {
        val all = listOf(t("Recomeçar (Ao Vivo)", "Outra"), t("Tanto Faz", "Tim Bernardes"), t("Mistério", "Tim Bernardes"), t("Nu", "O Terno"), t("Nu - Remaster", "O Terno"), t("Ouvida", "Rubel"), t("Quando", "Rubel"))
        assertEquals(listOf("Tanto Faz", "Mistério", "Nu", "Quando"), vibe.pick(all, "Recomeçar", emptySet(), setOf("ouvida")).map { it.title })
        assertEquals("Quando", vibe.pick(all, "Recomeçar", emptySet(), emptySet(), mapOf("rubel" to 1.0)).map { it.title }.let { it[it.indexOf("Ouvida") + 1] })
        assertEquals("Ouvida", vibe.pick(all, "Recomeçar", emptySet(), emptySet(), mapOf("rubel" to 1.0)).first().title)
    }

    @Test fun `gosto junta fontes e monta as playlists`() {
        val loved = TasteMath.merge(listOf(Loved("Recomeçar", "Tim Bernardes", "ytmatch:x", null, 1.0), Loved("Recomeçar (Ao Vivo)", "Tim Bernardes", "youtube:abc", "capa", 1.0), Loved("Pulada", "Zé", "youtube:p", null, -0.5)) + List(12) { Loved("Boa $it", "Artista ${it % 4}", "youtube:b$it", null, 0.5) })
        assertEquals("youtube:abc", loved.first().uri); assertEquals("capa", loved.first().cover); assertEquals(2.0, loved.first().weight, 0.001); assertTrue(loved.none { it.title == "Pulada" })
        val seeds = TasteMath.seeds(loved, 4, kotlin.random.Random(1)); assertEquals(4, seeds.map { it.artist }.distinct().size)
        val radio = listOf(t("Boa 1", "Artista 1")) + List(20) { t("Nova $it", if (it % 2 == 0) "Artista 1" else "Outro $it") }
        val mixes = ForYou.mixes(loved, seeds.map { it to radio }, kotlin.random.Random(1))
        val fresh = mixes.first { it.id == ForYou.NEW }; assertEquals(20, fresh.tunes.size); assertTrue(fresh.tunes.none { it.title.startsWith("Boa") })
        assertEquals(mixes.size, mixes.map { it.id }.distinct().size); assertTrue(mixes.any { it.id == ForYou.LOVED })
        val blend = TasteMath.blend(loved.first { it.artist == "Artista 1" }, radio, loved, kotlin.random.Random(1)); assertEquals("Artista 1", blend.first().artist); assertTrue(blend.count { it.title.startsWith("Boa") } >= 3)
        assertEquals(emptyList<Mix>(), ForYou.mixes(emptyList(), emptyList(), kotlin.random.Random(1)))
    }

    @Test fun `curtidas so de musica e nomes certos`() {
        fun v(id: String, cat: Int, title: String, ch: String) = """{"id":"$id","snippet":{"categoryId":"$cat","title":"$title","channelTitle":"$ch"}}"""
        val root = kotlinx.serialization.json.Json.parseToJsonElement("""{"items":[${v("a", 10, "Tanto Faz", "Tim Bernardes - Topic")},${v("b", 10, "Rubel - Quando Bate Aquela Saudade (Clipe Oficial)", "RubelVEVO")},${v("c", 20, "Gameplay", "Fulano")}]}""") as kotlinx.serialization.json.JsonObject
        assertEquals(listOf("Tanto Faz/Tim Bernardes", "Quando Bate Aquela Saudade/Rubel"), likedIn(root).map { "${it.title}/${it.artist}" })
        assertEquals("fulano", com.moonlight.android.data.online.StatsFm.nameIn("https://stats.fm/user/fulano?x=1")); assertEquals("fulano", com.moonlight.android.data.online.StatsFm.nameIn(" @fulano "))
    }

    @Test fun `clipe da musica, do artista ou nenhum`() {
        val c = { n: String, a: String -> com.moonlight.android.data.online.Clip(n, a, "https://v", "") }
        val all = listOf(c("Outra", "Outro"), c("Volta", "O Terno"), c("Nu", "O Terno")); val clips = com.moonlight.android.data.online.Clips
        assertEquals("Nu", clips.pick(all, "Nu (Ao Vivo)", "O Terno")?.title); assertEquals("O Terno", clips.pick(all, "Sem Clipe", "O Terno")?.artist); assertEquals(null, clips.pick(all, "Nu", "Fulano"))
    }

    @Test fun `filmes pelo que a pessoa viu`() {
        fun m(id: String, r: String, vararg g: String) = com.moonlight.android.data.addon.Stremio.MetaPreview(id, "movie", id, "p", "", "", "", r, g.toList())
        val ft = com.moonlight.android.data.addon.FilmTaste
        val g = ft.genreScores(listOf(listOf("Sci-Fi", "Drama") to 2.0, listOf("Drama") to 1.0)); assertEquals(1.0, g["Drama"]!!.coerceAtLeast(g["Sci-Fi"]!!), 0.001)
        val found = List(20) { m("scifi$it", "7.$it".take(3), "Sci-Fi", "Drama") } + List(20) { m("terror$it", "9.0", "Horror") }
        val rows = ft.rows(found, g, "Interestelar" to listOf("Sci-Fi", "Drama"))
        assertEquals(listOf("Recomendados para você", "Porque você viu Interestelar"), rows.map { it.title }); assertTrue(rows[0].items.take(15).all { it.id.startsWith("scifi") })
        assertTrue(rows[1].items.none { a -> rows[0].items.take(6).any { it.id == a.id } })
    }

    @Test fun `retrospectiva so no fim do ano`() {
        fun at(y: Int, m: Int, d: Int) = RecapSeason.now(java.time.LocalDate.of(y, m, d))?.name
        assertEquals(null, at(2026, 11, 30)); assertEquals(null, at(2026, 12, 14)); assertEquals("2026", at(2026, 12, 15)); assertEquals("2026", at(2027, 1, 7)); assertEquals(null, at(2027, 1, 8)); assertEquals(null, at(2027, 6, 30))
        val z = java.time.ZoneId.of("America/Sao_Paulo"); fun t(m: Int, d: Int, h: Int) = java.time.LocalDateTime.of(2026, m, d, h, 0).atZone(z).toInstant().toEpochMilli()
        assertEquals(RecapRhythm("Dezembro", 3, "À noite", 2, 3), RecapRhythm.of(listOf(t(11, 2, 9), t(12, 1, 20), t(12, 1, 22), t(12, 5, 2)), z)); assertEquals(null, RecapRhythm.of(emptyList(), z))
    }
}
