package com.moonlight.android.data

import android.content.Context
import com.moonlight.android.data.online.OnlineMusic
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Playlists que acompanham o YouTube: o que sai lá sai aqui, o que entra lá entra aqui.
 * É mão única, porque o acesso à conta é só de leitura. O que a pessoa pôs aqui à mão
 * fica, e o que ela tirou aqui não volta.
 */
object PlaylistSync {
    data class Track(val uri: String, val title: String, val artist: String, val cover: String?)
    data class Change(val added: Int, val removed: Int)

    private val lock = Mutex()
    private val checked = HashMap<Long, Long>()

    /** Liga a playlist do app à de lá. [uris] é o que veio dela agora. */
    suspend fun follow(context: Context, playlistId: Long, source: String, uris: List<String>) {
        val dao = MoonlightDatabase.get(context).playlistDao()
        dao.setSource(playlistId, source); dao.setHidden(playlistId, "")
        uris.forEach { dao.markSynced(playlistId, it) }
        checked[playlistId] = System.currentTimeMillis()
    }

    /** Confere todas. Falha de internet não mexe em nada. */
    suspend fun all(context: Context) = MoonlightDatabase.get(context).playlistDao().followed().forEach { runCatching { one(context, it) } }

    suspend fun one(context: Context, id: Long): Change? = lock.withLock {
        val dao = MoonlightDatabase.get(context).playlistDao()
        val p = dao.byId(id) ?: return null
        if (p.source.isBlank() || System.currentTimeMillis() - (checked[id] ?: 0) < 30_000) return null
        val (remote, complete) = fetch(context, p.source)
        checked[id] = System.currentTimeMillis()
        val local = dao.itemsNow(id)
        val (add, drop) = plan(local, remote, p.hidden.lines().toSet(), complete)
        drop.forEach { dao.removeItem(it.id) }
        val repo = PlaylistRepository(dao)
        add.forEach { repo.addTrack(id, it.title, it.artist, it.uri, it.cover); dao.markSynced(id, it.uri) }
        Change(add.size, drop.size)
    }

    /** Lista vazia ou cortada no meio nunca apaga nada: pode ser só o YouTube falhando. */
    fun plan(local: List<PlaylistItemEntity>, remote: List<Track>, hidden: Set<String>, complete: Boolean): Pair<List<Track>, List<PlaylistItemEntity>> {
        if (remote.isEmpty()) return emptyList<Track>() to emptyList()
        val there = remote.map { it.uri }.toSet(); val here = local.map { it.uri }.toSet()
        return remote.distinctBy { it.uri }.filter { it.uri !in here && it.uri !in hidden } to
            if (complete) local.filter { it.synced && it.uri !in there } else emptyList()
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
}
