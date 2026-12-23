package com.moonlight.android.data

import com.moonlight.android.data.online.SpotifyParser
import com.moonlight.android.data.online.isYouTubePlaylistLink
import com.moonlight.android.data.online.normalizePlaylistUrl
import com.moonlight.android.service.crossfadeVolumes
import com.moonlight.android.service.effectiveFadeMs
import org.junit.Assert.*
import org.junit.Test

class MusicUpgradeTest {
    @Test fun `separa artista do titulo quando a tag esta vazia`() {
        assertEquals("Sparks" to "coldplay", TrackMeta.clean("@coldplay  - Sparks (Lyrics)", "<unknown>"))
        assertEquals("BRENDA" to "Alee, Klisman", TrackMeta.clean("Alee, Klisman - BRENDA", "<unknown>"))
        assertEquals("ARE WE STILL FRIENDS" to "Artista desconhecido", TrackMeta.clean("ARE WE STILL FRIENDS_", "<unknown>"))
        assertEquals("TUDO DE NOVO (part. Filipe Ret)" to "Alee", TrackMeta.clean("Alee - TUDO DE NOVO (part. Filipe Ret)", null))
    }

    @Test fun `respeita a tag de artista existente`() {
        assertEquals("A - B" to "Banda", TrackMeta.clean("A - B", "Banda"))
    }

    @Test fun `fade comeca em uma musica, termina na outra e nao abre buraco`() {
        assertEquals(1f, crossfadeVolumes(0f).first, 0.001f)
        assertEquals(0f, crossfadeVolumes(0f).second, 0.001f)
        assertEquals(0f, crossfadeVolumes(1f).first, 0.001f)
        assertEquals(1f, crossfadeVolumes(1f).second, 0.001f)
        for (i in 0..10) { val (a, b) = crossfadeVolumes(i / 10f); assertEquals(1f, a * a + b * b, 0.001f) }
    }

    @Test fun `fade nunca passa de um quarto da faixa`() {
        assertEquals(5000, effectiveFadeMs(5000, 180_000))
        assertEquals(2500, effectiveFadeMs(5000, 10_000))
        assertEquals(0, effectiveFadeMs(5000, -1))
    }

    @Test fun `presets do equalizador interpolam entre frequencias`() {
        assertEquals(0f, EqPreset.FLAT.gainDbAt(1000), 0.001f)
        assertEquals(7f, EqPreset.BASS.gainDbAt(30), 0.001f)
        assertTrue(EqPreset.BASS.gainDbAt(100) in 4f..7f)
    }

    @Test fun `reconhece links de playlist`() {
        assertTrue(isYouTubePlaylistLink("https://music.youtube.com/playlist?list=PLabc-1&si=x"))
        assertFalse(isYouTubePlaylistLink("https://youtu.be/abc"))
        assertEquals("https://www.youtube.com/playlist?list=PLabc-1", normalizePlaylistUrl("https://music.youtube.com/playlist?list=PLabc-1&si=x"))
        assertEquals("playlist" to "37i9dQ", SpotifyParser.parseLink("https://open.spotify.com/intl-pt/playlist/37i9dQ?si=1"))
        assertNull(SpotifyParser.parseLink("alee brenda"))
    }
}
