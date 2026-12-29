package com.shunti.japaneseime

/**
 * フリック補助文字 (キーの上下左右に出す小さい字) の文字サイズ。
 * 10dp では小さすぎて見えないとの実機報告 (2026-12-29) で 12dp にした。
 *
 * 被り防止 (同日指示): 補助文字は中心から横 0.34・縦 0.32 (ターン印は 0.38・0.36)
 * の位置に出るため、キー矩形の 0.30 倍を上限にしてキー境界からはみ出さないようにする。
 * 基準キー (描画矩形 66x61dp) では上限 18.3dp なので 12dp のまま。
 * 中央の字との間隔は fitScale の下限と合わせてテストで担保する
 * (幅 30% の片手でも中央・補助同士・境界が被らない)。
 */
object FlickHintTextSize {

    /** 基準キーでの補助文字サイズ (dp) */
    const val BASE_DP = 12f

    /**
     * [dp] は密度、[scale] はキー寸法に合わせた縮小率 (fitScale)、
     * [keyW]・[keyH] はキー描画矩形 (px)。矩形が分からない初期表示では上限なし。
     */
    fun px(dp: Float, scale: Float, keyW: Float = Float.MAX_VALUE, keyH: Float = Float.MAX_VALUE): Float =
        minOf(BASE_DP * dp * scale, 0.30f * keyW, 0.30f * keyH)

    /** 機能キー表示 (あA1・改行・取消・空白など。従来 13dp を 2026-12-29 に拡大) */
    const val SIDE_DP = 15f

    /** 矢印表示 (◀▶・↔。従来 22dp を同日に拡大) */
    const val ARROW_DP = 26f

    /**
     * 機能キー表示の textSize。最も長い あA1 (送り幅約 2.2em) がキー幅に収まり、
     * 字形高さ (約 0.95em) がキー高の半分を超えない上限を掛ける。
     */
    fun sidePx(dp: Float, scale: Float, keyW: Float = Float.MAX_VALUE, keyH: Float = Float.MAX_VALUE): Float =
        minOf(SIDE_DP * dp * scale, keyW / 2.4f, 0.50f * keyH)

    /** 矢印表示の textSize。キー矩形の 0.60 倍を上限にして境界に被らないようにする */
    fun arrowPx(dp: Float, scale: Float, keyW: Float = Float.MAX_VALUE, keyH: Float = Float.MAX_VALUE): Float =
        minOf(ARROW_DP * dp * scale, 0.60f * keyW, 0.60f * keyH)
}
