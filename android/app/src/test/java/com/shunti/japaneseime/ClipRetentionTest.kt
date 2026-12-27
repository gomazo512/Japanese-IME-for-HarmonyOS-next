package com.shunti.japaneseime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipRetentionTest {
    @Test fun snap() {
        assertEquals(720, ClipRetention.snap(720))   // 既定30日 = 現行
        assertEquals(1, ClipRetention.snap(0))
        assertEquals(24, ClipRetention.snap(20))
        assertEquals(168, ClipRetention.snap(200))
        assertEquals(720, ClipRetention.snap(10000))
        assertEquals(listOf(1, 24, 168, 720), ClipRetention.CHOICES_HOURS)
    }

    @Test fun expired() {
        val hour = 3_600_000L
        val now = 100 * hour
        // 1時間保持: ちょうど1時間前は残り、それより古いと消える
        assertFalse(ClipRetention.expired(now - hour, false, now, ClipRetention.retentionMs(1)))
        assertTrue(ClipRetention.expired(now - hour - 1, false, now, ClipRetention.retentionMs(1)))
        // 30日保持では1日前は残る
        assertFalse(ClipRetention.expired(now - 24 * hour, false, now, ClipRetention.retentionMs(720)))
        // 固定は期間を過ぎても消えない
        assertFalse(ClipRetention.expired(0, true, now, ClipRetention.retentionMs(1)))
    }
}
