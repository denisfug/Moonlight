package com.moonlight.android.data

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.NoOpCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.offline.DefaultDownloadIndex
import androidx.media3.exoplayer.offline.DefaultDownloaderFactory
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadHelper
import androidx.media3.exoplayer.offline.DownloadManager
import androidx.media3.exoplayer.offline.DownloadRequest
import androidx.media3.exoplayer.offline.DownloadService
import androidx.media3.exoplayer.offline.DownloaderFactory
import androidx.media3.exoplayer.scheduler.Requirements
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import com.moonlight.android.data.addon.AddonSourceManager
import com.moonlight.android.data.addon.Stremio
import com.moonlight.android.service.FilmService
import com.moonlight.android.ui.components.videoMime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

/** O que foi baixado. Vai junto do download, então sobrevive a fechar o app. */
@Serializable
data class SavedFilm(
    val type: String, val itemId: String, val season: Int, val episode: Int,
    val name: String, val poster: String, val headers: Map<String, String> = emptyMap()
) {
    /** O mesmo nome que o progresso usa para o episódio (vazio = filme). */
    val videoId: String get() = if (episode > 0) "s${season}e$episode" else ""
    val key: String get() = "$itemId|$videoId"
}

data class Film(val saved: SavedFilm, val url: String, val state: State, val percent: Int, val bytes: Long, val total: Long, val file: String? = null, val appOnly: Boolean = false) {
    /** Já está em Downloads/Moonlight. */
    val inFolder: Boolean get() = file != null
    enum class State { WAITING, DOWNLOADING, READY, FAILED }
}

/**
 * Filmes baixados. O arquivo entra num cache que o player também lê, então dá para
 * assistir enquanto baixa. Completo, ele vai para Downloads/Moonlight e sai do cache.
 * O teto de 3 GB e a limpeza automática valem só para o que ainda está no cache.
 */
@OptIn(UnstableApi::class)
object Films {
    const val LIMIT = 3L * 1024 * 1024 * 1024
    private const val DAY = 24 * 60 * 60 * 1000L
    /** Folga para o celular não ficar sem espaço nenhum. */
    private const val SPARE = 300L * 1024 * 1024

    private val json = Json { ignoreUnknownKeys = true }
    private val http = OkHttpClient.Builder().callTimeout(10, TimeUnit.SECONDS).build()

    private class Box(val cache: SimpleCache, val manager: DownloadManager)
    private var box: Box? = null
    /** Aberto no player agora: a limpeza não mexe nele. */
    @Volatile var playing: String? = null

    @Synchronized private fun box(context: Context): Box = box ?: run {
        val app = context.applicationContext
        val db = StandaloneDatabaseProvider(app)
        // Fora da cópia automática do Android, que não aceita arquivos deste tamanho.
        val cache = SimpleCache(File(app.noBackupFilesDir, "filmes"), NoOpCacheEvictor(), db)
        val threads = Executors.newFixedThreadPool(4)
        // Cada link tem seus próprios cabeçalhos.
        val factory = DownloaderFactory { r ->
            DefaultDownloaderFactory(CacheDataSource.Factory().setCache(cache).setUpstreamDataSourceFactory(net(read(r)?.headers.orEmpty())), threads).createDownloader(r)
        }
        val m = DownloadManager(app, DefaultDownloadIndex(db), factory)
        m.maxParallelDownloads = 1
        m.requirements = wanted(app)
        m.addListener(object : DownloadManager.Listener {
            override fun onDownloadChanged(manager: DownloadManager, download: Download, finalException: Exception?) {
                if (download.state == Download.STATE_COMPLETED) FilmFolder.schedule(app)
            }
        })
        Box(cache, m).also { box = it }
    }

    fun manager(context: Context): DownloadManager = box(context).manager

    private fun net(headers: Map<String, String>): DefaultHttpDataSource.Factory = DefaultHttpDataSource.Factory()
        .setAllowCrossProtocolRedirects(true).setUserAgent(AddonSourceManager.VIDEO_UA).setDefaultRequestProperties(headers)

    /** Lê o que já baixou e busca o resto na internet. Não grava: quem grava é o download. */
    fun reader(context: Context, headers: Map<String, String>): DataSource.Factory = CacheDataSource.Factory()
        .setCache(box(context).cache).setUpstreamDataSourceFactory(net(headers)).setCacheWriteDataSinkFactory(null)
        .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)

    private fun read(r: DownloadRequest): SavedFilm? = runCatching { json.decodeFromString(SavedFilm.serializer(), r.data.decodeToString()) }.getOrNull()

    // ---- só no Wi-Fi ----
    private fun prefs(context: Context) = context.getSharedPreferences("filmes", 0)
    fun wifiOnly(context: Context): Boolean = prefs(context).getBoolean("wifi", true)
    private fun wanted(context: Context) = Requirements(if (wifiOnly(context)) Requirements.NETWORK_UNMETERED else Requirements.NETWORK)
    fun setWifiOnly(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean("wifi", on).apply()
        manager(context).requirements = wanted(context)
    }

    // ---- lista ----
    private suspend fun downloads(context: Context): List<Download> {
        val m = withContext(Dispatchers.Main) { manager(context) }
        val live = withContext(Dispatchers.Main) { m.currentDownloads.associateBy { it.request.id } }
        return withContext(Dispatchers.IO) {
            buildList { m.downloadIndex.getDownloads().use { c -> while (c.moveToNext()) add(live[c.download.request.id] ?: c.download) } }
        }.filter { it.state != Download.STATE_REMOVING }
    }

    suspend fun list(context: Context): List<Film> {
        val kept = withContext(Dispatchers.IO) { FilmFolder.list(context) }
        val done = kept.mapTo(HashSet()) { it.saved.key }
        return waiting(context).filter { it.saved.key !in done } + kept.map { Film(it.saved, it.link, Film.State.READY, 100, it.bytes, it.bytes, it.uri) }
    }

    /** O que está no cache do app: baixando, ou baixado e ainda não copiado para a pasta. */
    private suspend fun waiting(context: Context): List<Film> = downloads(context).mapNotNull { d ->
        val s = read(d.request) ?: return@mapNotNull null
        val state = when (d.state) {
            Download.STATE_COMPLETED -> Film.State.READY
            Download.STATE_FAILED -> Film.State.FAILED
            Download.STATE_DOWNLOADING -> Film.State.DOWNLOADING
            else -> Film.State.WAITING
        }
        Film(s, d.request.uri.toString(), state, d.percentDownloaded.toInt().coerceIn(0, 100), d.bytesDownloaded, d.contentLength, appOnly = !FilmFolder.works || FilmFolder.stuck(context, s.key))
    }

    fun watch(context: Context): Flow<List<Film>> = flow {
        while (true) {
            val now = runCatching { list(context) }.getOrDefault(emptyList())
            emit(now)
            // Lista de m3u8 não diz o tamanho antes: se passar do teto no caminho, para ali.
            val over = now.filter { it.state == Film.State.DOWNLOADING && it.total <= 0 }
            if (over.isNotEmpty() && now.filter { !it.inFolder }.sumOf { it.bytes } > LIMIT) over.forEach { remove(context, it.saved.key) }
            delay(if (now.any { it.state == Film.State.DOWNLOADING }) 1000 else 2500)
        }
    }.distinctUntilChanged()

    suspend fun request(context: Context, key: String): DownloadRequest? = withContext(Dispatchers.IO) {
        withContext(Dispatchers.Main) { manager(context) }.downloadIndex.getDownload(key)?.request
    }

    // ---- pasta Downloads/Moonlight ----
    private val moving = Mutex()

    /** Passa para a pasta tudo que terminou de baixar. */
    suspend fun publish(context: Context) {
        if (!FilmFolder.works) return
        val app = context.applicationContext
        moving.withLock {
            val offline = CacheDataSource.Factory().setCache(withContext(Dispatchers.Main) { box(app) }.cache).setUpstreamDataSourceFactory(null).setCacheWriteDataSinkFactory(null)
            downloads(app).filter { it.state == Download.STATE_COMPLETED }.forEach { d ->
                val s = read(d.request) ?: return@forEach
                val hls = Util.inferContentTypeForUriAndMimeType(d.request.uri, d.request.mimeType) == C.CONTENT_TYPE_HLS
                val there = withContext(Dispatchers.IO) { FilmFolder.list(app) }.any { it.saved.key == s.key }
                if (!there) {
                    if (FilmFolder.stuck(app, s.key)) return@forEach
                    // Por um momento existem duas cópias (três, no caso do m3u8).
                    if (app.noBackupFilesDir.usableSpace < d.bytesDownloaded * (if (hls) 2 else 1) + SPARE) return@forEach
                    val kept = try { FilmFolder.save(app, s, d.request.toMediaItem(), d.request.uri.toString(), hls, offline) }
                    catch (e: CancellationException) { throw e }
                    catch (e: Exception) { Log.w("Filmes", "não foi para a pasta", e); FilmFolder.setStuck(app, s.key, true); return@forEach }
                    // Apagado pela pessoa durante a cópia.
                    if (downloads(app).none { it.request.id == s.key }) { FilmFolder.delete(app, kept); return@forEach }
                }
                while (playing == s.key) delay(2000)
                withContext(Dispatchers.Main) { manager(app).removeDownload(s.key) }
            }
        }
    }

    // ---- baixar e apagar ----
    /** Nulo = começou. Senão, o motivo em palavras. */
    suspend fun add(context: Context, film: SavedFilm, s: Stremio.Stream): String? {
        val app = context.applicationContext
        val size = withContext(Dispatchers.IO) { size(s) }
        clean(app)
        var have = list(app).filter { it.saved.key != film.key && !it.inFolder }
        if (size > LIMIT) return "Este arquivo tem ${gb(size)} e o limite é 3 GB. Escolha uma opção mais leve."
        if (!fits(have, size)) {
            // Já visto sai primeiro, sem perguntar. O que ainda não foi visto só a pessoa apaga.
            val dao = MoonlightDatabase.get(app).libraryDao()
            have.filter { dao.findProgress(it.saved.itemId, it.saved.videoId)?.isFinished == true && it.saved.key != playing }.forEach { remove(app, it.saved.key); have = have - it }
            if (!fits(have, size)) return "Não cabe no limite de 3 GB. Apague algum filme em Baixados."
        }
        if (app.noBackupFilesDir.usableSpace < maxOf(size, 0) + SPARE) return "Falta espaço no celular para este filme."
        val mime = withContext(Dispatchers.IO) { videoMime(s) }
        if ("dash" in mime) return "Este link só toca pela internet. Escolha outra opção."
        val r = if ("mpegurl" in mime) hls(app, film, s) ?: return "Este link não deixa baixar. Escolha outra opção."
        else DownloadRequest.Builder(film.key, Uri.parse(s.url)).setData(data(film)).build()
        FilmFolder.setStuck(app, film.key, false)
        DownloadService.sendAddDownload(app, FilmService::class.java, r, false)
        return null
    }

    private fun data(f: SavedFilm) = json.encodeToString(SavedFilm.serializer(), f).toByteArray()

    /** Um m3u8 traz várias qualidades. Fica com uma só, até 720p. */
    private suspend fun hls(context: Context, film: SavedFilm, s: Stremio.Stream): DownloadRequest? = withContext(Dispatchers.Main) {
        suspendCancellableCoroutine { done ->
            val item = MediaItem.Builder().setUri(s.url).setMimeType(MimeTypes.APPLICATION_M3U8).build()
            val pick = DefaultTrackSelector.Parameters.Builder(context).setMaxVideoSize(1280, 720).setForceHighestSupportedBitrate(true).build()
            val h = DownloadHelper.forMediaItem(item, pick, DefaultRenderersFactory(context), net(s.requestHeaders))
            h.prepare(object : DownloadHelper.Callback {
                override fun onPrepared(helper: DownloadHelper) { val r = helper.getDownloadRequest(film.key, data(film)); helper.release(); if (done.isActive) done.resume(r) }
                override fun onPrepareError(helper: DownloadHelper, e: IOException) { helper.release(); if (done.isActive) done.resume(null) }
            })
            done.invokeOnCancellation { h.release() }
        }
    }

    /** Tamanho do arquivo segundo o servidor; -1 quando ele não diz. */
    private fun size(s: Stremio.Stream): Long = runCatching {
        val b = Request.Builder().url(s.url).header("User-Agent", AddonSourceManager.VIDEO_UA).header("Range", "bytes=0-1")
        s.requestHeaders.forEach { (k, v) -> b.header(k, v) }
        http.newCall(b.build()).execute().use { r -> r.header("Content-Range")?.substringAfterLast('/')?.toLongOrNull() ?: if (r.code == 200) r.body?.contentLength() else null }
    }.getOrNull() ?: -1

    suspend fun retry(context: Context, key: String) {
        request(context, key)?.let { DownloadService.sendAddDownload(context.applicationContext, FilmService::class.java, it, false) }
    }

    suspend fun remove(context: Context, key: String) {
        withContext(Dispatchers.IO) { FilmFolder.list(context).filter { it.saved.key == key }.forEach { FilmFolder.delete(context, it) } }
        withContext(Dispatchers.Main) { manager(context).removeDownload(key) }
    }

    /** Continua o que parou quando o app foi fechado. Só com o app na tela: o Android não deixa de outro jeito. */
    suspend fun resume(context: Context) {
        if (list(context).any { it.state == Film.State.DOWNLOADING || it.state == Film.State.WAITING })
            runCatching { DownloadService.start(context.applicationContext, FilmService::class.java) }
    }

    // ---- limpeza ----
    suspend fun clean(context: Context) {
        val dao = MoonlightDatabase.get(context).libraryDao()
        val now = System.currentTimeMillis()
        downloads(context).forEach { d ->
            val s = read(d.request)
            val p = s?.let { dao.findProgress(it.itemId, it.videoId) }
            // Só conta o que foi visto depois de baixar: ver de novo um filme antigo não apaga na hora.
            val seenAt = p?.updatedAt?.takeIf { it > d.startTimeMs } ?: 0
            if (d.request.id != playing && expired(now, d.startTimeMs, seenAt, p?.isFinished == true)) remove(context, d.request.id)
        }
    }

    /** Terminou de ver: some depois de 1 dia. Parado: some depois de 7. */
    fun expired(now: Long, downloadedAt: Long, seenAt: Long, finished: Boolean): Boolean =
        if (finished && seenAt > 0) now - seenAt > DAY else now - maxOf(downloadedAt, seenAt) > 7 * DAY

    /** O que ainda está baixando já conta pelo tamanho final. */
    fun fits(have: List<Film>, size: Long): Boolean = have.sumOf { maxOf(it.bytes, it.total) } + maxOf(size, 0) <= LIMIT

    fun gb(bytes: Long): String {
        val mb = maxOf(bytes, 0) / 1_048_576
        return if (mb < 1024) "$mb MB" else "%.1f GB".format(java.util.Locale("pt", "BR"), mb / 1024.0)
    }

    fun scheduleClean(context: Context) {
        val js = context.getSystemService(JobScheduler::class.java) ?: return
        if (js.getPendingJob(CleanJob.ID) != null) return
        js.schedule(JobInfo.Builder(CleanJob.ID, ComponentName(context, CleanJob::class.java)).setPeriodic(DAY / 2).setPersisted(true).build())
    }
}

/** Duas vezes por dia apaga os filmes vencidos, mesmo com o app fechado. */
class CleanJob : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        CoroutineScope(Dispatchers.Main).launch {
            runCatching { Films.publish(applicationContext); Films.clean(applicationContext); delay(5000) }      // o arquivo sai em outra linha de execução
            jobFinished(params, false)
        }
        return true
    }
    override fun onStopJob(params: JobParameters) = true
    companion object { const val ID = 41 }
}
