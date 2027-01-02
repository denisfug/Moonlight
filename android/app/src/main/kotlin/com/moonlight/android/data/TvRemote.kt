package com.moonlight.android.data

import android.app.Instrumentation
import android.content.Context
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyCharacterMap
import android.view.KeyEvent
import com.moonlight.android.R
import com.moonlight.android.data.addon.AddonSourceManager
import com.moonlight.android.data.addon.Stremio
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.InputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.security.SecureRandom
import kotlin.concurrent.thread

/**
 * O celular como controle e teclado da TV, pela rede de casa. A TV mostra um QR Code com
 * o endereço e uma chave sorteada na hora; sem a chave nada responde. Só existe com o
 * app aberto na tela e depois que a pessoa abriu "Celular".
 */
object TvRemote {
    private const val PORT = 8770
    private const val MAX = 30 shl 20
    private val _url = MutableStateFlow<String?>(null)
    /** Endereço para o QR Code. Nulo = desligado ou sem rede. */
    val url: StateFlow<String?> = _url
    private val _paired = MutableStateFlow(false)
    val paired: StateFlow<Boolean> = _paired

    private var key = ""
    private var wanted = false
    private var server: ServerSocket? = null
    /** Texto para a busca do app; link de playlist também vale. */
    var onText: (String) -> Unit = {}

    @Synchronized fun start(c: Context) {
        wanted = true
        if (server?.isClosed == false) return
        val app = c.applicationContext
        if (key.isEmpty()) key = ByteArray(16).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
        thread(isDaemon = true, name = "celular") {
            val ip = home()
            if (ip == null) { _url.value = null; return@thread }
            val s = runCatching { open(ip, PORT) }.recoverCatching { open(ip, 0) }.getOrNull() ?: return@thread
            synchronized(this) { if (!wanted || server?.isClosed == false) { s.close(); return@thread }; server = s }
            val host = "${ip.hostAddress}:${s.localPort}"
            _url.value = "http://$host/?k=$key"
            while (!s.isClosed) {
                val one = try { s.accept() } catch (e: Exception) { break }
                thread(isDaemon = true) { runCatching { one.use { it.soTimeout = 15_000; answer(app, it, host) } } }
            }
        }
    }

    private fun open(ip: InetAddress, port: Int) = ServerSocket().apply { reuseAddress = true; bind(InetSocketAddress(ip, port), 8) }

    /** O app saiu da tela: fecha a porta. Voltando, o mesmo QR Code continua valendo. */
    @Synchronized fun pause() { runCatching { server?.close() }; server = null }
    fun resume(c: Context) { if (wanted) start(c) }
    @Synchronized fun stop() { wanted = false; pause(); key = ""; _url.value = null; _paired.value = false }

    private fun home(): InetAddress? = runCatching {
        NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback }
            .sortedBy { if (it.name.startsWith("wlan") || it.name.startsWith("eth")) 0 else 1 }
            .flatMap { it.inetAddresses.toList() }.firstOrNull { it is Inet4Address && it.isSiteLocalAddress }
    }.getOrNull()

    // ---- HTTP, só o necessário ----
    class Ask(val method: String, val path: String, val key: String, val host: String, val body: ByteArray)

    fun read(input: InputStream): Ask? {
        val b = BufferedInputStream(input)
        val head = StringBuilder()
        while (!head.endsWith("\r\n\r\n")) { val c = b.read(); if (c < 0 || head.length > 16_000) return null; head.append(c.toChar()) }
        val lines = head.split("\r\n")
        val first = lines[0].split(" "); if (first.size < 2) return null
        fun h(n: String) = lines.firstOrNull { it.startsWith("$n:", true) }?.substringAfter(':')?.trim().orEmpty()
        val size = h("Content-Length").toIntOrNull() ?: 0
        if (size !in 0..MAX) return null
        val body = ByteArray(size); var n = 0
        while (n < size) { val r = b.read(body, n, size - n); if (r < 0) return null; n += r }
        val query = first[1].substringAfter('?', "").split('&').firstOrNull { it.startsWith("k=") }?.drop(2).orEmpty()
        return Ask(first[0], first[1].substringBefore('?'), query, h("Host"), body)
    }

    private fun answer(c: Context, s: Socket, host: String) {
        fun send(code: String, type: String, body: ByteArray) {
            s.getOutputStream().run {
                write("HTTP/1.1 $code\r\nContent-Type: $type; charset=utf-8\r\nContent-Length: ${body.size}\r\nCache-Control: no-store\r\nReferrer-Policy: no-referrer\r\nX-Frame-Options: DENY\r\nConnection: close\r\n\r\n".toByteArray())
                write(body); flush()
            }
        }
        val a = read(s.getInputStream()) ?: return
        val mine = synchronized(this) { key }
        // O nome do servidor também é conferido: barra um site de fora que tente se passar pela TV.
        if (mine.isEmpty() || a.host != host || !MessageDigest.isEqual(a.key.toByteArray(), mine.toByteArray())) return send("403 Forbidden", "text/plain", "Leia de novo o QR Code da TV".toByteArray())
        when {
            a.method == "GET" && a.path == "/" -> { _paired.value = true; send("200 OK", "text/html", c.resources.openRawResource(R.raw.controle).use { it.readBytes() }) }
            a.method == "POST" && a.path == "/tecla" -> { press(String(a.body)); send("200 OK", "text/plain", ByteArray(0)) }
            a.method == "POST" && a.path == "/fontes" -> send("200 OK", "text/plain", runBlocking { sources(c, String(a.body)) }.toByteArray())
            a.method == "POST" && a.path == "/buscar" -> { val t = String(a.body).trim().take(500); if (t.isNotEmpty()) onText(t); send("200 OK", "text/plain", "Veja na TV".toByteArray()) }
            a.method == "POST" && a.path == "/tudo" -> { _paired.value = true; send("200 OK", "text/plain", runBlocking { runCatching { Backup.restore(c, String(a.body)) }.getOrElse { "Não deu certo. Tente de novo." } }.toByteArray()) }
            else -> send("404 Not Found", "text/plain", ByteArray(0))
        }
    }

    private suspend fun sources(c: Context, text: String): String = coroutineScope {
        val links = Stremio.linksIn(text).take(40)
        if (links.isEmpty()) return@coroutineScope "Não achei nenhum link nesse texto."
        val m = AddonSourceManager.get(c)
        val done = links.map { async(Dispatchers.IO) { m.add(it) } }.awaitAll()
        val ok = done.filter { it.ok }; val bad = done.filter { !it.ok }
        buildList {
            if (ok.size == 1) add("${ok[0].name} entrou.") else if (ok.isNotEmpty()) add("${ok.size} fontes entraram.")
            bad.forEach { add("Não entrou: ${it.link.take(60)}. ${it.error}") }
        }.joinToString("\n")
    }

    private val keys = mapOf("cima" to KeyEvent.KEYCODE_DPAD_UP, "baixo" to KeyEvent.KEYCODE_DPAD_DOWN, "esquerda" to KeyEvent.KEYCODE_DPAD_LEFT, "direita" to KeyEvent.KEYCODE_DPAD_RIGHT,
        "ok" to KeyEvent.KEYCODE_DPAD_CENTER, "voltar" to KeyEvent.KEYCODE_BACK, "opcoes" to KeyEvent.KEYCODE_MENU, "tocar" to KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
    /** Tecla dentro do próprio app; o Android não deixa mandar para outros, e nem precisa. */
    private fun press(name: String) { keys[name.trim()]?.let { code ->
        runCatching {
            val i = Instrumentation(); val t = SystemClock.uptimeMillis()
            for (act in intArrayOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) i.sendKeySync(KeyEvent(t, SystemClock.uptimeMillis(), act, code, 0, 0, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, KeyEvent.FLAG_FROM_SYSTEM, InputDevice.SOURCE_DPAD))
        }
    } }
}

/** Do lado do celular: manda a cópia do app para a TV que mostrou o QR Code. */
object TvSend {
    /** Endereço "ip:porta" e chave, vindos da página da TV. */
    val target = MutableStateFlow<Pair<String, String>?>(null)

    /** Só aceita aparelho da rede de casa: um link qualquer não pode levar os dados para fora. */
    fun parse(host: String?, key: String?): Pair<String, String>? {
        val m = Regex("""^(\d{1,3})\.(\d{1,3})\.(\d{1,3})\.(\d{1,3}):(\d{2,5})$""").find(host.orEmpty()) ?: return null
        val n = m.groupValues.drop(1).map { it.toInt() }
        if (n.take(4).any { it > 255 } || n[4] !in 1024..65535 || !Regex("^[0-9a-f]{32}$").matches(key.orEmpty())) return null
        val home = n[0] == 10 || (n[0] == 192 && n[1] == 168) || (n[0] == 172 && n[1] in 16..31)
        return if (home) host!! to key!! else null
    }

    suspend fun everything(c: Context, to: Pair<String, String>): String = withContext(Dispatchers.IO) {
        try {
            val body = Backup.export(c).toByteArray()
            val (host, key) = to
            Socket().use { s ->
                s.connect(InetSocketAddress(host.substringBefore(':'), host.substringAfter(':').toInt()), 5000); s.soTimeout = 120_000
                s.getOutputStream().run { write("POST /tudo?k=$key HTTP/1.1\r\nHost: $host\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray()); write(body); flush() }
                val r = s.getInputStream().readBytes().toString(Charsets.UTF_8)
                if (r.startsWith("HTTP/1.1 200")) "Na TV: " + r.substringAfter("\r\n\r\n") else "A TV recusou. Leia o QR Code de novo."
            }
        } catch (e: java.io.IOException) { "Não achei a TV. Os dois precisam estar no mesmo Wi-Fi, com o Moonlight aberto na TV." }
    }
}
