package com.moonlight.android.data.addon

import android.net.Uri
import kotlinx.serialization.json.*
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody

/**
 * "Cinema livre": filmes do acervo do Internet Archive, que tocam direto e de graça.
 * Fala o mesmo protocolo dos addons, só que sem servidor: um endereço que não existe
 * na internet (.invalid) é atendido aqui dentro, com os dados do archive.org.
 */
object FreeCinema : Interceptor {
    const val HOST = "cinema-livre.moonlight.invalid"
    const val MANIFEST = "https://$HOST/manifest.json"

    private val shelves = listOf(
        Triple("classicos", "Clássicos para ver agora", "collection:feature_films"),
        Triple("portugues", "Em português", "collection:feature_films AND (language:por OR language:Portuguese)"),
        Triple("terror", "Terror e ficção científica", "collection:SciFi_Horror"),
        Triple("comedia", "Comédias antigas", "collection:Comedy_Films"),
        Triple("noir", "Filmes noir", "collection:Film_Noir"),
        Triple("mudo", "Cinema mudo", "collection:silent_films")
    )
    private const val ALL = "(collection:feature_films OR collection:SciFi_Horror OR collection:Comedy_Films OR collection:Film_Noir OR collection:silent_films)"

    override fun intercept(chain: Interceptor.Chain): Response {
        val req = chain.request()
        if (req.url.host != HOST) return chain.proceed(req)
        fun ask(url: String): JsonObject = chain.proceed(req.newBuilder().url(url).build()).use {
            if (!it.isSuccessful) throw java.io.IOException("archive.org respondeu ${it.code}")
            Json.parseToJsonElement(it.body?.string().orEmpty()) as JsonObject
        }
        val p = req.url.pathSegments.map { it.removeSuffix(".json") }
        val body: JsonElement = when (p.first()) {
            "manifest" -> manifest()
            "catalog" -> {
                val text = p.getOrNull(3)?.substringAfter("search=", "")?.replace(Regex("[^\\p{L}\\p{N} ]"), " ")?.trim().orEmpty()
                val where = if (text.isNotBlank()) "title:($text) AND $ALL" else shelves.firstOrNull { it.first == p[2] }?.third ?: ALL
                catalog(ask("https://archive.org/advancedsearch.php?q=${Uri.encode("$where AND mediatype:movies")}" +
                    listOf("identifier", "title", "year").joinToString("") { "&fl%5B%5D=$it" } + "&sort%5B%5D=downloads+desc&rows=50&output=json"))
            }
            "meta" -> meta(p[2], ask("https://archive.org/metadata/${p[2].removePrefix("ia:")}"))
            else -> streams(p[2], ask("https://archive.org/metadata/${p[2].removePrefix("ia:")}"))
        }
        return Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
            .body(body.toString().toResponseBody("application/json".toMediaType())).build()
    }

    private fun manifest() = buildJsonObject {
        put("id", "moonlight.cinemalivre"); put("version", "1.0.0"); put("name", "Cinema livre")
        put("description", "Filmes do acervo do Internet Archive")
        putJsonArray("types") { add("movie") }
        putJsonArray("resources") { add("catalog"); add("meta"); add("stream") }
        putJsonArray("idPrefixes") { add("ia:") }
        putJsonArray("catalogs") {
            shelves.forEach { (id, name, _) -> addJsonObject { put("type", "movie"); put("id", id); put("name", name) } }
            addJsonObject {
                put("type", "movie"); put("id", "busca"); put("name", "Cinema livre")
                putJsonArray("extra") { addJsonObject { put("name", "search"); put("isRequired", true) } }
            }
        }
    }

    private fun poster(id: String) = "https://archive.org/services/img/$id"

    fun catalog(root: JsonObject) = buildJsonObject {
        putJsonArray("metas") {
            ((root["response"] as? JsonObject)?.get("docs") as? JsonArray).orEmpty().filterIsInstance<JsonObject>().forEach { d ->
                addJsonObject {
                    put("id", "ia:" + d.text("identifier")); put("type", "movie"); put("name", d.text("title"))
                    put("poster", poster(d.text("identifier"))); put("releaseInfo", d.text("year"))
                }
            }
        }
    }

    fun meta(id: String, root: JsonObject) = buildJsonObject {
        val m = root["metadata"] as? JsonObject ?: JsonObject(emptyMap())
        putJsonObject("meta") {
            put("id", id); put("type", "movie"); put("name", m.text("title")); put("poster", poster(id.removePrefix("ia:")))
            put("description", m.text("description").replace(Regex("<br ?/?>|</p>|</div>"), "\n").replace(Regex("<[^>]+>"), "").replace("&amp;", "&").replace("&quot;", "\"").replace(Regex("\n{3,}"), "\n\n").trim())
            put("releaseInfo", m.text("year").ifBlank { m.text("date").take(4) })
            putJsonArray("director") { m.text("director").ifBlank { m.text("creator") }.takeIf { it.isNotBlank() }?.let { add(it) } }
        }
    }

    /** Melhor qualidade primeiro; o original vai por último por costumar ser pesado demais. */
    fun streams(id: String, root: JsonObject) = buildJsonObject {
        val item = id.removePrefix("ia:")
        putJsonArray("streams") {
            (root["files"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>()
                .filter { it.text("name").lowercase().endsWith(".mp4") }
                .sortedWith(compareBy({ it.text("source") == "original" }, { -(it.text("height").toIntOrNull() ?: 0) }))
                .take(4).forEach { f ->
                    addJsonObject {
                        val h = f.text("height"); val mb = (f.text("size").toLongOrNull() ?: 0) / 1_000_000
                        put("name", "Cinema livre" + if (h.isNotBlank()) " · ${h}p" else "")
                        put("description", listOf(f.text("format"), if (mb > 0) "$mb MB" else "").filter { it.isNotBlank() }.joinToString(", "))
                        put("url", "https://archive.org/download/$item/" + f.text("name").split('/').joinToString("/") { Uri.encode(it) })
                    }
                }
        }
    }

    private fun JsonObject.text(k: String): String = when (val v = this[k]) {
        is JsonPrimitive -> v.contentOrNull.orEmpty()
        is JsonArray -> v.filterIsInstance<JsonPrimitive>().joinToString("\n") { it.content }
        else -> ""
    }
}
