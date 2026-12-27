package com.moonlight.android.data

import com.moonlight.android.ui.components.Season
import com.moonlight.android.ui.components.carnival
import com.moonlight.android.ui.components.season
import com.moonlight.android.ui.viewmodel.sameSong
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SoundTest {
    private val index = """- [JBL Tune 510BT](./Rtings/on-ear/JBL%20Tune%20510BT) by Rtings on HMS
- [AKG K371](./Filk/over-ear/AKG%20K371) by Filk
- [AKG K371](./oratory1990/over-ear/AKG%20K371) by oratory1990
- [1MORE Aero (ANC Off)](./X/in-ear/1MORE%20Aero%20(ANC%20Off)) by X on Y"""

    @Test fun `acha o fone pelo nome do bluetooth`() {
        val l = Headphones.parseIndex(index)
        assertEquals(3, l.size); assertTrue(l.first { it.name == "AKG K371" }.path.startsWith("oratory1990"))
        assertEquals("X/in-ear/1MORE%20Aero%20(ANC%20Off)", l.first { it.name.startsWith("1MORE") }.path)
        assertEquals("JBL Tune 510BT", Headphones.match(l, "JBL TUNE 510BT")?.name)
        assertNull(Headphones.match(l, "JBL")); assertNull(Headphones.match(l, "Fone do Marcos"))
        assertEquals("AKG K371", Headphones.search(l, "akg k3").single().name)
        assertEquals(listOf(20 to -1.5f, 1000 to 2f), Headphones.parseCurve("GraphicEQ: 20 -1.5; 1000 2.0; 2 1; 3 1; 4 1; 5 1").take(2))
    }

    @Test fun `grave mexe embaixo e agudo mexe em cima`() {
        assertTrue(lowShare(60) > 0.9f && lowShare(3600) < 0.01f); assertTrue(highShare(14000) > 0.9f && highShare(230) < 0.01f)
    }

    @Test fun `datas do enfeite`() {
        assertEquals(2 to 9, carnival(2027)); assertEquals(Season.CARNIVAL, season(2027, 2, 7)); assertEquals(Season.NEW_YEAR, season(2026, 12, 27))
        assertEquals(Season.CHRISTMAS, season(2026, 12, 24)); assertEquals(Season.JUNE, season(2027, 6, 1)); assertNull(season(2027, 3, 15))
    }

    @Test fun `capa so quando e a mesma musica`() {
        assertTrue(sameSong("Billie Jean", "Michael Jackson", "Billie Jean (Remaster)", "michael jackson")); assertTrue(!sameSong("Beat It", "Michael Jackson", "Billie Jean", "Michael Jackson"))
        assertTrue(!sameSong("Hello", "Adele", "Hello", "Lionel Richie"))
    }
}
