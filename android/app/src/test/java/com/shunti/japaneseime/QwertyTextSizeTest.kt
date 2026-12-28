package com.shunti.japaneseime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** QWERTY キーの文字サイズ (Gboard スクリーンショット 2026-12-29 の実測比率) */
class QwertyTextSizeTest {

    // 基準キー: 幅 360dp 画面・高さ 100% の QWERTY (キー矩形 31x47.6dp)
    private val keyW = 31f
    private val keyH = 47.6f

    @Test fun singleCharMatchesGboardGlyphRatios() {
        val size = QwertyTextSize.forLabel("a", keyW, keyH)
        // BIZ UDP ゴシックの字形高さ (em 比): 数字 0.84・x-height 0.61・アセンダ 0.86
        // Gboard 実測の字形高さ/キー高: 数字 0.54・x-height 0.38・アセンダ 0.51
        assertEquals(0.54, 0.84 * size / keyH, 0.03)
        assertEquals(0.38, 0.61 * size / keyH, 0.03)
        assertEquals(0.51, 0.86 * size / keyH, 0.03)
        // 数字段と英字段で同じ大きさ (Gboard も段の高さが違っても字は同じ)
        assertEquals(size, QwertyTextSize.forLabel("1", keyW, keyH), 0.001f)
        assertEquals(size, QwertyTextSize.forLabel("Q", keyW, keyH), 0.001f)
    }

    @Test fun wideScreenKeepsHeightRatio() {
        // メイン画面 (キー矩形 約 65x47.6dp) でも高さ基準で同じ比率になる
        val size = QwertyTextSize.forLabel("a", 65f, keyH)
        assertEquals(0.62 * keyH, size.toDouble(), 0.01)
    }

    @Test fun narrowKeyCapsByWidth() {
        // フローティング等の狭いキーでは最も幅の広い字 (m = 0.94em) がはみ出さない
        val size = QwertyTextSize.forLabel("m", 20f, 39f)
        assertTrue(0.94f * size < 20f)
        assertEquals(0.95f * 20f, size, 0.001f)
    }

    @Test fun multiCharLabelsFitAndMatchRatio() {
        // ?123 (キー幅 1.1 単位 = 34.1dp): 送り幅 2.92em がキー幅に収まる
        val sym = QwertyTextSize.forLabel("?123", 34.1f, keyH)
        assertTrue(2.92f * sym < 34.1f)
        // 日本語 (空白キー 2.6 単位 = 80.6dp): 漢字の字形高さ 0.95em がキー高の 0.44 倍 (Gboard 実測)
        val jp = QwertyTextSize.forLabel("日本語", 80.6f, keyH)
        assertEquals(0.44, 0.95 * jp / keyH, 0.02)
        assertTrue(3.0f * jp < 80.6f)
        // あA (1.3 単位)・確定 (1.4 単位) も送り幅が収まる
        assertTrue(1.74f * QwertyTextSize.forLabel("あA", 40.3f, keyH) < 40.3f)
        assertTrue(2.0f * QwertyTextSize.forLabel("確定", 43.4f, keyH) < 43.4f)
    }
}
