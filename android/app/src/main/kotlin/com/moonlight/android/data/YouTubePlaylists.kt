package com.moonlight.android.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

/**
 * As PRÓPRIAS playlists do usuário via YouTube Data API v3,
 * autenticada com o access token obtido em GoogleAuth.fetchAccessToken().
 *
 * Escrever (add, remove, create) só funciona se a pessoa ligou "Mudar também no YouTube".
 *
 * Endpoints oficiais:
 *   GET /youtube/v3/playlists?part=snippet&mine=true
 *   GET /youtube/v3/playlistItems?part=snippet&playlistId=<id>
 *
 * Retorna apenas metadados (título, capa, contagem de itens). Não baixa,
 * não extrai e não reproduz stream de vídeo/áudio do YouTube.
 */
data class YouTubePlaylist(
    val id: String,
    val title: String,
    val itemCount: Int,
    val thumbnailUrl: String
)

data class YouTubePlaylistItem(
    val videoId: String,
    val title: String,
    val thumbnailUrl: String,
    val artist: String = ""
) {
    val metadataRef: String get() = "youtube:$videoId"
}

/**
 * Erro HTTP da YouTube Data API v3 com a mensagem legível do corpo JSON do
 * Google quando disponível (campo `error.message`), em vez de só "HTTP 403".
 * Auditoria YouTube Music (achado real): antes isso era descartado por
 * completo — `IllegalStateException("HTTP ${resp.code}")` — mesmo quando o
 * Google já mandava um motivo claro (quota excedida, escopo insuficiente,
 * projeto sem a API ativada, etc.) no corpo da resposta.
 */
class YouTubeApiException(val httpCode: Int, message: String) : Exception(message)

private fun parseApiError(httpCode: Int, body: String): YouTubeApiException {
    val reason = try {
        val err = Json.parseToJsonElement(body).jsonObject["error"]?.jsonObject
        val msg = err?.get("message")?.jsonPrimitive?.content
        val firstReason = err?.get("errors")?.jsonArray?.firstOrNull()?.jsonObject
            ?.get("reason")?.jsonPrimitive?.content
        when {
            msg != null && firstReason != null -> "$msg ($firstReason)"
            msg != null -> msg
            else -> null
        }
    } catch (_: Exception) {
        null
    }
    return YouTubeApiException(httpCode, reason ?: "HTTP $httpCode")
}

class YouTubePlaylistsApi(
    private val accessToken: String,
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .build(),
    // Injetável só para teste (MockWebServer) — em produção é sempre o host real.
    // Mesmo padrão das outras fontes no Desktop (app.youtubeBase, app.deezerBase, etc.).
    private val baseUrl: String = "https://www.googleapis.com"
) {
    suspend fun myPlaylists(): Result<List<YouTubePlaylist>> = withContext(Dispatchers.IO) {
        try {
            val url = "$baseUrl/youtube/v3/playlists" +
                "?part=snippet,contentDetails&mine=true&maxResults=50"
            val req = Request.Builder().url(url)
                .header("Authorization", "Bearer $accessToken")
                .build()
            http.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return@withContext Result.failure(parseApiError(resp.code, body))
                }
                val root = Json.parseToJsonElement(body).jsonObject
                val items = root["items"]?.jsonArray.orEmpty()
                val playlists = items.map { el ->
                    val obj = el.jsonObject
                    val id = obj["id"]?.jsonPrimitive?.content ?: ""
                    val snippet = obj["snippet"]?.jsonObject
                    val title = snippet?.get("title")?.jsonPrimitive?.content ?: ""
                    val thumbs = snippet?.get("thumbnails")?.jsonObject
                    val thumb = (thumbs?.get("high") ?: thumbs?.get("medium") ?: thumbs?.get("default"))
                        ?.jsonObject?.get("url")?.jsonPrimitive?.content ?: ""
                    val count = obj["contentDetails"]?.jsonObject
                        ?.get("itemCount")?.jsonPrimitive?.content?.toIntOrNull() ?: 0
                    YouTubePlaylist(id, title, count, thumb)
                }
                Result.success(playlists)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * As curtidas que são música (categoria 10), das mais novas para as mais antigas. O resto
     * das curtidas passa direto: não é lido nem guardado.
     */
    suspend fun likedMusic(): Result<List<YouTubePlaylistItem>> = withContext(Dispatchers.IO) {
        try {
            val all = mutableListOf<YouTubePlaylistItem>()
            var next: String? = null
            var pages = 0
            do {
                val url = "$baseUrl/youtube/v3/videos?part=snippet&myRating=like&maxResults=50" + (next?.let { "&pageToken=$it" } ?: "")
                http.newCall(Request.Builder().url(url).header("Authorization", "Bearer $accessToken").build()).execute().use { r ->
                    val body = r.body?.string().orEmpty()
                    if (!r.isSuccessful) return@withContext Result.failure(parseApiError(r.code, body))
                    val root = Json.parseToJsonElement(body).jsonObject
                    all += likedIn(root)
                    next = root["nextPageToken"]?.jsonPrimitive?.content
                }
            } while (next != null && ++pages < 12)
            Result.success(all)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun items(playlistId: String): Result<List<YouTubePlaylistItem>> = withContext(Dispatchers.IO) {
        try {
            val all = mutableListOf<YouTubePlaylistItem>()
            var pageToken: String? = null
            var pages = 0
            do {
            val url = "$baseUrl/youtube/v3/playlistItems" +
                "?part=snippet&playlistId=$playlistId&maxResults=50" +
                (pageToken?.let { "&pageToken=$it" } ?: "")
            val req = Request.Builder().url(url)
                .header("Authorization", "Bearer $accessToken")
                .build()
            http.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return@withContext Result.failure(parseApiError(resp.code, body))
                }
                val root = Json.parseToJsonElement(body).jsonObject
                val items = root["items"]?.jsonArray.orEmpty()
                val result = items.mapNotNull { el ->
                    val snippet = el.jsonObject["snippet"]?.jsonObject ?: return@mapNotNull null
                    val videoId = snippet["resourceId"]?.jsonObject?.get("videoId")?.jsonPrimitive?.content
                        ?: return@mapNotNull null
                    val title = snippet["title"]?.jsonPrimitive?.content ?: ""
                    val thumbs = snippet["thumbnails"]?.jsonObject
                    val thumb = (thumbs?.get("high") ?: thumbs?.get("medium") ?: thumbs?.get("default"))
                        ?.jsonObject?.get("url")?.jsonPrimitive?.content ?: ""
                    val (name, artist) = named(title, snippet["videoOwnerChannelTitle"]?.jsonPrimitive?.content.orEmpty())
                    YouTubePlaylistItem(videoId, name, thumb, artist)
                }
                all += result
                pageToken = root["nextPageToken"]?.jsonPrimitive?.content
            }
            } while (pageToken != null && ++pages < 100)
            Result.success(all)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    // ---- escrita ----
    private fun call(method: String, path: String, body: String? = null): String {
        val b = Request.Builder().url("$baseUrl/youtube/v3/$path").header("Authorization", "Bearer $accessToken")
            .method(method, body?.toRequestBody("application/json; charset=utf-8".toMediaType()))
        http.newCall(b.build()).execute().use { r ->
            val text = r.body?.string().orEmpty()
            if (!r.isSuccessful) throw parseApiError(r.code, text)
            return text
        }
    }

    suspend fun add(playlistId: String, videoId: String) = withContext(Dispatchers.IO) {
        call("POST", "playlistItems?part=snippet", buildJsonObject {
            putJsonObject("snippet") { put("playlistId", playlistId); putJsonObject("resourceId") { put("kind", "youtube#video"); put("videoId", videoId) } }
        }.toString()); Unit
    }

    /** Tira a música, com as repetições dela. Já não estar lá conta como feito. */
    suspend fun remove(playlistId: String, videoId: String) = withContext(Dispatchers.IO) {
        val found = Json.parseToJsonElement(call("GET", "playlistItems?part=id&maxResults=50&playlistId=$playlistId&videoId=$videoId")).jsonObject["items"]?.jsonArray.orEmpty()
        found.mapNotNull { it.jsonObject["id"]?.jsonPrimitive?.content }.forEach { call("DELETE", "playlistItems?id=" + java.net.URLEncoder.encode(it, "UTF-8")) }
    }

    /** Cria uma playlist privada e devolve o ID. */
    suspend fun create(name: String, about: String): String = withContext(Dispatchers.IO) {
        val made = call("POST", "playlists?part=snippet,status", buildJsonObject {
            putJsonObject("snippet") { put("title", name); put("description", about) }; putJsonObject("status") { put("privacyStatus", "private") }
        }.toString())
        Json.parseToJsonElement(made).jsonObject["id"]!!.jsonPrimitive.content
    }
}

/** "Fix You - Ao Vivo": o que vem depois do traço é a versão, não a música. */
private val VERSION = Regex("""^[^-]+ - (live|ao vivo|acoustic|ac[uú]stico|remix|remaster(ed)?|radio edit|instrumental)\b[^-]*$""", RegexOption.IGNORE_CASE)

/** Título e artista de verdade: "Artista - Título (Clipe)" se separa; canal "X - Topic" é o próprio artista. */
internal fun named(title: String, channel: String): Pair<String, String> =
    if (channel.endsWith(" - Topic")) title to channel.removeSuffix(" - Topic")
    else if (VERSION.containsMatchIn(title)) title to channel.removeSuffix("VEVO")
    else TrackMeta.clean(title, null).let { (t, a) -> if (TrackMeta.isUnknown(a)) t to channel.removeSuffix("VEVO") else t to a }

/** Só o que é música. "Artista - Título (Clipe)" vira título e artista; canal "X - Topic" é o próprio artista. */
internal fun likedIn(root: kotlinx.serialization.json.JsonObject): List<YouTubePlaylistItem> = root["items"]?.jsonArray.orEmpty().mapNotNull { e ->
    val o = e.jsonObject; val s = o["snippet"]?.jsonObject ?: return@mapNotNull null
    if (s["categoryId"]?.jsonPrimitive?.content != "10") return@mapNotNull null
    val id = o["id"]?.jsonPrimitive?.content ?: return@mapNotNull null
    val title = s["title"]?.jsonPrimitive?.content.orEmpty()
    val channel = s["channelTitle"]?.jsonPrimitive?.content.orEmpty()
    val (name, artist) = named(title, channel)
    val thumb = s["thumbnails"]?.jsonObject?.let { it["high"] ?: it["medium"] ?: it["default"] }?.jsonObject?.get("url")?.jsonPrimitive?.content.orEmpty()
    YouTubePlaylistItem(id, name, thumb, artist)
}
