package com.moonlight.android.data

import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Testes reproduzíveis para o fluxo de playlists do YouTube (YouTube Data API v3),
 * criados na auditoria da integração Google/YouTube Music (dez/2026).
 *
 * Objetivo explícito do pedido do usuário: validar o fluxo sem depender de um
 * build visual, usando mocks para respostas de API e erros de autenticação —
 * nunca uma conta Google real. Nenhum access token real é usado aqui (o
 * `accessToken` é um valor fixo "fake-token" só para compor o header).
 */
class YouTubePlaylistsApiTest {
    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun api(): YouTubePlaylistsApi =
        YouTubePlaylistsApi(accessToken = "fake-token", baseUrl = server.url("/").toString().trimEnd('/'))

    @Test
    fun `myPlaylists parses a successful response`() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {
                  "items": [
                    {
                      "id": "PL123",
                      "snippet": {
                        "title": "Minhas favoritas",
                        "thumbnails": { "high": { "url": "https://example.com/high.jpg" } }
                      },
                      "contentDetails": { "itemCount": 7 }
                    }
                  ]
                }
                """.trimIndent()
            )
        )

        val result = api().myPlaylists()

        assertTrue(result.isSuccess)
        val list = result.getOrThrow()
        assertEquals(1, list.size)
        assertEquals("PL123", list[0].id)
        assertEquals("Minhas favoritas", list[0].title)
        assertEquals(7, list[0].itemCount)
        assertEquals("https://example.com/high.jpg", list[0].thumbnailUrl)
    }

    @Test
    fun `myPlaylists returns an empty list when there are no items`() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"items": []}"""))

        val result = api().myPlaylists()

        assertTrue(result.isSuccess)
        assertTrue(result.getOrThrow().isEmpty())
    }

    @Test
    fun `myPlaylists surfaces Google's structured error message, not just the HTTP code`() = runTest {
        // Corpo real de erro do Google quando o escopo/API não está corretamente
        // habilitado — é exatamente isto que o código antigo descartava, devolvendo
        // só "HTTP 403" sem explicar o motivo ao usuário.
        server.enqueue(
            MockResponse().setResponseCode(403).setBody(
                """
                {
                  "error": {
                    "code": 403,
                    "message": "The request is missing a valid API key.",
                    "errors": [ { "reason": "forbidden" } ]
                  }
                }
                """.trimIndent()
            )
        )

        val result = api().myPlaylists()

        assertTrue(result.isFailure)
        val message = result.exceptionOrNull()?.message.orEmpty()
        assertTrue("mensagem deveria citar o motivo do Google: $message",
            message.contains("missing a valid API key"))
        assertTrue("mensagem deveria citar o reason: $message", message.contains("forbidden"))
    }

    @Test
    fun `myPlaylists falls back to the HTTP code when the error body is not JSON`() = runTest {
        server.enqueue(MockResponse().setResponseCode(500).setBody("Internal Server Error"))

        val result = api().myPlaylists()

        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()?.message.orEmpty().contains("500"))
    }

    @Test
    fun `items parses playlist tracks and skips entries without a videoId`() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {
                  "items": [
                    {
                      "snippet": {
                        "title": "Faixa 1",
                        "resourceId": { "videoId": "abc123" },
                        "thumbnails": { "default": { "url": "https://example.com/d.jpg" } }
                      }
                    },
                    { "snippet": { "title": "Sem videoId" } }
                  ]
                }
                """.trimIndent()
            )
        )

        val result = api().items("PL123")

        assertTrue(result.isSuccess)
        val list = result.getOrThrow()
        assertEquals(1, list.size)
        assertEquals("abc123", list[0].videoId)
        assertEquals("youtube:abc123", list[0].metadataRef)
    }

    @Test
    fun `adiciona e tira a musica certa`() = runTest {
        repeat(1) { server.enqueue(MockResponse().setBody("{}")) }
        api().add("PL1", "abc"); val a = server.takeRequest()
        assertEquals("POST", a.method); assertEquals("/youtube/v3/playlistItems?part=snippet", a.path)
        assertEquals("{\"snippet\":{\"playlistId\":\"PL1\",\"resourceId\":{\"kind\":\"youtube#video\",\"videoId\":\"abc\"}}}", a.body.readUtf8())
        server.enqueue(MockResponse().setBody("""{"items":[{"id":"UE=1"},{"id":"UE2"}]}""")); repeat(2) { server.enqueue(MockResponse().setResponseCode(204)) }
        api().remove("PL1", "abc"); assertTrue(server.takeRequest().path!!.contains("playlistId=PL1&videoId=abc"))
        val d = server.takeRequest(); assertEquals("DELETE", d.method); assertEquals("/youtube/v3/playlistItems?id=UE%3D1", d.path); assertEquals("/youtube/v3/playlistItems?id=UE2", server.takeRequest().path)
        server.enqueue(MockResponse().setBody("""{"items":[]}""")); api().remove("PL1", "zzz"); assertEquals("GET", server.takeRequest().method)
    }

    @Test
    fun `cria playlist privada e avisa o limite do dia`() = runTest {
        server.enqueue(MockResponse().setBody("""{"id":"PLnova"}""")); assertEquals("PLnova", api().create("Minha \"lista\"", "")); assertTrue(server.takeRequest().body.readUtf8().contains("private"))
        server.enqueue(MockResponse().setResponseCode(403).setBody("""{"error":{"message":"x","errors":[{"reason":"quotaExceeded"}]}}"""))
        try { api().add("a", "b"); org.junit.Assert.fail() } catch (e: YouTubeApiException) { assertTrue(e.message!!.contains("quota")) }
    }

    @Test
    fun `artista aparece mesmo quando o canal nao e dele`() {
        assertEquals("Recomeçar" to "Tim Bernardes", named("Recomeçar", "Tim Bernardes - Topic")); assertEquals("Yellow" to "Coldplay", named("Coldplay - Yellow (Official Video)", "Gravadora")); assertEquals("Yellow" to "Coldplay", named("Yellow", "ColdplayVEVO")); assertEquals("Fix You - Ao Vivo" to "Coldplay", named("Fix You - Ao Vivo", "Coldplay"))
        fun i(t: String, a: String, s: Boolean = true) = PlaylistItemEntity(id = 1, playlistId = 1, title = t, artist = a, uri = "youtube:x", synced = s)
        val r = listOf(PlaylistSync.Track("youtube:x", "Yellow", "Coldplay", null))
        assertEquals("Coldplay", PlaylistSync.named(listOf(i("Yellow", "")), r).single().artist); assertEquals("Yellow", PlaylistSync.named(listOf(i("Coldplay - Yellow", "Gravadora")), r).single().title)
        assertTrue(PlaylistSync.named(listOf(i("Yellow", "Coldplay")), r).isEmpty())
    }
}
