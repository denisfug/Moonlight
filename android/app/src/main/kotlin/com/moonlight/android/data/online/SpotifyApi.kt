package com.moonlight.android.data.online

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Base64
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.moonlight.android.data.moonlightSettingsDataStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.TimeUnit

data class SpotifyPlaylist(val id: String, val name: String, val count: Int, val coverUrl: String?)
data class SpotifyAccountInfo(val clientId: String, val connected: Boolean, val userName: String)

private fun JsonElement?.obj() = this as? JsonObject
private fun JsonElement?.arr(): List<JsonElement> = (this as? JsonArray) ?: emptyList()
private fun JsonObject.str(k: String) = (this[k] as? JsonPrimitive)?.contentOrNull
private fun JsonObject.int(k: String) = (this[k] as? JsonPrimitive)?.intOrNull
private fun JsonObject.long(k: String) = (this[k] as? JsonPrimitive)?.longOrNull

/** Interpretação das respostas, separada da rede para poder ser testada. */
object SpotifyParser {
    private val json = Json { ignoreUnknownKeys = true }
    fun root(body: String): JsonObject = json.parseToJsonElement(body).obj() ?: JsonObject(emptyMap())

    private fun cover(o: JsonObject?): String? = o?.get("images").arr().firstOrNull().obj()?.str("url")

    fun playlists(root: JsonObject): List<SpotifyPlaylist> = root["items"].arr().mapNotNull { e ->
        val o = e.obj() ?: return@mapNotNull null
        SpotifyPlaylist(
            id = o.str("id") ?: return@mapNotNull null,
            name = o.str("name") ?: "Playlist",
            // "tracks" virou "items" em 2026; aceita os dois.
            count = (o["items"].obj() ?: o["tracks"].obj())?.int("total") ?: 0,
            coverUrl = cover(o)
        )
    }

    fun tracks(root: JsonObject): List<OnlineTrack> = root["items"].arr().mapNotNull { e ->
        val entry = e.obj() ?: return@mapNotNull null
        val t = entry["item"].obj() ?: entry["track"].obj() ?: return@mapNotNull null
        if (t.str("type") == "episode") return@mapNotNull null
        val title = t.str("name")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        val artist = t["artists"].arr().mapNotNull { it.obj()?.str("name") }.joinToString(", ")
        SpotifyTrack(title, artist, cover(t["album"].obj()), t.long("duration_ms") ?: 0).toOnline()
    }

    /** A lista de mais ouvidas traz a música direto, sem o envelope das playlists. */
    fun top(root: JsonObject): List<OnlineTrack> = tracks(JsonObject(mapOf("items" to JsonArray(root["items"].arr().map { JsonObject(mapOf("track" to it)) }))))

    private val NEXT_DATA = Regex("""<script id="__NEXT_DATA__"[^>]*>(.*?)</script>""", RegexOption.DOT_MATCHES_ALL)

    /** Página pública "embed" de uma playlist ou álbum: dispensa login. */
    fun embed(html: String): OnlinePlaylist? {
        val data = NEXT_DATA.find(html)?.groupValues?.get(1) ?: return null
        val entity = find(root(data)) ?: return null
        val tracks = entity["trackList"].arr().mapNotNull { e ->
            val o = e.obj() ?: return@mapNotNull null
            val title = o.str("title")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            SpotifyTrack(title, o.str("subtitle")?.replace('\u00A0', ' ') ?: "", null, o.long("duration") ?: 0).toOnline()
        }
        return OnlinePlaylist(entity.str("name") ?: entity.str("title") ?: "Playlist do Spotify", tracks)
    }

    private fun find(e: JsonElement): JsonObject? = when (e) {
        is JsonObject -> if (e["trackList"] is JsonArray) e else e.values.firstNotNullOfOrNull { find(it) }
        is JsonArray -> e.firstNotNullOfOrNull { find(it) }
        else -> null
    }

    private val TRACK = Regex("""open\.spotify\.com/(?:intl-[a-z-]+/)?(?:embed/)?track/([A-Za-z0-9]+)""")
    fun parseTrack(text: String): String? = TRACK.find(text)?.groupValues?.get(1)

    /** "Título Artista" da página pública de uma música. */
    fun trackName(html: String): String? {
        fun look(e: JsonElement): JsonObject? = when (e) {
            is JsonObject -> if (e.str("type") == "track" && e["artists"] is JsonArray) e else e.values.firstNotNullOfOrNull { look(it) }
            is JsonArray -> e.firstNotNullOfOrNull { look(it) }
            else -> null
        }
        val t = look(root(NEXT_DATA.find(html)?.groupValues?.get(1) ?: return null)) ?: return null
        return listOfNotNull(t.str("name") ?: t.str("title"), t["artists"].arr().firstOrNull().obj()?.str("name")).joinToString(" ").ifBlank { null }
    }

    private val LINK = Regex("""open\.spotify\.com/(?:intl-[a-z-]+/)?(?:embed/)?(playlist|album)/([A-Za-z0-9]+)""")
    fun parseLink(text: String): Pair<String, String>? =
        LINK.find(text)?.let { it.groupValues[1] to it.groupValues[2] }
}

private class SpotifyTrack(val title: String, val artist: String, val cover: String?, val ms: Long) {
    fun toOnline() = OnlineTrack(title, artist, OnlineMusic.matchUri(title, artist), cover, ms)
}

/**
 * Conexão com o Spotify em duas vias:
 *  1. Colar o link de uma playlist pública — sem login.
 *  2. Conta: login oficial (OAuth PKCE) com o Client ID do próprio usuário,
 *     que lê playlists privadas e as músicas curtidas.
 * O Spotify não entrega o áudio: cada faixa toca pela equivalente no YouTube Music.
 */
class SpotifyRepository(context: Context) {
    private val ctx = context.applicationContext
    private val store get() = ctx.moonlightSettingsDataStore
    private val http = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).build()

    private val kClient = stringPreferencesKey("spotify_client_id")
    private val kAccess = stringPreferencesKey("spotify_access")
    private val kRefresh = stringPreferencesKey("spotify_refresh")
    private val kExpires = longPreferencesKey("spotify_expires")
    private val kUser = stringPreferencesKey("spotify_user")
    private val kVerifier = stringPreferencesKey("spotify_verifier")
    private val kState = stringPreferencesKey("spotify_state")

    val account: Flow<SpotifyAccountInfo> = store.data.map {
        SpotifyAccountInfo(it[kClient] ?: "", !it[kRefresh].isNullOrBlank(), it[kUser] ?: "")
    }

    suspend fun loginIntent(clientId: String): Intent {
        val verifier = random(48)
        val state = random(16)
        val challenge = b64(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray()))
        store.edit { it[kClient] = clientId.trim(); it[kVerifier] = verifier; it[kState] = state }
        val uri = Uri.parse("https://accounts.spotify.com/authorize").buildUpon()
            .appendQueryParameter("client_id", clientId.trim())
            .appendQueryParameter("response_type", "code")
            .appendQueryParameter("redirect_uri", REDIRECT)
            .appendQueryParameter("scope", "playlist-read-private playlist-read-collaborative user-library-read user-top-read")
            .appendQueryParameter("code_challenge_method", "S256")
            .appendQueryParameter("code_challenge", challenge)
            .appendQueryParameter("state", state)
            .build()
        return Intent(Intent.ACTION_VIEW, uri)
    }

    /** Recebe moonlight://spotify?code=…&state=… depois do login no navegador. */
    suspend fun finishLogin(redirect: Uri) {
        redirect.getQueryParameter("error")?.let { throw IOException("O Spotify recusou o login: $it") }
        val p = store.data.first()
        val expected = p[kState]
        if (expected.isNullOrBlank() || redirect.getQueryParameter("state") != expected)
            throw IOException("Resposta de login inesperada. Tente conectar de novo.")
        val code = redirect.getQueryParameter("code") ?: throw IOException("O Spotify não devolveu o código de login")
        saveToken(
            token(
                "grant_type" to "authorization_code", "code" to code, "redirect_uri" to REDIRECT,
                "client_id" to (p[kClient] ?: ""), "code_verifier" to (p[kVerifier] ?: "")
            )
        )
        val me = get("https://api.spotify.com/v1/me")
        store.edit {
            it[kUser] = me.str("display_name") ?: me.str("id") ?: "Conectado"
            it.remove(kVerifier); it.remove(kState)
        }
    }

    suspend fun disconnect() {
        store.edit { it.remove(kAccess); it.remove(kRefresh); it.remove(kExpires); it.remove(kUser) }
    }

    suspend fun playlists(): List<SpotifyPlaylist> {
        val out = mutableListOf<SpotifyPlaylist>()
        val liked = runCatching { get("$API/me/tracks?limit=1").int("total") ?: 0 }.getOrDefault(0)
        out += SpotifyPlaylist(LIKED, "Músicas curtidas", liked, null)
        paged("$API/me/playlists?limit=50") { out += SpotifyParser.playlists(it) }
        return out
    }

    suspend fun tracks(pl: SpotifyPlaylist): List<OnlineTrack> {
        val out = mutableListOf<OnlineTrack>()
        val url = if (pl.id == LIKED) "$API/me/tracks?limit=50" else "$API/playlists/${pl.id}/items?limit=50"
        paged(url) { out += SpotifyParser.tracks(it) }
        return out
    }

    /** Mais ouvidas (4 semanas e 6 meses) e curtidas recentes, cada lista com o seu peso. */
    suspend fun favorites(): List<Pair<List<OnlineTrack>, Double>> {
        val top = listOf("short_term" to 2.4, "medium_term" to 1.8).map { (r, w) -> runCatching { SpotifyParser.top(get("$API/me/top/tracks?limit=50&time_range=$r")) }.getOrDefault(emptyList()) to w }
        val liked = SpotifyParser.tracks(get("$API/me/tracks?limit=50"))
        return top + (liked to 1.4)
    }

    suspend fun fromLink(link: String): OnlinePlaylist = withContext(Dispatchers.IO) {
        val (type, id) = SpotifyParser.parseLink(link) ?: throw IOException("Esse link não é de playlist ou álbum do Spotify")
        val req = Request.Builder().url("https://open.spotify.com/embed/$type/$id")
            .header("User-Agent", YtBridge.DESKTOP_UA).build()
        http.newCall(req).execute().use { r ->
            if (!r.isSuccessful) throw IOException("O Spotify respondeu HTTP ${r.code}. A playlist é pública?")
            SpotifyParser.embed(r.body?.string().orEmpty())?.takeIf { it.tracks.isNotEmpty() }
                ?: throw IOException("Não encontrei músicas nesse link. A playlist precisa ser pública.")
        }
    }

    suspend fun trackName(id: String): String = withContext(Dispatchers.IO) {
        http.newCall(Request.Builder().url("https://open.spotify.com/embed/track/$id").header("User-Agent", YtBridge.DESKTOP_UA).build()).execute().use { r ->
            SpotifyParser.trackName(r.body?.string().orEmpty()) ?: throw IOException("Não consegui ler essa música do Spotify")
        }
    }

    private suspend fun paged(first: String, each: (JsonObject) -> Unit) {
        var next: String? = first
        var n = 0
        while (next != null && n++ < 200) {
            val page = get(next)
            each(page)
            next = page.str("next")?.takeIf { it.startsWith(API) }
        }
    }

    private suspend fun get(url: String): JsonObject {
        val token = accessToken()
        return withContext(Dispatchers.IO) {
            http.newCall(Request.Builder().url(url).header("Authorization", "Bearer $token").build()).execute().use { r ->
                val body = r.body?.string().orEmpty()
                when {
                    r.isSuccessful -> SpotifyParser.root(body)
                    r.code == 403 -> throw IOException("O Spotify negou (403). O dono do Client ID precisa ter Premium e seu e-mail precisa estar em User Management.")
                    r.code == 429 -> throw IOException("Muitos pedidos ao Spotify. Espere um pouco.")
                    else -> throw IOException("Spotify respondeu HTTP ${r.code}")
                }
            }
        }
    }

    private suspend fun accessToken(): String {
        val p = store.data.first()
        val access = p[kAccess]
        if (!access.isNullOrBlank() && System.currentTimeMillis() < (p[kExpires] ?: 0) - 60_000) return access
        val refresh = p[kRefresh] ?: throw IOException("Conecte sua conta do Spotify primeiro")
        val t = token("grant_type" to "refresh_token", "refresh_token" to refresh, "client_id" to (p[kClient] ?: ""))
        saveToken(t)
        return t.str("access_token") ?: throw IOException("O Spotify não renovou o acesso")
    }

    private suspend fun token(vararg form: Pair<String, String>): JsonObject = withContext(Dispatchers.IO) {
        val body = FormBody.Builder().apply { form.forEach { (k, v) -> add(k, v) } }.build()
        http.newCall(Request.Builder().url("https://accounts.spotify.com/api/token").post(body).build()).execute().use { r ->
            val o = SpotifyParser.root(r.body?.string().orEmpty().ifBlank { "{}" })
            if (!r.isSuccessful) throw IOException("Login do Spotify falhou: ${o.str("error_description") ?: "HTTP ${r.code}"}")
            o
        }
    }

    private suspend fun saveToken(t: JsonObject) {
        store.edit {
            it[kAccess] = t.str("access_token") ?: ""
            t.str("refresh_token")?.let { r -> it[kRefresh] = r }
            it[kExpires] = System.currentTimeMillis() + (t.long("expires_in") ?: 3600) * 1000
        }
    }

    private fun random(bytes: Int) = b64(ByteArray(bytes).also { SecureRandom().nextBytes(it) })
    private fun b64(b: ByteArray) = Base64.encodeToString(b, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)

    companion object {
        const val REDIRECT = "moonlight://spotify"
        const val LIKED = "liked"
        private const val API = "https://api.spotify.com/v1"
    }
}
