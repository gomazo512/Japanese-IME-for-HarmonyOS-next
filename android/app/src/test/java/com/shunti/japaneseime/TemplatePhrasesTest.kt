package com.shunti.japaneseime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TemplatePhrasesTest {
    private fun e(name: String, body: String) = TemplatePhrases.Entry(name, body)

    @Test fun initialAllUnset() {
        val slots = TemplatePhrases.normalize(emptyList())
        assertEquals(10, slots.size)
        assertTrue(slots.all { !it.isSet && it.name.isEmpty() && it.body.isEmpty() })
        assertEquals(emptyList<TemplatePhrases.Entry>(), TemplatePhrases.pasteList(slots))
    }

    @Test fun normalizePadsAndCaps() {
        val many = (1..12).map { e("名前$it", "本文$it") }
        assertEquals(10, TemplatePhrases.normalize(many).size)
        assertEquals("名前10", TemplatePhrases.normalize(many).last().name)
        val few = TemplatePhrases.normalize(listOf(e("挨拶", "おはようございます")))
        assertEquals(10, few.size)
        assertEquals("挨拶", few[0].name)
        assertTrue(few.drop(1).all { !it.isSet })
    }

    @Test fun pasteListExcludesUnset() {
        val slots = listOf(e("挨拶", "おはよう"), TemplatePhrases.EMPTY, e("", "本文だけ"), e("名前だけ", ""), e("住所", "横浜市"))
        // 名前と本文の両方があるものだけ、枠の順で
        assertEquals(listOf("挨拶", "住所"), TemplatePhrases.pasteList(slots).map { it.name })
    }

    @Test fun deleteReturnsToUnsetSlot() {
        val slots = TemplatePhrases.normalize(listOf(e("挨拶", "おはよう"), e("住所", "横浜市")))
        val cleared = TemplatePhrases.cleared(slots, 0)
        assertEquals(10, cleared.size)   // 枠は残る
        assertEquals(TemplatePhrases.EMPTY, cleared[0])
        assertEquals("住所", cleared[1].name)
        assertEquals(listOf("住所"), TemplatePhrases.pasteList(cleared).map { it.name })
        // 範囲外はそのまま
        assertEquals(slots, TemplatePhrases.cleared(slots, 10))
    }

    @Test fun moveSwapsWithNeighbor() {
        val slots = TemplatePhrases.normalize(listOf(e("挨拶", "おはよう"), e("住所", "横浜市"), e("署名", "高橋")))
        // 下へ: 隣と入れ替わり、貼り付け一覧の順も変わる
        val down = TemplatePhrases.moved(slots, 0, +1)
        assertEquals(listOf("住所", "挨拶", "署名"), TemplatePhrases.pasteList(down).map { it.name })
        // 上へ戻すと元どおり
        assertEquals(slots, TemplatePhrases.moved(down, 1, -1))
        // 未設定の枠とも入れ替えられる (設定済みが未設定の向こうへ)
        val past = TemplatePhrases.moved(slots, 2, +1)
        assertEquals(TemplatePhrases.EMPTY, past[2])
        assertEquals("署名", past[3].name)
        assertEquals(listOf("挨拶", "住所", "署名"), TemplatePhrases.pasteList(past).map { it.name })
        // 端では動かない。範囲外もそのまま
        assertEquals(slots, TemplatePhrases.moved(slots, 0, -1))
        assertEquals(slots, TemplatePhrases.moved(slots, 9, +1))
        assertEquals(slots, TemplatePhrases.moved(slots, 10, -1))
        assertEquals(slots, TemplatePhrases.moved(slots, -1, +1))
    }

    @Test fun reorderByLongPressSlide() {
        val slots = TemplatePhrases.normalize(listOf(e("挨拶", "おはよう"), e("住所", "横浜市"), e("署名", "高橋")))
        // 先頭を3番目へ: 間の枠がずれて貼り付け一覧の順も変わる
        val down = TemplatePhrases.reordered(slots, 0, 2)
        assertEquals(listOf("住所", "署名", "挨拶"), TemplatePhrases.pasteList(down).map { it.name })
        // 末尾側から先頭へ戻すと元どおり
        assertEquals(slots, TemplatePhrases.reordered(down, 2, 0))
        // 未設定の枠の向こうへも移せる
        val past = TemplatePhrases.reordered(slots, 0, 4)
        assertEquals("挨拶", past[4].name)
        assertEquals(listOf("住所", "署名", "挨拶"), TemplatePhrases.pasteList(past).map { it.name })
        // 同じ位置・範囲外はそのまま
        assertEquals(slots, TemplatePhrases.reordered(slots, 1, 1))
        assertEquals(slots, TemplatePhrases.reordered(slots, 0, 10))
        assertEquals(slots, TemplatePhrases.reordered(slots, -1, 0))
    }

    @Test fun validate() {
        assertNull(TemplatePhrases.validate("挨拶", "おはようございます"))
        assertEquals("名前を入れてください", TemplatePhrases.validate("  ", "本文"))
        assertEquals("本文を入れてください", TemplatePhrases.validate("名前", " \n "))
        assertEquals("名前は20文字までです", TemplatePhrases.validate("あ".repeat(21), "本文"))
        assertNull(TemplatePhrases.validate("あ".repeat(20), "本文"))
        assertEquals("本文は1000文字までです", TemplatePhrases.validate("名前", "あ".repeat(1001)))
        assertNull(TemplatePhrases.validate("名前", "あ".repeat(1000)))
    }

    @Test fun cleanedKeepsBodyAsIs() {
        val c = TemplatePhrases.cleaned("  挨拶  ", " おはよう\nございます ")
        assertEquals("挨拶", c.name)
        assertEquals(" おはよう\nございます ", c.body)
    }

    @Test fun canOpenOnlyWithoutUnconfirmed() {
        assertTrue(TemplatePhrases.canOpen(hasUnconfirmed = false))
        assertFalse(TemplatePhrases.canOpen(hasUnconfirmed = true))
    }
}
