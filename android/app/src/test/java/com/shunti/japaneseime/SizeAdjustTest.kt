package com.shunti.japaneseime

import org.junit.Assert.assertEquals
import org.junit.Test

/** サイズ調整・画面×向き別記憶 (設計 shunti-size-adjust-design-20261227 の4節) */
class SizeAdjustTest {
    @Test fun screenClassBoundary600() {
        // 短辺で分ける: カバー横向き (短辺400・幅840) はメインに混ざらない
        assertEquals(SizeAdjust.ScreenClass.COVER, SizeAdjust.screenClass(400, 400))
        assertEquals(SizeAdjust.ScreenClass.COVER, SizeAdjust.screenClass(400, 840))
        assertEquals(SizeAdjust.ScreenClass.COVER, SizeAdjust.screenClass(600, 900))
        assertEquals(SizeAdjust.ScreenClass.MAIN, SizeAdjust.screenClass(601, 601))
        assertEquals(SizeAdjust.ScreenClass.MAIN, SizeAdjust.screenClass(700, 780))
        // 短辺が未定義 (0) のときだけ画面幅で代用
        assertEquals(SizeAdjust.ScreenClass.COVER, SizeAdjust.screenClass(0, 400))
        assertEquals(SizeAdjust.ScreenClass.MAIN, SizeAdjust.screenClass(0, 800))
    }

    @Test fun profileByScreenAndOrientation() {
        val coverP = SizeAdjust.Profile(SizeAdjust.ScreenClass.COVER, SizeAdjust.OrientationClass.PORTRAIT)
        val coverL = SizeAdjust.Profile(SizeAdjust.ScreenClass.COVER, SizeAdjust.OrientationClass.LANDSCAPE)
        val mainP = SizeAdjust.Profile(SizeAdjust.ScreenClass.MAIN, SizeAdjust.OrientationClass.PORTRAIT)
        val mainL = SizeAdjust.Profile(SizeAdjust.ScreenClass.MAIN, SizeAdjust.OrientationClass.LANDSCAPE)
        assertEquals(coverP, SizeAdjust.profile(400, 400, landscape = false))
        assertEquals(coverL, SizeAdjust.profile(400, 840, landscape = true))
        assertEquals(mainP, SizeAdjust.profile(700, 700, landscape = false))
        assertEquals(mainL, SizeAdjust.profile(700, 780, landscape = true))
        assertEquals("メイン画面・横向き", SizeAdjust.profileLabel(mainL))
        assertEquals("カバー画面・縦向き", SizeAdjust.profileLabel(coverP))
    }

    @Test fun keyAndFallback() {
        val coverP = SizeAdjust.Profile(SizeAdjust.ScreenClass.COVER, SizeAdjust.OrientationClass.PORTRAIT)
        val mainL = SizeAdjust.Profile(SizeAdjust.ScreenClass.MAIN, SizeAdjust.OrientationClass.LANDSCAPE)
        assertEquals("heightPercent_cover_portrait", SizeAdjust.key("heightPercent", coverP))
        assertEquals("heightPercent_main_landscape", SizeAdjust.key("heightPercent", mainL))
        assertEquals("heightPercent_cover", SizeAdjust.legacyKey("heightPercent", SizeAdjust.ScreenClass.COVER))
        assertEquals("heightPercent_main", SizeAdjust.legacyKey("heightPercent", SizeAdjust.ScreenClass.MAIN))
        // 向き別値 → 従来の画面別値 → 共通値 → 既定値 (既存の画面別値は両向きの初期値になる)
        assertEquals(90, SizeAdjust.resolve(90, 110, 120, 100))
        assertEquals(110, SizeAdjust.resolve(null, 110, 120, 100))
        assertEquals(120, SizeAdjust.resolve(null, null, 120, 100))
        assertEquals(100, SizeAdjust.resolve(null, null, null, 100))
        assertEquals(0.5f, SizeAdjust.resolve(0.5f, 0.3f, 0.2f, 0.12f))
        assertEquals(0.3f, SizeAdjust.resolve(null, 0.3f, 0.2f, 0.12f))
        assertEquals(0.12f, SizeAdjust.resolve(null, null, null, 0.12f))
    }

    @Test fun sizeLowerLimits() {
        // 高さ下限60%・フローティング幅下限30%・片手幅下限20% (和之さん指示 2026-12-29)。調整バーのドラッグもこの範囲で止まる
        assertEquals(60, Settings.HEIGHT_MIN)
        assertEquals(30, Settings.WIDTH_MIN)
        assertEquals(20, Settings.ONE_HAND_WIDTH_MIN)
        assertEquals(60, SizeAdjust.dragValue(80, -100f, 2f, Settings.HEIGHT_MIN, Settings.HEIGHT_MAX))
        assertEquals(20, SizeAdjust.dragValue(80, -400f, 4f, Settings.ONE_HAND_WIDTH_MIN, 100))
        assertEquals(30, SizeAdjust.dragValue(72, -400f, 4f, Settings.WIDTH_MIN, 100))
    }

    @Test fun widthHandleKinds() {
        fun h(mode: SplitGeometry.Mode, split: Boolean = false, one: String = "off", floating: Boolean = false,
              oneHandExclude: Boolean = false, tabletExclude: Boolean = false) =
            SizeAdjust.widthHandle(mode, split, one, floating, oneHandExclude, tabletExclude)
        // 分割有効時のフリック/QWERTYは中央幅
        assertEquals(SizeAdjust.WidthHandle.CENTRAL, h(SplitGeometry.Mode.FLICK, split = true))
        assertEquals(SizeAdjust.WidthHandle.CENTRAL, h(SplitGeometry.Mode.QWERTY, split = true))
        assertEquals(SizeAdjust.WidthHandle.CENTRAL, h(SplitGeometry.Mode.NUMSYMBOL, split = true))
        assertEquals(SizeAdjust.WidthHandle.CENTRAL, h(SplitGeometry.Mode.TEMPLATE, split = true))
        assertEquals(SizeAdjust.WidthHandle.ONE_HAND, h(SplitGeometry.Mode.TEMPLATE, one = "right"))
        // 分割画面でも記号・絵文字・GODANは全幅固定で無効
        assertEquals(SizeAdjust.WidthHandle.DISABLED_FULL, h(SplitGeometry.Mode.SYMBOL, split = true))
        assertEquals(SizeAdjust.WidthHandle.DISABLED_FULL, h(SplitGeometry.Mode.GODAN, split = true))
        // 非分割かつ片手オフ: 全モード100%固定で幅調整は無効
        assertEquals(SizeAdjust.WidthHandle.DISABLED_FULL, h(SplitGeometry.Mode.FLICK))
        assertEquals(SizeAdjust.WidthHandle.DISABLED_FULL, h(SplitGeometry.Mode.GODAN))
        assertEquals(SizeAdjust.WidthHandle.DISABLED_FULL, h(SplitGeometry.Mode.MENU))
        assertEquals(SizeAdjust.WidthHandle.DISABLED_FULL, h(SplitGeometry.Mode.VOICE))
        assertEquals(SizeAdjust.WidthHandle.DISABLED_FULL, h(SplitGeometry.Mode.QWERTY))
        assertEquals(SizeAdjust.WidthHandle.DISABLED_FULL, h(SplitGeometry.Mode.EMOJI))
        // 片手中の通常モードは片手幅。全幅モードは片手中でも中央幅 (分割時) か無効 (非分割時)
        assertEquals(SizeAdjust.WidthHandle.ONE_HAND, h(SplitGeometry.Mode.FLICK, split = true, one = "left"))
        assertEquals(SizeAdjust.WidthHandle.ONE_HAND, h(SplitGeometry.Mode.MENU, one = "right"))
        // ?123は片手中は片手幅 (和之さん指示 2026-12-29)
        assertEquals(SizeAdjust.WidthHandle.ONE_HAND, h(SplitGeometry.Mode.NUMSYMBOL, split = true, one = "left"))
        assertEquals(SizeAdjust.WidthHandle.ONE_HAND, h(SplitGeometry.Mode.NUMSYMBOL, one = "right"))
        assertEquals(SizeAdjust.WidthHandle.DISABLED_FULL, h(SplitGeometry.Mode.NUMSYMBOL))
        // QWERTYも既定では片手幅。片手除外オンなら全幅 (分割時は中央幅)
        assertEquals(SizeAdjust.WidthHandle.ONE_HAND, h(SplitGeometry.Mode.QWERTY, split = true, one = "right"))
        assertEquals(SizeAdjust.WidthHandle.ONE_HAND, h(SplitGeometry.Mode.QWERTY, one = "right"))
        assertEquals(SizeAdjust.WidthHandle.CENTRAL,
            h(SplitGeometry.Mode.QWERTY, split = true, one = "right", oneHandExclude = true))
        assertEquals(SizeAdjust.WidthHandle.DISABLED_FULL,
            h(SplitGeometry.Mode.QWERTY, one = "right", oneHandExclude = true))
        assertEquals(SizeAdjust.WidthHandle.DISABLED_FULL,
            h(SplitGeometry.Mode.NUMSYMBOL, one = "right", oneHandExclude = true))
        assertEquals(SizeAdjust.WidthHandle.CENTRAL,
            h(SplitGeometry.Mode.NUMSYMBOL, split = true, one = "left", oneHandExclude = true))
        // タブレット除外オンのQWERTY・?123は分割しないため中央幅にしない (片手除外の有無によらず)
        assertEquals(SizeAdjust.WidthHandle.DISABLED_FULL, h(SplitGeometry.Mode.QWERTY, tabletExclude = true))
        assertEquals(SizeAdjust.WidthHandle.DISABLED_FULL,
            h(SplitGeometry.Mode.NUMSYMBOL, split = true, oneHandExclude = true, tabletExclude = true))
        assertEquals(SizeAdjust.WidthHandle.ONE_HAND,
            h(SplitGeometry.Mode.QWERTY, one = "right", tabletExclude = true))
        assertEquals(SizeAdjust.WidthHandle.DISABLED_FULL, h(SplitGeometry.Mode.SYMBOL, one = "left"))
        assertEquals(SizeAdjust.WidthHandle.DISABLED_FULL, h(SplitGeometry.Mode.EMOJI, split = true, one = "left"))
        // フローティング中はフローティング幅 (モードによらず調整可)
        assertEquals(SizeAdjust.WidthHandle.FLOATING, h(SplitGeometry.Mode.FLICK, floating = true))
        assertEquals(SizeAdjust.WidthHandle.FLOATING, h(SplitGeometry.Mode.SYMBOL, floating = true, one = "left"))
    }

    @Test fun splitToggleActivatesWhenSuppressed() {
        // 広い画面・片手中・分割ON表示: 押すと片手を解除して分割を効かせる (設定はONのまま)
        assertEquals(SizeAdjust.SplitToggle(true, true, false, true), SizeAdjust.splitToggle(true, 800, "right", false))
        // 分割OFF・片手中でも、押せば片手解除＋分割ON
        assertEquals(SizeAdjust.SplitToggle(true, true, false, true), SizeAdjust.splitToggle(false, 800, "left", false))
        // フローティング中も同様
        assertEquals(SizeAdjust.SplitToggle(true, false, true, true), SizeAdjust.splitToggle(true, 800, "off", true))
        // 分割が効いているときに押せばOFF (作り直し不要)
        assertEquals(SizeAdjust.SplitToggle(false, false, false, false), SizeAdjust.splitToggle(true, 800, "off", false))
        // 通常時に押せばON
        assertEquals(SizeAdjust.SplitToggle(true, false, false, false), SizeAdjust.splitToggle(false, 800, "off", false))
        // 全幅モードは片手中でも分割が効くため、片手を解除せず設定だけ反転する
        assertEquals(SizeAdjust.SplitToggle(false, false, false, false), SizeAdjust.splitToggle(true, 800, "right", false, fullWidthMode = true))
        assertEquals(SizeAdjust.SplitToggle(true, false, false, false), SizeAdjust.splitToggle(false, 800, "left", false, fullWidthMode = true))
        // フローティング中は全幅モードでも解除して分割を効かせる
        assertEquals(SizeAdjust.SplitToggle(true, false, true, true), SizeAdjust.splitToggle(true, 800, "off", true, fullWidthMode = true))
        // 狭い画面では設定の反転のみで片手・フローティングは維持
        assertEquals(SizeAdjust.SplitToggle(false, false, false, false), SizeAdjust.splitToggle(true, 400, "right", false))
        assertEquals(SizeAdjust.SplitToggle(true, false, false, false), SizeAdjust.splitToggle(false, 400, "off", true))
        // しきい値設定: 下げれば400dpでも「広い画面」として片手を解除し、上げれば800dpでも反転のみ
        assertEquals(SizeAdjust.SplitToggle(true, true, false, true),
            SizeAdjust.splitToggle(true, 400, "right", false, splitMinWidthDp = 300))
        assertEquals(SizeAdjust.SplitToggle(false, false, false, false),
            SizeAdjust.splitToggle(true, 800, "right", false, splitMinWidthDp = 900))
    }

    @Test fun dragValueClamps() {
        // 高さ: 上ドラッグ (負の差分を反転して渡す前提) で増え、80〜130で丸まる
        assertEquals(110, SizeAdjust.dragValue(100, 20f, 2f, 80, 130))
        assertEquals(130, SizeAdjust.dragValue(100, 200f, 2f, 80, 130))
        assertEquals(80, SizeAdjust.dragValue(100, -200f, 2f, 80, 130))
        assertEquals(100, SizeAdjust.dragValue(100, 0f, 2f, 80, 130))
        // ギャップ10〜70 (上限70%は和之さん指示 2026-12-29)・幅60〜100
        assertEquals(70, SizeAdjust.dragValue(20, 400f, 4f, Settings.GAP_MIN, Settings.GAP_MAX))
        assertEquals(35, SizeAdjust.dragValue(20, 60f, 4f, Settings.GAP_MIN, Settings.GAP_MAX))
        assertEquals(60, SizeAdjust.dragValue(100, -400f, 4f, 60, 100))
    }
}
