package com.shunti.japaneseime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenshotCandidateTest {
    @Test fun permissionsBySdk() {
        // Android 14 以降は全許可と部分許可 (選んだ写真だけ) を並べて求める
        assertEquals(
            listOf(ScreenshotCandidate.PERM_IMAGES, ScreenshotCandidate.PERM_SELECTED),
            ScreenshotCandidate.permissionsToRequest(34),
        )
        assertEquals(listOf(ScreenshotCandidate.PERM_IMAGES), ScreenshotCandidate.permissionsToRequest(33))
        assertEquals(listOf(ScreenshotCandidate.PERM_EXTERNAL), ScreenshotCandidate.permissionsToRequest(32))

        assertTrue(ScreenshotCandidate.hasPermission(34) { it == ScreenshotCandidate.PERM_IMAGES })
        assertTrue(ScreenshotCandidate.hasPermission(34) { it == ScreenshotCandidate.PERM_SELECTED })   // 部分許可でも可
        assertFalse(ScreenshotCandidate.hasPermission(34) { false })
        assertFalse(ScreenshotCandidate.hasPermission(33) { it == ScreenshotCandidate.PERM_SELECTED })
        assertTrue(ScreenshotCandidate.hasPermission(32) { it == ScreenshotCandidate.PERM_EXTERNAL })
    }

    @Test fun screenshotPathOnly() {
        assertTrue(ScreenshotCandidate.isScreenshotPath("Pictures/Screenshots/", "Screenshot_20261228_160000.jpg"))
        assertTrue(ScreenshotCandidate.isScreenshotPath("DCIM/Screenshots", "abc.png"))
        assertTrue(ScreenshotCandidate.isScreenshotPath(null, "Screenshot_20261228.png"))
        assertTrue(ScreenshotCandidate.isScreenshotPath(null, "スクリーンショット.png"))
        // 写真全体は候補にしない
        assertFalse(ScreenshotCandidate.isScreenshotPath("DCIM/Camera/", "IMG_0001.jpg"))
        assertFalse(ScreenshotCandidate.isScreenshotPath("Pictures/", "my-screenshot-notes.png"))
        assertFalse(ScreenshotCandidate.isScreenshotPath(null, null))
    }

    @Test fun recentWindow() {
        val now = 1_800_000_000_000L
        assertTrue(ScreenshotCandidate.isRecent(now, now))
        assertTrue(ScreenshotCandidate.isRecent(now - ScreenshotCandidate.RECENT_MS, now))
        assertFalse(ScreenshotCandidate.isRecent(now - ScreenshotCandidate.RECENT_MS - 1, now))
        assertFalse(ScreenshotCandidate.isRecent(0, now))
        assertTrue(ScreenshotCandidate.isRecent(now + 30_000, now))   // 小さな時計ずれ
        assertFalse(ScreenshotCandidate.isRecent(now + 10 * 60_000, now))
    }

    @Test fun shouldShowGates() {
        val now = 1_800_000_000_000L
        val taken = now - 60_000
        val key = ScreenshotCandidate.key(42, taken, 12345)
        assertTrue(ScreenshotCandidate.shouldShow(true, true, taken, now, key, "", 0))
        assertFalse(ScreenshotCandidate.shouldShow(false, true, taken, now, key, "", 0))   // 既定オフ
        assertFalse(ScreenshotCandidate.shouldShow(true, false, taken, now, key, "", 0))   // 権限なし
        assertFalse(ScreenshotCandidate.shouldShow(true, true, taken, now, key, key, 0))   // 同じ撮影は一度だけ
        // 撮影より後のコピーがあればそちらを優先
        assertFalse(ScreenshotCandidate.shouldShow(true, true, taken, now, key, "", taken + 1))
        assertTrue(ScreenshotCandidate.shouldShow(true, true, taken, now, key, "", taken - 1))
        // 古い撮影は出さない
        assertFalse(ScreenshotCandidate.shouldShow(true, true, now - ScreenshotCandidate.RECENT_MS - 1, now, key, "", 0))
    }
}
