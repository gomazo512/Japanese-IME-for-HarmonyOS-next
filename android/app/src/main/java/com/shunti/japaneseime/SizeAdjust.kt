package com.shunti.japaneseime

/**
 * サイズ調整・画面別記憶の純粋関数 (設計 shunti-size-adjust-design-20261227)。
 * 画面クラスは分割境界と一致: カバー=画面幅600dp以下、メイン=601dp以上。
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
    enum class WidthHandle { CENTRAL, WIDTH, DISABLED_FULL, DISABLED_FIXED }

    /**
     * 幅ハンドルの意味。分割有効時のフリック/QWERTYは中央幅 (ギャップ)、
     * 非分割の通常モードは幅%、QWERTY・記号・絵文字 (全幅固定) と分割画面の非分割モードは無効、
     * 片手・フローティング中は幅固定のため無効。
     */
    fun widthHandle(mode: SplitGeometry.Mode, splitEligible: Boolean, oneHanded: String, floating: Boolean): WidthHandle = when {
        floating || oneHanded != "off" -> WidthHandle.DISABLED_FIXED
        splitEligible && (mode == SplitGeometry.Mode.FLICK || mode == SplitGeometry.Mode.QWERTY) -> WidthHandle.CENTRAL
        splitEligible -> WidthHandle.DISABLED_FULL
        mode == SplitGeometry.Mode.QWERTY || mode == SplitGeometry.Mode.SYMBOL || mode == SplitGeometry.Mode.EMOJI -> WidthHandle.DISABLED_FULL
        else -> WidthHandle.WIDTH
    }

    /** ドラッグ量 (dp) から値へ。perPercentDp = 1%動かすのに要るドラッグ量。範囲で丸める */
    fun dragValue(start: Int, deltaDp: Float, perPercentDp: Float, min: Int, max: Int): Int =
        (start + Math.round(deltaDp / perPercentDp)).coerceIn(min, max)
}
