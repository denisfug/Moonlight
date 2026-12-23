package com.moonlight.android.data

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Teste reproduzível do parsing da biblioteca importada do Mochy Music (ver
 * MochyImport.kt e assets/import/mochy_library.json). Só testa `parse`
 * (função pura, sem Android/Context), já que a importação para o Room
 * (`importInto`) é exercida manualmente contra o PlaylistRepository real.
 */
class MochyImportTest {
    private val sampleJson = """
        {"source":"mochy-move-test","playlists":[
          {"name":"Magic","tracks":[
            {"videoId":"abc123","title":"Song A","artist":"Artist A","thumbnailUrl":"https://example.com/a.jpg"},
            {"videoId":"def456","title":"Song B","artist":"","thumbnailUrl":null}
          ]},
          {"name":"Empty","tracks":[]}
        ]}
    """.trimIndent()

    @Test
    fun `parse reads playlists and tracks`() {
        val playlists = MochyImport.parse(sampleJson)
        assertEquals(2, playlists.size)
        assertEquals("Magic", playlists[0].name)
        assertEquals(2, playlists[0].tracks.size)
        assertEquals("abc123", playlists[0].tracks[0].videoId)
        assertEquals("Song A", playlists[0].tracks[0].title)
        assertEquals("Artist A", playlists[0].tracks[0].artist)
        assertEquals("https://example.com/a.jpg", playlists[0].tracks[0].thumbnailUrl)
        assertEquals("", playlists[0].tracks[1].artist)
        assertEquals("Empty", playlists[1].name)
        assertEquals(0, playlists[1].tracks.size)
    }

    @Test
    fun `parse tolerates missing optional fields`() {
        val json = """{"playlists":[{"name":"X","tracks":[{"videoId":"id1"}]}]}"""
        val playlists = MochyImport.parse(json)
        assertEquals(1, playlists.size)
        val track = playlists[0].tracks[0]
        assertEquals("id1", track.videoId)
        assertEquals("id1", track.title)
        assertEquals("", track.artist)
    }
}
