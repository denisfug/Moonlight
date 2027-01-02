package com.moonlight.android.data.online

import android.net.Uri
import android.os.SystemClock
import android.util.Log
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import com.moonlight.android.data.named
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

data class OnlineTrack(
    val title: String,
    val artist: String,
    val uri: String,
    val coverUrl: String?,
    val durationMs: Long = 0
)

/** [source] preenchido = dá para acompanhar as mudanças. [complete] falso = lista grande demais, veio só o começo. */
data class OnlinePlaylist(val name: String, val tracks: List<OnlineTrack>, val source: String = "", val complete: Boolean = true)

/**
 * Música online. Duas formas de URI, resolvidas só na hora de tocar:
 *   youtube:<id>        → vídeo/faixa exata do YouTube Music
 *   ytmatch:<busca>     → faixa vinda do Spotify: acha a equivalente no YT Music
 */
object OnlineMusic {
    const val YT = "youtube"
    const val MATCH = "ytmatch"

    fun isOnline(uri: String) = uri.startsWith("$YT:") || uri.startsWith("$MATCH:")
    fun matchUri(title: String, artist: String) = "$MATCH:" + Uri.encode("$title $artist".trim())

    suspend fun search(query: String): List<OnlineTrack> = withContext(Dispatchers.IO) {
        YtBridge.searchSongs(query).map { it.toOnline() }
    }

    suspend fun playlist(url: String): OnlinePlaylist = withContext(Dispatchers.IO) {
        val p = YtBridge.playlist(normalizePlaylistUrl(url))
        val id = Regex("[?&]list=([\\w-]+)").find(url)?.groupValues?.get(1)
        OnlinePlaylist(p.name, p.tracks.map { t -> t.toOnline().let { o -> named(t.title, t.artist).let { (n, a) -> o.copy(title = n, artist = a) } } }, id?.let { "yt:$it" }.orEmpty(), p.complete)
    }

    private fun YtBridge.Track.toOnline() = OnlineTrack(
        title = title, artist = artist.replace(" - Topic", ""), uri = "$YT:$id",
        coverUrl = thumb.ifBlank { "https://i.ytimg.com/vi/$id/hqdefault.jpg" },
        durationMs = durationSec.coerceAtLeast(0) * 1000
    )

    private class Cached(val audio: YtBridge.Audio, val at: Long)
    private val audioCache = ConcurrentHashMap<String, Cached>()
    private val matchCache = ConcurrentHashMap<String, String>()
    private const val TTL_MS = 3 * 60 * 60 * 1000L   // os links do YouTube vencem em ~6 h

    /** Esquece o link guardado (venceu ou foi recusado) para buscar um novo, com outra sessão. */
    fun invalidate(uri: String) {
        YtBridge.newSession()
        videoIdOf(uri)?.let { audioCache.remove(it) }
    }

    /** ID do vídeo por trás da URI; nulo se a busca do Spotify ainda não foi resolvida. */
    fun videoIdOf(uri: String): String? {
        val u = Uri.parse(uri)
        return if (u.scheme == MATCH) matchCache[u.schemeSpecificPart] else u.schemeSpecificPart
    }

    /** ID no YouTube da faixa, procurando se ela veio do Spotify. Nulo = arquivo do aparelho. */
    suspend fun idFor(uri: String): String? = if (!isOnline(uri)) null else withContext(Dispatchers.IO) {
        val u = Uri.parse(uri)
        if (u.scheme == YT) u.schemeSpecificPart else matchCache[u.schemeSpecificPart] ?: YtBridge.searchSongs(u.schemeSpecificPart).firstOrNull()?.id?.also { matchCache[u.schemeSpecificPart] = it }
    }

    private val locks = ConcurrentHashMap<String, Any>()

    /** O código do YouTube é interpretado e desce muitos níveis: a pilha normal de uma thread estoura. */
    private fun <T> roomy(work: () -> T): T {
        var r: Result<T>? = null
        val t = Thread(null, { r = runCatching(work) }, "youtube", 8L shl 20)
        t.start()
        try { t.join() } catch (e: InterruptedException) { throw java.io.InterruptedIOException("cancelado") }
        return r!!.getOrThrow()
    }

    /** Um pedido por faixa de cada vez: se o adiantado já está a caminho, quem chega espera por ele. */
    private fun link(match: Boolean, key: String): YtBridge.Audio = synchronized(locks.getOrPut(key) { Any() }) {
        val t0 = SystemClock.elapsedRealtime()
        val id = if (!match) key else matchCache.getOrPut(key) {
            YtBridge.searchSongs(key).firstOrNull()?.id ?: throw IOException("Não achei \"$key\" no YouTube Music")
        }
        audioCache[id]?.takeIf { System.currentTimeMillis() - it.at < TTL_MS }?.audio ?: run {
            var tries = 1
            val a = roomy {
                var a = YtBridge.audio(id)
                while (!YtBridge.wholeFile(a) && tries < 5) {
                    tries++
                    YtBridge.newSession()
                    // Alterna os dois caminhos: recusado em um, costuma vir bom no outro.
                    a = if (tries % 2 == 0) runCatching { YtBridge.audioAgain(id) }.getOrElse { YtBridge.audio(id) } else YtBridge.audio(id)
                }
                a
            }
            audioCache[id] = Cached(a, System.currentTimeMillis())
            Log.i("OnlineMusic", "link de $id em ${SystemClock.elapsedRealtime() - t0} ms, tentativas=$tries")
            a
        }
    }

    /** Busca o link antes da hora, para a faixa começar assim que for a vez dela. */
    suspend fun prefetch(uri: String) {
        if (isOnline(uri)) withContext(Dispatchers.IO) {
            val u = Uri.parse(uri)
            runCatching { link(u.scheme == MATCH, u.schemeSpecificPart) }
        }
    }

    suspend fun warmUp() = withContext(Dispatchers.IO) { runCatching { YtBridge.warmUp() }; Unit }

    /** Roda na thread de carregamento do ExoPlayer, por isso pode bloquear. */
    @androidx.annotation.OptIn(UnstableApi::class)
    fun request(uri: Uri): DataSpec.Builder {
        return try {
            val key = uri.schemeSpecificPart
            val audio = link(uri.scheme == MATCH, key)
            val headers = buildMap {
                put("User-Agent", audio.userAgent)
                if (audio.web) {
                    put("Origin", "https://www.youtube.com")
                    put("Referer", "https://www.youtube.com")
                }
            }
            DataSpec.Builder()
                .setUri(audio.url)
                .setHttpMethod(DataSpec.HTTP_METHOD_POST)
                .setHttpBody(byteArrayOf(0x78, 0))
                .setHttpRequestHeaders(headers)
        } catch (e: IOException) {
            throw e
        } catch (e: Throwable) {
            // Até estouro de pilha ou memória: um Error solto aqui o ExoPlayer repassa e o app fecha.
            throw IOException(friendly(e))
        }
    }
}

private fun friendly(e: Throwable): String = when (e.javaClass.simpleName) {
    "SignInConfirmNotBotException", "ReCaptchaException" ->
        "o YouTube bloqueou esta rede por um tempo. Troque entre Wi-Fi e dados móveis ou tente mais tarde."
    "GeographicRestrictionException" -> "esta música não está liberada no seu país."
    "AgeRestrictedContentException" -> "esta música tem restrição de idade."
    "YoutubeMusicPremiumContentException", "PaidContentException" -> "esta música é só para assinantes do YouTube."
    else -> "o YouTube Music não entregou o áudio desta faixa."
}

private val LIST_ID = Regex("""[?&]list=([A-Za-z0-9_-]+)""")

fun isYouTubePlaylistLink(text: String): Boolean =
    (text.contains("youtube.com") || text.contains("youtu.be")) && LIST_ID.containsMatchIn(text)

fun normalizePlaylistUrl(text: String): String {
    val id = LIST_ID.find(text)?.groupValues?.get(1) ?: text.trim()
    return "https://www.youtube.com/playlist?list=" + id.removePrefix("VL")
}
