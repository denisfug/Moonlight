package com.moonlight.android.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

/**
 * Cliente para a API oficial do ListenBrainz (https://listenbrainz.org).
 * Implementação própria — API aberta e documentada
 * (https://listenbrainz.readthedocs.io), autenticação só com o "User Token"
 * pessoal do usuário (https://listenbrainz.org/profile/), sem necessidade
 * de registrar uma aplicação (diferente do Last.fm). Nenhum código do
 * Mochy Music foi usado.
 */
object ListenBrainzApi {
    private const val BASE_URL = "https://api.listenbrainz.org/1"
    private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .build()

    /**
     * POST /1/submit-listens, listen_type "single". `listenedAtSec` deve ser
     * o instante (Unix, segundos) em que a faixa começou a tocar.
     */
    suspend fun submitListen(
        token: String,
        artist: String,
        track: String,
        album: String?,
        listenedAtSec: Long
    ): Boolean = withContext(Dispatchers.IO) {
        try {
            val payload = buildJsonObject {
                put("listen_type", "single")
                putJsonArray("payload") {
                    add(buildJsonObject {
                        put("listened_at", listenedAtSec)
                        put("track_metadata", buildJsonObject {
                            put("artist_name", artist)
                            put("track_name", track)
                            if (!album.isNullOrBlank()) put("release_name", album)
                        })
                    })
                }
            }
            val body = payload.toString().toRequestBody(JSON_MEDIA_TYPE)
            val req = Request.Builder()
                .url("$BASE_URL/submit-listens")
                .header("Authorization", "Token $token")
                .post(body)
                .build()
            http.newCall(req).execute().use { resp -> resp.isSuccessful }
        } catch (_: Exception) {
            false
        }
    }

    /** GET /1/validate-token — confirma que o token informado é válido. */
    suspend fun validateToken(token: String): Boolean = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder()
                .url("$BASE_URL/validate-token")
                .header("Authorization", "Token $token")
                .build()
            http.newCall(req).execute().use { resp -> resp.isSuccessful }
        } catch (_: Exception) {
            false
        }
    }
}
