package com.moonlight.android.ui.viewmodel

import android.app.Application
import android.content.ContentUris
import android.database.Cursor
import android.net.Uri
import android.provider.MediaStore
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import com.moonlight.android.data.TrackMeta
import com.moonlight.android.data.online.OnlineMusic
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

data class LocalTrack(
    val id: Long,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val uri: Uri,
    val albumArtUri: Uri?
)

fun LocalTrack.toMediaItem(): MediaItem =
    playableItem(uri.toString(), title, artist, albumArtUri?.toString())

/** Título e artista têm de bater: capa errada é pior do que nenhuma. */
fun sameSong(title: String, artist: String, wantTitle: String, wantArtist: String): Boolean {
    fun plain(t: String) = java.text.Normalizer.normalize(t.lowercase(), java.text.Normalizer.Form.NFD).replace(Regex("\\([^)]*\\)|[^a-z0-9 ]"), "").replace(Regex(" +"), " ").trim()
    val (a, b) = plain(title) to plain(wantTitle); val (x, y) = plain(artist) to plain(wantArtist)
    return a.isNotEmpty() && x.isNotEmpty() && (a == b || a.startsWith("$b ") || b.startsWith("$a ")) && (x in y || y in x)
}

class MusicViewModel(application: Application) : AndroidViewModel(application) {

    private val _tracks = MutableStateFlow<List<LocalTrack>>(emptyList())
    val tracks: StateFlow<List<LocalTrack>> = _tracks

    private val _loading = MutableStateFlow(false)
    val loading: StateFlow<Boolean> = _loading

    init { scan() }

    fun scan() {
        viewModelScope.launch(Dispatchers.IO) {
            _loading.value = true
            _tracks.value = queryTracks()
            _loading.value = false
            findCovers()
        }
    }

    /** Música do aparelho sem capa: procura uma vez a oficial pelo nome e guarda o endereço. */
    private suspend fun findCovers() {
        val app = getApplication<Application>()
        val saved = app.getSharedPreferences("capas", 0)
        fun has(u: Uri?) = u != null && runCatching { app.contentResolver.openInputStream(u)?.use { it.read() >= 0 } ?: false }.getOrDefault(false)
        fun put(urls: Map<Long, String>) { if (urls.isNotEmpty()) _tracks.value = _tracks.value.map { t -> urls[t.id]?.let { t.copy(albumArtUri = Uri.parse(it)) } ?: t } }
        val without = _tracks.value.filter { !TrackMeta.isUnknown(it.artist) && !has(it.albumArtUri) }
        // As capas já conhecidas entram todas de uma vez: uma por uma, a lista inteira se refazia a cada música.
        put(without.mapNotNull { t -> saved.getString("${t.title}|${t.artist}", null)?.takeIf { it.isNotEmpty() }?.let { t.id to it } }.toMap())
        val missing = without.filter { !saved.contains("${it.title}|${it.artist}") }
        val fresh = HashMap<Long, String>()
        var fails = 0
        for (t in missing) {
            val key = "${t.title}|${t.artist}"
            if (fails > 2) break      // sem internet: tenta na próxima vez
            val found = runCatching { OnlineMusic.search(key.replace('|', ' ')) }.onFailure { fails++ }.getOrNull() ?: continue
            val url = found.take(5).firstOrNull { sameSong(it.title, it.artist, t.title, t.artist) }?.coverUrl.orEmpty()
            saved.edit().putString(key, url).apply()
            if (url.isNotEmpty()) fresh[t.id] = url
            if (fresh.size >= 10) { put(fresh.toMap()); fresh.clear() }
            kotlinx.coroutines.delay(400)
        }
        put(fresh)
    }

    private fun queryTracks(): List<LocalTrack> {
        val ctx = getApplication<Application>().applicationContext
        val collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.ALBUM_ID,
        )
        val selection = "${MediaStore.Audio.Media.IS_MUSIC} != 0"
        val sortOrder = "${MediaStore.Audio.Media.TITLE} ASC"

        val list = mutableListOf<LocalTrack>()
        val cursor: Cursor? = ctx.contentResolver.query(
            collection, projection, selection, null, sortOrder
        )
        cursor?.use { c ->
            val idCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val titleCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
            val artistCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
            val albumCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
            val durCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
            val albumIdCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
            while (c.moveToNext()) {
                val id = c.getLong(idCol)
                val albumId = c.getLong(albumIdCol)
                val albumArtUri = ContentUris.withAppendedId(
                    Uri.parse("content://media/external/audio/albumart"), albumId
                )
                val (title, artist) = TrackMeta.clean(c.getString(titleCol) ?: "Sem título", c.getString(artistCol))
                list.add(
                    LocalTrack(
                        id = id,
                        title = title,
                        artist = artist,
                        album = c.getString(albumCol) ?: "Álbum desconhecido",
                        durationMs = c.getLong(durCol),
                        uri = ContentUris.withAppendedId(collection, id),
                        albumArtUri = albumArtUri
                    )
                )
            }
        }
        return list
    }
}
