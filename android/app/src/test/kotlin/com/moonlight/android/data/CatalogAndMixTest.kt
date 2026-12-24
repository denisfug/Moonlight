package com.moonlight.android.data

import com.moonlight.android.data.online.CardKind
import com.moonlight.android.data.online.MusicParser
import com.moonlight.android.service.Loudness
import com.moonlight.android.service.MixPlanner
import com.moonlight.android.ui.components.dominantColor
import com.moonlight.android.ui.components.sizedCover
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.*
import org.junit.Test

/** Usa respostas reais do YouTube Music (23/12/2026), só encurtadas. */
class CatalogAndMixTest {
    private fun real(name: String) =
        Json.parseToJsonElement(javaClass.getResource("/ytm/$name.json")!!.readText()) as JsonObject

    @Test fun `pagina do artista traz musicas, discografia e historia`() {
        val a = MusicParser.artist("UC", real("artist"))!!
        assertEquals("Coldplay", a.name)
        assertEquals("487 mi ouvintes mensais", a.listeners)
        assertEquals("The Scientist", a.songs.first().title)
        assertEquals("youtube:gm-Y9idMMQ4", a.songs.first().uri)
        assertTrue(a.about.startsWith("Coldplay é uma banda britânica"))
        assertNotNull(a.photo); assertTrue(a.songsId!!.startsWith("VL"))
        assertEquals(listOf("Álbuns", "Singles e EPs"), a.shelves.take(2).map { it.title })
        assertEquals(CardKind.ALBUM, a.shelves[0].cards[0].kind)
        assertNotNull(a.shelves[0].moreId)
        assertEquals(CardKind.VIDEO, a.shelves[2].cards[0].kind)
        assertEquals(CardKind.ARTIST, a.shelves.last().cards[0].kind)
    }

    @Test fun `album e playlist`() {
        val al = MusicParser.collection(real("album"))
        assertEquals("A Rush of Blood to the Head", al.title)
        assertEquals("Coldplay", al.artist)
        assertEquals("Politik", al.tracks[0].title)
        assertEquals("Coldplay", al.tracks[0].artist)
        assertEquals(319_000L, al.tracks[0].durationMs)
        assertNotNull(al.tracks[0].coverUrl)
        val pl = MusicParser.collection(real("playlist"))
        assertEquals("The Scientist", pl.tracks[0].title)
        assertNotNull(pl.nextToken)
    }

    @Test fun `radio, discografia e busca de artistas`() {
        val r = MusicParser.radio(real("radio"))
        assertEquals("Yellow" to "Coldplay", r[1].title to r[1].artist)
        assertEquals(267_000L, r[1].durationMs)
        assertEquals("Moon Music (Full Moon Edition)", MusicParser.grid(real("more0")).first().title)
        assertEquals("Coldplay", MusicParser.artists(real("search_artist")).first().title)
    }

    @Test fun `nome principal do artista`() {
        assertEquals("Alee", MusicParser.mainArtist("Alee, Klisman"))
        assertEquals("The Chainsmokers", MusicParser.mainArtist("The Chainsmokers e Coldplay"))
        assertEquals("Coldplay", MusicParser.mainArtist("Coldplay feat. Rihanna"))
        assertTrue(MusicParser.sameName("Beyoncé", "beyonce"))
        assertFalse(MusicParser.sameName("Coldplay", "Coldplay Tribute"))
    }

    private fun tail(duration: Long, level: (Long) -> Float): Loudness {
        val from = duration - 30_000
        return Loudness(from, 100, FloatArray(300) { level(from + it * 100L) })
    }

    @Test fun `silencio no fim nao engole a passagem`() {
        val p = MixPlanner.plan(200_000, tail(200_000) { if (it < 190_000) 0.3f else 0f }, null)!!
        assertEquals(8000, p.lengthMs)
        assertEquals(190_000.0, (p.outStartMs + p.lengthMs).toDouble(), 300.0)
    }

    @Test fun `musica que ja termina sumindo passa junto com a queda`() {
        val p = MixPlanner.plan(200_000, tail(200_000) { t -> if (t < 188_000) 0.3f else 0.3f * (1 - (t - 188_000) / 12_000f) }, null)!!
        assertTrue("começou em ${p.outStartMs}", p.outStartMs in 189_000..196_000)
        assertTrue(p.lengthMs in 5000..12000)
    }

    @Test fun `silencio no comeco da proxima e pulado`() {
        val head = Loudness(0, 100, FloatArray(120) { if (it < 30) 0f else 0.3f })
        assertEquals(2900, MixPlanner.plan(200_000, null, head)!!.inStartMs)
    }

    @Test fun `faixa muito curta nao tem passagem e a curta tem uma menor`() {
        assertNull(MixPlanner.plan(8_000, null, null))
        assertEquals(6000, MixPlanner.plan(24_000, null, null)!!.lengthMs)
    }

    @Test fun `capas sao pedidas no tamanho certo`() {
        assertEquals("https://yt3.googleusercontent.com/x=w160-h160-p-l90-rj", sizedCover("https://yt3.googleusercontent.com/x=w1200-h1200-p-l90-rj", 160))
        assertEquals("https://i.ytimg.com/vi/a/mqdefault.jpg", sizedCover("https://i.ytimg.com/vi/a/hqdefault.jpg", 160))
        assertEquals("content://a", sizedCover("content://a", 160))
    }

    @Test fun `cor da capa prefere a viva ao cinza`() {
        val px = IntArray(100) { if (it < 60) 0xFF888888.toInt() else 0xFFE02020.toInt() }
        val c = dominantColor(px)
        assertTrue((c shr 16 and 255) > 180 && (c and 255) < 80)
    }
}
