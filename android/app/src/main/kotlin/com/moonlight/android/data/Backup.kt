package com.moonlight.android.data

import android.content.Context
import com.moonlight.android.data.addon.AddonSourceManager
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Playlists, favoritos, progresso e fontes num arquivo só. Contas e senhas ficam de fora. */
object Backup {
    @Serializable data class Song(val title: String, val artist: String, val uri: String, val cover: String? = null)
    @Serializable data class Album(val name: String, val about: String = "", val songs: List<Song>, val source: String = "")
    @Serializable data class Heard(val title: String, val artist: String, val uri: String, val cover: String? = null, val at: Long, val ms: Long)
    @Serializable data class File(val moonlight: Int = 1, val playlists: List<Album>, val library: String, val addons: List<String>, val music: List<String>, val heard: List<Heard> = emptyList())

    private val json = Json { ignoreUnknownKeys = true }

    suspend fun export(context: Context): String {
        val db = MoonlightDatabase.get(context)
        val lists = db.playlistDao().playlists().first().map { p ->
            Album(p.name, p.about, db.playlistDao().itemsOf(p.id).first().map { Song(it.title, it.artist, it.uri, it.albumArtUri) }, p.source)
        }
        return json.encodeToString(File.serializer(), File(1, lists, LibraryRepository(db.libraryDao()).exportJson(),
            db.addonSourceDao().observeAll().first().map { it.manifestUrl },
            db.sourceDao().all().map { it.type }.filter { it != SourceType.SUBSONIC && it != SourceType.YOUTUBE }.distinct().map { it.name },
            db.musicHistoryDao().all().map { Heard(it.title, it.artist, it.uri, it.albumArtUri, it.playedAt, it.listenedMs) }))
    }

    /** Junta com o que já existe; rodar duas vezes não duplica nada. Devolve o que aconteceu, em palavras. */
    suspend fun restore(context: Context, text: String): String {
        val f = runCatching { json.decodeFromString(File.serializer(), text) }.getOrNull() ?: return "Esse arquivo não é uma cópia do Moonlight"
        val db = MoonlightDatabase.get(context)
        val lists = PlaylistRepository(db.playlistDao())
        var songs = 0
        f.playlists.asReversed().forEach { p ->
            val isNew = db.playlistDao().idByName(p.name) == null
            val id = lists.findOrCreate(p.name)
            if (isNew && p.about.isNotBlank()) lists.edit(id, p.name, p.about)
            songs += p.songs.count { lists.addTrack(id, it.title, it.artist, it.uri, it.cover) }
            if (p.source.isNotBlank()) PlaylistSync.follow(context, id, p.source, p.songs.map { it.uri })
        }
        LibraryRepository(db.libraryDao()).mergeFrom(f.library)
        val old = db.musicHistoryDao().all().map { it.playedAt }.toSet()
        f.heard.filter { it.at !in old }.forEach { db.musicHistoryDao().insert(MusicHistoryEntry(title = it.title, artist = it.artist, uri = it.uri, albumArtUri = it.cover, playedAt = it.at, listenedMs = it.ms)) }
        val have = db.sourceDao().all().map { it.type.name }
        f.music.filter { it !in have }.forEach { n -> runCatching { SourceType.valueOf(n) }.getOrNull()?.let { db.sourceDao().upsert(StreamSource(type = it, label = "")) } }
        val addons = AddonSourceManager.get(context)
        val missed = f.addons.count { !addons.add(it).ok }
        return "Voltaram: playlists ${f.playlists.size}, músicas $songs" + if (missed > 0) ". $missed fontes não responderam" else ""
    }
}
