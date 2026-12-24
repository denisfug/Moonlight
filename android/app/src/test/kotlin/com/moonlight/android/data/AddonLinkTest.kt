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
}
