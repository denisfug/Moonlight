package com.moonlight.android.data

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Ajuste automático por fone. As medições são do projeto AutoEq (licença MIT), que
 * mediu milhares de fones em laboratório: o celular sozinho não tem como ouvir o fone.
 */
object Headphones {
    data class Model(val name: String, val path: String)
    enum class Kind { BLUETOOTH, WIRED, SPEAKER }
    data class Output(val name: String, val kind: Kind)

    private const val ROOT = "https://raw.githubusercontent.com/jaakkopasanen/AutoEq/master/results"
    private val http = OkHttpClient.Builder().callTimeout(25, TimeUnit.SECONDS).build()
    private var models: List<Model>? = null

    /** Por onde o som sai agora. */
    fun current(context: Context): Output {
        val all = context.getSystemService(AudioManager::class.java)?.getDevices(AudioManager.GET_DEVICES_OUTPUTS).orEmpty()
        val bt = all.firstOrNull { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || (Build.VERSION.SDK_INT >= 31 && it.type == AudioDeviceInfo.TYPE_BLE_HEADSET) }
        if (bt != null) return Output(bt.productName?.toString().orEmpty().ifBlank { "Fone Bluetooth" }, Kind.BLUETOOTH)
        val wire = all.firstOrNull { it.type in listOf(AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_USB_HEADSET) }
        if (wire != null) return Output("Fone com fio", Kind.WIRED)
        return Output("Alto-falante do celular", Kind.SPEAKER)
    }

    private fun get(url: String): String = http.newCall(Request.Builder().url(url).build()).execute().use {
        if (!it.isSuccessful) throw java.io.IOException("HTTP ${it.code}")
        it.body?.string().orEmpty()
    }

    /** A lista fica guardada no aparelho: é baixada uma vez por mês. */
    suspend fun all(context: Context): List<Model> = models ?: withContext(Dispatchers.IO) {
        val f = File(context.cacheDir, "fones.md")
        if (!f.exists() || System.currentTimeMillis() - f.lastModified() > 30L * 86_400_000) runCatching { f.writeText(get("$ROOT/INDEX.md")) }.onFailure { if (!f.exists()) throw it }
        parseIndex(f.readText()).also { models = it }
    }

    fun parseIndex(text: String): List<Model> = Regex("""^- \[(.+?)]\(\./(.+)\) by """, RegexOption.MULTILINE).findAll(text)
        .map { Model(it.groupValues[1], it.groupValues[2]) }
        // Várias pessoas mediram o mesmo fone: fica a medição de referência, quando existe.
        .sortedBy { m -> listOf("oratory1990", "crinacle", "Rtings").indexOfFirst { m.path.startsWith(it) }.let { if (it < 0) 9 else it } }
        .distinctBy { it.name }.toList()

    private fun words(t: String) = t.lowercase().replace(Regex("[^a-z0-9]+"), " ").trim().split(' ').filter { it.isNotBlank() }

    fun search(list: List<Model>, q: String): List<Model> {
        val w = words(q)
        if (w.isEmpty()) return emptyList()
        return list.filter { m -> val n = words(m.name); w.all { x -> n.any { it.startsWith(x) } } }.sortedBy { it.name.length }.take(12)
    }

    /** Só aceita quando o nome do Bluetooth bate inteiro com o modelo; na dúvida, a pessoa escolhe. */
    fun match(list: List<Model>, device: String): Model? {
        val d = words(device).toSet()
        if (d.size < 2) return null
        return list.filter { m -> val n = words(m.name).toSet(); d.containsAll(n) || n.containsAll(d) }.minByOrNull { kotlin.math.abs(words(it.name).size - d.size) }
    }

    suspend fun curve(m: Model): List<Pair<Int, Float>> = withContext(Dispatchers.IO) {
        parseCurve(get("$ROOT/${m.path}/" + android.net.Uri.encode("${m.path.substringAfterLast('/').let { android.net.Uri.decode(it) }} GraphicEQ.txt")))
    }

    fun parseCurve(text: String): List<Pair<Int, Float>> = text.substringAfter(':').split(';').mapNotNull {
        val (f, g) = it.trim().split(' ').takeIf { p -> p.size == 2 } ?: return@mapNotNull null
        (f.toFloatOrNull()?.toInt() ?: return@mapNotNull null) to (g.toFloatOrNull() ?: return@mapNotNull null)
    }.also { require(it.size > 5) { "curva vazia" } }

    /** Sem medição do modelo: correção leve, no sentido em que esse tipo costuma errar. */
    fun generic(kind: Kind): List<Pair<Int, Float>> = when (kind) {
        Kind.SPEAKER -> listOf(60 to -4f, 200 to 2f, 500 to 1f, 1000 to 0f, 3000 to 2f, 8000 to 1f, 14000 to 0f)
        Kind.BLUETOOTH -> listOf(60 to 1f, 200 to -1.5f, 500 to -0.5f, 1000 to 0f, 3000 to 1.5f, 6000 to -1f, 14000 to 1.5f)
        Kind.WIRED -> listOf(60 to 3f, 200 to 0.5f, 500 to 0f, 1000 to 0f, 3000 to 0.5f, 6000 to -1f, 14000 to 1.5f)
    }
}
