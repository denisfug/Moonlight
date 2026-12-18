package com.moonlight.android.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * YouTube Data API v3 — fonte de descoberta/metadados, espelhando
 * src/music/youtube.hpp (Desktop/C++): busca por título/artista, capa e
 * duração. NÃO fornece stream de áudio — extração de stream do YouTube
 * é proibida pelos Termos de Serviço (§4A) e pelas políticas da API, e
 * não é implementada em nenhuma parte do Moonlight.
 *
 * Exige chave de API própria do usuário (gratuita, console.cloud.google.com),
 * assim como no Desktop. A chave fica configurada na fonte (StreamSource)
 * e nunca é publicada no código-fonte nem em logs.
 */
data class YouTubeResult(
    val videoId: String,
    val title: String,
    val channelTitle: String,
    val thumbnailUrl: String,
    val durationSec: Int = 0
) {
    /** Referência "metadata only" — nunca usada como URL de stream reprodutível. */
    val metadataRef: String get() = "youtube:$videoId"
}

class YouTubeApi(
    private val apiKey: String,
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .build()
) {
    suspend fun search(query: String, maxResults: Int = 25): Result<List<YouTubeResult>> =
        withContext(Dispatchers.IO) {
            if (apiKey.isBlank()) return@withContext Result.failure(
                IllegalStateException("Chave de API do YouTube não configurada")
            )
            try {
                val encoded = URLEncoder.encode(query, "UTF-8")
                val url = "https://www.googleapis.com/youtube/v3/search" +
                    "?part=snippet&q=$encoded&type=video&videoCategoryId=10" +
                    "&maxResults=${maxResults.coerceIn(1, 50)}&key=$apiKey"
                val req = Request.Builder().url(url).build()
                http.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        return@withContext Result.failure(
                            IllegalStateException("YouTube API: HTTP ${resp.code}")
                        )
                    }
                    val body = resp.body?.string().orEmpty()
                    Result.success(parseSearch(body))
                }
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    private fun parseSearch(body: String): List<YouTubeResult> {
        val root = Json.parseToJsonElement(body).jsonObject
        val items = root["items"]?.jsonArray.orEmpty()
        return items.mapNotNull { item ->
            val obj = item.jsonObject
            val id = obj["id"]?.jsonObject?.get("videoId")?.jsonPrimitive?.content ?: return@mapNotNull null
            val snippet = obj["snippet"]?.jsonObject ?: return@mapNotNull null
            val title = snippet["title"]?.jsonPrimitive?.content ?: ""
            val channel = snippet["channelTitle"]?.jsonPrimitive?.content ?: ""
            val thumbs = snippet["thumbnails"]?.jsonObject
            val thumb = (thumbs?.get("high") ?: thumbs?.get("medium") ?: thumbs?.get("default"))
                ?.jsonObject?.get("url")?.jsonPrimitive?.content ?: ""
            YouTubeResult(
                videoId = id,
                title = title,
                channelTitle = channel,
                thumbnailUrl = thumb
            )
        }
    }
}
