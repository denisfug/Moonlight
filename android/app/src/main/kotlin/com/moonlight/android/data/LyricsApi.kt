package com.moonlight.android.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * Letras sincronizadas — via LRCLIB (https://lrclib.net), uma API HTTP
 * pública, gratuita e sem autenticação, mantida por terceiros (não é
 * código do Mochy Music nem de nenhum projeto GPL — é a mesma API pública
 * que o Mochy também apenas consome). Implementação própria, do zero.
 *
 * Referência de ideia: estudo do Mochy Music (github.com/realidkroo/
 * Mochy-Music, GPL-3.0) — nenhum código de lá foi copiado. Ver
 * docs/MOCHY_MUSIC_COMPARISON.md.
 *
 * Contrato da API (público, documentado em lrclib.net):
 *   GET /api/get?track_name=...&artist_name=...&album_name=...&duration=...
 *   -> { trackName, artistName, albumName, duration, instrumental,
 *        plainLyrics, syncedLyrics }
 * `duration` (segundos) e `album_name` são opcionais e só melhoram o
 * casamento (fuzzy match com tolerância de ±2s na duração).
 */
data class LyricsResult(
    val plainLyrics: String?,
    val syncedLyrics: String?,
    val instrumental: Boolean
)

class LyricsApi(
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .build()
) {
    private val json = Json { ignoreUnknownKeys = true }

    /** Retorna null se não encontrar (404) ou em caso de erro de rede. */
    suspend fun get(trackName: String, artistName: String, albumName: String? = null, durationSec: Int? = null): LyricsResult? =
        withContext(Dispatchers.IO) {
            try {
                val urlBuilder = StringBuilder("https://lrclib.net/api/get")
                urlBuilder.append("?track_name=").append(URLEncoder.encode(trackName, "UTF-8"))
                urlBuilder.append("&artist_name=").append(URLEncoder.encode(artistName, "UTF-8"))
                if (!albumName.isNullOrBlank()) {
                    urlBuilder.append("&album_name=").append(URLEncoder.encode(albumName, "UTF-8"))
                }
                if (durationSec != null && durationSec > 0) {
                    urlBuilder.append("&duration=").append(durationSec)
                }
                val req = Request.Builder()
                    .url(urlBuilder.toString())
                    // LRCLIB recomenda identificar o app no User-Agent (não exige chave).
                    .header("User-Agent", "Moonlight/1.0 (+https://github.com/denisfug/Moonlight)")
                    .build()
                http.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@withContext null  // inclui 404 = não encontrada
                    val body = resp.body?.string() ?: return@withContext null
                    val obj = json.parseToJsonElement(body).jsonObject
                    LyricsResult(
                        plainLyrics = obj["plainLyrics"]?.jsonPrimitive?.contentOrNull,
                        syncedLyrics = obj["syncedLyrics"]?.jsonPrimitive?.contentOrNull,
                        instrumental = obj["instrumental"]?.jsonPrimitive?.booleanOrNull ?: false
                    )
                }
            } catch (_: Exception) {
                null
            }
        }
}
