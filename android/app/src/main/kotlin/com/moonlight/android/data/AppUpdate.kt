package com.moonlight.android.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.pm.PackageInstaller
import android.os.Build
import android.util.Log
import androidx.profileinstaller.ProfileVerifier
import java.util.concurrent.TimeUnit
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

/** [profiles]: por versão mínima do Android, o arquivo que diz o que compilar já na instalação. */
data class AppRelease(val version: String, val notes: String, val url: String, val sha256: String?, val profiles: Map<Int, String> = emptyMap())

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data object Latest : UpdateState
    data class Available(val release: AppRelease) : UpdateState
    data class Downloading(val release: AppRelease, val progress: Float) : UpdateState
    data class Ready(val release: AppRelease, val file: File, val profile: File?) : UpdateState
    /** Tudo certo, mas o Android ainda roda o app sem compilar. */
    data class Slow(val release: AppRelease) : UpdateState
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
                if (r != null && isNewer(r.version, mine)) UpdateState.Available(r)
                else slow(context, mine) ?: UpdateState.Latest
            } catch (e: Exception) {
                slow(context, mine) ?: if (quiet) UpdateState.Idle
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
                val dir = app.cacheDir.resolve("updates").apply { mkdirs() }
                if (r.version == current(app)) {
                    val profile = profileFrom(File(app.applicationInfo.sourceDir), dir)
                    // Já é esta versão: reinstala o próprio APK, agora com a lista do que compilar.
                    _state.value = UpdateState.Ready(r, File(app.applicationInfo.sourceDir), profile)
                    launch(Dispatchers.Main) { install(app, r, File(app.applicationInfo.sourceDir), profile) }
                    return@launch
                }
                val file = File(dir, "Moonlight.apk")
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
                UpdateState.Ready(r, file, profileFrom(file, dir) ?: r.profileUrl()?.let { u -> runCatching { fetch(u, File(dir, "Moonlight.dm")) }.getOrNull() })
            } catch (e: IllegalStateException) {
                UpdateState.Failed(e.message.orEmpty(), r)
            } catch (e: Exception) {
                UpdateState.Failed("O download parou no meio. Tente de novo.", r)
            }
            (_state.value as? UpdateState.Ready)?.let { launch(Dispatchers.Main) { install(app, r, it.file, it.profile) } }
        }
    }

    private fun AppRelease.profileUrl() = profiles.filterKeys { it <= Build.VERSION.SDK_INT }.maxByOrNull { it.key }?.value

    private fun fetch(url: String, to: File): File {
        http.newCall(Request.Builder().url(url).build()).execute().use { r ->
            check(r.isSuccessful); to.outputStream().use { r.body!!.byteStream().copyTo(it) }
        }
        return to
    }

    /** A lista do que compilar viaja dentro do próprio APK (tools/ci/profiles.py), então otimizar não precisa de internet. */
    private fun profileFrom(apk: File, dir: File): File? = runCatching {
        java.util.zip.ZipFile(apk).use { zip ->
            val e = zip.getEntry("assets/turbo/${if (Build.VERSION.SDK_INT >= 31) 31 else 28}.dm") ?: return@use null
            File(dir, "Moonlight.dm").also { f -> zip.getInputStream(e).use { i -> f.outputStream().use { i.copyTo(it) } } }
        }
    }.getOrNull()

    private fun slow(context: Context, mine: String): UpdateState? {
        if (Build.VERSION.SDK_INT < 28 || compiled()) return null
        val has = runCatching { context.assets.open("turbo/31.dm").close(); true }.getOrDefault(false)
        return if (has) UpdateState.Slow(AppRelease(mine, "", "", null)) else null
    }

    /** Na dúvida responde que sim, para nunca pedir uma reinstalação à toa. */
    private fun compiled(): Boolean = runCatching {
        ProfileVerifier.getCompilationStatusAsync().get(8, TimeUnit.SECONDS).isCompiledWithProfile
    }.getOrDefault(true)

    /**
     * Pede a instalação ao Android, que sempre confirma com a pessoa. O [profile]
     * vai junto para o app já nascer compilado; sem ele, abrir abas e rolar fica
     * uns 40% mais lento até o Android compilar sozinho, de madrugada.
     */
    fun install(context: Context, r: AppRelease, apk: File, profile: File?) {
        val app = context.applicationContext
        if (!app.packageManager.canRequestPackageInstalls()) {
            app.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${app.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            // Liberou na tela do sistema: segue sozinho, sem pedir para tocar de novo.
            scope.launch {
                repeat(150) {
                    kotlinx.coroutines.delay(800)
                    if (app.packageManager.canRequestPackageInstalls()) { install(app, r, apk, profile); return@launch }
                }
            }
            return
        }
        scope.launch {
            try {
                val pi = app.packageManager.packageInstaller
                val id = pi.createSession(PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply { setAppPackageName(app.packageName) })
                pi.openSession(id).use { s ->
                    listOfNotNull("base.apk" to apk, profile?.let { "base.dm" to it }).forEach { (name, f) ->
                        s.openWrite(name, 0, f.length()).use { out -> f.inputStream().use { it.copyTo(out) }; s.fsync(out) }
                    }
                    val back = PendingIntent.getBroadcast(app, id, Intent(app, InstallReceiver::class.java),
                        PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0))
                    s.commit(back.intentSender)
                }
            } catch (e: Exception) {
                Log.w("AppUpdate", "instalação", e)
                _state.value = UpdateState.Failed("Não consegui abrir a instalação. Tente de novo.", r)
            }
        }
    }

    internal fun installFailed(reason: String?) {
        Log.w("AppUpdate", "o Android recusou: $reason")
        val r = (_state.value as? UpdateState.Ready) ?: return
        // Se o problema for o arquivo de compilação, o botão tenta outra vez só com o APK.
        _state.value = r.copy(profile = null)
    }

    fun newest(json: String): AppRelease? = (Json.parseToJsonElement(json) as JsonArray).filterIsInstance<JsonObject>()
        .filter { !it.flag("draft") && !it.flag("prerelease") }
        .mapNotNull { rel ->
            val apk = (rel["assets"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>().firstOrNull { it.text("name").endsWith(".apk") } ?: return@mapNotNull null
            val dms = (rel["assets"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>().mapNotNull { a ->
                Regex("Moonlight-(\\d+)\\.dm").matchEntire(a.text("name"))?.let { it.groupValues[1].toInt() to a.text("browser_download_url") }
            }.toMap()
            AppRelease(rel.text("tag_name").trimStart('v'), rel.text("body").trim(), apk.text("browser_download_url"),
                apk.text("digest").removePrefix("sha256:").takeIf { it.length == 64 }, dms)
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

/** Resposta do instalador: mostra a confirmação do sistema ou anota a recusa. */
class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION") val ask = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                context.startActivity(ask.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            PackageInstaller.STATUS_SUCCESS -> Unit
            else -> AppUpdate.installFailed(intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE))
        }
    }
}
