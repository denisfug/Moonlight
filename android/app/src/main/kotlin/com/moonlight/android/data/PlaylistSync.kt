package com.moonlight.android.data

import android.content.Context
import android.util.Log
import android.widget.Toast
import com.moonlight.android.data.online.OnlineMusic
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Playlists iguais às do YouTube. O que muda lá muda aqui. Com "Mudar também no YouTube"
 * ligado, o que a pessoa adiciona ou tira aqui também muda lá, se a playlist for dela.
 * Sem isso, o que ela pôs aqui à mão fica só aqui, e o que tirou não volta.
 */
object PlaylistSync {
    data class Track(val uri: String, val title: String, val artist: String, val cover: String?)
    data class Change(val added: Int, val removed: Int, val sent: Int = 0, val taken: Int = 0, val problem: String? = null)

    private val lock = Mutex()
    private val checked = HashMap<Long, Long>()

    /** O YouTube demora a mostrar o que acabou de mudar. Nesse meio tempo a lista dele não desfaz a nossa. */
    private const val SETTLE = 15 * 60_000L
    /** Cada mudança custa 50 das 10.000 unidades diárias do projeto, que são de todos que usam o app. */
    private const val PER_DAY = 100
    private const val PER_RUN = 25

    // "a:lista|uri" = mandada às; "r:lista|uri" = tirada às (0 = ainda falta tirar); "x:lista|uri" = o YouTube não aceita.
    private fun marks(c: Context) = c.getSharedPreferences("youtube_mudancas", 0)

    /** Liga a playlist do app à de lá. [uris] é o que veio dela agora. */
    suspend fun follow(context: Context, playlistId: Long, source: String, uris: List<String>) {
        val dao = MoonlightDatabase.get(context).playlistDao()
        dao.setSource(playlistId, source); dao.setHidden(playlistId, "")
        uris.forEach { dao.markSynced(playlistId, it) }
        checked[playlistId] = System.currentTimeMillis()
    }

    /** Confere todas. Falha de internet não mexe em nada. */
    suspend fun all(context: Context) = MoonlightDatabase.get(context).playlistDao().followed().forEach { runCatching { one(context, it) } }

    suspend fun one(context: Context, id: Long, now: Boolean = false): Change? = lock.withLock {
        val dao = MoonlightDatabase.get(context).playlistDao()
        var p = dao.byId(id) ?: return null
        if (p.source.isBlank() || (!now && System.currentTimeMillis() - (checked[id] ?: 0) < 30_000)) return null
        val token = if (GoogleAuth.writes(context)) runCatching { GoogleAuth.writeToken(context) }.getOrNull() else null
        val api = token?.let { YouTubePlaylistsApi(it) }
        // Playlist da própria pessoa, mas trazida por link: passa a valer nos dois sentidos.
        if (api != null && p.source.startsWith("yt:") && p.source.substringAfter(':') in mine(api)) {
            p = p.copy(source = "ytme:" + p.source.substringAfter(':')); dao.setSource(id, p.source)
        }
        val (there, complete) = fetch(context, p.source)
        checked[id] = System.currentTimeMillis()
        var remote = there
        var sent = 0; var taken = 0; var problem: String? = null
        val m = marks(context)
        if (api != null && p.source.startsWith("ytme:")) try {
            val list = p.source.substringAfter(':')
            m.all.filter { it.key.startsWith("r:$id|") && it.value == 0L }.keys.forEach { k ->
                val uri = k.substringAfter('|')
                if (remote.any { it.uri == uri }) { spend(context); change { api.remove(list, uri.substringAfter(':')) }; taken++ }
                m.edit().putLong(k, System.currentTimeMillis()).apply()
                remote = remote.filter { it.uri != uri }
            }
            val local = dao.itemsNow(id)
            for (i in local.filter { !it.synced && !m.contains("x:$id|${it.uri}") }.sortedBy { it.position }) {
                if (sent >= PER_RUN) break
                val video = OnlineMusic.idFor(i.uri) ?: continue
                val uri = "youtube:$video"
                if (remote.none { it.uri == uri }) {
                    spend(context)
                    try { change { api.add(list, video) } } catch (e: YouTubeApiException) { if (e.httpCode == 400 || e.httpCode == 404) { m.edit().putLong("x:$id|${i.uri}", 1).apply(); continue }; throw e }
                    sent++
                    remote = remote + Track(uri, i.title, i.artist, i.albumArtUri)
                }
                m.edit().putLong("a:$id|$uri", System.currentTimeMillis()).apply()
                if (uri != i.uri && local.any { it.uri == uri }) dao.removeItem(i.id) else dao.updateItem(i.copy(uri = uri, synced = true))
            }
        } catch (e: CancellationException) { throw e } catch (e: Exception) {
            Log.w("YouTube", "mudança não foi", e)
            if (e is YouTubeApiException && e.httpCode == 401) token?.let { GoogleAuth.forget(context, it) }
            problem = words(e)
        }
        val (fresh, hidden) = settle(context, id, p.hidden.lines().filter { it.isNotBlank() }.toSet())
        if (hidden.size != p.hidden.lines().count { it.isNotBlank() }) dao.setHidden(id, hidden.joinToString("\n"))
        val local = dao.itemsNow(id)
        val (add, drop) = plan(local, remote, hidden, complete)
        val gone = drop.filter { it.uri !in fresh }
        gone.forEach { dao.removeItem(it.id) }
        val repo = PlaylistRepository(dao)
        add.forEach { repo.addTrack(id, it.title, it.artist, it.uri, it.cover); dao.markSynced(id, it.uri) }
        named(local.filter { l -> gone.none { it.id == l.id } }, remote).forEach { dao.updateItem(it) }
        Change(add.size, gone.size, sent, taken, problem)
    }

    /** O Google recusa escritas muito seguidas na mesma playlist (409): respira e tenta mais uma vez. */
    private suspend fun change(what: suspend () -> Unit) {
        try { what() } catch (e: YouTubeApiException) { if (e.httpCode != 409 && e.httpCode < 500) throw e; delay(1500); what() }
        delay(250)
    }

    private class DayOver : Exception()
    private fun spend(c: Context) {
        val m = marks(c); val day = System.currentTimeMillis() / 86_400_000
        val n = if (m.getLong("dia", 0) == day) m.getInt("usadas", 0) else 0
        if (n >= PER_DAY) throw DayOver()
        m.edit().putLong("dia", day).putInt("usadas", n + 1).apply()
    }

    private fun words(e: Exception) = when {
        e is DayOver || "quota" in e.message.orEmpty().lowercase() -> "O YouTube tem limite de mudanças por dia. O resto vai amanhã."
        e is YouTubeApiException && e.httpCode in listOf(401, 403) -> "O YouTube não deixou mudar esta playlist. Ligue de novo em Conta, YouTube Music."
        else -> "Ainda não foi para o YouTube. Tento de novo quando você abrir a playlist."
    }

    /** O que foi mandado há pouco, e as tiradas que ainda devem ficar escondidas. */
    private fun settle(c: Context, id: Long, hidden: Set<String>): Pair<Set<String>, Set<String>> {
        val m = marks(c); val limit = System.currentTimeMillis() - SETTLE; val e = m.edit()
        val fresh = HashSet<String>(); val done = HashSet<String>()
        m.all.forEach { (k, v) ->
            val at = v as? Long ?: return@forEach; val uri = k.substringAfter('|')
            if (k.startsWith("a:$id|")) { if (at > limit) fresh += uri else e.remove(k) }
            if (k.startsWith("r:$id|") && at in 1..limit) { done += uri; e.remove(k) }
        }
        e.apply()
        return fresh to (hidden - done)
    }

    /** Lista vazia ou cortada no meio nunca apaga nada: pode ser só o YouTube falhando. */
    fun plan(local: List<PlaylistItemEntity>, remote: List<Track>, hidden: Set<String>, complete: Boolean): Pair<List<Track>, List<PlaylistItemEntity>> {
        if (remote.isEmpty()) return emptyList<Track>() to emptyList()
        val there = remote.map { it.uri }.toSet(); val here = local.map { it.uri }.toSet()
        return remote.distinctBy { it.uri }.filter { it.uri !in here && it.uri !in hidden } to
            if (complete) local.filter { it.synced && it.uri !in there } else emptyList()
    }

    /** Linhas que estavam sem artista, ou com "Artista - Música" tudo no título. */
    fun named(local: List<PlaylistItemEntity>, remote: List<Track>): List<PlaylistItemEntity> {
        val by = remote.associateBy { it.uri }
        return local.mapNotNull { l -> by[l.uri]?.takeIf { l.synced && !TrackMeta.isUnknown(it.artist) && (TrackMeta.isUnknown(l.artist) || (l.title != it.title && l.title.contains(it.title))) }?.let { l.copy(title = it.title, artist = it.artist) } }
    }

    private val owned = HashMap<String, Long>()
    private suspend fun mine(api: YouTubePlaylistsApi): Set<String> {
        if ((owned.values.maxOrNull() ?: 0) < System.currentTimeMillis() - SETTLE) api.myPlaylists().getOrNull()?.let { l -> owned.clear(); l.forEach { owned[it.id] = System.currentTimeMillis() } }
        return owned.keys
    }

    private suspend fun fetch(context: Context, source: String): Pair<List<Track>, Boolean> = withContext(Dispatchers.IO) {
        val id = source.substringAfter(':')
        if (source.startsWith("ytme:")) {
            val acc = GoogleAuth.lastSignedInAccount(context) ?: error("sem conta")
            val list = YouTubePlaylistsApi(GoogleAuth.fetchAccessToken(context, acc).getOrThrow()).items(id).getOrThrow()
            list.map { Track(it.metadataRef, it.title, it.artist, it.thumbnailUrl) } to (list.size < 5000)
        } else {
            val pl = OnlineMusic.playlist("https://www.youtube.com/playlist?list=$id")
            pl.tracks.map { Track(it.uri, it.title, it.artist, it.coverUrl) } to pl.complete
        }
    }

    // ---- o que a pessoa faz no app ----
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val going = HashMap<Long, Job>()

    /** Manda depois de [wait], juntando mudanças seguidas num envio só. Fechar o app no meio não perde nada: vai na próxima abertura. */
    fun push(context: Context, id: Long, wait: Long = 1500) {
        if (!GoogleAuth.writes(context)) return
        val app = context.applicationContext
        going[id]?.cancel()
        going[id] = scope.launch {
            delay(wait)
            val c = try { one(app, id, true) } catch (e: CancellationException) { throw e } catch (e: Exception) { Change(0, 0, problem = words(e)) } ?: return@launch
            (c.problem ?: when {
                c.sent > 0 && c.taken > 0 -> "Playlist atualizada no YouTube"
                c.sent > 0 -> if (c.sent == 1) "Adicionada no YouTube também" else "${c.sent} adicionadas no YouTube"
                c.taken > 0 -> if (c.taken == 1) "Saiu do YouTube também" else "${c.taken} saíram do YouTube"
                else -> null
            })?.let { Toast.makeText(app, it, Toast.LENGTH_SHORT).show() }
            if (c.sent >= PER_RUN && c.problem == null) push(app, id, 3000)
        }
    }

    /** Tirada aqui. A espera dá tempo de tocar em Desfazer. */
    fun took(context: Context, item: PlaylistItemEntity) {
        if (!GoogleAuth.writes(context) || !item.synced) return
        marks(context).edit().putLong("r:${item.playlistId}|${item.uri}", 0).remove("a:${item.playlistId}|${item.uri}").apply()
        push(context, item.playlistId, 7000)
    }

    /** Desfez a remoção. Devolve a faixa como deve voltar: se já saiu de lá, entra como nova. */
    suspend fun back(context: Context, item: PlaylistItemEntity): PlaylistItemEntity = lock.withLock {
        val k = "r:${item.playlistId}|${item.uri}"; val at = marks(context).getLong(k, 0)
        marks(context).edit().remove(k).apply()
        item.copy(synced = item.synced && at == 0L)
    }

    /** Cria no YouTube, privada, uma playlist que só existia no app. Nulo = deu certo. */
    suspend fun export(context: Context, id: Long): String? = try {
        val dao = MoonlightDatabase.get(context).playlistDao(); val p = dao.byId(id)!!
        if (p.source.isBlank()) { spend(context); dao.setSource(id, "ytme:" + YouTubePlaylistsApi(GoogleAuth.writeToken(context)).create(p.name, p.about)) }
        push(context, id, 500); null
    } catch (e: CancellationException) { throw e } catch (e: Exception) { Log.w("YouTube", "não criou", e); words(e) }
}
