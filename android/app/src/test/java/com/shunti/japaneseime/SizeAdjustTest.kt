package com.shunti.japaneseime

import org.junit.Assert.assertEquals
import org.junit.Test

/** サイズ調整・画面別記憶 (設計 shunti-size-adjust-design-20261227 の4節) */
class SizeAdjustTest {
    @Test fun screenClassBoundary600() {
        assertEquals(SizeAdjust.ScreenClass.COVER, SizeAdjust.screenClass(400))
        assertEquals(SizeAdjust.ScreenClass.COVER, SizeAdjust.screenClass(600))
        assertEquals(SizeAdjust.ScreenClass.MAIN, SizeAdjust.screenClass(601))
        assertEquals(SizeAdjust.ScreenClass.MAIN, SizeAdjust.screenClass(900))
    }

    @Test fun keyAndFallback() {
        assertEquals("heightPercent_cover", SizeAdjust.key("heightPercent", SizeAdjust.ScreenClass.COVER))
        assertEquals("heightPercent_main", SizeAdjust.key("heightPercent", SizeAdjust.ScreenClass.MAIN))
        // 固有値なし → 共通値、固有値あり → 固有値、どちらもなし → 既定値
        assertEquals(110, SizeAdjust.resolve(null, 110, 100))
        assertEquals(90, SizeAdjust.resolve(90, 110, 100))
        assertEquals(100, SizeAdjust.resolve(null, null, 100))
        assertEquals(0.3f, SizeAdjust.resolve(null, 0.3f, 0.12f))
        assertEquals(0.5f, SizeAdjust.resolve(0.5f, 0.3f, 0.12f))
    }

    @Test fun widthHandleKinds() {
        fun h(mode: SplitGeometry.Mode, split: Boolean = false, one: String = "off", floating: Boolean = false) =
            SizeAdjust.widthHandle(mode, split, one, floating)
        // 分割有効時のフリック/QWERTYは中央幅
        assertEquals(SizeAdjust.WidthHandle.CENTRAL, h(SplitGeometry.Mode.FLICK, split = true))
        assertEquals(SizeAdjust.WidthHandle.CENTRAL, h(SplitGeometry.Mode.QWERTY, split = true))
        // 分割画面でも記号・絵文字・GODANは全幅固定で無効
        assertEquals(SizeAdjust.WidthHandle.DISABLED_FULL, h(SplitGeometry.Mode.SYMBOL, split = true))
        assertEquals(SizeAdjust.WidthHandle.DISABLED_FULL, h(SplitGeometry.Mode.GODAN, split = true))
        // 非分割: 通常モードは幅%、QWERTY・記号・絵文字は全幅固定
        assertEquals(SizeAdjust.WidthHandle.WIDTH, h(SplitGeometry.Mode.FLICK))
        assertEquals(SizeAdjust.WidthHandle.WIDTH, h(SplitGeometry.Mode.GODAN))
        assertEquals(SizeAdjust.WidthHandle.DISABLED_FULL, h(SplitGeometry.Mode.QWERTY))
        assertEquals(SizeAdjust.WidthHandle.DISABLED_FULL, h(SplitGeometry.Mode.EMOJI))
        // 片手・フローティング中は幅固定
        assertEquals(SizeAdjust.WidthHandle.DISABLED_FIXED, h(SplitGeometry.Mode.FLICK, split = true, one = "left"))
        assertEquals(SizeAdjust.WidthHandle.DISABLED_FIXED, h(SplitGeometry.Mode.FLICK, floating = true))
    }

    @Test fun dragValueClamps() {
        // 高さ: 上ドラッグ (負の差分を反転して渡す前提) で増え、80〜130で丸まる
        assertEquals(110, SizeAdjust.dragValue(100, 20f, 2f, 80, 130))
        assertEquals(130, SizeAdjust.dragValue(100, 200f, 2f, 80, 130))
        assertEquals(80, SizeAdjust.dragValue(100, -200f, 2f, 80, 130))
        assertEquals(100, SizeAdjust.dragValue(100, 0f, 2f, 80, 130))
        // ギャップ10〜35・幅60〜100
        assertEquals(35, SizeAdjust.dragValue(20, 100f, 4f, 10, 35))
        assertEquals(60, SizeAdjust.dragValue(100, -400f, 4f, 60, 100))
    }
}
