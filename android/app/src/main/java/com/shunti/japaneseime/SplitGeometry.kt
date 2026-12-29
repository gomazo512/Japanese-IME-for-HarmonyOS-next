package com.shunti.japaneseime

/**
 * 分割キーボードの幾何と実効幅 (純粋関数。設計: shunti-split-design-20261227)。
 * 有効条件は設定ONかつ画面幅がしきい値 (既定600dp、設定で変更可) 超。優先順位は フローティング ＞ 片手 ＞ 分割。
 * 画面別記憶の画面クラス境界 (600dp) はしきい値と別で固定する (しきい値を変えても記憶が入れ替わらないため)。
 * 非分割かつ片手オフ (フローティング以外) は全モード100%固定。記号・絵文字は片手に対しても常に全幅。
 * QWERTY・?123 (NUMSYMBOL、数字パッドとQWERTY枠記号配列の両方) は、既定では片手モードに寄り、
 * タブレットモード (分割) では分割する。設定「片手モードでQWERTYキー及び?123キーは除外する」が
 * オンなら片手中も幅100%、設定「タブレットモードでQWERTYキー及び?123キーは除外する」がオンなら
 * 分割せず幅100%にする (どちらも既定オフ。和之さん指示 2026-12-29)。
 * 両方オンなら幅100%・非分割。片手除外だけオンで分割条件を満たせば、全幅の中で分割する。
 * フローティングは窓の移動・大きさ自体に意味があるため全モードで維持する。
 */
object SplitGeometry {
    const val SPLIT_MIN_WIDTH_DP = 600   // しきい値の既定。これを超えたら分割 (ちょうどは分割なし)
    const val SPLIT_MIN_WIDTH_MIN = 300  // しきい値設定の下限 (dp)
    const val SPLIT_MIN_WIDTH_MAX = 1000 // しきい値設定の上限 (dp)

    /** しきい値設定を範囲に丸める */
    fun clampSplitMinWidth(dp: Int): Int = dp.coerceIn(SPLIT_MIN_WIDTH_MIN, SPLIT_MIN_WIDTH_MAX)
    const val GAP_DEFAULT_PERCENT = 20   // 中央ギャップ既定 (全幅に対する%、10〜70で可変)

    enum class Mode { FLICK, QWERTY, NUMSYMBOL, GODAN, SYMBOL, EMOJI, MENU, VOICE, TEMPLATE }

    /** 塊の実効幅。widthPercent/offsetPercent は画面に対する%、split はこのモードで左右分割するか */
    data class EffectiveWidth(val widthPercent: Int, val offsetPercent: Int, val split: Boolean)

    /**
     * 塊の幅の分母にする可用幅 (px)。表示全体の幅ではなく IME 窓の実幅から左右の余白
     * (横向きのナビゲーションバー・カットアウト分) を引いたもの。窓が既にそれらを避けて
     * 置かれる端末では root 幅自体が狭く余白は0、edge-to-edge で窓が全面なら余白が入る。
     * どちらでもこの式で正しくなる (表示幅から insets を引く式と混ぜると二重引きになる)。
     * root 未レイアウト (幅0) のときだけ表示幅から余白を引いた暫定値を使う。
     */
    fun availableWidth(rootWidth: Int, padLeft: Int, padRight: Int, displayWidth: Int): Int {
        val base = if (rootWidth > 0) rootWidth else displayWidth
        return (base - padLeft - padRight).coerceAtLeast(0)
    }

    /** 辺ごとの余白。ナビゲーションバーとカットアウトは重なるので合計せず大きい方を取る */
    fun sideInset(nav: Int, cutout: Int): Int = maxOf(nav, cutout).coerceAtLeast(0)

    /** 分割の前提が揃っているか (片手・フローティング中は分割しない。設定値は保持) */
    fun splitEligible(splitKeyboard: Boolean, screenWidthDp: Int, oneHanded: String, floating: Boolean,
                      splitMinWidthDp: Int = SPLIT_MIN_WIDTH_DP): Boolean =
        splitKeyboard && screenWidthDp > clampSplitMinWidth(splitMinWidthDp) && oneHanded == "off" && !floating

    /** QWERTY・?123配列か。2つの除外設定の対象はこの2モードだけ */
    fun qwertyNumSymbolMode(mode: Mode): Boolean = mode == Mode.QWERTY || mode == Mode.NUMSYMBOL

    /**
     * 片手によらず全幅にするモード。記号・絵文字は常に全幅。
     * QWERTY・?123は設定「片手モードでQWERTYキー及び?123キーは除外する」
     * ([oneHandExcludeQwertyNumSymbol]、既定オフ) がオンのときだけ全幅で、オフでは片手に寄る。
     * ⚙メニュー・フリック・GODAN・音声・定型文は片手に寄る。
     */
    fun fullWidthMode(mode: Mode, oneHandExcludeQwertyNumSymbol: Boolean = false): Boolean = when (mode) {
        Mode.SYMBOL, Mode.EMOJI -> true
        Mode.QWERTY, Mode.NUMSYMBOL -> oneHandExcludeQwertyNumSymbol
        else -> false
    }

    /**
     * モード込みの分割可否。タブレット除外設定 ([tabletExcludeQwertyNumSymbol]、既定オフ) が
     * オンならQWERTY・?123は分割しない。片手除外で全幅のモードは片手中でも分割でき、
     * フローティング中はどのモードも分割しない。
     */
    fun splitEligibleForMode(mode: Mode, splitKeyboard: Boolean, screenWidthDp: Int, oneHanded: String, floating: Boolean,
                             splitMinWidthDp: Int = SPLIT_MIN_WIDTH_DP,
                             oneHandExcludeQwertyNumSymbol: Boolean = false,
                             tabletExcludeQwertyNumSymbol: Boolean = false): Boolean =
        !(qwertyNumSymbolMode(mode) && tabletExcludeQwertyNumSymbol) &&
            splitEligible(splitKeyboard, screenWidthDp,
                if (fullWidthMode(mode, oneHandExcludeQwertyNumSymbol)) "off" else oneHanded, floating, splitMinWidthDp)

    /** ⚙メニューの分割タイル表示。active は実際に分割が効いているときだけ */
    data class MenuSplitTile(val active: Boolean, val label: String)

    /**
     * 分割タイルは設定値でなく実効状態を表示する。片手・フローティング・狭い画面では
     * 設定を保持したままオフ表示にし、片手と分割が両方オン表示にならないようにする。
     * 片手除外がオンでタブレット除外がオフのときだけ、片手中もQWERTY・?123は分割される旨を
     * ラベルに出す。タイルを押せば片手・フローティングを解除して分割を効かせ、狭い画面では設定の反転のみ。
     */
    fun menuSplitTile(splitKeyboard: Boolean, screenWidthDp: Int, oneHanded: String, floating: Boolean,
                      splitMinWidthDp: Int = SPLIT_MIN_WIDTH_DP,
                      oneHandExcludeQwertyNumSymbol: Boolean = false,
                      tabletExcludeQwertyNumSymbol: Boolean = false): MenuSplitTile = when {
        !splitKeyboard -> MenuSplitTile(false, "分割")
        splitEligible(splitKeyboard, screenWidthDp, oneHanded, floating, splitMinWidthDp) -> MenuSplitTile(true, "分割")
        screenWidthDp <= clampSplitMinWidth(splitMinWidthDp) -> MenuSplitTile(false, "分割 (メインのみ)")
        floating -> MenuSplitTile(false, "分割 (保留)")
        oneHanded != "off" -> MenuSplitTile(false,
            if (oneHandExcludeQwertyNumSymbol && !tabletExcludeQwertyNumSymbol) "分割 (QWERTY・?123のみ)" else "分割")
        else -> MenuSplitTile(false, "分割")
    }

    fun effectiveWidth(
        mode: Mode,
        splitKeyboard: Boolean,
        screenWidthDp: Int,
        oneHanded: String,
        floating: Boolean,
        oneHandWidthPercent: Int = Settings.ONE_HAND_PERCENT,
        floatWidthPercent: Int = Settings.FLOAT_PERCENT,
        splitMinWidthDp: Int = SPLIT_MIN_WIDTH_DP,
        oneHandExcludeQwertyNumSymbol: Boolean = false,
        tabletExcludeQwertyNumSymbol: Boolean = false,
    ): EffectiveWidth {
        if (floating) return EffectiveWidth(floatWidthPercent.coerceIn(Settings.WIDTH_MIN, 100), 50, false)
        if (fullWidthMode(mode, oneHandExcludeQwertyNumSymbol)) {
            // 片手設定は保持したまま全幅。かなフリックへ戻れば片手が復帰する。
            // タブレット除外がオンなら分割せず、オフで分割条件を満たせば全幅の中で分割する
            val split = qwertyNumSymbolMode(mode) &&
                splitEligibleForMode(mode, splitKeyboard, screenWidthDp, oneHanded, floating, splitMinWidthDp,
                    oneHandExcludeQwertyNumSymbol, tabletExcludeQwertyNumSymbol)
            return EffectiveWidth(100, 50, split)
        }
        if (oneHanded != "off") return EffectiveWidth(oneHandWidthPercent.coerceIn(Settings.ONE_HAND_WIDTH_MIN, 100), if (oneHanded == "left") 0 else 100, false)
        if (splitEligible(splitKeyboard, screenWidthDp, oneHanded, floating, splitMinWidthDp)) {
            // 分割が効く画面では塊は全幅。左右に分けるのはフリック・⚙メニュー・定型文一覧と、
            // タブレット除外がオフのQWERTY・?123 (GODAN・音声は全幅のまま)
            // 片手・フローティング中は上の分岐で塊ごと寄せ・窓内になるので、メニューもキーボードと同じ側に寄る
            val split = mode == Mode.FLICK || mode == Mode.MENU || mode == Mode.TEMPLATE ||
                (qwertyNumSymbolMode(mode) && !tabletExcludeQwertyNumSymbol)
            return EffectiveWidth(100, 50, split)
        }
        // 非分割かつ片手オフは100%固定 (幅調整なし。和之さん指示 2026-12-27)
        return EffectiveWidth(100, 50, false)
    }

    // ---------------------------------------------------------------- フリック (5列 → 8列+ギャップ、左数字は10列+ギャップ)
    // 分割時は左ブロック4列 + ギャップ + 右ブロック4列。表示列0..7のうち中央3列 (1..3と4..6) が重複。
    // 左数字時は左右とも5列 (左=左機能+数字3+括弧、右=機能+かな3+右機能)。中央ギャップは現行のまま、キー幅を狭めて収める。
    // ギャップ割合 g (全幅比) に対して列幅は (1-g)/列数、左右ブロックは各 (1-g)/2
    private fun gapFraction(gapPercent: Int): Float = gapPercent.coerceIn(Settings.GAP_MIN, Settings.GAP_MAX) / 100f

    /**
     * 左数字時の実効中央幅 (%)。中央ギャップは現行設定 (10〜70%、既定20%) のままで狭めず、
     * 左右5列化の分はキー幅を狭めて収める。
     */
    fun leftNumberGapPercent(gapPercent: Int): Int =
        gapPercent.coerceIn(Settings.GAP_MIN, Settings.GAP_MAX)

    private fun flickGapFraction(gapPercent: Int, leftNumber: Boolean): Float =
        if (leftNumber) leftNumberGapPercent(gapPercent) / 100f else gapFraction(gapPercent)

    private fun flickColsPerBlock(leftNumber: Boolean): Int = if (leftNumber) 5 else 4

    /** 表示列の左端 (全幅に対する割合) */
    fun flickColumnLeft(col: Int, split: Boolean, gapPercent: Int = GAP_DEFAULT_PERCENT, leftNumber: Boolean = false): Float {
        if (!split) return col / 5f
        val perBlock = flickColsPerBlock(leftNumber)
        val g = flickGapFraction(gapPercent, leftNumber)
        val colW = (1f - g) / (perBlock * 2)
        return if (col < perBlock) col * colW else (1f - g) / 2f + g + (col - perBlock) * colW
    }

    /** 表示列の幅 (全幅に対する割合) */
    fun flickColumnWidth(split: Boolean, gapPercent: Int = GAP_DEFAULT_PERCENT, leftNumber: Boolean = false): Float =
        if (!split) 1f / 5f else (1f - flickGapFraction(gapPercent, leftNumber)) / (flickColsPerBlock(leftNumber) * 2)

    /** x (全幅に対する割合) から表示列。ギャップ内・範囲外は null (隣キーを発火させない) */
    fun flickColumnAt(xFraction: Float, split: Boolean, gapPercent: Int = GAP_DEFAULT_PERCENT, leftNumber: Boolean = false): Int? {
        if (xFraction < 0f || xFraction >= 1f) return null
        if (!split) return (xFraction * 5).toInt().coerceIn(0, 4)
        val perBlock = flickColsPerBlock(leftNumber)
        val g = flickGapFraction(gapPercent, leftNumber)
        val block = (1f - g) / 2f
        val colW = (1f - g) / (perBlock * 2)
        return when {
            xFraction < block -> (xFraction / colW).toInt().coerceIn(0, perBlock - 1)
            xFraction < block + g -> null   // ギャップ (デッドゾーン)
            else -> perBlock + ((xFraction - block - g) / colW).toInt().coerceIn(0, perBlock - 1)
        }
    }

    /**
     * 表示列 → 論理列 (0=左機能、1..3=中央、4=右機能)。重複列は同じ論理列を指す。
     * 左数字時 (表示列0..9) は左ブロックが 0=左機能・1..3=数字・4=括弧、
     * 右ブロックが 5=内側機能・6..8=かな (論理1..3)・9=右機能。
     */
    fun flickLogicalCol(displayCol: Int, split: Boolean, leftNumber: Boolean = false): Int = when {
        !split -> displayCol
        leftNumber -> when {
            displayCol in 0..5 -> displayCol
            displayCol in 6..8 -> displayCol - 5
            else -> 4
        }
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
    /**
     * キー1つ分。action="gap" は中央ギャップ (描かず、当たり判定にも入れない)。
     * hFrac/yOffFrac は行高に対する高さ・縦位置 (非分割?123の左縦列が3行分に4キー入るため)。
     * advance=false のキーは次のキーの横位置を進めない (同じ列に縦に積む)。
     * scrollColumn=true のキーは左縦列のスクロール対象 (表示は上3行分に切り取り、当たり判定もその範囲)。
     */
    data class KeySpec(
        val label: String, val action: String, val weight: Float,
        val hFrac: Float = 1f, val yOffFrac: Float = 0f, val advance: Boolean = true,
        val scrollColumn: Boolean = false,
    )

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
                KeySpec("?123", "symbol", 1.05f),
                KeySpec(if (kana) "、" else ",", "punct:" + if (kana) "、" else ",", 1.05f),
                KeySpec(spaceLabel, "space", qwertySplitTotal(gapPercent) - 8.05f),   // 空白が差分連動して全行の合計を揃える
                KeySpec("◀", "left", 0.95f),
                KeySpec("▶", "right", 0.95f),
                KeySpec(if (kana) "。" else ".", "punct:" + if (kana) "。" else ".", 1.05f),
                KeySpec(enterLabel, "enter", 1.5f),
            ),
        )
    }

    /**
     * 設定「?123キーを数字パッドにする」オフのときの?123配列 (和之さん提示画像 2026-12-29)。
     * QWERTYの枠 (5段・分割時は中央ギャップ) のまま、数字段と英文字部分 (Q〜M) を画像の記号キーに替える:
     *   ! " # $ % & ' ( ) =
     *   q w e r ~ | ` ^ \ -   (qwer は割り当てなしで入力できない)
     *   ¥ + * { } ; : [ ] @
     *   ⇧ < > ? _ , . / ⌫    (⇧も割り当てなしで入力できない)
     * 下段はQWERTYと同じで、?123の位置は戻るための「ABC」。分割時はQWERTY分割と同じ格子
     * (左右5列+ギャップ、最下段基準。下から2段目は v の位置の _ が左右重複)。
     * 無効キーの action は "disabled:..." (描画は薄く、押しても何もしない)。
     */
    fun qwertySymbolRows(
        split: Boolean, kana: Boolean, modeLabel: String, spaceLabel: String, enterLabel: String,
        gapPercent: Int = GAP_DEFAULT_PERCENT,
    ): List<List<KeySpec>> {
        fun syms(s: String) = s.map { KeySpec(it.toString(), "sym:$it", 1f) }
        fun disabled(s: String) = s.map { KeySpec(it.toString(), "disabled:$it", 1f) }
        val row1 = syms("!\"#\$%&'()=")
        val row2 = disabled("qwer") + syms("~|`^\\-")
        val row3 = syms("¥+*{};:[]@")
        val punct1 = if (kana) "、" else ","
        val punct2 = if (kana) "。" else "."
        if (split) {
            val total = qwertySplitTotal(gapPercent)
            fun gap() = KeySpec("", "gap", total - 10f)
            fun halves(row: List<KeySpec>) = row.take(5) + gap() + row.drop(5)
            return listOf(
                halves(row1),
                halves(row2),
                halves(row3),
                listOf(KeySpec("⇧", "disabled:shift", 1.5f)) +
                    "<>?_".map { KeySpec(it.toString(), "sym:$it", 0.875f) } + gap() +
                    "_,./".map { KeySpec(it.toString(), "sym:$it", 0.875f) } + KeySpec("⌫", "del", 1.5f),
                listOf(
                    KeySpec(modeLabel, "mode", 1.5f),
                    KeySpec("ABC", "back", 1.05f),
                    KeySpec(punct1, "punct:$punct1", 1.05f),
                    KeySpec(spaceLabel, "space", total - 8.05f),
                    KeySpec("◀", "left", 0.95f),
                    KeySpec("▶", "right", 0.95f),
                    KeySpec(punct2, "punct:$punct2", 1.05f),
                    KeySpec(enterLabel, "enter", 1.5f),
                ),
            )
        }
        return listOf(
            row1,
            row2,
            row3,
            listOf(KeySpec("⇧", "disabled:shift", 1.5f)) + syms("<>?_,./") + KeySpec("⌫", "del", 1.5f),
            listOf(
                KeySpec(modeLabel, "mode", 1.3f),
                KeySpec("ABC", "back", 1.1f),
                KeySpec(punct1, "punct:$punct1", 0.9f),
                KeySpec(spaceLabel, "space", 2.6f),
                KeySpec("◀", "left", 0.9f),
                KeySpec("▶", "right", 0.9f),
                KeySpec(punct2, "punct:$punct2", 0.9f),
                KeySpec(enterLabel, "enter", 1.4f),
            ),
        )
    }

    // ---------------------------------------------------------------- ?123 (QWERTYの記号キー)
    /** 非分割?123の左縦列 (Gboard式)。上3行分に4キー見え、縦スクロールで ( ) が現れる */
    const val NUMSYMBOL_LEFT_KEYS = "+-*/()"
    const val NUMSYMBOL_LEFT_KEY_H = 0.75f   // 左縦列キー1つの高さ (行高に対する割合)
    // 左縦列のスクロール上限 (行高単位): 全6キー×0.75 - 表示3行 = 1.5 (2キー分)
    const val NUMSYMBOL_LEFT_MAX_SCROLL = 1.5f

    /** 左縦列スクロール量 (行高単位) を範囲に丸める */
    fun clampNumSymbolLeftScroll(scrollRows: Float): Float =
        scrollRows.coerceIn(0f, NUMSYMBOL_LEFT_MAX_SCROLL)

    /** 指を離したとき、左縦列スクロールをキー1つ分 (0.75行) の刻みに寄せる */
    fun snapNumSymbolLeftScroll(scrollRows: Float): Float =
        clampNumSymbolLeftScroll(
            Math.round(clampNumSymbolLeftScroll(scrollRows) / NUMSYMBOL_LEFT_KEY_H) * NUMSYMBOL_LEFT_KEY_H,
        )

    /**
     * QWERTYの「?123」で開く数字・記号配列 (Gboard式、和之さん提示画像 2026-12-27)。
     * 分割: 左 - + * / (){} @:_#、右 123% 456= 789⌫、下段 あいう , !?# 空白(中央跨ぎ) 0 . ⏎。
     * 非分割: 左縦列 + - * / ( ) (3行分に4キー、縦スクロールで括弧が現れる)、123% / 456␣ / 789⌫、
     * 下段 あいう , !?# 0 = . ⏎。leftScrollRows は左縦列のスクロール量 (行高単位、分割時は無効)。
     * !?# は既存の記号パレット、あいうはQWERTYへ戻る。括弧は自動組入が効く。
     */
    fun numSymbolRows(split: Boolean, spaceLabel: String, enterLabel: String, gapPercent: Int = GAP_DEFAULT_PERCENT, leftScrollRows: Float = 0f): List<List<KeySpec>> {
        fun sym(c: String, w: Float) = KeySpec(c, "sym:$c", w)
        fun dig(c: String, w: Float) = KeySpec(c, "digit:$c", w)
        if (split) {
            val total = qwertySplitTotal(gapPercent)
            val col = 10f / 8f   // 左右ブロック各4列 (キー部10を8列で分ける。既定20%で1.25)
            fun row(left: String, right: List<KeySpec>) =
                left.map { sym(it.toString(), col) } + KeySpec("", "gap", total - 10f) + right
            return listOf(
                row("-+*/", listOf(dig("1", col), dig("2", col), dig("3", col), sym("%", col))),
                row("(){}", listOf(dig("4", col), dig("5", col), dig("6", col), sym("=", col))),
                row("@:_#", listOf(dig("7", col), dig("8", col), dig("9", col), KeySpec("⌫", "del", col))),
                listOf(
                    KeySpec("あいう", "back", 1.5f), sym(",", col), KeySpec("!?#", "palette", col),
                    // 空白が中央ギャップを跨いで差分連動し、0は8の列・.は9の列・⏎は⌫の列に揃える
                    KeySpec(spaceLabel, "space", total - 7.75f),
                    dig("0", col), sym(".", col), KeySpec(enterLabel, "enter", col),
                ),
            )
        }
        val col = 2.25f   // 左縦列1 + 右4列×2.25 = 総weight10 (QWERTY非分割と同じ格子)
        // 左縦列: +-*/() の6キーを3行分の表示枠に積む (最後以外は横位置を進めない)。
        // スクロール量だけ縦位置をずらし、枠外は描画・当たり判定で切り取る (QwertyKeyboardView)
        val scroll = clampNumSymbolLeftScroll(leftScrollRows)
        val left = NUMSYMBOL_LEFT_KEYS.mapIndexed { i, c ->
            KeySpec(
                c.toString(), "sym:$c", 1f,
                hFrac = NUMSYMBOL_LEFT_KEY_H, yOffFrac = i * NUMSYMBOL_LEFT_KEY_H - scroll,
                advance = i == NUMSYMBOL_LEFT_KEYS.lastIndex, scrollColumn = true,
            )
        }
        return listOf(
            left + listOf(dig("1", col), dig("2", col), dig("3", col), sym("%", col)),
            // 2・3行目の左は左縦列の分を空ける (gapは描かず当たり判定にも入れない。左縦列キーがそこを占める)
            listOf(KeySpec("", "gap", 1f), dig("4", col), dig("5", col), dig("6", col), KeySpec(spaceLabel, "space", col)),
            listOf(KeySpec("", "gap", 1f), dig("7", col), dig("8", col), dig("9", col), KeySpec("⌫", "del", col)),
            listOf(
                KeySpec("あいう", "back", 1.3f), sym(",", 1.1f), KeySpec("!?#", "palette", 1.1f),
                dig("0", 3.1f), sym("=", 1.1f), sym(".", 0.9f), KeySpec(enterLabel, "enter", 1.4f),
            ),
        )
    }
}
