package com.shunti.japaneseime

/**
 * 小物設定の純粋関数 (フリック感度・長押し判定・候補バー・英字候補・⏎長押し)。
 * 既定値はすべて現行値 (感度20dp・長押し450ms・候補1行18sp44dp) で、設定を触らなければ現行と同一挙動。
 * 英字候補だけは新規機能のため既定OFF (和之さん判断 2026-12-27)。
 */
object SmallSettings {
    /** フリック感度の選択肢 (dp)。小さいほど敏感。既定20 = 現行値 */
    val FLICK_CHOICES = listOf(6, 8, 10, 12, 15, 18, 20, 24, 30, 40)
    const val FLICK_DEFAULT = 20

    /** 保存値を最も近い選択肢へ丸める (同距離なら大きい方 = 鈍い方) */
    fun snapFlick(dp: Int): Int = FLICK_CHOICES.minWithOrNull(
        compareBy<Int> { kotlin.math.abs(it - dp) }.thenByDescending { it }
    ) ?: FLICK_DEFAULT

    const val LONG_MIN = 200
    const val LONG_MAX = 1000
    const val LONG_DEFAULT = 450   // 現行 LONG_MS
    fun clampLong(ms: Int): Int = ((ms + 25) / 50 * 50).coerceIn(LONG_MIN, LONG_MAX)

    const val CAND_ROWS_MIN = 1
    const val CAND_ROWS_MAX = 3
    const val CAND_TEXT_MIN = 12
    const val CAND_TEXT_MAX = 24
    const val CAND_TEXT_DEFAULT = 18
    const val CAND_ROW_MIN = 32
    const val CAND_ROW_MAX = 56
    const val CAND_ROW_DEFAULT = 44
    fun clampCandRows(v: Int) = v.coerceIn(CAND_ROWS_MIN, CAND_ROWS_MAX)
    fun clampCandText(v: Int) = v.coerceIn(CAND_TEXT_MIN, CAND_TEXT_MAX)
    fun clampCandRow(v: Int) = v.coerceIn(CAND_ROW_MIN, CAND_ROW_MAX)
}

/** 候補チップの複数行への詰め込み。幅はすべて同じ単位 (px) で渡す */
object CandidatePacking {
    /**
     * チップを左から順に詰め、行幅を超えたら次の行へ折り返す。
     * 最終行に入りきらない分は最終行に残す (帯は横スクロールできるため)。
     * 戻り値は行ごとのチップ番号。
     */
    fun pack(widths: List<Int>, available: Int, rows: Int): List<List<Int>> {
        if (widths.isEmpty()) return emptyList()
        val maxRows = rows.coerceAtLeast(1)
        val out = ArrayList<MutableList<Int>>()
        var cur = ArrayList<Int>()
        var used = 0
        for ((i, w) in widths.withIndex()) {
            if (cur.isNotEmpty() && used + w > available && out.size < maxRows - 1) {
                out.add(cur)
                cur = ArrayList()
                used = 0
            }
            cur.add(i)
            used += w
        }
        if (cur.isNotEmpty()) out.add(cur)
        return out
    }
}

/** 英字の表記違い (Capitalized / UPPER / lower / 全角) の生成と、打った単語の追跡 */
object LatinVariants {
    /** 英字入力として追跡する字か (英字のみ。数字・記号で単語は終わる) */
    fun isLatinLetter(s: String): Boolean = s.length == 1 && (s[0] in 'a'..'z' || s[0] in 'A'..'Z')

    /**
     * 追跡中の単語に1字足す。英字以外が来たら追跡を終える (空を返す)。
     * 単語が長すぎる場合は追跡しない (置き換えの誤爆を避ける)。
     */
    fun append(word: String, s: String): String =
        if (isLatinLetter(s) && word.length < 32) word + s else ""

    /** 単語の表記違い。打った形そのものは除き、重複も除く。単語でなければ空 */
    fun variants(word: String): List<String> {
        if (word.isEmpty() || !word.all { it in 'a'..'z' || it in 'A'..'Z' }) return emptyList()
        val lower = word.lowercase()
        val cap = lower.replaceFirstChar { it.uppercaseChar() }
        val upper = word.uppercase()
        val full = buildString { for (c in word) append(c + 0xFEE0) }   // 半角英字 -> 全角英字
        return listOf(cap, upper, lower, full).filter { it != word }.distinct()
    }

    /** 英字候補を出してよい欄か。パスワード・TYPE_NULL・メール・URL欄では出さない (和之さん判断 2026-12-27) */
    fun allowedField(password: Boolean, typeNull: Boolean, mailOrUri: Boolean): Boolean =
        !password && !typeNull && !mailOrUri

    /**
     * 候補帯に出す表記違い。設定オン・英字入力・未確定なし・出してよい欄で、
     * カーソルの前が追跡中の単語そのもののときだけ出す。
     */
    fun chips(enabled: Boolean, alphanumeric: Boolean, idle: Boolean, allowed: Boolean, word: String, before: String?): List<String> =
        if (enabled && alphanumeric && idle && allowed && word.isNotEmpty() && before == word) variants(word) else emptyList()
}

/**
 * 候補チップのフォント判定。全角英数字だけのチップは端末標準フォントで描く。
 * 同梱の BIZ UDP ゴシックは全角英数字にも半角と同じプロポーショナル字幅を与えるため
 * (実測: demo と ｄｅｍｏ の字幅が完全一致)、そのままだと英字表記違いの全角形や
 * 変換候補の １２３・ＡＢＣ が半角と見分けられない (2026-12-29 不具合)。
 * 数字は LatinVariants からは出ないが、変換候補の区別のため同じ判定に含める。
 */
object CandidateChipFont {
    /** 表示文字列が全角英数字 (０-９・Ａ-Ｚ・ａ-ｚ) だけからなるか。空文字列は対象外 */
    fun isFullwidthAlnum(s: String): Boolean =
        s.isNotEmpty() && s.all { it in '０'..'９' || it in 'Ａ'..'Ｚ' || it in 'ａ'..'ｚ' }
}

/** ⏎長押しの判定。未確定があるときだけ全部確定し、無ければ通常の⏎ */
object EnterLongPress {
    enum class Action { COMMIT_ALL, NORMAL_ENTER }
    fun action(hasComposing: Boolean): Action =
        if (hasComposing) Action.COMMIT_ALL else Action.NORMAL_ENTER
}

/**
 * 句読点キーの判定。設定「句読点を入力中の文字にする」がオンなら未確定へ足し、
 * オフなら未確定を先に確定してから句読点を入れる (未確定が無ければそのまま入れる)。
 * オフでも未確定へ足していたため、句読点で確定しなかった不具合の修正 (2026-12-27)。
 */
object PunctKey {
    enum class Action { COMPOSING, INSERT, COMMIT_THEN_INSERT }
    fun action(punctComposing: Boolean, hasComposing: Boolean): Action = when {
        punctComposing -> Action.COMPOSING
        hasComposing -> Action.COMMIT_THEN_INSERT
        else -> Action.INSERT
    }
}
