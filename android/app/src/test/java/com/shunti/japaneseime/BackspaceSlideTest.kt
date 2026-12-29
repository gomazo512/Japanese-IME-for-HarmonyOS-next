package com.shunti.japaneseime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackspaceSlideTest {
    private fun zone(dx: Float, dy: Float) = BackspaceSlide.zone(dx, dy, keyW = 60f, keyH = 50f)

    @Test fun zones() {
        // 中央と少しのずれ
        assertEquals(BackspaceSlide.Zone.CENTER, zone(0f, 0f))
        assertEquals(BackspaceSlide.Zone.CENTER, zone(-20f, -10f))
        // 左隣 (半キー以上) と、もう一段左 (1.5キー以上)
        assertEquals(BackspaceSlide.Zone.LEFT_WORD, zone(-31f, 0f))
        assertEquals(BackspaceSlide.Zone.LEFT_WORD, zone(-60f, 0f))
        assertEquals(BackspaceSlide.Zone.LEFT_ALL, zone(-91f, 0f))
        assertEquals(BackspaceSlide.Zone.LEFT_ALL, zone(-180f, 0f))
        // 上 (半キー以上) と、もう一段上 (1.5キー以上)
        assertEquals(BackspaceSlide.Zone.UP_FORWARD, zone(0f, -26f))
        assertEquals(BackspaceSlide.Zone.UP_FORWARD, zone(0f, -50f))
        assertEquals(BackspaceSlide.Zone.UP_ALL, zone(0f, -76f))
        assertEquals(BackspaceSlide.Zone.UP_ALL, zone(0f, -150f))
        // 斜めは進み具合の大きい方
        assertEquals(BackspaceSlide.Zone.LEFT_WORD, zone(-60f, -30f))
        assertEquals(BackspaceSlide.Zone.UP_FORWARD, zone(-30f, -50f))
        // 右・下へ外れたら対象外
        assertEquals(BackspaceSlide.Zone.NONE, zone(40f, 0f))
        assertEquals(BackspaceSlide.Zone.NONE, zone(0f, 40f))
    }

    @Test fun zonesWhenUpCellsBelow() {
        // 右削除セルを下側へ開いたときは、指も下へ滑らせる (表示と判定を一致させる)
        fun zoneBelow(dx: Float, dy: Float) =
            BackspaceSlide.zone(dx, dy, keyW = 60f, keyH = 50f, upCellsBelow = true)
        assertEquals(BackspaceSlide.Zone.CENTER, zoneBelow(0f, 0f))
        assertEquals(BackspaceSlide.Zone.UP_FORWARD, zoneBelow(0f, 26f))
        assertEquals(BackspaceSlide.Zone.UP_FORWARD, zoneBelow(0f, 50f))
        assertEquals(BackspaceSlide.Zone.UP_ALL, zoneBelow(0f, 76f))
        assertEquals(BackspaceSlide.Zone.UP_ALL, zoneBelow(0f, 150f))
        // 上へ滑らせたら対象外 (反対側)
        assertEquals(BackspaceSlide.Zone.NONE, zoneBelow(0f, -40f))
        // 左は従来どおり。斜め下左は進み具合の大きい方
        assertEquals(BackspaceSlide.Zone.LEFT_WORD, zoneBelow(-60f, 0f))
        assertEquals(BackspaceSlide.Zone.LEFT_ALL, zoneBelow(-91f, 0f))
        assertEquals(BackspaceSlide.Zone.LEFT_WORD, zoneBelow(-60f, 30f))
        assertEquals(BackspaceSlide.Zone.UP_FORWARD, zoneBelow(-30f, 50f))
        assertEquals(BackspaceSlide.Zone.NONE, zoneBelow(40f, 0f))
    }

    @Test fun upCellsBelowOnlyWhenTopRow() {
        // キー高50・4段 (高さ200)。最上段の中心25では上2セルが収まらず下へ開く
        assertTrue(BackspaceSlide.upCellsBelow(centerY = 25f, keyH = 50f, viewHeight = 200f))
        // ガイド余白ぶん下がっていても上2セルが収まらなければ下へ開く
        assertTrue(BackspaceSlide.upCellsBelow(centerY = 55f, keyH = 50f, viewHeight = 230f))
        // 上に2セル収まる段 (中心125以上) は指どおり上へ出す
        assertFalse(BackspaceSlide.upCellsBelow(centerY = 125f, keyH = 50f, viewHeight = 200f))
        assertFalse(BackspaceSlide.upCellsBelow(centerY = 175f, keyH = 50f, viewHeight = 200f))
        // 下にも収まらない場合は反転しない (従来どおり上)
        assertFalse(BackspaceSlide.upCellsBelow(centerY = 25f, keyH = 50f, viewHeight = 100f))
        // 不正な寸法では反転しない
        assertFalse(BackspaceSlide.upCellsBelow(centerY = 25f, keyH = 0f, viewHeight = 200f))
        assertFalse(BackspaceSlide.upCellsBelow(centerY = 25f, keyH = 50f, viewHeight = 0f))
    }

    @Test fun deleteBeforeUnit() {
        fun len(s: String) = BackspaceSlide.deleteBeforeUnitLength(s)
        assertEquals(0, len(""))
        // 英単語 (前の空白も一緒に)
        assertEquals(5, len("hello"))
        assertEquals(6, len("hello world"))
        assertEquals(7, len("hello world "))   // 末尾の空白と前の空白も一緒に
        assertEquals(6, len("abc123"))   // 英数字の並び全体が1単語
        // 日本語は文／節単位
        assertEquals(7, len("今日は晴れです"))
        assertEquals(4, len("今日は晴れです。明日は雨"))
        assertEquals(4, len("今日は晴れです、明日は雨"))   // 読点の次から
        // 文末記号で終わる場合はその文全体
        assertEquals(8, len("今日は晴れです。"))
        assertEquals(6, len("前の文。次の文です。"))
        // 改行・空白の並び
        assertEquals(1, len("abc\n"))
        assertEquals(6, len("abc   "))   // 末尾の空白と単語を一緒に
        assertEquals(3, len("   "))
        // 記号の並び
        assertEquals(3, len("abc###"))
    }
}
