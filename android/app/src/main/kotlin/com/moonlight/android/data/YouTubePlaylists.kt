package com.moonlight.android.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * Leitura das PRÓPRIAS playlists do usuário via YouTube Data API v3,
 * autenticada com o access token obtido em GoogleAuth.fetchAccessToken().
 *
 * Endpoints oficiais, somente leitura:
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
    val thumbnailUrl: String
) {
    val metadataRef: String get() = "youtube:$videoId"
}

class YouTubePlaylistsApi(
    private val accessToken: String,
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .build()
) {
    suspend fun myPlaylists(): Result<List<YouTubePlaylist>> = withContext(Dispatchers.IO) {
        try {
            val url = "https://www.googleapis.com/youtube/v3/playlists" +
                "?part=snippet,contentDetails&mine=true&maxResults=50"
            val req = Request.Builder().url(url)
                .header("Authorization", "Bearer $accessToken")
                .build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return@withContext Result.failure(IllegalStateException("HTTP ${resp.code}"))
                }
                val body = resp.body?.string().orEmpty()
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

    suspend fun items(playlistId: String): Result<List<YouTubePlaylistItem>> = withContext(Dispatchers.IO) {
        try {
            val url = "https://www.googleapis.com/youtube/v3/playlistItems" +
                "?part=snippet&playlistId=$playlistId&maxResults=50"
            val req = Request.Builder().url(url)
                .header("Authorization", "Bearer $accessToken")
                .build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return@withContext Result.failure(IllegalStateException("HTTP ${resp.code}"))
                }
                val body = resp.body?.string().orEmpty()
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
                    YouTubePlaylistItem(videoId, title, thumb)
                }
                Result.success(result)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
