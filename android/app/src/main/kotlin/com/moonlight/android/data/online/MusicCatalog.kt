package com.moonlight.android.data.online

import android.util.LruCache
import com.moonlight.android.data.TrackMeta
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.text.Normalizer
import java.util.concurrent.TimeUnit

enum class CardKind { ARTIST, ALBUM, PLAYLIST, VIDEO }

data class CatalogCard(val kind: CardKind, val id: String, val params: String?, val title: String, val subtitle: String, val cover: String?)
data class Shelf(val title: String, val cards: List<CatalogCard>, val moreId: String?, val moreParams: String?)
data class ArtistPage(
    val id: String, val name: String, val listeners: String, val about: String, val photo: String?,
    val songs: List<OnlineTrack>, val songsId: String?, val shelves: List<Shelf>
)
data class CollectionPage(
    val title: String, val subtitle: String, val artist: String, val artistId: String?, val about: String,
    val cover: String?, val tracks: List<OnlineTrack>, val shelves: List<Shelf>, val nextToken: String?
)

/** Lê as respostas do YouTube Music. Sem rede e sem Android, para testar com respostas reais. */
object MusicParser {
    private fun JsonElement?.obj() = this as? JsonObject
    private fun JsonElement?.arr(): List<JsonElement> = (this as? JsonArray) ?: emptyList()
    private fun JsonObject?.o(k: String) = this?.get(k) as? JsonObject
    private fun JsonObject?.s(k: String) = (this?.get(k) as? JsonPrimitive)?.contentOrNull
    private fun JsonObject?.text(k: String): String =
        o(k)?.get("runs").arr().joinToString("") { it.obj().s("text").orEmpty() }.replace('\u00A0', ' ')

    private fun all(e: JsonElement?, key: String, out: MutableList<JsonObject> = mutableListOf()): List<JsonObject> {
        when (e) {
            is JsonObject -> e.forEach { (k, v) -> if (k == key && v is JsonObject) out += v; all(v, key, out) }
            is JsonArray -> e.forEach { all(it, key, out) }
            else -> Unit
        }
        return out
    }

    private fun cover(o: JsonObject?): String? =
        all(o?.get("thumbnail") ?: o?.get("thumbnailRenderer"), "musicThumbnailRenderer").firstOrNull()
            .o("thumbnail")?.get("thumbnails").arr().lastOrNull().obj().s("url")

    private fun browse(o: JsonObject?) = o.o("navigationEndpoint").o("browseEndpoint")

    private fun seconds(t: String): Long = t.split(":").mapNotNull { it.trim().toLongOrNull() }.fold(0L) { a, b -> a * 60 + b }

    private fun card(o: JsonObject): CatalogCard? {
        val title = o.text("title").ifBlank { return null }
        val sub = o.text("subtitle")
        val b = browse(o)
        val id = b.s("browseId")
        val kind = when {
            id == null -> return o.o("navigationEndpoint").o("watchEndpoint").s("videoId")
                ?.let { CatalogCard(CardKind.VIDEO, it, null, title, sub, cover(o)) }
            id.startsWith("UC") -> CardKind.ARTIST
            id.startsWith("MPREb") -> CardKind.ALBUM
            id.startsWith("VL") -> CardKind.PLAYLIST
            else -> return null
        }
        return CatalogCard(kind, id, b.s("params"), title, sub, cover(o))
    }

    private fun row(o: JsonObject, fallbackArtist: String, fallbackCover: String?): OnlineTrack? {
        val id = o.o("playlistItemData").s("videoId") ?: return null
        val cols = o["flexColumns"].arr().map { it.obj().o("musicResponsiveListItemFlexColumnRenderer").text("text") }
        val title = cols.firstOrNull()?.ifBlank { null } ?: return null
        val len = o["fixedColumns"].arr().firstOrNull().obj().o("musicResponsiveListItemFixedColumnRenderer").text("text")
        return OnlineTrack(
            title, cols.getOrNull(1)?.ifBlank { null } ?: fallbackArtist, "${OnlineMusic.YT}:$id",
            cover(o) ?: fallbackCover, seconds(len) * 1000
        )
    }

    private fun shelves(root: JsonElement): List<Shelf> = all(root, "musicCarouselShelfRenderer").mapNotNull { c ->
        val h = c.o("header").o("musicCarouselShelfBasicHeaderRenderer")
        val more = h.o("moreContentButton").o("buttonRenderer").let { browse(it) }
        val cards = c["contents"].arr().mapNotNull { it.obj().o("musicTwoRowItemRenderer")?.let(::card) }
        if (cards.isEmpty()) null else Shelf(h.text("title"), cards, more.s("browseId"), more.s("params"))
    }

    fun artist(id: String, root: JsonObject): ArtistPage? {
        val h = root.o("header").let { it.o("musicImmersiveHeaderRenderer") ?: it.o("musicVisualHeaderRenderer") } ?: return null
        val songs = all(root["contents"], "musicShelfRenderer").firstOrNull()
        val about = h.text("description").ifBlank { all(root["contents"], "musicDescriptionShelfRenderer").firstOrNull().text("description") }
        return ArtistPage(
            id = id, name = h.text("title"), listeners = h.text("monthlyListenerCount"),
            about = cleanAbout(about), photo = cover(h),
            songs = all(songs, "musicResponsiveListItemRenderer").mapNotNull { row(it, h.text("title"), null) },
            songsId = songs.o("bottomEndpoint").o("browseEndpoint").s("browseId"),
            shelves = root["contents"]?.let(::shelves).orEmpty()
        )
    }

    /** O fim do texto traz a fonte e a licença; vira só "Fonte: Wikipédia". */
    fun cleanAbout(t: String): String {
        val cut = Regex("""\n+\s*(De|From) Wikip[eé]dia.*""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
        return if (cut.containsMatchIn(t)) t.replace(cut, "").trim() + "\n\nFonte: Wikipédia" else t.trim()
    }

    fun collection(root: JsonObject): CollectionPage {
        val h = all(root["contents"], "musicResponsiveHeaderRenderer").firstOrNull()
        val run = h.o("straplineTextOne")?.get("runs").arr().firstOrNull().obj()
        val artist = h.text("straplineTextOne")
        val img = cover(h)
        val second = root.o("contents").o("twoColumnBrowseResultsRenderer").o("secondaryContents")
        val list = all(second, "musicPlaylistShelfRenderer").firstOrNull() ?: all(second, "musicShelfRenderer").firstOrNull()
        return CollectionPage(
            title = h.text("title"),
            subtitle = listOf(h.text("subtitle"), h.text("secondSubtitle")).filter { it.isNotBlank() }.joinToString(" · ").replace(" • ", " · "),
            artist = artist, artistId = browse(run).s("browseId")?.takeIf { it.startsWith("UC") },
            about = cleanAbout(all(h?.get("description"), "musicDescriptionShelfRenderer").firstOrNull().text("description")),
            cover = img,
            tracks = all(list, "musicResponsiveListItemRenderer").mapNotNull { row(it, artist, img) },
            shelves = second?.let(::shelves).orEmpty(),
            nextToken = token(list)
        )
    }

    private fun token(e: JsonElement?): String? =
        all(e, "continuationItemRenderer").lastOrNull()?.let { all(it, "continuationCommand").firstOrNull().s("token") }

    fun continuation(root: JsonObject): Pair<List<OnlineTrack>, String?> =
        all(root, "musicResponsiveListItemRenderer").mapNotNull { row(it, "", null) } to token(root)

    fun grid(root: JsonObject): List<CatalogCard> = all(root["contents"], "musicTwoRowItemRenderer").mapNotNull(::card)

    fun artists(root: JsonObject): List<CatalogCard> = all(root["contents"], "musicResponsiveListItemRenderer").mapNotNull { o ->
        val id = browse(o).s("browseId")?.takeIf { it.startsWith("UC") } ?: return@mapNotNull null
        val cols = o["flexColumns"].arr().map { it.obj().o("musicResponsiveListItemFlexColumnRenderer").text("text") }
        CatalogCard(CardKind.ARTIST, id, null, cols.firstOrNull().orEmpty(), cols.getOrNull(1).orEmpty().replace(" • ", " · "), cover(o))
    }

    fun radio(root: JsonObject): List<OnlineTrack> = all(root["contents"], "playlistPanelVideoRenderer").mapNotNull { o ->
        val id = o.s("videoId") ?: return@mapNotNull null
        val artist = o.text("longBylineText").substringBefore(" • ")
        val img = o.o("thumbnail")?.get("thumbnails").arr().lastOrNull().obj().s("url")
        OnlineTrack(o.text("title"), artist, "${OnlineMusic.YT}:$id", img, seconds(o.text("lengthText")) * 1000)
    }

    /** "Alee, Klisman" ou "Coldplay feat. X" → o nome principal, para achar a página certa. */
    fun mainArtist(name: String): String =
        name.split(Regex("""\s*(?:,|;|&|\bfeat\.?|\bft\.?|\bpart\.?|\be\b(?=\s+[A-ZÀ-Ý]))\s*""", RegexOption.IGNORE_CASE)).first().trim().ifBlank { name.trim() }

    fun sameName(a: String, b: String): Boolean = norm(a) == norm(b)
    private fun norm(s: String) = Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "").lowercase().filter { it.isLetterOrDigit() }
}

/** Páginas de artista, álbum e playlist do YouTube Music, com memória para voltar sem esperar. */
object MusicCatalog {
    private val http = OkHttpClient.Builder().connectTimeout(12, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).build()
    private val json = Json { ignoreUnknownKeys = true }
    private val cache = LruCache<String, Any>(60)
    private const val ARTISTS_ONLY = "Eg-KAQwIABAAGAAgASgAMABqChAEEAUQAxAKEAk%3D"

    @Suppress("UNCHECKED_CAST")
    private suspend fun <T : Any> cached(key: String, load: () -> T): T =
        cache.get(key) as T? ?: withContext(Dispatchers.IO) { load() }.also { cache.put(key, it) }

    private fun post(endpoint: String, vararg fields: Pair<String, String?>): JsonObject {
        val body = buildJsonObject {
            putJsonObject("context") {
                putJsonObject("client") {
                    put("clientName", "WEB_REMIX"); put("clientVersion", YtBridge.musicClientVersion())
                    put("hl", "pt"); put("gl", "BR")
                }
            }
            fields.forEach { (k, v) -> if (v != null) put(k, v) }
        }.toString()
        val req = Request.Builder().url("https://music.youtube.com/youtubei/v1/$endpoint?prettyPrint=false")
            .header("User-Agent", YtBridge.DESKTOP_UA)
            .header("Origin", "https://music.youtube.com").header("Referer", "https://music.youtube.com/")
            .post(body.toRequestBody("application/json".toMediaType())).build()
        return http.newCall(req).execute().use { r ->
            if (!r.isSuccessful) throw IOException("O YouTube Music respondeu HTTP ${r.code}")
            json.parseToJsonElement(r.body?.string().orEmpty()) as JsonObject
        }
    }

    suspend fun artist(id: String): ArtistPage = cached("a$id") {
        MusicParser.artist(id, post("browse", "browseId" to id)) ?: throw IOException("Não achei a página deste artista")
    }

    suspend fun searchArtists(name: String): List<CatalogCard> = cached("s$name") {
        MusicParser.artists(post("search", "query" to name, "params" to ARTISTS_ONLY))
    }

    /** Acha o artista pelo nome. Só aceita nome igual: melhor não mostrar do que mostrar o artista errado. */
    suspend fun artistByName(name: String): ArtistPage? {
        if (TrackMeta.isUnknown(name)) return null
        for (n in listOf(name.trim(), MusicParser.mainArtist(name)).distinct()) {
            searchArtists(n).take(4).firstOrNull { MusicParser.sameName(it.title, n) }?.let { return artist(it.id) }
        }
        return null
    }

    suspend fun collection(id: String, params: String?): CollectionPage = cached("c$id") {
        val first = MusicParser.collection(post("browse", "browseId" to id, "params" to params))
        val tracks = first.tracks.toMutableList()
        var next = first.nextToken
        var pages = 0
        while (next != null && pages++ < 4) {
            val (more, token) = runCatching { MusicParser.continuation(post("browse", "continuation" to next)) }.getOrNull() ?: break
            if (more.isEmpty()) break
            tracks += more; next = token
        }
        first.copy(tracks = tracks)
    }

    suspend fun grid(id: String, params: String?): List<CatalogCard> = cached("g$id$params") {
        MusicParser.grid(post("browse", "browseId" to id, "params" to params))
    }

    /** Músicas parecidas, para a fila não acabar. */
    suspend fun radio(videoId: String): List<OnlineTrack> = cached("r$videoId") {
        MusicParser.radio(post("next", "videoId" to videoId, "playlistId" to "RDAMVM$videoId"))
    }
}
