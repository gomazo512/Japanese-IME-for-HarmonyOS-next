package com.shunti.japaneseime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** フリック補助文字のサイズ (2026-12-29 実機報告で 10dp から拡大、被り防止つき) */
class FlickHintTextSizeTest {

    @Test fun baseSizeIsLargerThanBefore() {
        // 従来 10dp より大きく、中央の字 22dp の半分強に収まる
        assertEquals(12f, FlickHintTextSize.px(1f, 1f), 0.001f)
        assertTrue(FlickHintTextSize.BASE_DP > 10f)
        assertTrue(FlickHintTextSize.BASE_DP < 22f * 0.6f)
    }

    @Test fun scalesWithDensityAndKeyFit() {
        assertEquals(12f * 2.625f, FlickHintTextSize.px(2.625f, 1f), 0.001f)
        // 小さいキーでも比例して縮む
        assertEquals(12f * 0.3f, FlickHintTextSize.px(1f, 0.3f), 0.001f)
        // キー矩形の 0.30 倍が上限 (境界からはみ出さない)
        assertEquals(0.30f * 20f, FlickHintTextSize.px(1f, 1f, 20f, 61f), 0.001f)
    }

    /**
     * キー描画矩形 [w]x[h] (dp) で、中央の字 (22dp x fitScale、字形約 0.95em) と
     * 補助文字 (中心から横 0.34・縦 0.32、ターン印は 0.38・0.36) とキー境界が
     * どれも被らないことを、字形を正方形とみなして確かめる。
     */
    private fun assertNoOverlap(w: Float, h: Float) {
        val k = fitScale(w, h, 66f, 61f)
        val hint = FlickHintTextSize.px(1f, k, w, h)
        val centerHalf = 22f * k * 0.95f / 2
        for ((fx, fy) in listOf(0.34f to 0.32f, 0.38f to 0.36f)) {
            // キー境界からはみ出さない
            assertTrue("$w x $h: 横の境界", w * fx + hint / 2 < w / 2)
            assertTrue("$w x $h: 縦の境界", h * fy + hint / 2 < h / 2)
            // 中央の字と被らない
            assertTrue("$w x $h: 中央と横", w * fx - hint / 2 > centerHalf)
            assertTrue("$w x $h: 中央と縦", h * fy - hint / 2 > centerHalf)
        }
        // 補助同士 (左と上など隣り合うもの) が被らない: 左の右端 < 上の左端
        assertTrue("$w x $h: 補助同士", -w * 0.34f + hint / 2 < -hint / 2)
        assertTrue("$w x $h: 補助同士 (縦)", -h * 0.32f + hint / 2 < -hint / 2)
    }

    @Test fun sideAndArrowLabelsAreLargerAndFit() {
        // 従来: 機能キー 13dp・矢印 22dp
        assertEquals(15f, FlickHintTextSize.sidePx(1f, 1f, 66f, 61f), 0.001f)
        assertEquals(26f, FlickHintTextSize.arrowPx(1f, 1f, 66f, 61f), 0.001f)
        for ((w, h) in listOf(66f to 61f, 66f to 26f, 34f to 61f, 15.6f to 61f, 15.6f to 34f, 42f to 52f)) {
            val k = fitScale(w, h, 66f, 61f)
            val side = FlickHintTextSize.sidePx(1f, k, w, h)
            // あA1 (送り幅約 2.2em) がキー幅に収まり、字形高さがキー高を超えない
            assertTrue("$w x $h: あA1 の幅", 2.2f * side < w)
            assertTrue("$w x $h: 機能キーの高さ", 0.95f * side < h)
            val arrow = FlickHintTextSize.arrowPx(1f, k, w, h)
            assertTrue("$w x $h: 矢印の幅", arrow < w)
            assertTrue("$w x $h: 矢印の高さ", arrow < h)
        }
    }

    @Test fun noOverlapAcrossKeySizes() {
        assertNoOverlap(66f, 61f)     // 基準 (カバー縦・高さ 100%)
        assertNoOverlap(66f, 47f)     // 横向き (行高 53dp)
        assertNoOverlap(66f, 34f)     // 高さ 60% (行高約 40dp)
        assertNoOverlap(66f, 26f)     // 横向き+高さ 60% (行高約 32dp)
        assertNoOverlap(34f, 61f)     // 分割・左数字 (中央幅 50%)
        assertNoOverlap(15.6f, 61f)   // 片手幅 30% (カバー縦 360dp)
        assertNoOverlap(15.6f, 34f)   // 片手幅 30% + 高さ 60%
        assertNoOverlap(42f, 52f)     // フローティング幅 30% (メイン画面)
    }
}
