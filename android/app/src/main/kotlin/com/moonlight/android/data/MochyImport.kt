package com.moonlight.android.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Importa a biblioteca pessoal do Mochy Music (arquivo de migração próprio do
 * Mochy, formato "mochy-transfer") para as playlists locais do Moonlight
 * (ver Playlist.kt). O JSON em assets/import/mochy_library.json foi extraído
 * uma única vez do database/library.db de um backup mochy-move do usuário —
 * só playlists e faixas (título, ID do YouTube, capa), nenhum dado de login
 * ou token. As faixas importadas são só metadados (ver YouTubePlaylists.kt /
 * metadataRef): não há stream de áudio associado, mesma limitação já
 * documentada na auditoria da integração YouTube — reproduzi-las tenta abrir
 * a URI "youtube:ID", que a UI trata como "sem reprodução direta" (ver
 * PlaylistsScreen.kt).
 */
object MochyImport {
    data class Track(val videoId: String, val title: String, val artist: String, val thumbnailUrl: String?)
    data class Playlist(val name: String, val tracks: List<Track>)

    /** Lê e decodifica o asset bundled. Retorna lista vazia se o asset não existir. */
    suspend fun loadBundled(context: Context): List<Playlist> = withContext(Dispatchers.IO) {
        val text = try {
            context.assets.open("import/mochy_library.json").bufferedReader().use { it.readText() }
        } catch (e: Exception) {
            return@withContext emptyList()
        }
        parse(text)
    }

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
