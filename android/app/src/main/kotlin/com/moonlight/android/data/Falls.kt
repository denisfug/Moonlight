package com.moonlight.android.data

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import java.io.File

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

    /** Travas e quedas fora do Kotlin não passam pelo aviso acima: quem conta é o Android, na abertura seguinte. */
    @androidx.annotation.RequiresApi(30)
    private fun readExit(c: Context) {
        val seen = c.getSharedPreferences("falls", 0)
        val x = c.getSystemService(ActivityManager::class.java).getHistoricalProcessExitReasons(null, 0, 1).firstOrNull() ?: return
        if (x.timestamp <= seen.getLong("at", 0)) return
        seen.edit().putLong("at", x.timestamp).apply()
        val why = when (x.reason) { ApplicationExitInfo.REASON_ANR -> "parou de responder"; ApplicationExitInfo.REASON_CRASH_NATIVE -> "queda nativa"; else -> return }
        val main = if (x.reason != ApplicationExitInfo.REASON_ANR) "" else runCatching { x.traceInputStream?.bufferedReader()?.use { it.readText() } }.getOrNull().orEmpty().substringAfter("\"main\"", "").take(9_000)
        file(c).writeText(about(c) + "$why: ${x.description}\nmemória ${x.pss / 1024} MB\n$main")
    }

    fun last(c: Context): String? = runCatching { file(c).takeIf { it.exists() }?.readText() }.getOrNull()
    fun clear(c: Context) { file(c).delete() }
}
