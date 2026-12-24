package com.moonlight.android.data.addon

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull

/**
 * Protocolo de addons Stremio (lado cliente) — porte Kotlin de
 * src/addons/protocol.hpp/.cpp (Desktop/C++), implementado a partir da
 * documentação pública (stremio.github.io/stremio-addon-sdk/protocol.html),
 * não a partir de código do SDK.
 *
 * Somente catálogo de filmes/séries (vídeo). Cada addon é uma fonte que o
 * próprio usuário escolhe e adiciona pela URL do manifest.json — nenhuma
 * fonte vem pré-configurada.
 *
 * Importante — mesma política do Desktop:
 *   - StreamKind.URL é o único tipo reproduzido (playableHere()).
 *   - StreamKind.TORRENT é reconhecido (para não quebrar o parse) mas NUNCA
 *     reproduzido — Moonlight não tem motor de torrent/P2P.
 *   - StreamKind.YOUTUBE idem: reconhecido, não reproduzido (extração de
 *     stream do YouTube é proibida pelos Termos de Serviço).
 *   - Nada do que um addon retorna é executado; tudo é tratado como dado.
 */
object Stremio {

    enum class StreamKind { URL, YOUTUBE, TORRENT, EXTERNAL, UNSUPPORTED }

    data class ExtraProp(val name: String, val isRequired: Boolean, val options: List<String>)

    data class CatalogDecl(
        val type: String,
        val id: String,
        val name: String,
        val extra: List<ExtraProp>
    ) {
        fun requiresExtra() = extra.any { it.isRequired }
    }

    data class ResourceDecl(
        val name: String,
        val types: List<String>,
        val idPrefixes: List<String>,
        val shortForm: Boolean
    )

    data class Manifest(
        val id: String,
        val version: String,
        val name: String,
        val description: String,
        val logo: String,
        val background: String,
        val types: List<String>,
        val idPrefixes: List<String>,
        val resources: List<ResourceDecl>,
        val catalogs: List<CatalogDecl>,
        val adult: Boolean,
        val p2p: Boolean,
        val needsSetup: Boolean = false
    ) {
        /** O que o addon acrescenta, em palavras. */
        val summary: String get() = listOfNotNull(
            "catálogo".takeIf { catalogs.isNotEmpty() }, "vídeos".takeIf { hasResource("stream") },
            "detalhes".takeIf { hasResource("meta") && catalogs.isEmpty() }, "legendas".takeIf { hasResource("subtitles") }
        ).joinToString(", ").ifBlank { "sem catálogo nem vídeos" }.replaceFirstChar { it.uppercase() }

        fun hasResource(resource: String) = resources.any { it.name == resource }

        fun supports(resource: String, type: String, id: String): Boolean {
            val r = resources.firstOrNull { it.name == resource } ?: return false
            val ts = if (r.shortForm || r.types.isEmpty()) types else r.types
            if (ts.isNotEmpty() && type !in ts) return false
            val ps = if (r.shortForm) idPrefixes else r.idPrefixes
            return ps.isEmpty() || ps.any { id.startsWith(it) }
        }
    }

    data class MetaPreview(
        val id: String,
        val type: String,
        val name: String,
        val poster: String,
        val posterShape: String,
        val description: String,
        val releaseInfo: String,
        val imdbRating: String,
        val genres: List<String>
    )

    data class Video(
        val id: String,
        val title: String,
        val released: String,
        val thumbnail: String,
        val overview: String,
        val season: Int,
        val episode: Int
    )

    data class MetaDetail(
        val preview: MetaPreview,
        val background: String,
        val runtime: String,
        val cast: List<String>,
        val directors: List<String>,
        val videos: List<Video>,
        val isLive: Boolean
    ) {
        val seasons: List<Int> get() = videos.map { it.season }.distinct()
            .sortedWith(compareBy({ it == 0 }, { it }))
    }

    data class Subtitle(val id: String, val url: String, val lang: String, val label: String)

    data class Stream(
        val kind: StreamKind,
        val url: String,
        val name: String,
        val description: String,
        val subtitles: List<Subtitle>,
        val filename: String,
        val requestHeaders: Map<String, String>
    ) {
        /** Único tipo reproduzido localmente — torrent/YouTube não são tocados. */
        val playableHere: Boolean get() = kind == StreamKind.URL && url.isNotBlank()

        /** Abre fora do app: site oficial, app do serviço ou YouTube. */
        val opensOutside: Boolean get() = (kind == StreamKind.EXTERNAL || kind == StreamKind.YOUTUBE) &&
            (url.startsWith("https://") || url.startsWith("http://"))
    }

    // ───────────────────────────────── parsers

    private fun JsonObject.str(key: String, default: String = ""): String =
        (this[key] as? JsonPrimitive)?.contentOrNull ?: default

    private fun JsonObject.boolOr(key: String, default: Boolean = false): Boolean =
        (this[key] as? JsonPrimitive)?.booleanOrNull ?: default

    private fun JsonElement?.strList(): List<String> =
        (this as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull } ?: emptyList()

    fun parseManifest(root: JsonObject): Result<Manifest> {
        // Muito addon da comunidade esquece um campo ou outro: só recusa o que não dá para usar.
        val name = root.str("name").ifBlank { root.str("id") }
        val id = root.str("id").ifBlank { name }
        val version = root.str("version", "0")
        val resourcesJson = root["resources"] as? JsonArray
        if (name.isBlank() || resourcesJson == null) return Result.failure(IllegalArgumentException("esse link não é de um addon."))
        val resources = resourcesJson.mapNotNull { el ->
            when (el) {
                is JsonPrimitive -> el.contentOrNull?.let {
                    ResourceDecl(it, emptyList(), emptyList(), shortForm = true)
                }
                is JsonObject -> {
                    val n = el.str("name")
                    if (n.isBlank()) null
                    else ResourceDecl(n, el["types"].strList(), el["idPrefixes"].strList(), shortForm = false)
                }
                else -> null
            }
        }
        val catalogsJson = root["catalogs"] as? JsonArray ?: JsonArray(emptyList())
        val catalogs = catalogsJson.mapNotNull { el ->
            val c = el as? JsonObject ?: return@mapNotNull null
            val type = c.str("type"); val cid = c.str("id")
            if (type.isBlank() || cid.isBlank()) return@mapNotNull null
            val extraJson = c["extra"] as? JsonArray
            val extra = extraJson?.mapNotNull { ex ->
                val eo = ex as? JsonObject ?: return@mapNotNull null
                val n = eo.str("name")
                if (n.isBlank()) null else ExtraProp(n, eo.boolOr("isRequired"), eo["options"].strList())
            } ?: emptyList()
            CatalogDecl(type, cid, c.str("name", cid), extra)
        }
        val bh = root["behaviorHints"] as? JsonObject
        return Result.success(
            Manifest(
                id = id, version = version, name = name,
                description = root.str("description"), logo = root.str("logo"),
                background = root.str("background"),
                types = root["types"].strList(), idPrefixes = root["idPrefixes"].strList(),
                resources = resources, catalogs = catalogs,
                adult = bh?.boolOr("adult") ?: false,
                p2p = bh?.boolOr("p2p") ?: false,
                needsSetup = bh?.boolOr("configurationRequired") ?: false
            )
        )
    }

    private fun readPreview(j: JsonObject): MetaPreview? {
        val id = j.str("id"); val name = j.str("name")
        if (id.isBlank() || name.isBlank()) return null
        val releaseInfo = (j["releaseInfo"] as? JsonPrimitive)?.let {
            it.contentOrNull ?: it.intOrNull?.toString() ?: ""
        } ?: ""
        return MetaPreview(
            id = id, type = j.str("type"), name = name, poster = j.str("poster"),
            posterShape = j.str("posterShape", "poster"), description = j.str("description"),
            releaseInfo = releaseInfo, imdbRating = j.str("imdbRating"),
            genres = j["genres"].strList()
        )
    }

    fun parseCatalog(root: JsonObject): Result<List<MetaPreview>> {
        val metas = root["metas"] as? JsonArray
            ?: return Result.failure(IllegalArgumentException("resposta de catálogo sem 'metas'"))
        return Result.success(metas.mapNotNull { (it as? JsonObject)?.let(::readPreview) })
    }

    fun parseMeta(root: JsonObject): Result<MetaDetail> {
        val x = root["meta"] as? JsonObject
            ?: return Result.failure(IllegalArgumentException("resposta de meta sem 'meta'"))
        val preview = readPreview(x)
            ?: return Result.failure(IllegalArgumentException("meta sem id ou name"))
        val bh = x["behaviorHints"] as? JsonObject
        val videosJson = x["videos"] as? JsonArray
        val videos = videosJson?.mapNotNull { el ->
            val v = el as? JsonObject ?: return@mapNotNull null
            val vid = v.str("id")
            if (vid.isBlank()) null
            else Video(
                id = vid, title = v.str("title", v.str("name")), released = v.str("released"),
                thumbnail = v.str("thumbnail"), overview = v.str("overview", v.str("description")),
                season = (v["season"] as? JsonPrimitive)?.intOrNull ?: 0,
                episode = (v["episode"] as? JsonPrimitive)?.intOrNull
                    ?: (v["number"] as? JsonPrimitive)?.intOrNull ?: 0
            )
        }?.sortedWith(compareBy({ it.season }, { it.episode })) ?: emptyList()
        return Result.success(
            MetaDetail(
                preview = preview, background = x.str("background"), runtime = x.str("runtime"),
                cast = x["cast"].strList(),
                directors = (x["director"].strList().ifEmpty { x["directors"].strList() }),
                videos = videos, isLive = bh?.boolOr("isLive") ?: false
            )
        )
    }

    fun parseStreams(root: JsonObject): Result<List<Stream>> {
        val streamsJson = root["streams"] as? JsonArray
            ?: return Result.failure(IllegalArgumentException("resposta de stream sem 'streams'"))
        val streams = streamsJson.mapNotNull { el ->
            val x = el as? JsonObject ?: return@mapNotNull null
            val bh = x["behaviorHints"] as? JsonObject
            var kind = StreamKind.UNSUPPORTED
            var url = ""
            when {
                (x["url"] as? JsonPrimitive)?.contentOrNull != null -> {
                    kind = StreamKind.URL; url = x.str("url")
                }
                (x["ytId"] as? JsonPrimitive)?.contentOrNull != null -> {
                    kind = StreamKind.YOUTUBE; url = "https://www.youtube.com/watch?v=" + x.str("ytId")
                }
                (x["infoHash"] as? JsonPrimitive)?.contentOrNull != null -> kind = StreamKind.TORRENT
                (x["externalUrl"] as? JsonPrimitive)?.contentOrNull != null -> {
                    kind = StreamKind.EXTERNAL; url = x.str("externalUrl")
                }
            }
            if (kind == StreamKind.URL && !(url.startsWith("http://") || url.startsWith("https://"))) {
                kind = StreamKind.UNSUPPORTED
            }
            val subsJson = x["subtitles"] as? JsonArray
            val subs = subsJson?.mapNotNull { s ->
                val so = s as? JsonObject ?: return@mapNotNull null
                val u = so.str("url")
                if (u.isBlank()) null else Subtitle(so.str("id"), u, so.str("lang"), so.str("label"))
            } ?: emptyList()
            val proxyReq = (bh?.get("proxyHeaders") as? JsonObject)?.get("request") as? JsonObject
            val headers = proxyReq?.entries?.mapNotNull { (k, v) ->
                (v as? JsonPrimitive)?.contentOrNull?.let { k to it }
            }?.toMap() ?: emptyMap()
            Stream(
                kind = kind, url = url, name = x.str("name"),
                description = x.str("description", x.str("title")),
                subtitles = subs, filename = bh?.str("filename") ?: "", requestHeaders = headers
            )
        }
        return Result.success(streams)
    }

    /** Catálogo oficial do Stremio: capas, sinopses e episódios. Não traz vídeos. */
    const val CINEMETA = "https://v3-cinemeta.strem.io/manifest.json"

    /**
     * Do que a pessoa colou para o endereço do manifest. Aceita espaço sobrando,
     * link sem https, stremio://, página /configure e o link do site do Stremio.
     */
    fun manifestUrl(pasted: String): String {
        var u = pasted.trim().trim('"', '\'', '<', '>').trim()
        Regex("[?&]addon=([^&#]+)").find(u)?.let { u = java.net.URLDecoder.decode(it.groupValues[1], "UTF-8").trim() }
        u = u.replaceFirst(Regex("^stremio://", RegexOption.IGNORE_CASE), "https://")
        if (!Regex("^https?://", RegexOption.IGNORE_CASE).containsMatchIn(u)) u = "https://$u"
        u = u.substringBefore('#').substringBefore('?').trimEnd('/')
        val end = u.indexOf("/manifest.json", ignoreCase = true)
        u = if (end >= 0) u.substring(0, end) else u.removeSuffix("/configure").trimEnd('/')
        return "$u/manifest.json"
    }

    /**
     * Todos os links de addon de um texto: um por linha, separados por espaço,
     * numerados, em lista ou até grudados. Vírgula só separa quando vem outro
     * link depois, porque a configuração de muitos addons usa vírgula.
     */
    fun linksIn(text: String): List<String> = text
        .replace(Regex("(?i)(?<=manifest\\.json)(?=[,;]*(https?|stremio)://)"), "\n")
        .split(Regex("(?i)\\s+|[,;](?=\\s|(https?|stremio)://)"))
        .map { it.trim('"', '\'', '<', '>', '(', ')', '[', ']', ',', ';', '.') }
        .filter { LINK.matches(it) && !it.equals("manifest.json", true) }
        .distinctBy { manifestUrl(it) }

    private val LINK = Regex("(?i)((https?|stremio)://[^/\\s]+.*|[a-z0-9-]+(\\.[a-z0-9-]+)+(:\\d+)?(/\\S*)?)")

    /** Links de addon dentro de uma página, para quando a pessoa cola a página do addon em um site de listas. */
    fun linksInPage(html: String): List<String> {
        val page = html.replace("\\/", "/").replace("\\u002F", "/", true).replace("&amp;", "&").replace("\\u0026", "&")
        val plain = Regex("(?i)(https?|stremio)://[^\\s\"'<>\\\\]+?/manifest\\.json").findAll(page).map { it.value }
        val coded = Regex("(?i)(https?|stremio)%3A%2F%2F[^\\s\"'<>&\\\\]+?%2Fmanifest\\.json").findAll(page)
            .map { java.net.URLDecoder.decode(it.value, "UTF-8") }
        return (plain + coded).map { manifestUrl(it) }.distinct().toList()
    }

    fun baseFromManifestUrl(url: String): String {
        val suffix = "/manifest.json"
        return if (url.endsWith(suffix)) url.removeSuffix(suffix) else url
    }

    private fun encode(s: String) = java.net.URLEncoder.encode(s, "UTF-8")

    fun resourcePath(
        resource: String, type: String, id: String,
        extra: List<Pair<String, String>> = emptyList()
    ): String {
        var p = "/${encode(resource)}/${encode(type)}/${encode(id)}"
        if (extra.isNotEmpty()) {
            val e = extra.joinToString("&") { (k, v) -> "${encode(k)}=${encode(v)}" }
            p += "/$e"
        }
        return "$p.json"
    }
}
