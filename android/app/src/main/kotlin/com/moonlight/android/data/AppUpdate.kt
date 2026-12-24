package com.moonlight.android.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.security.MessageDigest

data class AppRelease(val version: String, val notes: String, val url: String, val sha256: String?)

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data object Latest : UpdateState
    data class Available(val release: AppRelease) : UpdateState
    data class Downloading(val release: AppRelease, val progress: Float) : UpdateState
    data class Ready(val release: AppRelease, val file: File) : UpdateState
    data class Failed(val message: String, val release: AppRelease? = null) : UpdateState
}

/** Versão mais nova publicada nos Releases do GitHub. O Android só instala se a assinatura for a mesma. */
object AppUpdate {
    private const val API = "https://api.github.com/repos/denisfug/Moonlight/releases?per_page=20"
    private val http = OkHttpClient()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state

    fun current(context: Context): String = context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "0"

    /** [quiet]: na abertura do app, sem internet não vira aviso de erro. */
    fun check(context: Context, quiet: Boolean = false) {
        if (_state.value is UpdateState.Checking || _state.value is UpdateState.Downloading) return
        val mine = current(context)
        _state.value = UpdateState.Checking
        scope.launch {
            _state.value = try {
                val body = http.newCall(Request.Builder().url(API).header("Accept", "application/vnd.github+json").build()).execute().use {
                    if (!it.isSuccessful) throw IllegalStateException("O GitHub respondeu ${it.code}. Tente mais tarde.")
                    it.body?.string().orEmpty()
                }
                val r = newest(body)
                if (r != null && isNewer(r.version, mine)) UpdateState.Available(r) else UpdateState.Latest
            } catch (e: Exception) {
                if (quiet) UpdateState.Idle
                else UpdateState.Failed(if (e is IllegalStateException) e.message.orEmpty() else "Não consegui falar com o GitHub. Confira a internet.")
            }
        }
    }

    fun download(context: Context, r: AppRelease) {
        if (_state.value is UpdateState.Downloading) return
        val app = context.applicationContext
        _state.value = UpdateState.Downloading(r, 0f)
        scope.launch {
            _state.value = try {
                val file = File(app.cacheDir.resolve("updates").apply { mkdirs() }, "Moonlight.apk")
                val hash = MessageDigest.getInstance("SHA-256")
                http.newCall(Request.Builder().url(r.url).build()).execute().use { resp ->
                    check(resp.isSuccessful) { "O download falhou (${resp.code})." }
                    val total = resp.body!!.contentLength()
                    var got = 0L
                    var shown = 0f
                    resp.body!!.byteStream().use { input ->
                        file.outputStream().use { out ->
                            val buf = ByteArray(64 * 1024)
                            while (true) {
                                val n = input.read(buf)
                                if (n < 0) break
                                out.write(buf, 0, n); hash.update(buf, 0, n); got += n
                                val p = if (total > 0) got.toFloat() / total else 0f
                                if (p - shown > 0.02f) { shown = p; _state.value = UpdateState.Downloading(r, p) }
                            }
                        }
                    }
                }
                val sum = hash.digest().joinToString("") { "%02x".format(it) }
                check(r.sha256 == null || r.sha256 == sum) { "O arquivo chegou com defeito. Tente de novo." }
                UpdateState.Ready(r, file)
            } catch (e: IllegalStateException) {
                UpdateState.Failed(e.message.orEmpty(), r)
            } catch (e: Exception) {
                UpdateState.Failed("O download parou no meio. Tente de novo.", r)
            }
            (_state.value as? UpdateState.Ready)?.let { launch(Dispatchers.Main) { install(context, it.file) } }
        }
    }

    /** Abre o instalador do Android, ou antes a permissão para este app instalar. */
    fun install(context: Context, file: File) {
        val i = if (!context.packageManager.canRequestPackageInstalls())
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
        else Intent(Intent.ACTION_VIEW).setDataAndType(FileProvider.getUriForFile(context, "${context.packageName}.files", file), "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        runCatching { context.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    fun newest(json: String): AppRelease? = (Json.parseToJsonElement(json) as JsonArray).filterIsInstance<JsonObject>()
        .filter { !it.flag("draft") && !it.flag("prerelease") }
        .mapNotNull { rel ->
            val apk = (rel["assets"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>().firstOrNull { it.text("name").endsWith(".apk") } ?: return@mapNotNull null
            AppRelease(rel.text("tag_name").trimStart('v'), rel.text("body").trim(), apk.text("browser_download_url"),
                apk.text("digest").removePrefix("sha256:").takeIf { it.length == 64 })
        }
        .reduceOrNull { a, b -> if (isNewer(b.version, a.version)) b else a }

    fun isNewer(a: String, b: String): Boolean {
        val x = a.split('.').map { it.toIntOrNull() ?: 0 }
        val y = b.split('.').map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(x.size, y.size)) { val d = x.getOrElse(i) { 0 } - y.getOrElse(i) { 0 }; if (d != 0) return d > 0 }
        return false
    }

    private fun JsonObject.text(k: String) = (this[k] as? JsonPrimitive)?.contentOrNull.orEmpty()
    private fun JsonObject.flag(k: String) = (this[k] as? JsonPrimitive)?.booleanOrNull ?: false
}
