package com.shunti.japaneseime

/**
 * サイズ調整・画面別記憶の純粋関数 (設計 shunti-size-adjust-design-20261227)。
 * 画面クラスは600dp固定: カバー=画面幅600dp以下、メイン=601dp以上。
 * 分割のしきい値設定とは別で、しきい値を変えても画面別記憶は入れ替わらない。
 * 高さ・幅・位置・分割ギャップ・フローティング位置は画面別に記憶し、
 * 画面固有値が無ければ従来の共通キーへフォールバックする。
 */
object SizeAdjust {
    enum class ScreenClass { COVER, MAIN }

    fun screenClass(screenWidthDp: Int): ScreenClass =
        if (screenWidthDp > SplitGeometry.SPLIT_MIN_WIDTH_DP) ScreenClass.MAIN else ScreenClass.COVER

    fun screenLabel(sc: ScreenClass): String = if (sc == ScreenClass.MAIN) "メイン画面" else "カバー画面"

    /** 画面固有キー (例 heightPercent_cover)。共通キーは以後書かない */
    fun key(base: String, sc: ScreenClass): String = base + if (sc == ScreenClass.MAIN) "_main" else "_cover"

    /** 固有値があればそれ、無ければ共通値、それも無ければ既定値 */
    fun resolve(specific: Int?, common: Int?, default: Int): Int = specific ?: common ?: default
    fun resolve(specific: Float?, common: Float?, default: Float): Float = specific ?: common ?: default

    // ---------------------------------------------------------------- 調整バーのドラッグ
    enum class WidthHandle { CENTRAL, ONE_HAND, FLOATING, DISABLED_FULL }

    /**
     * 幅ハンドルの意味。フローティング中はフローティング幅 (60〜100%)、片手中の通常モードは片手幅 (35〜100%)。
     * 片手中でも全幅のQWERTY・記号・絵文字は片手幅にせず、分割有効時のフリック/QWERTYは中央幅 (ギャップ)、
     * 非分割かつ片手オフは100%固定で無効、
     * QWERTY・記号・絵文字 (全幅固定) と分割画面の非分割モードは無効。
     */
    fun widthHandle(mode: SplitGeometry.Mode, splitEligible: Boolean, oneHanded: String, floating: Boolean): WidthHandle = when {
        floating -> WidthHandle.FLOATING
        SplitGeometry.fullWidthMode(mode) ->
            if (splitEligible && mode == SplitGeometry.Mode.QWERTY) WidthHandle.CENTRAL else WidthHandle.DISABLED_FULL
        oneHanded != "off" -> WidthHandle.ONE_HAND
        splitEligible && mode == SplitGeometry.Mode.FLICK -> WidthHandle.CENTRAL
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
     * 全幅モード (QWERTY・記号・絵文字) は片手中でも全幅・分割が効くため、片手は解除せず設定だけ反転する。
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
