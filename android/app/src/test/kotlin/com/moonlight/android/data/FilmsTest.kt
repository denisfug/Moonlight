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
}
