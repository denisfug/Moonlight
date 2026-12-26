package com.moonlight.android.data.online

import android.net.Uri
import com.moonlight.android.data.SourceType
import com.moonlight.android.data.StreamSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

data class MusicShelf(val source: String, val tracks: List<OnlineTrack>)

/** Busca nas fontes que a pessoa ligou na loja. Todas têm API aberta e entregam o áudio direto. */
object MusicSources {
    private val http = OkHttpClient.Builder().callTimeout(15, TimeUnit.SECONDS).build()

    suspend fun search(q: String, sources: List<StreamSource>): List<MusicShelf> = coroutineScope {
        sources.filter { it.enabled }.map { s ->
            async(Dispatchers.IO) {
                runCatching {
                    when (s.type) {
                        SourceType.AUDIUS -> MusicShelf("Audius", audius(get("https://api.audius.co/v1/tracks/search?query=${Uri.encode(q)}&app_name=Moonlight")))
                        SourceType.INTERNET_ARCHIVE -> MusicShelf("Internet Archive", archive(q))
                        SourceType.SUBSONIC -> MusicShelf(s.label.ifBlank { "Navidrome" }, subsonic(s, q))
                        SourceType.RADIO -> MusicShelf("Rádios ao vivo", radios(q))
                        SourceType.YOUTUBE -> null
                    }
                }.getOrNull()
            }
        }.awaitAll().filterNotNull().filter { it.tracks.isNotEmpty() }
    }

    private fun get(url: String): JsonObject = json(url) as JsonObject

    private fun json(url: String): JsonElement = http.newCall(Request.Builder().url(url).header("User-Agent", "Moonlight").build()).execute().use {
        check(it.isSuccessful) { "HTTP ${it.code}" }
        Json.parseToJsonElement(it.body?.string().orEmpty())
    }

    fun audius(root: JsonObject): List<OnlineTrack> = root.list("data").filter { it.text("is_streamable") != "false" && it.text("is_delete") != "true" }.take(12).map {
        OnlineTrack(it.text("title"), it.obj("user")?.text("name").orEmpty(), "https://api.audius.co/v1/tracks/${it.text("id")}/stream?app_name=Moonlight",
            it.obj("artwork")?.text("480x480")?.ifBlank { null }, (it.text("duration").toDoubleOrNull() ?: 0.0).toLong() * 1000)
    }

    /** Catálogo aberto de rádios do mundo todo. São vários servidores iguais: se um cair, tenta o outro. */
    private fun radios(q: String): List<OnlineTrack> {
        val path = "/json/stations/search?name=${Uri.encode(q)}&limit=10&hidebroken=true&is_https=true&order=clickcount&reverse=true"
        val list = listOf("de1", "de2", "at1", "fi1").firstNotNullOf { h -> runCatching { json("https://$h.api.radio-browser.info$path") as JsonArray }.getOrNull() }
        return stations(list)
    }

    fun stations(list: JsonArray): List<OnlineTrack> = list.filterIsInstance<JsonObject>()
        .filter { it.text("url_resolved").startsWith("https://") }.distinctBy { it.text("url_resolved") }
        .map {
            OnlineTrack(it.text("name").trim(), listOf("Ao vivo", it.text("country")).filter { t -> t.isNotBlank() }.joinToString(" · "),
                it.text("url_resolved"), it.text("favicon").takeIf { f -> f.startsWith("https://") }, 0)
        }

    /** Pergunta de verdade à fonte antes de adicionar. Nulo = funcionando; senão, o motivo. */
    suspend fun problem(s: StreamSource): String? = withContext(Dispatchers.IO) {
        try {
            when (s.type) {
                SourceType.AUDIUS -> audius(get("https://api.audius.co/v1/tracks/search?query=love&app_name=Moonlight")).ifEmpty { error("sem resposta") }
                SourceType.INTERNET_ARCHIVE -> archive("love").ifEmpty { error("sem resposta") }
                SourceType.RADIO -> radios("jazz").ifEmpty { error("sem resposta") }
                SourceType.SUBSONIC -> {
                    val r = get(s.baseUrl.trimEnd('/') + "/rest/ping.view?" + auth(s)).obj("subsonic-response")
                    if (r?.text("status") != "ok") return@withContext r?.obj("error")?.text("message")?.let { "O servidor recusou: $it" } ?: "Esse endereço não é de um servidor Navidrome."
                }
                SourceType.YOUTUBE -> Unit
            }
            null
        } catch (e: java.net.UnknownHostException) {
            "Não achei esse endereço. Confira a internet e o link."
        } catch (e: java.net.UnknownServiceException) {
            "Esse servidor não usa https, e o Android bloqueia."
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            "Não respondeu agora. Tente de novo daqui a pouco."
        }
    }

    /** Só a coleção de selos que publicam com licença livre. */
    private suspend fun archive(q: String): List<OnlineTrack> = coroutineScope {
        val words = Uri.encode("(${q.replace(Regex("[^\\p{L}\\p{N} ]"), " ").trim()}) AND mediatype:audio AND collection:netlabels")
        get("https://archive.org/advancedsearch.php?q=$words&fl%5B%5D=identifier&sort%5B%5D=downloads+desc&rows=5&output=json")
            .obj("response")?.list("docs").orEmpty().map { it.text("identifier") }
            .map { id -> async(Dispatchers.IO) { runCatching { archiveTracks(id, get("https://archive.org/metadata/$id")) }.getOrDefault(emptyList()).take(4) } }
            .awaitAll().flatten()
    }

    fun archiveTracks(id: String, root: JsonObject): List<OnlineTrack> {
        val meta = root.obj("metadata")
        return root.list("files").filter { it.text("format") == "VBR MP3" || it.text("format").endsWith("Kbps MP3") }
            .distinctBy { it.text("title").ifBlank { it.text("name") } }
            .map {
                OnlineTrack(it.text("title").ifBlank { it.text("name").substringAfterLast('/').removeSuffix(".mp3") }, it.text("artist").ifBlank { it.text("creator") }.ifBlank { meta?.text("creator").orEmpty() },
                    "https://archive.org/download/$id/" + it.text("name").split('/').joinToString("/") { p -> Uri.encode(p) },
                    "https://archive.org/services/img/$id", seconds(it.text("length")) * 1000)
            }
    }

    /** "215.3" ou "3:35" */
    private fun seconds(t: String): Long =
        if (':' in t) t.split(':').fold(0L) { a, p -> a * 60 + (p.toDoubleOrNull()?.toLong() ?: 0) } else t.toDoubleOrNull()?.toLong() ?: 0

    /** Servidor da própria pessoa. A senha não vai no link: vai a prova dela (API Subsonic 1.13+). */
    private fun auth(s: StreamSource): String {
        val salt = "moonlight${s.username.hashCode()}"
        val token = MessageDigest.getInstance("MD5").digest((s.password + salt).toByteArray()).joinToString("") { "%02x".format(it) }
        return "u=${Uri.encode(s.username)}&t=$token&s=$salt&v=1.16.1&c=Moonlight&f=json"
    }

    private fun subsonic(s: StreamSource, q: String): List<OnlineTrack> {
        val base = s.baseUrl.trimEnd('/') + "/rest"
        val auth = auth(s)
        return get("$base/search3.view?query=${Uri.encode(q)}&songCount=20&artistCount=0&albumCount=0&$auth")
            .obj("subsonic-response")?.obj("searchResult3")?.list("song").orEmpty().map {
                OnlineTrack(it.text("title"), it.text("artist"), "$base/stream.view?id=${Uri.encode(it.text("id"))}&$auth",
                    it.text("coverArt").ifBlank { null }?.let { c -> "$base/getCoverArt.view?id=${Uri.encode(c)}&size=480&$auth" },
                    (it.text("duration").toLongOrNull() ?: 0) * 1000)
            }
    }

    private fun JsonObject.obj(k: String) = this[k] as? JsonObject
    private fun JsonObject.list(k: String) = (this[k] as? JsonArray).orEmpty().filterIsInstance<JsonObject>()
    private fun JsonObject.text(k: String): String = when (val v: JsonElement? = this[k]) {
        is JsonPrimitive -> v.contentOrNull.orEmpty()
        is JsonArray -> (v.firstOrNull() as? JsonPrimitive)?.contentOrNull.orEmpty()
        else -> ""
    }
}
