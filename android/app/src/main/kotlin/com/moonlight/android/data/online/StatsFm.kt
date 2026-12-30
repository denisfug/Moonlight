package com.moonlight.android.data.online

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

data class StatsArtist(val name: String, val photo: String?)

/**
 * stats.fm: lê o perfil público da pessoa (o que ela mais ouve no Spotify ou Apple Music).
 * Só precisa do nome de usuário: nenhuma senha, e nada é gravado lá.
 */
object StatsFm {
    const val WEEKS = "weeks"; const val MONTHS = "months"; const val ALWAYS = "lifetime"
    private const val API = "https://api.stats.fm/api/v1/users"
    private val http = OkHttpClient.Builder().connectTimeout(12, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).build()
    private val json = Json { ignoreUnknownKeys = true }

    private fun keep(c: Context) = c.applicationContext.getSharedPreferences("statsfm", 0)
    fun user(c: Context): String = keep(c).getString("user", "").orEmpty()
    fun setUser(c: Context, name: String) = keep(c).edit().putString("user", name).apply()

    /** Aceita o nome, @nome ou o link do perfil. */
    fun nameIn(text: String): String = text.trim().substringBefore('?').trimEnd('/').let { t ->
        if ("stats.fm/" in t) t.substringAfter("stats.fm/").removePrefix("user/").substringBefore('/') else t.removePrefix("@")
    }.trim()

    private fun JsonElement?.o() = this as? JsonObject
    private fun JsonElement?.a(): List<JsonElement> = (this as? JsonArray) ?: emptyList()
    private fun JsonObject?.s(k: String) = (this?.get(k) as? JsonPrimitive)?.contentOrNull

    fun parseTracks(body: String): List<OnlineTrack> = json.parseToJsonElement(body).o()?.get("items").a().mapNotNull { e ->
        val t = e.o()?.get("track").o() ?: return@mapNotNull null
        val title = t.s("name")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        val artist = t["artists"].a().mapNotNull { it.o().s("name") }.joinToString(", ")
        OnlineTrack(title, artist, OnlineMusic.matchUri(title, artist), t["albums"].a().firstOrNull().o().s("image"), (t["durationMs"] as? JsonPrimitive)?.longOrNull ?: 0)
    }

    fun parseArtists(body: String): List<StatsArtist> = json.parseToJsonElement(body).o()?.get("items").a().mapNotNull { e ->
        val a = e.o()?.get("artist").o() ?: return@mapNotNull null
        StatsArtist(a.s("name") ?: return@mapNotNull null, a.s("image"))
    }

    suspend fun tracks(user: String, range: String): List<OnlineTrack> = parseTracks(get(user, "top/tracks", range))
    suspend fun artists(user: String, range: String): List<StatsArtist> = parseArtists(get(user, "top/artists", range))

    private suspend fun get(user: String, what: String, range: String): String = withContext(Dispatchers.IO) {
        val url = API.toHttpUrl().newBuilder().addPathSegment(user).addPathSegments(what).addQueryParameter("range", range).addQueryParameter("limit", "50").build()
        http.newCall(Request.Builder().url(url).header("User-Agent", "Moonlight/1.0 (+https://github.com/denisfug/Moonlight)").build()).execute().use { r ->
            when {
                r.isSuccessful -> r.body?.string().orEmpty()
                r.code == 404 -> throw IOException("não achei \"$user\" no stats.fm, ou o perfil esconde as mais ouvidas. Lá, em Privacidade, deixe as listas públicas")
                r.code == 401 || r.code == 403 -> throw IOException("esse perfil está fechado. No stats.fm, deixe as estatísticas públicas em Privacidade")
                else -> throw IOException("o stats.fm respondeu HTTP ${r.code}")
            }
        }
    }
}
