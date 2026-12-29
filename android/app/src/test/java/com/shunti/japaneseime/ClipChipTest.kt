package com.shunti.japaneseime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipChipTest {
    @Test fun screenshotShowsThumbnailPill() {
        // スクリーンショット (画像・見本あり) は見本+名前だけのピル型。「貼り付け」は付けない
        assertTrue(ClipChip.showsThumbnail(1, hasThumb = true))
        assertFalse(ClipChip.showsIcon(1, hasThumb = true))
        assertEquals("スクリーンショット",
            ClipChip.label(ClipIntake.preview(1, "Screenshot_20261229_075253.jpg", fromScreenshot = true)))
        assertEquals("画像", ClipChip.label(ClipIntake.preview(1, "IMG_0001.jpg")))
        assertEquals("動画", ClipChip.label(ClipIntake.preview(2, "movie.mp4")))
    }

    @Test fun textShowsIconAndHead() {
        // 文はクリップボードのアイコン+冒頭の文。「貼り付け」の字は付けない
        assertFalse(ClipChip.showsThumbnail(0, hasThumb = false))
        assertTrue(ClipChip.showsIcon(0, hasThumb = false))
        assertEquals("コピーした文の冒頭", ClipChip.label("コピーした文の冒頭"))
        // 中身の見えない貼り付けはアイコンだけ (字は空)
        assertEquals("", ClipChip.label(""))
    }

    @Test fun noThumbFallsBackToIcon() {
        // 見本の無い画像・ファイルもアイコン+名前
        assertFalse(ClipChip.showsThumbnail(1, hasThumb = false))
        assertTrue(ClipChip.showsIcon(1, hasThumb = false))
        assertTrue(ClipChip.showsIcon(3, hasThumb = true))
        assertEquals("スクリーンショット", ClipChip.label("スクリーンショット"))
    }

    @Test fun thumbSizeFitsRow() {
        assertEquals(28, ClipChip.thumbDp(44))   // 既定の行高
        assertEquals(18, ClipChip.thumbDp(32))   // 最も低い行でも収まる
        assertEquals(32, ClipChip.thumbDp(56))   // 高い行でも大きくしすぎない
    }
}
