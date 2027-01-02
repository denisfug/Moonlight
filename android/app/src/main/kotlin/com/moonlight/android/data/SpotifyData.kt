package com.moonlight.android.data

import android.content.Context
import android.net.Uri
import com.moonlight.android.data.online.OnlineMusic
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import java.io.InputStream
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.zip.ZipInputStream

/**
 * O arquivo que o próprio Spotify entrega em Conta > Privacidade > "Baixar seus dados".
 * Serve para qualquer conta, grátis ou Premium, sem senha nem chave: playlists,
 * curtidas e o que a pessoa ouviu.
 */
object SpotifyData {
    data class Song(val title: String, val artist: String)
    data class Heard(val song: Song, val at: Long, val ms: Long)
    class Found(val playlists: List<Pair<String, List<Song>>>, val liked: List<Song>, val heard: List<Heard>) { val empty get() = playlists.isEmpty() && liked.isEmpty() && heard.isEmpty() }

    private val json = Json { ignoreUnknownKeys = true }
    private fun JsonElement?.o() = this as? JsonObject
    private fun JsonElement?.a(): List<JsonElement> = (this as? JsonArray).orEmpty()
    private fun JsonObject.s(vararg k: String) = k.firstNotNullOfOrNull { (this[it] as? JsonPrimitive)?.contentOrNull?.takeIf { v -> v.isNotBlank() } }
    private fun JsonObject.n(vararg k: String) = k.firstNotNullOfOrNull { (this[it] as? JsonPrimitive)?.longOrNull }
    private val MINUTE = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
    private const val MAX = 64L shl 20

    fun read(input: InputStream): Found {
        val lists = ArrayList<Pair<String, List<Song>>>(); val liked = ArrayList<Song>(); val heard = ArrayList<Heard>()
        ZipInputStream(input.buffered()).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                val name = e.name.substringAfterLast('/')
                val kind = when {
                    !name.endsWith(".json") -> null
                    name.startsWith("Playlist") -> 0
                    name == "YourLibrary.json" -> 1
                    name.startsWith("StreamingHistory") || name.startsWith("Streaming_History_Audio") || name.startsWith("endsong") -> 2
                    else -> null
                } ?: continue
                val root = runCatching { json.parseToJsonElement(limited(z)) }.getOrNull() ?: continue
                when (kind) {
                    0 -> root.o()?.get("playlists").a().forEach { p -> val o = p.o() ?: return@forEach
                        lists += (o.s("name") ?: "Playlist do Spotify") to o["items"].a().mapNotNull { song((it.o()?.get("track") ?: it).o()) } }
                    1 -> root.o()?.get("tracks").a().mapNotNullTo(liked) { song(it.o()) }
                    else -> root.a().mapNotNullTo(heard) { heard(it.o()) }
                }
            }
        }
        return Found(lists.filter { it.second.isNotEmpty() }, liked, heard.distinctBy { it.at to it.song })
    }

    private fun limited(z: InputStream): String {
        val out = java.io.ByteArrayOutputStream(); val b = ByteArray(1 shl 16)
        while (true) { val n = z.read(b); if (n < 0) break; out.write(b, 0, n); check(out.size() <= MAX) { "arquivo grande demais" } }
        return out.toString("UTF-8")
    }

    private fun song(o: JsonObject?): Song? { val t = o?.s("trackName", "track") ?: return null; return Song(t, o.s("artistName", "artist") ?: return null) }

    private fun heard(o: JsonObject?): Heard? {
        val t = o?.s("trackName", "master_metadata_track_name") ?: return null
        val a = o.s("artistName", "master_metadata_album_artist_name") ?: return null
        val end = o.s("ts")?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() }
            ?: o.s("endTime")?.let { runCatching { LocalDateTime.parse(it, MINUTE).toInstant(ZoneOffset.UTC).toEpochMilli() }.getOrNull() } ?: return null
        val ms = o.n("msPlayed", "ms_played") ?: return null
        return Heard(Song(t, a), end - ms, ms)
    }

    /** Traz para o app. Repetir o arquivo não duplica. Devolve o resultado em palavras. */
    suspend fun bring(c: Context, file: Uri): String = withContext(Dispatchers.IO) {
        val f = runCatching { c.contentResolver.openInputStream(file)!!.use { read(it) } }.getOrNull()
        if (f == null || f.empty) return@withContext "Esse arquivo não parece ser o do Spotify. Escolha o .zip do e-mail deles."
        val db = MoonlightDatabase.get(c); val repo = PlaylistRepository(db.playlistDao())
        var songs = 0
        val lists = f.playlists + (if (f.liked.isEmpty()) emptyList() else listOf("Curtidas do Spotify" to f.liked))
        lists.forEach { (name, l) -> val id = repo.findOrCreate(name); songs += l.count { repo.addTrack(id, it.title, it.artist, OnlineMusic.matchUri(it.title, it.artist), null) } }
        val dao = db.musicHistoryDao(); val old = dao.all().map { it.playedAt }.toHashSet()
        val since = System.currentTimeMillis() - 400L * 86_400_000
        // Menos de 30 s é pulo: não diz do que a pessoa gosta.
        val fresh = f.heard.filter { it.at > since && it.ms >= 30_000 && it.at !in old }
        fresh.sortedBy { it.at }.map { MusicHistoryEntry(title = it.song.title, artist = it.song.artist, uri = OnlineMusic.matchUri(it.song.title, it.song.artist), playedAt = it.at, listenedMs = it.ms) }
            .chunked(500).forEach { dao.insertAll(it) }
        "Vieram ${lists.size} playlists, $songs músicas novas e ${fresh.size} escutas do último ano"
    }
}
