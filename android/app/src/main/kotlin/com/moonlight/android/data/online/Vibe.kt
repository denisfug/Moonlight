package com.moonlight.android.data.online

import com.moonlight.android.data.TrackMeta
import java.text.Normalizer

/** Músicas na mesma vibe de uma, venha ela do YouTube Music, do aparelho ou de outra fonte. */
object Vibe {
    /** Lista vazia = sem internet ou nada parecido. Nunca lança. */
    suspend fun like(uri: String, title: String, artist: String, skipUris: Set<String> = emptySet(), skipSongs: Set<String> = emptySet()): List<OnlineTrack> = runCatching {
        val id = (if (OnlineMusic.isOnline(uri)) OnlineMusic.videoIdOf(uri) else null) ?: find(title, artist) ?: return emptyList()
        pick(MusicCatalog.radio(id), title, artist, skipUris, skipSongs)
    }.getOrDefault(emptyList())

    /** A mesma música no YouTube Music. Sem nome igual não serve: a vibe seria a de outra. */
    private suspend fun find(title: String, artist: String): String? {
        if (title.isBlank()) return null
        val who = if (TrackMeta.isUnknown(artist)) "" else artist
        val hit = OnlineMusic.search("$title $who".trim()).take(5).firstOrNull { song(it.title) == song(title) } ?: return null
        return OnlineMusic.videoIdOf(hit.uri)
    }

    /**
     * Tira outras versões da própria música, repetidas e o que já tocou, e não deixa um artista
     * dominar: no máximo 3 dele, nunca duas seguidas enquanto houver outra coisa.
     */
    fun pick(all: List<OnlineTrack>, title: String, artist: String, skipUris: Set<String>, skipSongs: Set<String>): List<OnlineTrack> {
        val seen = hashSetOf(song(title))
        val count = HashMap<String, Int>()
        val left = all.filter { it.uri !in skipUris && it.title.isNotBlank() && song(it.title) !in skipSongs && seen.add(song(it.title)) }
            .filter { t -> who(t.artist).let { a -> count[a] = (count[a] ?: 0) + 1; count[a]!! <= 3 } }.toMutableList()
        val out = ArrayList<OnlineTrack>()
        var last = who(artist)
        while (left.isNotEmpty()) {
            val i = left.indexOfFirst { who(it.artist) != last }.coerceAtLeast(0)
            out += left.removeAt(i).also { last = who(it.artist) }
        }
        return out
    }

    private fun who(artist: String) = plain(MusicParser.mainArtist(artist))

    /** Nome da música sem "(Ao Vivo)", "feat. X", "- Remastered"... */
    fun song(title: String): String =
        plain(title.replace(Regex("""\s*[(\[].*?[)\]]"""), "").replace(Regex("""\s+[-–]\s+.*$"""), "").replace(Regex("""\s+(feat|ft|part)\.?\s.*$""", RegexOption.IGNORE_CASE), "").ifBlank { title })

    private fun plain(s: String) = Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "").lowercase().filter { it.isLetterOrDigit() }
}
