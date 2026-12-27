package com.shunti.japaneseime

/**
 * 分割キーボードの幾何と実効幅 (純粋関数。設計: shunti-split-design-20261227)。
 * 有効条件は設定ONかつ画面幅600dp超。優先順位は フローティング ＞ 片手 ＞ 分割 ＞ 幅%寄せ。
 * QWERTY・記号・絵文字は幅%寄せに対して常に全幅 (片手・フローティングは維持)。
 */
object SplitGeometry {
    const val SPLIT_MIN_WIDTH_DP = 600   // これを超えたら分割 (600ちょうどは分割なし)
    const val GAP_DEFAULT_PERCENT = 20   // 中央ギャップ既定 (全幅に対する%、10〜35で可変)

    enum class Mode { FLICK, QWERTY, GODAN, SYMBOL, EMOJI, MENU, VOICE }

    /** 塊の実効幅。widthPercent/offsetPercent は画面に対する%、split はこのモードで左右分割するか */
    data class EffectiveWidth(val widthPercent: Int, val offsetPercent: Int, val split: Boolean)

    /** 分割の前提が揃っているか (片手・フローティング中は分割しない。設定値は保持) */
    fun splitEligible(splitKeyboard: Boolean, screenWidthDp: Int, oneHanded: String, floating: Boolean): Boolean =
        splitKeyboard && screenWidthDp > SPLIT_MIN_WIDTH_DP && oneHanded == "off" && !floating

    fun effectiveWidth(
        mode: Mode,
        splitKeyboard: Boolean,
        screenWidthDp: Int,
        widthPercent: Int,
        offsetPercent: Int,
        oneHanded: String,
        floating: Boolean,
        oneHandWidthPercent: Int = Settings.ONE_HAND_PERCENT,
        floatWidthPercent: Int = Settings.FLOAT_PERCENT,
    ): EffectiveWidth {
        if (floating) return EffectiveWidth(floatWidthPercent.coerceIn(Settings.WIDTH_MIN, 100), 50, false)
        if (oneHanded != "off") return EffectiveWidth(oneHandWidthPercent.coerceIn(Settings.WIDTH_MIN, 100), if (oneHanded == "left") 0 else 100, false)
        if (splitEligible(splitKeyboard, screenWidthDp, oneHanded, floating)) {
            // 分割が効く画面では塊は全幅。左右に分けるのはフリック・QWERTY・⚙メニュー (GODAN・パレット・音声は全幅のまま)
            // 片手・フローティング中は上の分岐で塊ごと寄せ・窓内になるので、メニューもキーボードと同じ側に寄る
            return EffectiveWidth(100, 50, mode == Mode.FLICK || mode == Mode.QWERTY || mode == Mode.MENU)
        }
        if (mode == Mode.QWERTY || mode == Mode.SYMBOL || mode == Mode.EMOJI) return EffectiveWidth(100, 50, false)
        return EffectiveWidth(widthPercent, offsetPercent, false)
    }

    // ---------------------------------------------------------------- フリック (5列 → 8列+ギャップ)
    // 分割時は左ブロック4列 + ギャップ + 右ブロック4列。表示列0..7のうち中央3列 (1..3と4..6) が重複。
    // ギャップ割合 g (全幅比) に対して列幅は (1-g)/8、左右ブロックは各 (1-g)/2
    private fun gapFraction(gapPercent: Int): Float = gapPercent.coerceIn(Settings.GAP_MIN, Settings.GAP_MAX) / 100f

    /** 表示列の左端 (全幅に対する割合) */
    fun flickColumnLeft(col: Int, split: Boolean, gapPercent: Int = GAP_DEFAULT_PERCENT): Float {
        if (!split) return col / 5f
        val g = gapFraction(gapPercent)
        val colW = (1f - g) / 8f
        return if (col <= 3) col * colW else (1f - g) / 2f + g + (col - 4) * colW
    }

    /** 表示列の幅 (全幅に対する割合) */
    fun flickColumnWidth(split: Boolean, gapPercent: Int = GAP_DEFAULT_PERCENT): Float =
        if (!split) 1f / 5f else (1f - gapFraction(gapPercent)) / 8f

    /** x (全幅に対する割合) から表示列。ギャップ内・範囲外は null (隣キーを発火させない) */
    fun flickColumnAt(xFraction: Float, split: Boolean, gapPercent: Int = GAP_DEFAULT_PERCENT): Int? {
        if (xFraction < 0f || xFraction >= 1f) return null
        if (!split) return (xFraction * 5).toInt().coerceIn(0, 4)
        val g = gapFraction(gapPercent)
        val block = (1f - g) / 2f
        val colW = (1f - g) / 8f
        return when {
            xFraction < block -> (xFraction / colW).toInt().coerceIn(0, 3)
            xFraction < block + g -> null   // ギャップ (デッドゾーン)
            else -> 4 + ((xFraction - block - g) / colW).toInt().coerceIn(0, 3)
        }
    }

    /** 表示列 → 論理列 (0=左機能、1..3=中央、4=右機能)。重複列は同じ論理列を指す */
    fun flickLogicalCol(displayCol: Int, split: Boolean): Int = when {
        !split -> displayCol
        displayCol == 0 -> 0
        displayCol == 7 -> 4
        displayCol in 1..3 -> displayCol
        else -> displayCol - 3
    }

    // ---------------------------------------------------------------- ⚙メニュー分割
    // タイルは4列のまま、中央2列の間にギャップを入れて左右ブロック (各2列) に振り分ける。
    // クリップボードは左右2列 (左→右の順に並べ、スクロールは共通)。ギャップには何も置かない。

    /** メニューの左右ブロック1つ分の幅 (全幅に対する割合)。非分割は全幅 */
    fun menuBlockWidth(split: Boolean, gapPercent: Int = GAP_DEFAULT_PERCENT): Float =
        if (!split) 1f else (1f - gapFraction(gapPercent)) / 2f

    /** タイル列 (0..3) の左端 (全幅に対する割合) */
    fun menuColumnLeft(col: Int, split: Boolean, gapPercent: Int = GAP_DEFAULT_PERCENT): Float {
        if (!split) return col / 4f
        val colW = menuColumnWidth(true, gapPercent)
        return col * colW + if (col >= 2) gapFraction(gapPercent) else 0f
    }

    /** タイル列の幅 (全幅に対する割合) */
    fun menuColumnWidth(split: Boolean, gapPercent: Int = GAP_DEFAULT_PERCENT): Float =
        if (!split) 1f / 4f else (1f - gapFraction(gapPercent)) / 4f

    /** クリップボード列 (分割時0=左・1=右、非分割は0のみ) の左端 (全幅に対する割合) */
    fun menuClipColumnLeft(col: Int, split: Boolean, gapPercent: Int = GAP_DEFAULT_PERCENT): Float =
        if (!split || col == 0) 0f else menuBlockWidth(true, gapPercent) + gapFraction(gapPercent)

    /** クリップボード列の幅 (全幅に対する割合) */
    fun menuClipColumnWidth(split: Boolean, gapPercent: Int = GAP_DEFAULT_PERCENT): Float = menuBlockWidth(split, gapPercent)

    // ---------------------------------------------------------------- QWERTY分割
    /** キー1つ分。action="gap" は中央ギャップ (描かず、当たり判定にも入れない) */
    data class KeySpec(val label: String, val action: String, val weight: Float)

    /** 分割QWERTYの総weight。キー部10 + ギャップ (全幅比gで 10g/(1-g))。既定20%で12.5 */
    fun qwertySplitTotal(gapPercent: Int = GAP_DEFAULT_PERCENT): Float {
        val g = gapFraction(gapPercent)
        return 10f / (1f - g)
    }
    const val QWERTY_SPLIT_TOTAL = 12.5f   // 既定20%のときの総weight (互換用)

    /**
     * 分割QWERTYの行 (最下段を基準格子にする)。数字・文字は1ずつ、g・vは左右重複、
     * かなのーは l と列を分け合う。下段の空白が中央を跨いで残りを埋める。全行のweight合計は同じ。
     */
    fun qwertySplitRows(kana: Boolean, modeLabel: String, spaceLabel: String, enterLabel: String, shiftLabel: String, gapPercent: Int = GAP_DEFAULT_PERCENT): List<List<KeySpec>> {
        fun letters(s: String) = s.map { KeySpec(it.toString(), "char:$it", 1f) }
        fun gap() = KeySpec("", "gap", qwertySplitTotal(gapPercent) - 10f)
        val row2Right = if (kana) {
            letters("ghjk") + KeySpec("l", "char:l", 0.5f) + KeySpec("ー", "char:-", 0.5f)
        } else letters("ghjkl")
        return listOf(
            letters("12345").map { KeySpec(it.label, "digit:${it.label}", 1f) } + gap() + letters("67890").map { KeySpec(it.label, "digit:${it.label}", 1f) },
            letters("qwert") + gap() + letters("yuiop"),
            letters("asdfg") + gap() + row2Right,
            listOf(KeySpec(shiftLabel, "shift", 1.5f)) + "zxcv".map { KeySpec(it.toString(), "char:$it", 0.875f) } + gap() +
                "vbnm".map { KeySpec(it.toString(), "char:$it", 0.875f) } + KeySpec("⌫", "del", 1.5f),
            listOf(
                KeySpec(modeLabel, "mode", 1.5f),
                KeySpec("記号", "symbol", 1.05f),
                KeySpec(if (kana) "、" else ",", "punct:" + if (kana) "、" else ",", 1.05f),
                KeySpec(spaceLabel, "space", qwertySplitTotal(gapPercent) - 8.05f),   // 空白が差分連動して全行の合計を揃える
                KeySpec("◀", "left", 0.95f),
                KeySpec("▶", "right", 0.95f),
                KeySpec(if (kana) "。" else ".", "punct:" + if (kana) "。" else ".", 1.05f),
                KeySpec(enterLabel, "enter", 1.5f),
            ),
        )
    }
}
