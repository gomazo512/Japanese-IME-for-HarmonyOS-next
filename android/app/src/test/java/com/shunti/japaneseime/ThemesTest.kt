package com.shunti.japaneseime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

class ThemesTest {
    /** WCAG の相対輝度によるコントラスト比 */
    private fun contrast(a: Int, b: Int): Double {
        fun lum(c: Int): Double {
            fun ch(v: Int): Double {
                val s = v / 255.0
                return if (s <= 0.03928) s / 12.92 else ((s + 0.055) / 1.055).pow(2.4)
            }
            return 0.2126 * ch((c shr 16) and 0xFF) + 0.7152 * ch((c shr 8) and 0xFF) + 0.0722 * ch(c and 0xFF)
        }
        val (hi, lo) = max(lum(a), lum(b)) to min(lum(a), lum(b))
        return (hi + 0.05) / (lo + 0.05)
    }

    @Test fun presetsHaveAllKeys() {
        assertEquals(8, Themes.COUNT)
        for (i in 3 until Themes.COUNT) {
            val colors = Themes.DEFS[i].colors!!
            assertEquals("theme $i keys", Themes.KEYS.toSet(), colors.keys)
            assertTrue("theme $i dark flag", Themes.presetDark(i) != null)
        }
        // 従来値 0〜2 はプリセット扱いしない (保存済み設定がそのまま効く)
        for (i in 0..2) assertEquals(null, Themes.presetDark(i))
        assertEquals(0, Themes.clamp(-1))
        assertEquals(Themes.COUNT - 1, Themes.clamp(99))
    }

    @Test fun presetContrast() {
        for (i in 3 until Themes.COUNT) {
            val c = Themes.DEFS[i].colors!!
            val name = Themes.label(i)
            // 本文・副次文字・強調キー上の文字・強調色の小さい字は 4.5:1 以上
            for (bg in listOf("panelBg", "keyBg", "specialBg", "candidateBg", "funcBg", "accentSoft", "cardBg", "previewBg")) {
                assertTrue("$name textPrimary/$bg ${contrast(c.getValue("textPrimary"), c.getValue(bg))}",
                    contrast(c.getValue("textPrimary"), c.getValue(bg)) >= 4.5)
                assertTrue("$name textSecondary/$bg ${contrast(c.getValue("textSecondary"), c.getValue(bg))}",
                    contrast(c.getValue("textSecondary"), c.getValue(bg)) >= 4.5)
            }
            assertTrue("$name onAccent/accent", contrast(c.getValue("onAccent"), c.getValue("accent")) >= 4.5)
            for (bg in listOf("specialBg", "accentSoft", "funcBg", "cardBg")) {
                assertTrue("$name accentStrong/$bg ${contrast(c.getValue("accentStrong"), c.getValue(bg))}",
                    contrast(c.getValue("accentStrong"), c.getValue(bg)) >= 4.5)
            }
        }
    }

    @Test fun framelessKeepsEmphasis() {
        val c = Themes.DEFS[3].colors!!
        val f = Themes.frameless(c)
        val panel = c.getValue("panelBg")
        assertEquals(panel, f.getValue("keyBg"))
        assertEquals(panel, f.getValue("specialBg"))
        assertEquals(panel, f.getValue("cardBg"))
        assertEquals(0, f.getValue("shadowColor"))
        // 押下表示と強調キーは残す
        assertEquals(c.getValue("accentSoft"), f.getValue("accentSoft"))
        assertEquals(c.getValue("funcBg"), f.getValue("funcBg"))
        assertEquals(c.getValue("accent"), f.getValue("accent"))
        assertEquals(c.getValue("candidateBg"), f.getValue("candidateBg"))
        assertEquals(c.keys, f.keys)
    }
}
