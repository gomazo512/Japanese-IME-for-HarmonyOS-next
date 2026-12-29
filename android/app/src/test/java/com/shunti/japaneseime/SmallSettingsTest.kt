package com.shunti.japaneseime

import org.junit.Assert.assertEquals
import org.junit.Test

class SmallSettingsTest {
    @Test fun flickSnap() {
        assertEquals(20, SmallSettings.snapFlick(20))   // 既定は現行値
        assertEquals(6, SmallSettings.snapFlick(1))
        assertEquals(40, SmallSettings.snapFlick(100))
        assertEquals(18, SmallSettings.snapFlick(17))
        assertEquals(20, SmallSettings.snapFlick(19))   // 同距離は鈍い方
        assertEquals(10, SmallSettings.FLICK_CHOICES.size)
    }

    @Test fun longClamp() {
        assertEquals(450, SmallSettings.clampLong(450))  // 既定は現行 LONG_MS
        assertEquals(200, SmallSettings.clampLong(100))
        assertEquals(1000, SmallSettings.clampLong(5000))
        assertEquals(500, SmallSettings.clampLong(480))  // 50ms刻みへ丸め
    }

    @Test fun candidateClamp() {
        assertEquals(1, SmallSettings.clampCandRows(0))
        assertEquals(3, SmallSettings.clampCandRows(9))
        assertEquals(18, SmallSettings.clampCandText(18))
        assertEquals(12, SmallSettings.clampCandText(1))
        assertEquals(24, SmallSettings.clampCandText(99))
        assertEquals(44, SmallSettings.clampCandRow(44))
        assertEquals(32, SmallSettings.clampCandRow(1))
        assertEquals(56, SmallSettings.clampCandRow(99))
    }

    @Test fun packing() {
        // 1行: 全部同じ行 (横スクロール)
        assertEquals(listOf(listOf(0, 1, 2)), CandidatePacking.pack(listOf(60, 60, 60), 100, 1))
        // 2行: 幅100に60ずつは1つずつ、残りは最終行
        assertEquals(listOf(listOf(0), listOf(1, 2)), CandidatePacking.pack(listOf(60, 60, 60), 100, 2))
        // 3行: ちょうど収まる分は折り返さない
        assertEquals(listOf(listOf(0, 1), listOf(2, 3)), CandidatePacking.pack(listOf(50, 50, 50, 50), 100, 3))
        assertEquals(emptyList<List<Int>>(), CandidatePacking.pack(emptyList(), 100, 2))
        // 1つで幅を超えるチップもその行に入る
        assertEquals(listOf(listOf(0), listOf(1)), CandidatePacking.pack(listOf(200, 10), 100, 3))
    }

    @Test fun latinVariants() {
        assertEquals(listOf("Demo", "DEMO", "ｄｅｍｏ"), LatinVariants.variants("demo"))
        assertEquals(listOf("DEMO", "demo", "Ｄｅｍｏ"), LatinVariants.variants("Demo"))
        assertEquals(listOf("Demo", "demo", "ＤＥＭＯ"), LatinVariants.variants("DEMO"))
        assertEquals(emptyList<String>(), LatinVariants.variants(""))
        assertEquals(emptyList<String>(), LatinVariants.variants("de2"))
        assertEquals(emptyList<String>(), LatinVariants.variants("でも"))
    }

    @Test fun latinTracking() {
        assertEquals("d", LatinVariants.append("", "d"))
        assertEquals("demo", LatinVariants.append("dem", "o"))
        assertEquals("", LatinVariants.append("demo", " "))   // 空白で単語は終わる
        assertEquals("", LatinVariants.append("demo", "2"))
        assertEquals("", LatinVariants.append("a".repeat(32), "b"))
    }

    @Test fun latinField() {
        assertEquals(true, LatinVariants.allowedField(password = false, typeNull = false, mailOrUri = false))
        assertEquals(false, LatinVariants.allowedField(password = true, typeNull = false, mailOrUri = false))
        assertEquals(false, LatinVariants.allowedField(password = false, typeNull = true, mailOrUri = false))
        assertEquals(false, LatinVariants.allowedField(password = false, typeNull = false, mailOrUri = true))
    }

    @Test fun latinChips() {
        // 設定オン・英字入力・カーソル前が追跡中の単語なら表記違いが出る
        assertEquals(listOf("Demo", "DEMO", "ｄｅｍｏ"),
            LatinVariants.chips(true, true, true, true, "demo", "demo"))
        // 既定オフ・かな入力・未確定あり・出せない欄では出ない
        assertEquals(emptyList<String>(), LatinVariants.chips(false, true, true, true, "demo", "demo"))
        assertEquals(emptyList<String>(), LatinVariants.chips(true, false, true, true, "demo", "demo"))
        assertEquals(emptyList<String>(), LatinVariants.chips(true, true, false, true, "demo", "demo"))
        assertEquals(emptyList<String>(), LatinVariants.chips(true, true, true, false, "demo", "demo"))
        // 追跡が1字遅れている (描画が追跡更新前) とカーソル前と合わず出ない。これが不具合の形
        assertEquals(emptyList<String>(), LatinVariants.chips(true, true, true, true, "dem", "demo"))
        assertEquals(emptyList<String>(), LatinVariants.chips(true, true, true, true, "", ""))
        assertEquals(emptyList<String>(), LatinVariants.chips(true, true, true, true, "demo", null))
    }

    @Test fun candidateChipFont() {
        // 全角英数字だけのチップは端末標準フォントで描く (同梱フォントでは半角と字幅が同じで見分けられない)
        assertEquals(true, CandidateChipFont.isFullwidthAlnum("ｄｅｍｏ"))
        assertEquals(true, CandidateChipFont.isFullwidthAlnum("Ｄｅｍｏ"))
        assertEquals(true, CandidateChipFont.isFullwidthAlnum("ＤＥＭＯ"))
        assertEquals(true, CandidateChipFont.isFullwidthAlnum("１２３"))
        assertEquals(true, CandidateChipFont.isFullwidthAlnum("Ａ１"))
        assertEquals(true, CandidateChipFont.isFullwidthAlnum("ａ"))
        // 半角・空 (マイクチップ)・記号やかな混じり・半角カナは対象外
        assertEquals(false, CandidateChipFont.isFullwidthAlnum("demo"))
        assertEquals(false, CandidateChipFont.isFullwidthAlnum(""))
        assertEquals(false, CandidateChipFont.isFullwidthAlnum("ｄｅｍｏ！"))
        assertEquals(false, CandidateChipFont.isFullwidthAlnum("ｄemo"))
        assertEquals(false, CandidateChipFont.isFullwidthAlnum("あＡ"))
        assertEquals(false, CandidateChipFont.isFullwidthAlnum("ｱｲ"))
    }

    @Test fun enterLongPress() {
        assertEquals(EnterLongPress.Action.COMMIT_ALL, EnterLongPress.action(hasComposing = true))
        assertEquals(EnterLongPress.Action.NORMAL_ENTER, EnterLongPress.action(hasComposing = false))
    }

    @Test fun punctKey() {
        // 設定オン: 未確定の有無によらず未確定へ足す (現行維持)
        assertEquals(PunctKey.Action.COMPOSING, PunctKey.action(punctComposing = true, hasComposing = true))
        assertEquals(PunctKey.Action.COMPOSING, PunctKey.action(punctComposing = true, hasComposing = false))
        // 設定オフ: 未確定があれば先に確定してから句読点 (不具合修正)、無ければそのまま入れる
        assertEquals(PunctKey.Action.COMMIT_THEN_INSERT, PunctKey.action(punctComposing = false, hasComposing = true))
        assertEquals(PunctKey.Action.INSERT, PunctKey.action(punctComposing = false, hasComposing = false))
    }
}
