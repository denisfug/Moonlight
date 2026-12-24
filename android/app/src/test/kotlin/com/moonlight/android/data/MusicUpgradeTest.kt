package com.moonlight.android.data

import com.moonlight.android.data.online.SpotifyParser
import com.moonlight.android.data.online.isYouTubePlaylistLink
import com.moonlight.android.data.online.normalizePlaylistUrl
import com.moonlight.android.service.fadeDown
import com.moonlight.android.service.fadeUp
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

    @Test fun `uma some por inteiro e a outra chega ao volume cheio`() {
        assertEquals(1f, fadeDown(0f), 0.001f); assertEquals(0f, fadeDown(1f), 0.001f); assertEquals(0f, fadeDown(1.4f), 0.001f)
        assertEquals(0f, fadeUp(0f), 0.001f); assertEquals(1f, fadeUp(1f), 0.001f)
        for (i in 1..20) { assertTrue(fadeDown(i / 20f) < fadeDown((i - 1) / 20f)); assertTrue(fadeUp(i / 20f) > fadeUp((i - 1) / 20f)) }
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
