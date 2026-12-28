package com.moonlight.android.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Traz playlists do Mochy Music a partir de um arquivo que a pessoa escolhe
 * (formato "mochy-transfer"). São só títulos, artistas e capas. O arquivo nunca
 * vai dentro do app nem do repositório: a biblioteca é de cada um.
 */
object MochyImport {
    data class Track(val videoId: String, val title: String, val artist: String, val thumbnailUrl: String?)
    data class Playlist(val name: String, val tracks: List<Track>)

    internal fun parse(jsonText: String): List<Playlist> {
        val root = Json.parseToJsonElement(jsonText).jsonObject
        val playlists = root["playlists"]?.jsonArray.orEmpty()
        return playlists.map { el ->
            val obj = el.jsonObject
            val name = obj["name"]?.jsonPrimitive?.content ?: "Importado"
            val tracks = obj["tracks"]?.jsonArray.orEmpty().mapNotNull { t ->
                val to = t.jsonObject
                val videoId = to["videoId"]?.jsonPrimitive?.content ?: return@mapNotNull null
                Track(
                    videoId = videoId,
                    title = to["title"]?.jsonPrimitive?.content ?: videoId,
                    artist = to["artist"]?.jsonPrimitive?.content ?: "",
                    thumbnailUrl = to["thumbnailUrl"]?.jsonPrimitive?.content
                )
            }
            Playlist(name = name, tracks = tracks)
        }
    }

    data class Result(val playlistsCreated: Int, val tracksAdded: Int, val tracksSkipped: Int)

    /** Importa tudo para o PlaylistRepository. Seguro rodar mais de uma vez — não duplica
     * playlists com o mesmo nome nem faixas com o mesmo videoId (ver PlaylistRepository). */
    suspend fun importInto(repo: PlaylistRepository, playlists: List<Playlist>): Result {
        var created = 0
        var added = 0
        var skipped = 0
        for (pl in playlists) {
            if (pl.tracks.isEmpty()) continue
            val id = repo.findOrCreate(if (pl.name.endsWith("(Mochy)")) pl.name else "${pl.name} (Mochy)")
            created++
            for (t in pl.tracks) {
                val wasAdded = repo.addTrack(
                    playlistId = id,
                    title = t.title,
                    artist = t.artist,
                    uri = "youtube:${t.videoId}",
                    albumArtUri = t.thumbnailUrl
                )
                if (wasAdded) added++ else skipped++
            }
        }
        return Result(playlistsCreated = created, tracksAdded = added, tracksSkipped = skipped)
    }
}
