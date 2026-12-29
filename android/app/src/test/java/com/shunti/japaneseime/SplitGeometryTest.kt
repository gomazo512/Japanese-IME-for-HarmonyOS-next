package com.shunti.japaneseime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 分割キーボードの幾何・実効幅 (設計 shunti-split-design-20261227 の9節) */
class SplitGeometryTest {
    private fun eff(
        mode: SplitGeometry.Mode, screenWidthDp: Int = 800, splitKeyboard: Boolean = true,
        oneHanded: String = "off", floating: Boolean = false,
        oneHandExclude: Boolean = false, tabletExclude: Boolean = false,
    ) = SplitGeometry.effectiveWidth(mode, splitKeyboard, screenWidthDp, oneHanded, floating,
        oneHandExcludeQwertyNumSymbol = oneHandExclude,
        tabletExcludeQwertyNumSymbol = tabletExclude)

    @Test fun splitBoundary600() {
        assertFalse(SplitGeometry.splitEligible(true, 600, "off", false))
        assertTrue(SplitGeometry.splitEligible(true, 601, "off", false))
        assertFalse(SplitGeometry.splitEligible(false, 800, "off", false))
        assertFalse(SplitGeometry.splitEligible(true, 800, "left", false))
        assertFalse(SplitGeometry.splitEligible(true, 800, "off", true))
        // 既定 (除外2つともオフ) ではQWERTY・?123も片手に寄るため片手中は分割不可。
        // 片手除外オンなら片手中でも分割可、タブレット除外オンなら片手オフでも分割不可 (和之さん指示 2026-12-29)
        assertFalse(SplitGeometry.splitEligibleForMode(SplitGeometry.Mode.QWERTY, true, 800, "left", false))
        assertFalse(SplitGeometry.splitEligibleForMode(SplitGeometry.Mode.NUMSYMBOL, true, 800, "left", false))
        assertTrue(SplitGeometry.splitEligibleForMode(SplitGeometry.Mode.QWERTY, true, 800, "left", false,
            oneHandExcludeQwertyNumSymbol = true))
        assertTrue(SplitGeometry.splitEligibleForMode(SplitGeometry.Mode.NUMSYMBOL, true, 800, "left", false,
            oneHandExcludeQwertyNumSymbol = true))
        assertFalse(SplitGeometry.splitEligibleForMode(SplitGeometry.Mode.QWERTY, true, 800, "off", false,
            tabletExcludeQwertyNumSymbol = true))
        assertFalse(SplitGeometry.splitEligibleForMode(SplitGeometry.Mode.NUMSYMBOL, true, 800, "left", false,
            oneHandExcludeQwertyNumSymbol = true, tabletExcludeQwertyNumSymbol = true))
        assertFalse(SplitGeometry.splitEligibleForMode(SplitGeometry.Mode.QWERTY, true, 800, "off", true,
            oneHandExcludeQwertyNumSymbol = true))
        assertFalse(SplitGeometry.splitEligibleForMode(SplitGeometry.Mode.FLICK, true, 800, "left", false))
        assertFalse(SplitGeometry.splitEligibleForMode(SplitGeometry.Mode.MENU, true, 800, "left", false))
        // タブレット除外はQWERTY・?123だけに効き、フリックの分割可否は変えない
        assertTrue(SplitGeometry.splitEligibleForMode(SplitGeometry.Mode.FLICK, true, 800, "off", false,
            tabletExcludeQwertyNumSymbol = true))
    }

    @Test fun splitThresholdSetting() {
        // しきい値を下げれば狭い画面でも分割、上げれば広い画面でも分割しない (ちょうどは分割なし)
        assertFalse(SplitGeometry.splitEligible(true, 400, "off", false, splitMinWidthDp = 400))
        assertTrue(SplitGeometry.splitEligible(true, 401, "off", false, splitMinWidthDp = 400))
        assertFalse(SplitGeometry.splitEligible(true, 800, "off", false, splitMinWidthDp = 800))
        assertTrue(SplitGeometry.splitEligibleForMode(SplitGeometry.Mode.QWERTY, true, 500, "left", false, splitMinWidthDp = 400,
            oneHandExcludeQwertyNumSymbol = true))
        // 範囲外は300〜1000に丸める
        assertEquals(300, SplitGeometry.clampSplitMinWidth(100))
        assertEquals(1000, SplitGeometry.clampSplitMinWidth(2000))
        assertTrue(SplitGeometry.splitEligible(true, 301, "off", false, splitMinWidthDp = 100))
        assertFalse(SplitGeometry.splitEligible(true, 1000, "off", false, splitMinWidthDp = 2000))
        // 実効幅と⚙タイルにもしきい値が効く
        assertEquals(SplitGeometry.EffectiveWidth(100, 50, true),
            SplitGeometry.effectiveWidth(SplitGeometry.Mode.FLICK, true, 500, "off", false, splitMinWidthDp = 400))
        assertEquals(SplitGeometry.EffectiveWidth(100, 50, false),
            SplitGeometry.effectiveWidth(SplitGeometry.Mode.FLICK, true, 800, "off", false, splitMinWidthDp = 900))
        assertEquals(SplitGeometry.MenuSplitTile(true, "分割"),
            SplitGeometry.menuSplitTile(true, 500, "off", false, splitMinWidthDp = 400))
        assertEquals(SplitGeometry.MenuSplitTile(false, "分割 (メインのみ)"),
            SplitGeometry.menuSplitTile(true, 800, "off", false, splitMinWidthDp = 900))
    }

    @Test fun menuSplitTileIsEffectiveDisplay() {
        fun tile(split: Boolean = true, width: Int = 800, one: String = "off", floating: Boolean = false) =
            SplitGeometry.menuSplitTile(split, width, one, floating)
        // 実際に効いているときだけオン表示
        assertEquals(SplitGeometry.MenuSplitTile(true, "分割"), tile())
        assertEquals(SplitGeometry.MenuSplitTile(false, "分割"), tile(split = false))
        // 片手中は設定保持のままオフ表示。片手と両方オン表示にならない
        assertEquals(SplitGeometry.MenuSplitTile(false, "分割"), tile(one = "left"))
        assertEquals(SplitGeometry.MenuSplitTile(false, "分割"), tile(one = "right"))
        // 片手除外だけオンなら片手中もQWERTY・?123は分割される旨を出す。タブレット除外もオンなら出さない
        assertEquals(SplitGeometry.MenuSplitTile(false, "分割 (QWERTY・?123のみ)"),
            SplitGeometry.menuSplitTile(true, 800, "left", false, oneHandExcludeQwertyNumSymbol = true))
        assertEquals(SplitGeometry.MenuSplitTile(false, "分割"),
            SplitGeometry.menuSplitTile(true, 800, "left", false,
                oneHandExcludeQwertyNumSymbol = true, tabletExcludeQwertyNumSymbol = true))
        // フローティング中は保留、カバー画面はメインのみ (片手・フローティングでも同じ)
        assertEquals(SplitGeometry.MenuSplitTile(false, "分割 (保留)"), tile(floating = true))
        assertEquals(SplitGeometry.MenuSplitTile(false, "分割 (メインのみ)"), tile(width = 400))
        assertEquals(SplitGeometry.MenuSplitTile(false, "分割 (メインのみ)"), tile(width = 400, one = "right"))
        assertEquals(SplitGeometry.MenuSplitTile(false, "分割 (メインのみ)"), tile(width = 600, floating = true))
        assertEquals(SplitGeometry.MenuSplitTile(false, "分割"), tile(split = false, one = "left"))
    }

    @Test fun effectiveWidthMatrix() {
        // 分割が効く画面: 塊は全幅、フリック・QWERTY・⚙メニューは左右分割
        assertEquals(SplitGeometry.EffectiveWidth(100, 50, true), eff(SplitGeometry.Mode.FLICK))
        assertEquals(SplitGeometry.EffectiveWidth(100, 50, true), eff(SplitGeometry.Mode.QWERTY))
        assertEquals(SplitGeometry.EffectiveWidth(100, 50, true), eff(SplitGeometry.Mode.MENU))
        assertEquals(SplitGeometry.EffectiveWidth(100, 50, true), eff(SplitGeometry.Mode.NUMSYMBOL))
        // 定型文一覧も⚙メニューと同じく分割・片手に寄る (A案)
        assertEquals(SplitGeometry.EffectiveWidth(100, 50, true), eff(SplitGeometry.Mode.TEMPLATE))
        assertEquals(SplitGeometry.EffectiveWidth(80, 0, false), eff(SplitGeometry.Mode.TEMPLATE, oneHanded = "left"))
        assertEquals(SplitGeometry.EffectiveWidth(100, 50, false), eff(SplitGeometry.Mode.TEMPLATE, screenWidthDp = 400))
        for (m in listOf(SplitGeometry.Mode.GODAN, SplitGeometry.Mode.SYMBOL, SplitGeometry.Mode.EMOJI, SplitGeometry.Mode.VOICE)) {
            assertEquals(m.name, SplitGeometry.EffectiveWidth(100, 50, false), eff(m))
        }
        // 狭い画面 (カバー): 非分割かつ片手オフは全モード100%固定
        assertEquals(SplitGeometry.EffectiveWidth(100, 50, false), eff(SplitGeometry.Mode.QWERTY, screenWidthDp = 400))
        assertEquals(SplitGeometry.EffectiveWidth(100, 50, false), eff(SplitGeometry.Mode.SYMBOL, screenWidthDp = 400))
        assertEquals(SplitGeometry.EffectiveWidth(100, 50, false), eff(SplitGeometry.Mode.EMOJI, screenWidthDp = 400))
        assertEquals(SplitGeometry.EffectiveWidth(100, 50, false), eff(SplitGeometry.Mode.FLICK, screenWidthDp = 400))
        assertEquals(SplitGeometry.EffectiveWidth(100, 50, false), eff(SplitGeometry.Mode.MENU, screenWidthDp = 400))
        assertEquals(SplitGeometry.EffectiveWidth(100, 50, false), eff(SplitGeometry.Mode.GODAN, screenWidthDp = 400))
        assertEquals(SplitGeometry.EffectiveWidth(100, 50, false), eff(SplitGeometry.Mode.VOICE, screenWidthDp = 400))
        // 分割OFFの広い画面も同じ (非分割かつ片手オフは100%固定)
        assertEquals(SplitGeometry.EffectiveWidth(100, 50, false), eff(SplitGeometry.Mode.FLICK, splitKeyboard = false))
        assertEquals(SplitGeometry.EffectiveWidth(100, 50, false), eff(SplitGeometry.Mode.MENU, splitKeyboard = false))
        assertEquals(SplitGeometry.EffectiveWidth(100, 50, false), eff(SplitGeometry.Mode.QWERTY, splitKeyboard = false))
        // 片手はフリック・⚙メニュー等に効く (メニューも塊ごとキーボードと同じ側へ寄る)
        assertEquals(SplitGeometry.EffectiveWidth(80, 0, false), eff(SplitGeometry.Mode.MENU, oneHanded = "left"))
        assertEquals(SplitGeometry.EffectiveWidth(80, 100, false), eff(SplitGeometry.Mode.MENU, oneHanded = "right"))
        assertEquals(SplitGeometry.EffectiveWidth(80, 100, false), eff(SplitGeometry.Mode.FLICK, oneHanded = "right"))
        assertEquals(SplitGeometry.EffectiveWidth(80, 0, false), eff(SplitGeometry.Mode.GODAN, oneHanded = "left"))
        // ?123も片手に寄る (和之さん指示 2026-12-29)。広い画面・狭い画面とも
        assertEquals(SplitGeometry.EffectiveWidth(80, 0, false), eff(SplitGeometry.Mode.NUMSYMBOL, oneHanded = "left"))
        assertEquals(SplitGeometry.EffectiveWidth(80, 100, false), eff(SplitGeometry.Mode.NUMSYMBOL, oneHanded = "right"))
        assertEquals(SplitGeometry.EffectiveWidth(80, 100, false), eff(SplitGeometry.Mode.NUMSYMBOL, oneHanded = "right", screenWidthDp = 400))
        assertEquals(SplitGeometry.EffectiveWidth(72, 50, false), eff(SplitGeometry.Mode.NUMSYMBOL, floating = true))
        // QWERTYは既定 (除外オフ) では片手に寄る。片手除外オンなら全幅で、広い画面・分割ON・
        // タブレット除外オフならその中で分割、タブレット除外オン／分割OFF／狭い画面では全幅のみ
        assertEquals(SplitGeometry.EffectiveWidth(80, 0, false), eff(SplitGeometry.Mode.QWERTY, oneHanded = "left"))
        assertEquals(SplitGeometry.EffectiveWidth(80, 100, false), eff(SplitGeometry.Mode.QWERTY, oneHanded = "right"))
        assertEquals(SplitGeometry.EffectiveWidth(100, 50, true), eff(SplitGeometry.Mode.QWERTY, oneHanded = "left", oneHandExclude = true))
        assertEquals(SplitGeometry.EffectiveWidth(100, 50, false),
            eff(SplitGeometry.Mode.QWERTY, oneHanded = "left", oneHandExclude = true, tabletExclude = true))
        assertEquals(SplitGeometry.EffectiveWidth(100, 50, false),
            eff(SplitGeometry.Mode.QWERTY, oneHanded = "left", splitKeyboard = false, oneHandExclude = true))
        assertEquals(SplitGeometry.EffectiveWidth(100, 50, false),
            eff(SplitGeometry.Mode.QWERTY, oneHanded = "left", screenWidthDp = 400, oneHandExclude = true))
        // タブレット除外オンは片手オフでも分割せず幅100%。フリックの分割は変わらない
        assertEquals(SplitGeometry.EffectiveWidth(100, 50, false), eff(SplitGeometry.Mode.QWERTY, tabletExclude = true))
        assertEquals(SplitGeometry.EffectiveWidth(100, 50, true), eff(SplitGeometry.Mode.FLICK, tabletExclude = true))
        assertEquals(SplitGeometry.EffectiveWidth(72, 50, false),
            eff(SplitGeometry.Mode.QWERTY, floating = true, oneHandExclude = true, tabletExclude = true))
        // ?123 (数字パッド・QWERTY枠記号配列とも同じモード) も同じ扱い
        assertEquals(SplitGeometry.EffectiveWidth(100, 50, false),
            eff(SplitGeometry.Mode.NUMSYMBOL, oneHanded = "right", screenWidthDp = 400, oneHandExclude = true))
        assertEquals(SplitGeometry.EffectiveWidth(100, 50, true),
            eff(SplitGeometry.Mode.NUMSYMBOL, oneHanded = "left", oneHandExclude = true))
        assertEquals(SplitGeometry.EffectiveWidth(100, 50, false),
            eff(SplitGeometry.Mode.NUMSYMBOL, oneHanded = "left", oneHandExclude = true, tabletExclude = true))
        assertEquals(SplitGeometry.EffectiveWidth(100, 50, false), eff(SplitGeometry.Mode.NUMSYMBOL, tabletExclude = true))
        assertEquals(SplitGeometry.EffectiveWidth(100, 50, false), eff(SplitGeometry.Mode.SYMBOL, oneHanded = "right"))
        assertEquals(SplitGeometry.EffectiveWidth(100, 50, false), eff(SplitGeometry.Mode.EMOJI, oneHanded = "left"))
        // フローティングは窓の意味があるため全モードで維持 (QWERTY・記号・絵文字も窓内)
        assertEquals(SplitGeometry.EffectiveWidth(72, 50, false), eff(SplitGeometry.Mode.MENU, floating = true))
        assertEquals(SplitGeometry.EffectiveWidth(72, 50, false), eff(SplitGeometry.Mode.QWERTY, floating = true))
        assertEquals(SplitGeometry.EffectiveWidth(72, 50, false), eff(SplitGeometry.Mode.SYMBOL, floating = true))
        // 片手幅は20〜100%・フローティング幅は30〜100%で調整でき、範囲外は丸める (片手下限20%は和之さん指示 2026-12-29)
        assertEquals(SplitGeometry.EffectiveWidth(65, 100, false),
            SplitGeometry.effectiveWidth(SplitGeometry.Mode.FLICK, true, 800, "right", false, oneHandWidthPercent = 65))
        assertEquals(SplitGeometry.EffectiveWidth(90, 50, false),
            SplitGeometry.effectiveWidth(SplitGeometry.Mode.FLICK, true, 800, "off", true, floatWidthPercent = 90))
        assertEquals(SplitGeometry.EffectiveWidth(30, 0, false),
            SplitGeometry.effectiveWidth(SplitGeometry.Mode.FLICK, true, 800, "left", false, oneHandWidthPercent = 30))
        assertEquals(SplitGeometry.EffectiveWidth(20, 0, false),
            SplitGeometry.effectiveWidth(SplitGeometry.Mode.FLICK, true, 800, "left", false, oneHandWidthPercent = 20))
        assertEquals(SplitGeometry.EffectiveWidth(20, 0, false),
            SplitGeometry.effectiveWidth(SplitGeometry.Mode.FLICK, true, 800, "left", false, oneHandWidthPercent = 10))
        assertEquals(SplitGeometry.EffectiveWidth(30, 50, false),
            SplitGeometry.effectiveWidth(SplitGeometry.Mode.FLICK, true, 800, "off", true, floatWidthPercent = 30))
        assertEquals(SplitGeometry.EffectiveWidth(30, 50, false),
            SplitGeometry.effectiveWidth(SplitGeometry.Mode.FLICK, true, 800, "off", true, floatWidthPercent = 20))
        assertEquals(SplitGeometry.EffectiveWidth(100, 50, false),
            SplitGeometry.effectiveWidth(SplitGeometry.Mode.FLICK, true, 800, "off", true, floatWidthPercent = 120))
    }

    @Test fun flickGapIsDeadZone() {
        assertEquals(0, SplitGeometry.flickColumnAt(0f, true))
        assertEquals(3, SplitGeometry.flickColumnAt(0.399f, true))
        assertNull(SplitGeometry.flickColumnAt(0.4f, true))
        assertNull(SplitGeometry.flickColumnAt(0.5f, true))
        assertNull(SplitGeometry.flickColumnAt(0.599f, true))
        assertEquals(4, SplitGeometry.flickColumnAt(0.6f, true))
        assertEquals(7, SplitGeometry.flickColumnAt(0.999f, true))
        assertNull(SplitGeometry.flickColumnAt(-0.01f, true))
        assertNull(SplitGeometry.flickColumnAt(1f, true))
        // 非分割は従来どおり5列
        assertEquals(0, SplitGeometry.flickColumnAt(0f, false))
        assertEquals(4, SplitGeometry.flickColumnAt(0.999f, false))
    }

    @Test fun flickDuplicatedColumnsShareLogical() {
        val logical = (0..7).map { SplitGeometry.flickLogicalCol(it, true) }
        assertEquals(listOf(0, 1, 2, 3, 1, 2, 3, 4), logical)
        // 列の左端+幅がギャップを跨がない
        for (c in 0..7) {
            val left = SplitGeometry.flickColumnLeft(c, true)
            val right = left + SplitGeometry.flickColumnWidth(true)
            assertTrue("col$c", right <= 0.4f + 1e-6f || left >= 0.6f - 1e-6f)
        }
    }

    @Test fun leftNumberFiveColumnsAndGapTo70() {
        // 左数字は左右5列 (表示列0..9)。中央ギャップは現行設定 (10〜70%) のまま狭めず、
        // キー幅を狭めて収める (上限70%は和之さん指示 2026-12-29)
        assertEquals(70, Settings.GAP_MAX)
        assertEquals(10, SplitGeometry.leftNumberGapPercent(10))
        assertEquals(20, SplitGeometry.leftNumberGapPercent(20))
        assertEquals(30, SplitGeometry.leftNumberGapPercent(30))
        assertEquals(50, SplitGeometry.leftNumberGapPercent(50))
        assertEquals(70, SplitGeometry.leftNumberGapPercent(70))
        assertEquals(10, SplitGeometry.leftNumberGapPercent(0))
        assertEquals(70, SplitGeometry.leftNumberGapPercent(99))
        for (gap in listOf(10, 20, 30, 50, 70)) {
            val g = SplitGeometry.leftNumberGapPercent(gap) / 100f
            val block = (1f - g) / 2f
            // 10列ともギャップを跨がず、左右ブロックは各5列で全幅に収まる
            for (c in 0..9) {
                val left = SplitGeometry.flickColumnLeft(c, true, gap, leftNumber = true)
                val right = left + SplitGeometry.flickColumnWidth(true, gap, leftNumber = true)
                assertTrue("gap$gap col$c", right <= block + 1e-6f || left >= block + g - 1e-6f)
            }
            assertEquals(0.0, SplitGeometry.flickColumnLeft(0, true, gap, leftNumber = true).toDouble(), 1e-6)
            assertEquals(1.0, (SplitGeometry.flickColumnLeft(9, true, gap, leftNumber = true) +
                SplitGeometry.flickColumnWidth(true, gap, leftNumber = true)).toDouble(), 1e-6)
            // 当たり判定: 左ブロック末尾=括弧列4、ギャップはデッドゾーン、右ブロック先頭=内側機能列5
            assertEquals(4, SplitGeometry.flickColumnAt(block - 0.001f, true, gap, leftNumber = true))
            assertNull(SplitGeometry.flickColumnAt(block + 0.001f, true, gap, leftNumber = true))
            assertNull(SplitGeometry.flickColumnAt(0.5f, true, gap, leftNumber = true))
            assertEquals(5, SplitGeometry.flickColumnAt(block + g + 0.001f, true, gap, leftNumber = true))
            assertEquals(9, SplitGeometry.flickColumnAt(0.999f, true, gap, leftNumber = true))
            // 中央ギャップは通常分割と同じで、キー幅だけが狭い (10列 < 8列)
            assertEquals(gap, SplitGeometry.leftNumberGapPercent(gap))
            assertTrue(SplitGeometry.flickColumnWidth(true, gap, leftNumber = true) <
                SplitGeometry.flickColumnWidth(true, gap))
        }
        // 論理列: 左=0機能・1..3数字・4括弧、右=5内側機能・6..8かな(論理1..3)・9右機能
        assertEquals(listOf(0, 1, 2, 3, 4, 5, 1, 2, 3, 4),
            (0..9).map { SplitGeometry.flickLogicalCol(it, true, leftNumber = true) })
        // 通常分割・非分割は従来どおり
        assertEquals(listOf(0, 1, 2, 3, 1, 2, 3, 4), (0..7).map { SplitGeometry.flickLogicalCol(it, true) })
        assertEquals(0.1, SplitGeometry.flickColumnWidth(true, 20).toDouble(), 1e-6)
    }

    @Test fun qwertySplitRowsWeightsAndCoverage() {
        for (kana in listOf(true, false)) {
            val rows = SplitGeometry.qwertySplitRows(kana, "あA", "空白", "確定", "⇧")
            assertEquals(5, rows.size)
            for (row in rows) {
                assertEquals(SplitGeometry.QWERTY_SPLIT_TOTAL.toDouble(), row.sumOf { it.weight.toDouble() }, 1e-6)
            }
            val actions = rows.flatten().map { it.action }
            // 全キー網羅 (非分割時のキー集合を含む) と g・v の重複
            for (c in "qwertyuiopasdfghjklzxcvbnm") assertTrue("char:$c", "char:$c" in actions)
            for (d in "1234567890") assertTrue("digit:$d", "digit:$d" in actions)
            assertEquals(2, actions.count { it == "char:g" })
            assertEquals(2, actions.count { it == "char:v" })
            assertEquals(if (kana) 1 else 0, actions.count { it == "char:-" })
            // ギャップは上4行に1つずつ、下段は空白が中央を跨ぐ
            assertEquals(listOf(1, 1, 1, 1, 0), rows.map { row -> row.count { it.action == "gap" } })
            assertTrue("space" in actions && "mode" in actions && "symbol" in actions && "enter" in actions)
            // 記号キーはGboard式の?123表示
            assertEquals("?123", rows.flatten().first { it.action == "symbol" }.label)
        }
    }

    @Test fun menuSplitGeometry() {
        for (gap in listOf(10, 20, 35, 50)) {
            val g = gap / 100f
            val block = (1f - g) / 2f
            assertEquals(block.toDouble(), SplitGeometry.menuBlockWidth(true, gap).toDouble(), 1e-6)
            // タイル4列はギャップを跨がず、左2列=左ブロック・右2列=右ブロックに収まる
            for (c in 0..3) {
                val left = SplitGeometry.menuColumnLeft(c, true, gap)
                val right = left + SplitGeometry.menuColumnWidth(true, gap)
                assertTrue("gap$gap col$c", right <= block + 1e-6f || left >= block + g - 1e-6f)
            }
            assertEquals(0.0, SplitGeometry.menuColumnLeft(0, true, gap).toDouble(), 1e-6)
            assertEquals(1.0, (SplitGeometry.menuColumnLeft(3, true, gap) + SplitGeometry.menuColumnWidth(true, gap)).toDouble(), 1e-6)
            // クリップボード2列も同じブロック境界
            assertEquals(0.0, SplitGeometry.menuClipColumnLeft(0, true, gap).toDouble(), 1e-6)
            assertEquals((block + g).toDouble(), SplitGeometry.menuClipColumnLeft(1, true, gap).toDouble(), 1e-6)
            assertEquals(1.0, (SplitGeometry.menuClipColumnLeft(1, true, gap) + SplitGeometry.menuClipColumnWidth(true, gap)).toDouble(), 1e-6)
        }
        // 非分割は従来どおり (タイル4等分、クリップボードは全幅1列)
        assertEquals(0.25, SplitGeometry.menuColumnWidth(false).toDouble(), 1e-6)
        assertEquals(0.5, SplitGeometry.menuColumnLeft(2, false).toDouble(), 1e-6)
        assertEquals(1.0, SplitGeometry.menuClipColumnWidth(false).toDouble(), 1e-6)
        assertEquals(0.0, SplitGeometry.menuClipColumnLeft(0, false).toDouble(), 1e-6)
    }

    @Test fun gapVariableGeometry() {
        for (gap in listOf(10, 20, 35, 50)) {
            val g = gap / 100f
            val block = (1f - g) / 2f
            // フリック: 左右ブロック境界とギャップ中央はデッドゾーン、列はギャップを跨がない
            assertEquals(3, SplitGeometry.flickColumnAt(block - 0.001f, true, gap))
            assertNull(SplitGeometry.flickColumnAt(block + 0.001f, true, gap))
            assertNull(SplitGeometry.flickColumnAt(0.5f, true, gap))
            assertEquals(4, SplitGeometry.flickColumnAt(block + g + 0.001f, true, gap))
            for (c in 0..7) {
                val left = SplitGeometry.flickColumnLeft(c, true, gap)
                val right = left + SplitGeometry.flickColumnWidth(true, gap)
                assertTrue("gap$gap col$c", right <= block + 1e-6f || left >= block + g - 1e-6f)
            }
            assertEquals(1.0, (SplitGeometry.flickColumnLeft(7, true, gap) + SplitGeometry.flickColumnWidth(true, gap)).toDouble(), 1e-6)
            // QWERTY: 全行weight合計が総weightと一致し、空白が差分連動する
            val total = SplitGeometry.qwertySplitTotal(gap)
            assertEquals((10f / (1f - g)).toDouble(), total.toDouble(), 1e-6)
            for (kana in listOf(true, false)) {
                val rows = SplitGeometry.qwertySplitRows(kana, "あA", "空白", "確定", "⇧", gap)
                for (row in rows) assertEquals(total.toDouble(), row.sumOf { it.weight.toDouble() }, 1e-5)
            }
        }
        // 既定20%は従来値
        assertEquals(12.5, SplitGeometry.qwertySplitTotal().toDouble(), 1e-6)
        assertEquals(0.1, SplitGeometry.flickColumnWidth(true).toDouble(), 1e-6)
    }

    @Test fun numSymbolRowsSplitAndNonSplit() {
        // 分割 (画像2枚目): 左 -+*/ (){} @:_#、右 123% 456= 789⌫、下段 あいう , !?# 空白 0 . ⏎
        for (gap in listOf(10, 20, 35, 50)) {
            val rows = SplitGeometry.numSymbolRows(true, "␣", "改行", gap)
            assertEquals(4, rows.size)
            val total = SplitGeometry.qwertySplitTotal(gap)
            for (row in rows) assertEquals(total.toDouble(), row.sumOf { it.weight.toDouble() }, 1e-5)
            assertEquals(listOf(1, 1, 1, 0), rows.map { row -> row.count { it.action == "gap" } })
            val labels = rows.map { row -> row.filter { it.action != "gap" }.map { it.label } }
            assertEquals(listOf("-", "+", "*", "/", "1", "2", "3", "%"), labels[0])
            assertEquals(listOf("(", ")", "{", "}", "4", "5", "6", "="), labels[1])
            assertEquals(listOf("@", ":", "_", "#", "7", "8", "9", "⌫"), labels[2])
            assertEquals(listOf("あいう", ",", "!?#", "␣", "0", ".", "改行"), labels[3])
            val actions = rows.flatten().map { it.action }
            assertTrue("back" in actions && "palette" in actions && "space" in actions && "del" in actions && "enter" in actions)
            for (d in "1234567890") assertTrue("digit:$d", "digit:$d" in actions)
            // 下段の0は8の列、.は9の列、⏎は⌫の列に左端・幅とも揃う
            fun leftOf(row: List<SplitGeometry.KeySpec>, label: String): Pair<Float, Float> {
                var x = 0f
                for (k in row) { if (k.label == label) return x to k.weight; x += k.weight }
                error("no $label")
            }
            assertEquals(leftOf(rows[2], "8").first.toDouble(), leftOf(rows[3], "0").first.toDouble(), 1e-6)
            assertEquals(leftOf(rows[2], "8").second.toDouble(), leftOf(rows[3], "0").second.toDouble(), 1e-6)
            assertEquals(leftOf(rows[2], "9").first.toDouble(), leftOf(rows[3], ".").first.toDouble(), 1e-6)
            assertEquals(leftOf(rows[2], "9").second.toDouble(), leftOf(rows[3], ".").second.toDouble(), 1e-6)
            assertEquals(leftOf(rows[2], "⌫").first.toDouble(), leftOf(rows[3], "改行").first.toDouble(), 1e-6)
            assertEquals(leftOf(rows[2], "⌫").second.toDouble(), leftOf(rows[3], "改行").second.toDouble(), 1e-6)
        }
        // 非分割 (画像3枚目): 左縦列 +-*/() (3行分に4キー、スクロールで括弧)、123% / 456␣ / 789⌫、下段 あいう , !?# 0 = . ⏎
        val rows = SplitGeometry.numSymbolRows(false, "␣", "改行")
        assertEquals(4, rows.size)
        for (row in rows) {
            assertEquals(10.0, row.filter { it.advance }.sumOf { it.weight.toDouble() }, 1e-6)
        }
        val left = rows[0].take(6)
        assertEquals(listOf("+", "-", "*", "/", "(", ")"), left.map { it.label })
        assertEquals(listOf("sym:+", "sym:-", "sym:*", "sym:/", "sym:(", "sym:)"), left.map { it.action })
        assertEquals(listOf(0f, 0.75f, 1.5f, 2.25f, 3f, 3.75f), left.map { it.yOffFrac })
        assertTrue(left.all { it.hFrac == 0.75f && it.scrollColumn })
        assertEquals(listOf(false, false, false, false, false, true), left.map { it.advance })
        // スクロール上限 (1.5行=2キー分) では */() が枠内に入り、+- は枠の上へ出る
        val scrolled = SplitGeometry.numSymbolRows(false, "␣", "改行", leftScrollRows = 1.5f)[0].take(6)
        assertEquals(listOf(-1.5f, -0.75f, 0f, 0.75f, 1.5f, 2.25f), scrolled.map { it.yOffFrac })
        // 範囲外のスクロール量は丸められ、離したときはキー刻み (0.75行) に寄る
        assertEquals(0f, SplitGeometry.clampNumSymbolLeftScroll(-1f))
        assertEquals(1.5f, SplitGeometry.clampNumSymbolLeftScroll(9f))
        assertEquals(0f, SplitGeometry.snapNumSymbolLeftScroll(0.3f))
        assertEquals(0.75f, SplitGeometry.snapNumSymbolLeftScroll(0.5f))
        assertEquals(1.5f, SplitGeometry.snapNumSymbolLeftScroll(1.4f))
        // 分割側はスクロール量によらず現行維持 (スクロール対象キーなし)
        val splitRows = SplitGeometry.numSymbolRows(true, "␣", "改行", leftScrollRows = 1.5f)
        assertTrue(splitRows.flatten().none { it.scrollColumn })
        assertEquals(
            SplitGeometry.numSymbolRows(true, "␣", "改行").map { row -> row.map { it.label } },
            splitRows.map { row -> row.map { it.label } },
        )
        val labels = rows.map { row -> row.filter { it.action != "gap" }.map { it.label } }
        assertEquals(listOf("+", "-", "*", "/", "(", ")", "1", "2", "3", "%"), labels[0])
        assertEquals(listOf("4", "5", "6", "␣"), labels[1])
        assertEquals(listOf("7", "8", "9", "⌫"), labels[2])
        assertEquals(listOf("あいう", ",", "!?#", "0", "=", ".", "改行"), labels[3])
        val actions = rows.flatten().map { it.action }
        assertTrue("back" in actions && "palette" in actions && "space" in actions && "del" in actions && "enter" in actions)
        for (d in "1234567890") assertTrue("digit:$d", "digit:$d" in actions)
    }

    @Test fun qwertySymbolRowsOffLayout() {
        // 設定「?123キーを数字パッドにする」オフ: QWERTY枠のまま画像の記号キー、qwerと⇧は無効
        val rows = SplitGeometry.qwertySymbolRows(false, kana = false, "A1あ", "space", "改行")
        assertEquals(5, rows.size)
        for (row in rows) assertEquals(10.0, row.sumOf { it.weight.toDouble() }, 1e-6)
        val labels = rows.map { row -> row.map { it.label } }
        assertEquals(listOf("!", "\"", "#", "$", "%", "&", "'", "(", ")", "="), labels[0])
        assertEquals(listOf("q", "w", "e", "r", "~", "|", "`", "^", "\\", "-"), labels[1])
        assertEquals(listOf("¥", "+", "*", "{", "}", ";", ":", "[", "]", "@"), labels[2])
        assertEquals(listOf("⇧", "<", ">", "?", "_", ",", ".", "/", "⌫"), labels[3])
        assertEquals(listOf("A1あ", "ABC", ",", "space", "◀", "▶", ".", "改行"), labels[4])
        val actions = rows.flatten().map { it.action }
        for (c in "qwer") assertTrue("disabled:$c", "disabled:$c" in actions)
        assertTrue("disabled:shift" in actions)
        assertTrue(actions.none { it.startsWith("char:") || it.startsWith("digit:") })
        for (s in listOf("!", "~", "¥", "@", "_", "/")) assertTrue("sym:$s", "sym:$s" in actions)
        assertTrue("back" in actions && "mode" in actions && "del" in actions && "enter" in actions)
        // かな側は下段の句読点と空白表示がかな用になる
        val kanaLabels = SplitGeometry.qwertySymbolRows(false, kana = true, "あA1", "空白", "確定")
            .last().map { it.label }
        assertEquals(listOf("あA1", "ABC", "、", "空白", "◀", "▶", "。", "確定"), kanaLabels)
        // 分割: 全行weight合計が総weightと一致し、中央ギャップが入る (_ は v の位置で左右重複)
        for (gap in listOf(10, 20, 50)) {
            val splitRows = SplitGeometry.qwertySymbolRows(true, kana = false, "A1あ", "space", "改行", gap)
            val total = SplitGeometry.qwertySplitTotal(gap)
            assertEquals(5, splitRows.size)
            for (row in splitRows) assertEquals(total.toDouble(), row.sumOf { it.weight.toDouble() }, 1e-5)
            assertEquals(listOf(1, 1, 1, 1, 0), splitRows.map { row -> row.count { it.action == "gap" } })
            assertEquals(2, splitRows.flatten().count { it.action == "sym:_" })
            val splitLabels = splitRows.map { row -> row.filter { it.action != "gap" }.map { it.label } }
            assertEquals(labels[0], splitLabels[0])
            assertEquals(labels[1], splitLabels[1])
            assertEquals(labels[2], splitLabels[2])
        }
    }

    @Test fun availableWidthUsesWindowWidthMinusSideInsets() {
        // カバー横向き実測: 表示2048px、右81pxがナビバー/カットアウトの黒帯で可視約1967px
        assertEquals(1967, SplitGeometry.availableWidth(2048, 0, 81, 2048))
        // 窓自体が黒帯を避けて置かれる端末: root幅が狭く余白0でも同じ可用幅 (二重引きしない)
        assertEquals(1967, SplitGeometry.availableWidth(1967, 0, 0, 2048))
        // root未レイアウト (幅0) は表示幅から余白を引いた暫定値
        assertEquals(1967, SplitGeometry.availableWidth(0, 0, 81, 2048))
        // 左右両辺・遷移状態でも負にならない
        assertEquals(1900, SplitGeometry.availableWidth(2048, 67, 81, 2048))
        assertEquals(0, SplitGeometry.availableWidth(100, 80, 80, 2048))
        // 辺ごとの余白はナビバーとカットアウトの大きい方 (合計しない)
        assertEquals(81, SplitGeometry.sideInset(81, 40))
        assertEquals(81, SplitGeometry.sideInset(0, 81))
        assertEquals(0, SplitGeometry.sideInset(-1, 0))
    }
}
