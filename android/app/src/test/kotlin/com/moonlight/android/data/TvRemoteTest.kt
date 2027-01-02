package com.moonlight.android.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TvRemoteTest {
    private val k = "0123456789abcdef0123456789abcdef"
    @Test fun `le o pedido do celular`() {
        val a = TvRemote.read("POST /fontes?k=$k HTTP/1.1\r\nHost: 192.168.0.5:8770\r\ncontent-length: 4\r\n\r\noláX".toByteArray().inputStream())!!
        assertEquals(listOf("POST", "/fontes", k, "192.168.0.5:8770", "olá"), listOf(a.method, a.path, a.key, a.host, String(a.body)))
        assertNull(TvRemote.read("POST / HTTP/1.1\r\nContent-Length: 99999999\r\n\r\n".toByteArray().inputStream())); assertNull(TvRemote.read("GET".toByteArray().inputStream()))
    }
    @Test fun `so manda dados para a rede de casa`() {
        assertEquals("192.168.0.5:8770" to k, TvSend.parse("192.168.0.5:8770", k))
        listOf("8.8.8.8:8770", "192.168.0.5", "casa.com:80", "172.32.0.1:8770", "192.168.0.5:80", "999.1.1.1:8770", null).forEach { assertNull(TvSend.parse(it, k)) }
        assertNull(TvSend.parse("192.168.0.5:8770", "curta"))
    }
}
