package com.moonlight.android.data

import com.moonlight.android.data.online.Refused
import com.moonlight.android.data.online.SteadyReader
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException

class SteadyReaderTest {
    private val file = ByteArray(300_000) { (it * 31 + it / 251).toByte() }
    private var calls = 0
    private var renewed = 0

    /** Cada conexão morre depois de [dies] bytes; [gate] pode recusar antes. */
    private fun part(from: Long, n: Long, dies: Int = Int.MAX_VALUE, size: Long = file.size.toLong()) = object : SteadyReader.Part {
        var at = from.toInt(); val end = minOf(file.size.toLong(), from + n).toInt(); var given = 0
        override val total = size
        override fun read(into: ByteArray, at: Int, length: Int): Int {
            if (this.at >= end) return -1
            if (given >= dies) throw IOException("caiu")
            val k = minOf(length, end - this.at, 7_001); file.copyInto(into, at, this.at, this.at + k); this.at += k; given += k; return k
        }
        override fun close() {}
    }
    private fun all(r: SteadyReader, from: Long): ByteArray {
        val out = java.io.ByteArrayOutputStream(); val b = ByteArray(9_000)
        assertEquals(file.size - from, r.open(from)); while (true) { val n = r.read(b, 0, b.size); if (n < 0) break; out.write(b, 0, n) }; return out.toByteArray()
    }

    @Test fun `quedas no meio nao perdem nem repetem nada`() {
        val r = SteadyReader({ f, n -> calls++; part(f, n, 70_000) }, { renewed++ }, {}, 100_000)
        assertArrayEquals(file.copyOfRange(5_000, file.size), all(r, 5_000)); assertEquals(0, renewed)
    }
    @Test fun `link recusado no meio pega outro e continua`() {
        val r = SteadyReader({ f, n -> if (f >= 100_000 && renewed == 0) throw Refused(null); part(f, n) }, { renewed++ }, {}, 100_000)
        assertArrayEquals(file, all(r, 0)); assertEquals(1, renewed)
    }
    @Test fun `no comeco desiste logo e no meio insiste mais`() {
        val r = SteadyReader({ _, _ -> calls++; throw IOException("sem rede") }, {}, {})
        try { r.open(0); fail() } catch (e: IOException) { assertEquals(3, calls) }
        calls = 0; val b = ByteArray(1000)
        val m = SteadyReader({ f, n -> if (f > 0) { calls++; throw IOException("sem rede") }; part(f, n) }, {}, {}, 1000)
        m.open(0); assertEquals(1000, m.read(b, 0, 1000)); try { m.read(b, 0, 1000); fail() } catch (e: IOException) { assertEquals(9, calls) }
    }
    @Test fun `outro arquivo nao e emendado`() {
        val r = SteadyReader({ f, n -> part(f, n, size = if (f > 0) 299_999 else 300_000) }, {}, {}, 100_000)
        r.open(0); val b = ByteArray(50_000); try { while (r.read(b, 0, b.size) > 0) Unit; fail() } catch (e: IOException) { assertTrue(e is SteadyReader.Changed) }
    }
}
