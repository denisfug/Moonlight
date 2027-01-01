package com.moonlight.android.data.online

import android.net.Uri
import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.TransferListener
import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketTimeoutException

/** O servidor recusou este link: insistir no mesmo não adianta. */
class Refused(cause: Throwable?) : IOException("link recusado", cause)

/**
 * Lê um arquivo da internet em pedaços e resolve sozinho queda de conexão e link vencido.
 * Enquanto isso o player segue tocando o que já tem guardado, em vez de parar.
 */
class SteadyReader(
    private val connect: (from: Long, length: Long) -> Part,
    private val renew: () -> Unit,
    private val pause: (Long) -> Unit = { Thread.sleep(it) },
    private val chunk: Long = 1L shl 20
) {
    interface Part {
        /** Tamanho do arquivo inteiro, ou -1. */
        val total: Long
        fun read(into: ByteArray, at: Int, length: Int): Int
        fun close()
    }

    private var pos = 0L
    private var total = -1L
    private var part: Part? = null
    private var inPart = 0L
    private var fails = 0
    private var sinceFail = 0L
    private var any = false

    /** Quantos bytes vêm a partir de [from], ou -1. */
    fun open(from: Long): Long {
        pos = from
        while (part == null) try { next() } catch (e: IOException) { failed(e) }
        return if (total < 0) -1 else (total - from).coerceAtLeast(0)
    }

    private fun next() {
        val p = connect(pos, if (total < 0) chunk else minOf(chunk, total - pos))
        if (total >= 0 && p.total >= 0 && p.total != total) { p.close(); throw Changed() }
        if (total < 0) total = p.total
        part = p; inPart = 0
    }

    fun read(into: ByteArray, at: Int, length: Int): Int {
        if (length == 0) return 0
        while (true) {
            if (total in 0..pos) return -1
            try {
                if (part == null) next()
                val n = part!!.read(into, at, length)
                if (n > 0) {
                    pos += n; inPart += n; sinceFail += n; any = true
                    if (sinceFail > 65_536) fails = 0
                    return n
                }
                close()
                if (total < 0) return -1
                if (inPart == 0L) throw IOException("veio vazio")
            } catch (e: IOException) { failed(e) }
        }
    }

    private fun failed(e: IOException) {
        close()
        // Interrupção é o player desistindo (pulou a música); só o tempo esgotado é falha de rede.
        if (e is Changed || Thread.currentThread().isInterrupted || (e is InterruptedIOException && e !is SocketTimeoutException)) throw e
        // Antes do primeiro byte a pessoa está esperando: falha logo. No meio, há som guardado para insistir.
        if (++fails > if (any) 8 else 2) throw e
        sinceFail = 0
        if (e is Refused) renew()
        try { pause(minOf(4000L, 250L shl fails)) } catch (i: InterruptedException) { Thread.currentThread().interrupt(); throw InterruptedIOException("cancelado") }
    }

    fun close() { runCatching { part?.close() }; part = null }

    /** O link novo é de outro arquivo: emendar daria ruído. */
    class Changed : IOException("o arquivo mudou")
}

/** Endereços do YouTube Music passam pelo [SteadyReader]; o resto vai direto. */
@androidx.annotation.OptIn(UnstableApi::class)
class SteadySource(private val http: DefaultHttpDataSource.Factory) : DataSource {
    class Factory(private val http: DefaultHttpDataSource.Factory) : DataSource.Factory { override fun createDataSource() = SteadySource(http) }

    private var plain: DataSource? = null
    private var steady: SteadyReader? = null
    private var uri: Uri? = null
    private var left = C.LENGTH_UNSET.toLong()

    override fun addTransferListener(transferListener: TransferListener) {}
    override fun getUri(): Uri? = plain?.uri ?: uri
    override fun getResponseHeaders(): Map<String, List<String>> = plain?.responseHeaders ?: emptyMap()

    override fun open(dataSpec: DataSpec): Long {
        uri = dataSpec.uri
        val name = dataSpec.uri.toString()
        if (!OnlineMusic.isOnline(name)) return http.createDataSource().also { plain = it }.open(dataSpec)
        val r = SteadyReader({ from, n -> HttpPart(dataSpec, from, n) }, { Log.i("OnlineMusic", "link recusado no meio, pegando outro"); OnlineMusic.invalidate(name) })
        steady = r
        val n = r.open(dataSpec.position)
        left = if (dataSpec.length != C.LENGTH_UNSET.toLong()) dataSpec.length else n
        return left
    }

    private inner class HttpPart(spec: DataSpec, from: Long, n: Long) : SteadyReader.Part {
        private val ds = http.createDataSource()
        override val total: Long
        init {
            try { ds.open(OnlineMusic.request(spec.uri).setPosition(from).setLength(n).build()) }
            catch (e: HttpDataSource.InvalidResponseCodeException) { runCatching { ds.close() }; throw if (e.responseCode in 400..499) Refused(e) else e }
            catch (e: IOException) { runCatching { ds.close() }; throw e }
            fun head(k: String) = ds.responseHeaders.entries.firstOrNull { it.key.equals(k, true) }?.value?.firstOrNull()
            total = head("Content-Range")?.substringAfterLast('/')?.trim()?.toLongOrNull()
                ?: if (ds.responseCode == 200) head("Content-Length")?.toLongOrNull() ?: -1 else -1
        }
        override fun read(into: ByteArray, at: Int, length: Int) = ds.read(into, at, length)
        override fun close() = ds.close()
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        plain?.let { return it.read(buffer, offset, length) }
        if (left == 0L) return C.RESULT_END_OF_INPUT
        val n = steady!!.read(buffer, offset, if (left > 0) minOf(length.toLong(), left).toInt() else length)
        if (n < 0) return C.RESULT_END_OF_INPUT
        if (left > 0) left -= n
        return n
    }

    override fun close() { plain?.close(); plain = null; steady?.close(); steady = null; uri = null }
}
