package com.moonlight.android.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FilmsTest {
    private val day = 86_400_000L
    private fun film(bytes: Long, total: Long) = Film(SavedFilm("movie", "x", 0, 0, "X", ""), "https://x", Film.State.DOWNLOADING, 0, bytes, total)

    @Test fun `apaga um dia depois de ver ou sete dias parado`() {
        val t = 100 * day
        assertFalse(Films.expired(t, t - 2 * day, t - day / 2, true))
        assertTrue(Films.expired(t, t - 2 * day, t - day - 1, true))
        assertFalse(Films.expired(t, t - 20 * day, t - 3 * day, false))
        assertTrue(Films.expired(t, t - 8 * day, 0, false))
        // Visto até o fim antes de baixar de novo não conta como terminado.
        assertFalse(Films.expired(t, t - 2 * day, 0, true))
    }

    @Test fun `limite conta o tamanho final do que esta baixando`() {
        val gb = 1024L * 1024 * 1024
        assertTrue(Films.fits(listOf(film(1, 2 * gb)), gb)); assertFalse(Films.fits(listOf(film(1, 2 * gb)), gb + 1))
        assertEquals("597 MB", Films.gb(597L * 1024 * 1024)); assertEquals("1,5 GB", Films.gb(gb * 3 / 2))
        assertEquals("s1e2", SavedFilm("series", "a", 1, 2, "", "").videoId)
    }

    @Test fun `nome e tipo do arquivo que vai para a pasta`() {
        assertEquals("Fulano O filme 2", FilmFolder.fileName(SavedFilm("movie", "x", 0, 0, " Fulano: O filme/2? ", "")))
        assertEquals("Serie T01E04", FilmFolder.fileName(SavedFilm("series", "x", 1, 4, "Serie", "")))
        assertEquals("Video", FilmFolder.fileName(SavedFilm("movie", "x", 0, 0, "???", "")))
        assertEquals("mp4", FilmFolder.kind(byteArrayOf(0, 0, 0, 24) + "ftypisom".toByteArray(), "https://x/a").first)
        assertEquals("mkv", FilmFolder.kind(byteArrayOf(0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte()), "https://x/a.mp4").first)
        assertEquals("ts", FilmFolder.kind(byteArrayOf(0x47, 0x40), "https://x/a").first)
    }
}
