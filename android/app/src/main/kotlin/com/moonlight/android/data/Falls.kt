package com.moonlight.android.data

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

/** Guarda no aparelho o motivo da última vez que o app fechou sozinho ou parou de responder. Nada é enviado. */
object Falls {
    private fun file(c: Context) = File(c.filesDir, "queda.txt")
    private fun about(c: Context) = "Moonlight ${c.packageManager.getPackageInfo(c.packageName, 0).versionName}, ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}\n"

    fun watch(c: Context) {
        val before = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            runCatching { file(c).writeText((about(c) + e.stackTraceToString()).take(12_000)) }
            before?.uncaughtException(t, e)
        }
        if (Build.VERSION.SDK_INT >= 30) Thread { runCatching { readExit(c) } }.start()
    }

    /** Anota que a pessoa mexeu na barra: se o app cair logo depois, a barra volta lisa na abertura seguinte. */
    fun barTouched(c: Context) { c.getSharedPreferences("falls", 0).edit().putLong("bar", System.currentTimeMillis()).apply() }

    /** Travas e quedas fora do Kotlin não passam pelo aviso acima: quem conta é o Android, na abertura seguinte. */
    @androidx.annotation.RequiresApi(30)
    private fun readExit(c: Context) {
        val seen = c.getSharedPreferences("falls", 0)
        val after = seen.getLong("at", 0)
        val names = mapOf(ApplicationExitInfo.REASON_ANR to "parou de responder", ApplicationExitInfo.REASON_CRASH_NATIVE to "queda nativa", ApplicationExitInfo.REASON_CRASH to "queda", ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE to "o Android fechou por gasto demais")
        val x = c.getSystemService(ActivityManager::class.java).getHistoricalProcessExitReasons(null, 0, 16)
            .firstOrNull { it.timestamp > after && (it.reason in names || it.reason == ApplicationExitInfo.REASON_SIGNALED && it.status in setOf(4, 6, 7, 11) ||
                // Fechado por falta de memória com a tela à vista. Em segundo plano é normal e não conta.
                it.reason == ApplicationExitInfo.REASON_LOW_MEMORY && it.importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_VISIBLE) } ?: return
        seen.edit().putLong("at", x.timestamp).apply()
        // Sem anotação nenhuma, a queda veio de uma versão que ainda não anotava.
        val bar = seen.getLong("bar", 0)
        if (bar == 0L || x.timestamp - bar in 0..40_000) runBlocking {
            val prefs = AppPrefs(c)
            if (prefs.glass.first() != BarGlass.SOLID) { prefs.setGlass(BarGlass.SOLID); seen.edit().putBoolean("calm", true).apply() }
        }
        if (x.reason == ApplicationExitInfo.REASON_CRASH && file(c).exists()) return
        val raw = runCatching { x.traceInputStream?.use { it.readBytes() } }.getOrNull()
        val detail = when {
            raw == null -> ""
            x.reason == ApplicationExitInfo.REASON_ANR -> raw.decodeToString().let { t -> t.substringAfter("\"main\"", t) }
            else -> Regex("[ -~]{6,}").findAll(String(raw, Charsets.ISO_8859_1)).joinToString("\n") { it.value }
        }
        file(c).writeText(about(c) + "${names[x.reason] ?: if (x.reason == ApplicationExitInfo.REASON_LOW_MEMORY) "faltou memória" else "queda nativa"}: ${x.description}\nmemória ${x.pss / 1024} MB\n${detail.take(9_000)}")
    }

    /** A barra foi trocada pela lisa por causa de uma queda. */
    fun calmed(c: Context) = c.getSharedPreferences("falls", 0).getBoolean("calm", false)

    /** O bastante para caber num print: o erro e as primeiras linhas do próprio app. */
    fun short(t: String): String {
        val lines = t.lines()
        return (lines.take(5) + lines.drop(5).filter { "moonlight" in it || it.startsWith("Caused by") }.take(8)).joinToString("\n") { it.trim().take(150) }
    }

    fun last(c: Context): String? = runCatching { file(c).takeIf { it.exists() }?.readText() }.getOrNull()
    fun clear(c: Context) { file(c).delete(); c.getSharedPreferences("falls", 0).edit().remove("calm").apply() }
}
