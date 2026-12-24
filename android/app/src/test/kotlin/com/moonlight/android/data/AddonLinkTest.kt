package com.moonlight.android.data

import com.moonlight.android.data.addon.Stremio
import org.junit.Assert.assertEquals
import org.junit.Test

class AddonLinkTest {
    @Test fun `qualquer jeito de colar o link chega no mesmo manifest`() {
        val certo = "https://a.com/x/manifest.json"
        listOf(
            certo, " $certo \n", "$certo/", "$certo?v=2", "https://a.com/x", "https://a.com/x/", "a.com/x/manifest.json",
            "stremio://a.com/x/manifest.json", "https://a.com/x/configure", "https://a.com/x/configure/",
            "https://web.stremio.com/#/addons?addon=https%3A%2F%2Fa.com%2Fx%2Fmanifest.json"
        ).forEach { assertEquals(it, certo, Stremio.manifestUrl(it)) }
        assertEquals("https://a.com/x", Stremio.baseFromManifestUrl(certo))
    }

    @Test fun `varios links de uma vez, do jeito que vierem`() {
        val a = "https://a.com/manifest.json"; val b = "https://b.org/cfg=yts,eztv|sort=q/manifest.json"; val c = "stremio://c.net/manifest.json"
        assertEquals(listOf(a, b, c), Stremio.linksIn("$a\n$b\n$c"))
        assertEquals(listOf(a, b, c), Stremio.linksIn("1. Um: $a, 2) $b; ($c)\n$a"))
        assertEquals(listOf(a, b, c), Stremio.linksIn(a + b + c))
        assertEquals(listOf("d.com/x"), Stremio.linksIn("olha esse aqui d.com/x"))
        assertEquals(emptyList<String>(), Stremio.linksIn("nada aqui, só texto. manifest.json"))
    }

    @Test fun `acha o addon dentro da pagina do site`() {
        val html = """<a href="stremio://x.dev/manifest.json">Install</a><script>{"u":"https:\\/\\/x.dev\\/manifest.json"}</script>
            <a href="https://web.stremio.com/#/addons?addon=https%3A%2F%2Fx.dev%2Fmanifest.json">Web</a>"""
        assertEquals(listOf("https://x.dev/manifest.json"), Stremio.linksInPage(html))
    }

    @Test fun `manifest incompleto da comunidade ainda serve`() {
        val m = Stremio.parseManifest(kotlinx.serialization.json.Json.parseToJsonElement("""{"id":"a","name":"A","resources":["stream"],"types":["movie"]}""") as kotlinx.serialization.json.JsonObject).getOrThrow()
        assertEquals("Vídeos", m.summary)
    }
}
