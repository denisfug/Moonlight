package com.moonlight.android.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * Cliente para a API oficial do Last.fm (AudioScrobbler 2.0). Implementação
 * própria, do zero — nenhum código do Mochy Music (GPL-3.0) foi usado aqui;
 * apenas o contrato público e documentado da API do Last.fm
 * (https://www.last.fm/api). Exige API key + secret próprios do usuário
 * (criados em https://www.last.fm/api/account/create), como já ocorre com
 * a YouTube Data API v3 no projeto.
 *
 * Fluxo de autenticação: auth.getMobileSession — método oficial para
 * aplicativos móveis sem navegador embutido (https://www.last.fm/api/mobileauth).
 * A senha do usuário é enviada uma única vez, por HTTPS, diretamente ao
 * Last.fm, e nunca é armazenada pelo Moonlight — apenas a session key
 * retornada (que não expira, mas pode ser revogada pelo usuário no site).
 */
data class LastFmSession(val sessionKey: String, val username: String)

sealed class LastFmResult<out T> {
    data class Success<T>(val value: T) : LastFmResult<T>()
    data class Failure(val code: Int?, val message: String) : LastFmResult<Nothing>()
}

object LastFmApi {
    private const val BASE_URL = "https://ws.audioscrobbler.com/2.0/"

    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .build()
    private val json = Json { ignoreUnknownKeys = true }

    /**
     * Assinatura exigida pela API: concatena todos os parâmetros (exceto
     * `format`) ordenados alfabeticamente por nome como "nomevalor", anexa
     * o api secret no final e calcula o MD5 — conforme
     * https://www.last.fm/api/authspec (seção "Signing calls").
     */
    private fun sign(params: Map<String, String>, secret: String): String {
        val sb = StringBuilder()
        params.toSortedMap().forEach { (k, v) -> sb.append(k).append(v) }
        sb.append(secret)
        val digest = MessageDigest.getInstance("MD5").digest(sb.toString().toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    private suspend fun post(params: Map<String, String>): LastFmResult<kotlinx.serialization.json.JsonObject> =
        withContext(Dispatchers.IO) {
            try {
                val bodyBuilder = FormBody.Builder()
                (params + ("format" to "json")).forEach { (k, v) -> bodyBuilder.add(k, v) }
                val req = Request.Builder().url(BASE_URL).post(bodyBuilder.build()).build()
                http.newCall(req).execute().use { resp ->
                    val text = resp.body?.string().orEmpty()
                    val obj = json.parseToJsonElement(text).jsonObject
                    val errorCode = obj["error"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()
                    if (errorCode != null) {
                        LastFmResult.Failure(errorCode, obj["message"]?.jsonPrimitive?.contentOrNull ?: "Erro Last.fm $errorCode")
                    } else {
                        LastFmResult.Success(obj)
                    }
                }
            } catch (e: Exception) {
                LastFmResult.Failure(null, e.message ?: "Falha de rede")
            }
        }

    /** auth.getMobileSession — login direto (usuário/senha), fluxo oficial para apps móveis. */
    suspend fun getMobileSession(apiKey: String, apiSecret: String, username: String, password: String): LastFmResult<LastFmSession> {
        val params = mapOf(
            "method" to "auth.getMobileSession",
            "api_key" to apiKey,
            "username" to username,
            "password" to password
        )
        val signed = params + ("api_sig" to sign(params, apiSecret))
        return when (val r = post(signed)) {
            is LastFmResult.Failure -> r
            is LastFmResult.Success -> {
                val session = r.value["session"]?.jsonObject
                val key = session?.get("key")?.jsonPrimitive?.contentOrNull
                val name = session?.get("name")?.jsonPrimitive?.contentOrNull
                if (key != null && name != null) {
                    LastFmResult.Success(LastFmSession(key, name))
                } else {
                    LastFmResult.Failure(null, "Resposta inesperada do Last.fm")
                }
            }
        }
    }

    /**
     * track.scrobble — registra uma reprodução. `timestampSec` deve ser o
     * instante (Unix, segundos) em que a faixa COMEÇOU a tocar, não o
     * momento em que o critério de scrobble foi atingido.
     */
    suspend fun scrobble(
        apiKey: String,
        apiSecret: String,
        sessionKey: String,
        artist: String,
        track: String,
        album: String?,
        timestampSec: Long
    ): LastFmResult<Unit> {
        val params = buildMap {
            put("method", "track.scrobble")
            put("api_key", apiKey)
            put("sk", sessionKey)
            put("artist", artist)
            put("track", track)
            put("timestamp", timestampSec.toString())
            if (!album.isNullOrBlank()) put("album", album)
        }
        val signed = params + ("api_sig" to sign(params, apiSecret))
        return when (val r = post(signed)) {
            is LastFmResult.Failure -> r
            is LastFmResult.Success -> LastFmResult.Success(Unit)
        }
    }
}
