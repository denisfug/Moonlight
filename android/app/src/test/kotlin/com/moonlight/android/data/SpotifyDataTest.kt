package com.moonlight.android.data

import com.moonlight.android.data.online.OnlineTrack
import com.moonlight.android.data.online.SpotifyParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class SpotifyDataTest {
    private fun zip(vararg f: Pair<String, String>) = ByteArrayOutputStream().also { o -> ZipOutputStream(o).use { z -> f.forEach { (n, t) -> z.putNextEntry(ZipEntry(n)); z.write(t.toByteArray()); z.closeEntry() } } }.toByteArray().inputStream()

    @Test fun `le playlists, curtidas e os dois tipos de historico`() {
        val f = SpotifyData.read(zip(
            "Spotify Account Data/Playlist1.json" to """{"playlists":[{"name":"God is king","items":[{"track":{"trackName":"Neemias","artistName":"Os Meireles","albumName":"x","trackUri":"spotify:track:1"}},{"track":null,"episode":{}}]},{"name":"Vazia","items":[]}]}""",
            "Spotify Account Data/YourLibrary.json" to """{"tracks":[{"artist":"Rubel","album":"y","track":"Partilhar","uri":"z"}]}""",
            "Spotify Account Data/StreamingHistory_music_0.json" to """[{"endTime":"2026-12-01 10:03","artistName":"Rubel","trackName":"Partilhar","msPlayed":180000}]""",
            "Streaming_History_Audio_2026_1.json" to """[{"ts":"2026-12-02T10:00:00Z","ms_played":60000,"master_metadata_track_name":"Neemias","master_metadata_album_artist_name":"Os Meireles"},{"ts":"2026-12-02T11:00:00Z","ms_played":9,"master_metadata_track_name":null}]""",
            "Userdata.json" to """{"email":"nao ler"}""", "Playlist2.json" to "quebrado"))
        assertEquals(listOf("God is king" to listOf(SpotifyData.Song("Neemias", "Os Meireles"))), f.playlists)
        assertEquals(listOf(SpotifyData.Song("Partilhar", "Rubel")), f.liked)
        assertEquals(listOf(java.time.Instant.parse("2026-12-01T10:00:00Z").toEpochMilli(), java.time.Instant.parse("2026-12-02T09:59:00Z").toEpochMilli()), f.heard.map { it.at })
        assertTrue(SpotifyData.read("nada".byteInputStream()).empty)
    }

    @Test fun `link de musica compartilhado`() {
        assertEquals("abc1", SpotifyParser.parseTrack("Ouça isto https://open.spotify.com/intl-pt/track/abc1?si=9")); assertNull(SpotifyParser.parseTrack("https://open.spotify.com/playlist/x"))
        assertEquals("Neemias Os Meireles", SpotifyParser.trackName("""<script id="__NEXT_DATA__" type="application/json">{"props":{"entity":{"type":"track","name":"Neemias","artists":[{"name":"Os Meireles"}]}}}</script>"""))
    }

    @Test fun `recomenda o que combina com mais de uma e nao repete a playlist`() {
        fun t(n: String, a: String) = OnlineTrack(n, a, "youtube:$n$a", null)
        val r = Recommend.rank(listOf(listOf(t("A", "x"), t("B", "x"), t("C", "x"), t("Comum", "y")), listOf(t("Já tenho", "z"), t("Comum", "y"), t("D", "w"))), setOf(com.moonlight.android.data.online.Vibe.song("Já tenho")))
        assertEquals("Comum", r[0].title); assertTrue(r.none { it.title == "Já tenho" }); assertEquals(2, r.count { it.artist == "x" }); assertEquals(r.size, r.distinct().size)
    }
}
