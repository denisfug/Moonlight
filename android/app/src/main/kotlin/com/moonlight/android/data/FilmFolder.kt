package com.moonlight.android.data

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.util.Clock
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSourceInputStream
import androidx.media3.datasource.DataSpec
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultDecoderFactory
import androidx.media3.transformer.ExoPlayerAssetLoader
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.InputStream
import kotlin.coroutines.resume

/** Um filme que já virou arquivo comum. [link] é o endereço de origem, que a TV usa. */
@Serializable
data class Kept(val saved: SavedFilm, val link: String, val uri: String, val bytes: Long)

/** A pasta Downloads/Moonlight: aparece no app Arquivos, na galeria e no cabo USB. */
@OptIn(UnstableApi::class)
object FilmFolder {
    /** O Android 8 e o 9 pedem outra permissão; neles o filme fica só dentro do app. */
    val works: Boolean get() = Build.VERSION.SDK_INT >= 29

    private val json = Json { ignoreUnknownKeys = true }
    private fun prefs(c: Context) = c.getSharedPreferences("filmes_pasta", 0)

    /** Quem apagou pelo app Arquivos também some daqui. */
    fun list(c: Context): List<Kept> = prefs(c).all.filterKeys { it.startsWith("f:") }.mapNotNull { (k, v) ->
        val kept = runCatching { json.decodeFromString(Kept.serializer(), v as String) }.getOrNull()
        if (kept != null && exists(c, Uri.parse(kept.uri))) kept else { prefs(c).edit().remove(k).apply(); null }
    }

    private fun exists(c: Context, uri: Uri): Boolean =
        runCatching { c.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns._ID), null, null, null)?.use { it.moveToFirst() } }.getOrNull() ?: true

    fun delete(c: Context, k: Kept) {
        runCatching { c.contentResolver.delete(Uri.parse(k.uri), null, null) }
        prefs(c).edit().remove("f:" + k.saved.key).apply()
    }

    /** Este não vira arquivo: fica no app e não é tentado a cada abertura. */
    fun stuck(c: Context, key: String) = prefs(c).getBoolean("app:$key", false)
    fun setStuck(c: Context, key: String, on: Boolean) { prefs(c).edit().apply { if (on) putBoolean("app:$key", true) else remove("app:$key") }.apply() }

    /** Copia um download completo para a pasta. */
    suspend fun save(c: Context, saved: SavedFilm, item: MediaItem, link: String, hls: Boolean, offline: DataSource.Factory): Kept = withContext(Dispatchers.IO) {
        if (!hls) {
            val kind = open(offline, link).use { s -> val b = ByteArray(12); var n = 0; while (n < 12) { val r = s.read(b, n, 12 - n); if (r < 0) break; n += r }; kind(b, link) }
            open(offline, link).use { write(c, saved, link, kind, it) }
        } else {
            // Um m3u8 são centenas de pedaços: junta num mp4 só, sem mexer na imagem.
            val whole = File(c.noBackupFilesDir, "juntando.mp4")
            try { join(c, item, offline, whole); whole.inputStream().use { write(c, saved, link, "mp4" to "video/mp4", it) } } finally { whole.delete() }
        }
    }

    private fun open(f: DataSource.Factory, link: String): InputStream = DataSourceInputStream(f.createDataSource(), DataSpec(Uri.parse(link)))

    private fun write(c: Context, saved: SavedFilm, link: String, kind: Pair<String, String>, from: InputStream): Kept {
        check(Build.VERSION.SDK_INT >= 29)
        val r = c.contentResolver
        // Cópia interrompida da outra vez: joga fora antes de recomeçar.
        prefs(c).getString("meio", null)?.let { old -> runCatching { r.delete(Uri.parse(old), null, null) } }
        val uri = r.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "${fileName(saved)}.${kind.first}")
            put(MediaStore.MediaColumns.MIME_TYPE, kind.second)
            put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/Moonlight")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }) ?: error("o Android não criou o arquivo")
        prefs(c).edit().putString("meio", uri.toString()).commit()
        try {
            val n = (r.openOutputStream(uri) ?: error("sem acesso ao arquivo")).use { from.copyTo(it, 1 shl 18) }
            r.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            val kept = Kept(saved, link, uri.toString(), n)
            prefs(c).edit().remove("meio").putString("f:" + saved.key, json.encodeToString(Kept.serializer(), kept)).commit()
            return kept
        } catch (e: Exception) { runCatching { r.delete(uri, null, null) }; prefs(c).edit().remove("meio").apply(); throw e }
    }

    private suspend fun join(c: Context, item: MediaItem, offline: DataSource.Factory, out: File) = withContext(Dispatchers.Main) {
        val sources = DefaultMediaSourceFactory(c).setDataSourceFactory(offline)
        val failure = suspendCancellableCoroutine<Exception?> { done ->
            val t = Transformer.Builder(c)
                .setAssetLoaderFactory(ExoPlayerAssetLoader.Factory(c, DefaultDecoderFactory(c), false, Clock.DEFAULT, sources))
                .addListener(object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, exportResult: ExportResult) { if (done.isActive) done.resume(null) }
                    override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) { if (done.isActive) done.resume(exportException) }
                }).build()
            t.start(item, out.path)
            done.invokeOnCancellation { t.cancel() }
        }
        failure?.let { throw it }
    }

    /** Nome que qualquer celular, PC ou pendrive aceita. */
    fun fileName(s: SavedFilm): String {
        val mark = if (s.episode > 0) "T%02dE%02d".format(s.season, s.episode) else ""
        val name = s.name.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), " ").replace(Regex("\\s+"), " ").trim().trim('.').take(100).trim().ifBlank { "Video" }
        return if (mark.isEmpty()) name else "$name $mark"
    }

    /** O tipo pelo começo do arquivo; o endereço só desempata. */
    fun kind(b: ByteArray, link: String): Pair<String, String> {
        val end = link.substringBefore('?').substringAfterLast('.', "").lowercase()
        fun at(i: Int, s: String) = b.size >= i + s.length && String(b, i, s.length, Charsets.ISO_8859_1) == s
        return when {
            at(4, "ftyp") -> "mp4" to "video/mp4"
            at(0, "\u001AEß£") -> if (end == "webm") "webm" to "video/webm" else "mkv" to "video/x-matroska"
            at(0, "RIFF") -> "avi" to "video/avi"
            b.isNotEmpty() && b[0].toInt() == 0x47 -> "ts" to "video/mp2ts"
            else -> "mp4" to "video/mp4"
        }
    }

    /** Copia mesmo com a tela apagada, logo que o download termina. */
    fun schedule(c: Context) {
        if (!works) return
        val js = c.getSystemService(JobScheduler::class.java) ?: return
        fun job() = JobInfo.Builder(FolderJob.ID, ComponentName(c, FolderJob::class.java))
        if (Build.VERSION.SDK_INT >= 31 && runCatching { js.schedule(job().setExpedited(true).build()) }.getOrNull() == JobScheduler.RESULT_SUCCESS) return
        js.schedule(job().setOverrideDeadline(0).build())
    }
}

class FolderJob : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        CoroutineScope(Dispatchers.Main).launch { runCatching { Films.publish(applicationContext) }; jobFinished(params, false) }
        return true
    }
    override fun onStopJob(params: JobParameters) = true
    companion object { const val ID = 42 }
}
