package com.moonlight.android.data.online

import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/** Trecho de 30 s de um clipe oficial. [page] é a página dele na Apple, que oferece a prévia. */
data class Clip(val title: String, val artist: String, val video: String, val page: String)

/** Clipe para o fundo do player, da busca pública da Apple (iTunes Search). Toca mudo e não é guardado. */
object Clips {
    private val http = OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(12, TimeUnit.SECONDS).build()
    private val json = Json { ignoreUnknownKeys = true }
    private val seen = LruCache<String, List<Clip>>(60)

    /** O da própria música; sem ele, outro do mesmo artista. Nunca de outra pessoa. */
    fun pick(all: List<Clip>, title: String, artist: String): Clip? {
        val mine = all.filter { Vibe.who(it.artist) == Vibe.who(artist) }
        return mine.firstOrNull { Vibe.song(it.title) == Vibe.song(title) } ?: mine.takeIf { it.isNotEmpty() }?.let { it[Math.floorMod(title.hashCode(), it.size)] }
    }

    fun parse(body: String): List<Clip> = ((json.parseToJsonElement(body) as? JsonObject)?.get("results") as? JsonArray).orEmpty().mapNotNull { e ->
        val o = e as? JsonObject ?: return@mapNotNull null
        fun s(k: String) = (o[k] as? JsonPrimitive)?.contentOrNull.orEmpty()
        val video = s("previewUrl")
        if (!video.startsWith("https://") || s("kind") != "music-video") null else Clip(s("trackName"), s("artistName"), video, s("trackViewUrl"))
    }

    suspend fun find(title: String, artist: String): Clip? {
        val main = MusicParser.mainArtist(artist)
        return pick(search("$main ${title.substringBefore(" (")}"), title, artist)?.takeIf { Vibe.song(it.title) == Vibe.song(title) } ?: pick(search(main), title, artist)
    }

    private suspend fun search(q: String): List<Clip> = seen.get(q) ?: withContext(Dispatchers.IO) {
        val url = "https://itunes.apple.com/search".toHttpUrl().newBuilder().addQueryParameter("term", q).addQueryParameter("entity", "musicVideo").addQueryParameter("country", "BR").addQueryParameter("limit", "25").build()
        runCatching { http.newCall(Request.Builder().url(url).build()).execute().use { r -> if (r.isSuccessful) parse(r.body?.string().orEmpty()) else null } }.getOrNull()
    }?.also { seen.put(q, it) }.orEmpty()
}
