package com.moonlight.android.service

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaDataSource
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import com.moonlight.android.data.online.OnlineMusic
import java.nio.ByteOrder
import kotlin.math.sqrt

/** Decodifica um trecho curto da faixa, sem tocar, só para medir o volume. Bloqueia: usar fora da main thread. */
@androidx.annotation.OptIn(UnstableApi::class)
class LoudnessReader(private val context: Context, private val source: DataSource.Factory) {

    fun read(uri: String, fromMs: Long, lengthMs: Long): Loudness? = try {
        decode(uri, fromMs.coerceAtLeast(0), lengthMs)
    } catch (e: Exception) {
        Log.i("Crossfade", "sem medição: ${e.javaClass.simpleName} ${e.message}")
        null
    }

    private fun decode(uri: String, fromMs: Long, lengthMs: Long): Loudness? {
        val deadline = SystemClock.elapsedRealtime() + 20_000
        val ex = MediaExtractor()
        var online: StreamSource? = null
        var codec: MediaCodec? = null
        try {
            if (OnlineMusic.isOnline(uri) || uri.startsWith("http")) {
                online = StreamSource(source, Uri.parse(uri))
                ex.setDataSource(online)
            } else ex.setDataSource(context, Uri.parse(uri), null)
            val track = (0 until ex.trackCount).firstOrNull {
                ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME).orEmpty().startsWith("audio/")
            } ?: return null
            ex.selectTrack(track)
            val format = ex.getTrackFormat(track)
            if (fromMs > 0) ex.seekTo(fromMs * 1000, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            val c = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!).also { codec = it }
            c.configure(format, null, null, 0)
            c.start()

            val bins = (lengthMs / STEP).toInt()
            val sum = DoubleArray(bins)
            val count = LongArray(bins)
            val info = MediaCodec.BufferInfo()
            var float = false
            var fed = false
            while (SystemClock.elapsedRealtime() < deadline) {
                if (!fed) {
                    val i = c.dequeueInputBuffer(5_000)
                    if (i >= 0) {
                        val n = ex.readSampleData(c.getInputBuffer(i)!!, 0)
                        if (n < 0 || ex.sampleTime > (fromMs + lengthMs) * 1000) {
                            c.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); fed = true
                        } else {
                            c.queueInputBuffer(i, 0, n, ex.sampleTime, 0); ex.advance()
                        }
                    }
                }
                val o = c.dequeueOutputBuffer(info, 5_000)
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val f = c.outputFormat
                    float = f.containsKey(MediaFormat.KEY_PCM_ENCODING) && f.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                } else if (o >= 0) {
                    val bin = ((info.presentationTimeUs / 1000 - fromMs) / STEP).toInt()
                    if (bin in 0 until bins && info.size > 0) {
                        val b = c.getOutputBuffer(o)!!.order(ByteOrder.nativeOrder())
                        b.position(info.offset); b.limit(info.offset + info.size)
                        if (float) { val s = b.asFloatBuffer(); while (s.hasRemaining()) { val v = s.get(); sum[bin] += (v * v).toDouble(); count[bin]++ } }
                        else { val s = b.asShortBuffer(); while (s.hasRemaining()) { val v = s.get() / 32768f; sum[bin] += (v * v).toDouble(); count[bin]++ } }
                    }
                    c.releaseOutputBuffer(o, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                }
            }
            val used = count.indexOfLast { it > 0 } + 1
            if (used == 0) return null
            // Pacotes maiores que um passo deixam buracos: repete o valor anterior.
            val out = FloatArray(used)
            var prev = 0f
            for (i in 0 until used) { if (count[i] > 0) prev = sqrt(sum[i] / count[i]).toFloat(); out[i] = prev }
            return Loudness(fromMs, STEP, out)
        } finally {
            runCatching { codec?.stop() }; runCatching { codec?.release() }
            ex.release()
            online?.close()
        }
    }

    /** Lê pela mesma rota do player, então vale também para YouTube Music. */
    private class StreamSource(factory: DataSource.Factory, private val uri: Uri) : MediaDataSource() {
        private val ds = factory.createDataSource()
        private var pos = -1L
        private var size = -1L

        private fun open(at: Long) {
            if (pos >= 0) runCatching { ds.close() }
            val len = ds.open(DataSpec.Builder().setUri(uri).setPosition(at).build())
            if (len != C.LENGTH_UNSET.toLong()) size = at + len
            pos = at
        }

        override fun getSize(): Long { if (pos < 0) open(0); return size }

        override fun readAt(position: Long, buffer: ByteArray, offset: Int, count: Int): Int {
            if (count == 0) return 0
            if (size in 0..position) return -1
            if (position != pos) open(position)
            var got = 0
            while (got < count) {
                val n = ds.read(buffer, offset + got, count - got)
                if (n < 0) break
                got += n
            }
            pos += got
            return if (got == 0) -1 else got
        }

        override fun close() { runCatching { ds.close() } }
    }

    private companion object { const val STEP = 100L }
}
