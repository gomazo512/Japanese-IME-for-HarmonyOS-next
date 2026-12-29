package com.shunti.japaneseime

/**
 * サイズ調整・画面×向き別記憶の純粋関数 (設計 shunti-size-adjust-design-20261227)。
 * 画面クラスは短辺600dp固定: カバー=短辺600dp以下、メイン=601dp以上。
 * 短辺で見るので、カバー画面を横向きにしてもメイン画面とは混ざらない。
 * 分割のしきい値設定とは別で、しきい値を変えても画面別記憶は入れ替わらない。
 * 高さ・幅・位置・分割ギャップ・フローティング位置は
 * カバー/メイン × 縦向き/横向き の4通りで別々に記憶する。
 * 向き別値が無ければ従来の画面別キー、それも無ければ共通キーへフォールバックする
 * (既存の画面別値は、両向きの初期値としてそのまま引き継がれる)。
 */
object SizeAdjust {
    enum class ScreenClass { COVER, MAIN }
    enum class OrientationClass { PORTRAIT, LANDSCAPE }

    /** サイズ記憶の単位: 画面 × 向き */
    data class Profile(val screen: ScreenClass, val orientation: OrientationClass)

    /** 短辺 (smallestScreenWidthDp) で判定する。未定義 (0以下) のときだけ画面幅で代用する */
    fun screenClass(smallestScreenWidthDp: Int, screenWidthDp: Int = smallestScreenWidthDp): ScreenClass {
        val w = if (smallestScreenWidthDp > 0) smallestScreenWidthDp else screenWidthDp
        return if (w > SplitGeometry.SPLIT_MIN_WIDTH_DP) ScreenClass.MAIN else ScreenClass.COVER
    }

    fun profile(smallestScreenWidthDp: Int, screenWidthDp: Int, landscape: Boolean): Profile = Profile(
        screenClass(smallestScreenWidthDp, screenWidthDp),
        if (landscape) OrientationClass.LANDSCAPE else OrientationClass.PORTRAIT,
    )

    fun screenLabel(sc: ScreenClass): String = if (sc == ScreenClass.MAIN) "メイン画面" else "カバー画面"
    fun orientationLabel(o: OrientationClass): String = if (o == OrientationClass.LANDSCAPE) "横向き" else "縦向き"
    fun profileLabel(p: Profile): String = "${screenLabel(p.screen)}・${orientationLabel(p.orientation)}"

    /** 向き別キー (例 heightPercent_cover_portrait)。書き込みはこのキーだけ */
    fun key(base: String, p: Profile): String =
        base + (if (p.screen == ScreenClass.MAIN) "_main" else "_cover") +
            (if (p.orientation == OrientationClass.LANDSCAPE) "_landscape" else "_portrait")

    /** 従来の画面別キー (例 heightPercent_cover)。読み取りのフォールバック専用で、以後書かない */
    fun legacyKey(base: String, sc: ScreenClass): String = base + if (sc == ScreenClass.MAIN) "_main" else "_cover"

    /** 向き別値 → 従来の画面別値 → 共通値 → 既定値 の順に拾う */
    fun resolve(specific: Int?, legacy: Int?, common: Int?, default: Int): Int =
        specific ?: legacy ?: common ?: default
    fun resolve(specific: Float?, legacy: Float?, common: Float?, default: Float): Float =
        specific ?: legacy ?: common ?: default

    // ---------------------------------------------------------------- 調整バーのドラッグ
    enum class WidthHandle { CENTRAL, ONE_HAND, FLOATING, DISABLED_FULL }

    /**
     * 幅ハンドルの意味。フローティング中はフローティング幅 (30〜100%)、片手中の通常モードは片手幅 (20〜100%)。
     * 片手除外がオンのQWERTY・?123と記号・絵文字は片手幅にせず、分割しているときだけ中央幅にする。
     * タブレット除外がオンのQWERTY・?123は分割しないため中央幅にしない。
     * 非分割かつ片手オフは100%固定で無効、全幅固定のモードと分割画面の非分割モードは無効。
     * [splitEligible] はモード込みの分割可否 (SplitGeometry.splitEligibleForMode) を渡す前提。
     */
    fun widthHandle(mode: SplitGeometry.Mode, splitEligible: Boolean, oneHanded: String, floating: Boolean,
                    oneHandExcludeQwertyNumSymbol: Boolean = false,
                    tabletExcludeQwertyNumSymbol: Boolean = false): WidthHandle = when {
        floating -> WidthHandle.FLOATING
        SplitGeometry.fullWidthMode(mode, oneHandExcludeQwertyNumSymbol) ->
            if (splitEligible && SplitGeometry.qwertyNumSymbolMode(mode) && !tabletExcludeQwertyNumSymbol)
                WidthHandle.CENTRAL else WidthHandle.DISABLED_FULL
        oneHanded != "off" -> WidthHandle.ONE_HAND
        SplitGeometry.qwertyNumSymbolMode(mode) && tabletExcludeQwertyNumSymbol -> WidthHandle.DISABLED_FULL
        splitEligible && (mode == SplitGeometry.Mode.FLICK || mode == SplitGeometry.Mode.QWERTY || mode == SplitGeometry.Mode.NUMSYMBOL || mode == SplitGeometry.Mode.TEMPLATE) -> WidthHandle.CENTRAL
        splitEligible -> WidthHandle.DISABLED_FULL
        else -> WidthHandle.DISABLED_FULL
    }

    /** 分割ボタンを押したときの遷移。rebuild は塊の置き方 (片手の空き側・フローティング窓) が変わるため作り直しが要る */
    data class SplitToggle(val splitKeyboard: Boolean, val clearOneHanded: Boolean, val clearFloating: Boolean, val rebuild: Boolean)

    /**
     * 分割ON/OFFの切り替え。広い画面で片手・フローティングに分割が抑えられているときは、
     * 単に設定を反転せず、片手・フローティングを解除して分割を実際に効かせる
     * (表示は「分割 ON」なのに効いていない状態で押したら、効くようにするのが意図に沿う)。
     * 分割が効いているときに押せばOFF、狭い画面では設定の反転のみ (片手・フローティングは維持)。
     * 全幅モード (記号・絵文字、片手除外がオンのQWERTY・?123) は片手中でも全幅のため、片手は解除せず設定だけ反転する。
     */
    fun splitToggle(splitKeyboard: Boolean, screenWidthDp: Int, oneHanded: String, floating: Boolean, fullWidthMode: Boolean = false,
                    splitMinWidthDp: Int = SplitGeometry.SPLIT_MIN_WIDTH_DP): SplitToggle {
        val wide = screenWidthDp > SplitGeometry.clampSplitMinWidth(splitMinWidthDp)
        val suppressed = wide && (floating || (oneHanded != "off" && !fullWidthMode))
        return when {
            suppressed -> SplitToggle(true, clearOneHanded = oneHanded != "off", clearFloating = floating, rebuild = true)
            splitKeyboard -> SplitToggle(false, clearOneHanded = false, clearFloating = false, rebuild = false)
            else -> SplitToggle(true, clearOneHanded = false, clearFloating = false, rebuild = false)
        }
    }

    /** ドラッグ量 (dp) から値へ。perPercentDp = 1%動かすのに要るドラッグ量。範囲で丸める */
    fun dragValue(start: Int, deltaDp: Float, perPercentDp: Float, min: Int, max: Int): Int =
        (start + Math.round(deltaDp / perPercentDp)).coerceIn(min, max)
}
