package com.shunti.japaneseime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipIntakeTest {
    @Test fun mediaMimeFindsImageBehindText() {
        // スクリーンショットのコピー等で先頭が文の種類でも画像として取り込む
        assertEquals("image/png", ClipIntake.mediaMime(listOf("text/plain", "image/png"), null))
        assertEquals("image/jpeg", ClipIntake.mediaMime(listOf("text/uri-list"), "image/jpeg"))
        assertEquals("image/png", ClipIntake.mediaMime(emptyList(), "image/png"))
        assertEquals("image/*", ClipIntake.mediaMime(listOf("image/*"), null))
    }

    @Test fun mediaMimeTextOnlyIsNull() {
        assertNull(ClipIntake.mediaMime(listOf("text/plain"), null))
        assertNull(ClipIntake.mediaMime(listOf("text/uri-list"), "text/plain"))
        assertNull(ClipIntake.mediaMime(emptyList(), null))
    }

    @Test fun screenshotPreview() {
        assertTrue(ClipIntake.isScreenshot("Screenshot_20261227_231000.jpg"))
        assertTrue(ClipIntake.isScreenshot("Pictures/Screenshots/abc.png"))
        assertTrue(ClipIntake.isScreenshot("スクリーンショット"))
        assertFalse(ClipIntake.isScreenshot("IMG_0001.jpg"))
        // 表示は由来で決まる: コピーした画像は名前が Screenshot_* でも「画像」、
        // 撮影直後の自動候補だけ「スクリーンショット」(名前によらない)
        assertEquals("画像", ClipIntake.preview(1, "Screenshot_20261227_231000.jpg"))
        assertEquals("画像", ClipIntake.preview(1, "Screenshot_20261227_231000.jpg", fromScreenshot = false))
        assertEquals("スクリーンショット", ClipIntake.preview(1, "IMG_0001.jpg", fromScreenshot = true))
        assertEquals("画像", ClipIntake.preview(1, "IMG_0001.jpg"))
        assertEquals("動画", ClipIntake.preview(2, "Screenshot.mp4"))
        assertEquals("動画", ClipIntake.preview(2, "Screenshot.mp4", fromScreenshot = true))
    }
}
