package com.moonlight.android.data

import com.moonlight.android.data.addon.FreeCinema
import com.moonlight.android.data.addon.Stremio
import com.moonlight.android.data.online.MusicSources
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StoreTest {
    private fun obj(t: String) = Json.parseToJsonElement(t).jsonObject

    @Test fun `cinema livre fala a lingua dos addons`() {
        val c = Stremio.parseCatalog(FreeCinema.catalog(obj("""{"response":{"docs":[{"identifier":"filme_1","title":"Um Filme","year":1942}]}}"""))).getOrThrow()
        assertEquals("ia:filme_1", c.single().id); assertEquals("1942", c.single().releaseInfo)
        val m = Stremio.parseMeta(FreeCinema.meta("ia:filme_1", obj("""{"metadata":{"title":"Um Filme","description":"Linha<br />dois &amp; tr&quot;es","director":["Ana"]}}"""))).getOrThrow()
        assertEquals("Linha\ndois & tr\"es", m.preview.description); assertEquals(listOf("Ana"), m.directors)
    }

    @Test fun `acha o mesmo filme no acervo sem confundir com remake`() {
        assertTrue(FreeCinema.sameFilm("The Night of the Living Dead", "1968", "Night of the Living Dead (1968)", ""))
        assertTrue(FreeCinema.sameFilm("Nosferatu", "1922", "Nosferatu", "1922"))
        assertTrue(!FreeCinema.sameFilm("Nosferatu", "2024", "Nosferatu", "1922"))
        assertTrue(!FreeCinema.sameFilm("Night", "1968", "Night of the Living Dead", "1968"))
    }

    @Test fun `audius deixa de fora o que nao toca`() {
        val t = MusicSources.audius(obj("""{"data":[{"id":"a1","title":"Boa","duration":61,"user":{"name":"Eu"},"artwork":{"480x480":"https://x/c.jpg"}},{"id":"b","title":"Paga","is_streamable":false}]}"""))
        assertEquals("https://api.audius.co/v1/tracks/a1/stream?app_name=Moonlight", t.single().uri); assertEquals(61_000L, t.single().durationMs)
    }

    @Test fun `radio so com https e sem repetir`() {
        val r = MusicSources.stations(Json.parseToJsonElement("""[{"name":" Rádio A ","url_resolved":"https://a/s","country":"Brazil"},{"name":"A2","url_resolved":"https://a/s"},{"name":"B","url_resolved":"http://b/s"}]""").jsonArray)
        assertEquals("Rádio A", r.single().title); assertTrue(r.single().artist.contains("Brazil"))
    }
}
