package com.shunti.japaneseime

/**
 * 括弧の全種類 (開き, 閉じ)。どの括弧も必ず打てるように、変換の候補はここから出す。
 * HarmonyOS 版 ime/Brackets.ets・Windows 版 desktop/core/composer.cpp の BRACKETS も同じ並び (変えるときは 3 つとも)。
 */
object Brackets {
    val ALL = listOf(
        "（" to "）", "(" to ")", "「" to "」", "『" to "』", "【" to "】", "［" to "］", "[" to "]",
        "｛" to "｝", "{" to "}", "〔" to "〕", "〈" to "〉", "《" to "》", "〖" to "〗", "〘" to "〙",
        "〚" to "〛", "｢" to "｣", "＜" to "＞", "<" to ">", "«" to "»", "‹" to "›", "“" to "”",
        "‘" to "’", "〝" to "〟", "｟" to "｠",
    )
    /** 開きを入れたら閉じも組で入れる括弧 (＜ < ‘ は不等号・アポストロフィにも使うので除く。HarmonyOS 版 BRACKET_PAIRS) */
    val PAIRS: Map<String, String> = ALL.filter { it.first !in setOf("＜", "<", "‘") }.toMap()

    private val OPENS = ALL.map { it.first }
    private val CLOSES = ALL.map { it.second }
    private val PAIR_TEXTS = ALL.map { it.first + it.second }

    /** 括弧の組そのもの (（）・()・「」など) か。＜＞・<>・‘’ のように単体では組にしないものも、組で打てば組として扱う */
    fun isPair(text: String): Boolean = text in PAIR_TEXTS

    /** 末尾の括弧の組 (無ければ null)。確定時にカーソルを組の間へ置く判定に使う */
    fun trailingPair(text: String): String? =
        if (text.length >= 2) text.takeLast(2).takeIf { isPair(it) } else null

    /**
     * 読みに合う括弧の候補。括弧の組 → 全種類の組 (打った組が先頭)、括弧 1 字 → 同じ側 (開き・閉じ) の全種類 (打った字が先頭)、
     * かっこ → 全種類の組、かっこひらき・かっことじ → 開き・閉じの全種類。括弧でない読みは空
     */
    fun variants(reading: String): List<String> = when {
        reading == "かっこ" -> PAIR_TEXTS
        reading == "かっこひらき" -> OPENS
        reading == "かっことじ" -> CLOSES
        isPair(reading) -> listOf(reading) + PAIR_TEXTS.filter { it != reading }
        reading in OPENS -> listOf(reading) + OPENS.filter { it != reading }
        reading in CLOSES -> listOf(reading) + CLOSES.filter { it != reading }
        else -> marks(reading)
    }

    /**
     * 変換対象全体に対する括弧候補。末尾が括弧の組なら、手前の読みを残したまま組だけを替えた候補を出す
     * (左数字の括弧列を、かなを打った後で押した場合も、半角・全角・別の括弧を候補帯で選べる)。
     * 先頭は打ったとおりの形なので、呼び出し側はそのまま先頭へ引き上げられる
     */
    fun candidatesFor(target: String): List<String> {
        val pair = trailingPair(target) ?: return variants(target)
        if (target.length == pair.length) return variants(target)
        val prefix = target.dropLast(pair.length)
        return variants(pair).map { prefix + it }
    }

    /**
     * 記号 1 字: 全角・半角の両方と仲間の記号 (打った字が先頭)。MS-IME と同じく・で ／ /、￥ で ＼ \ (ブログの報告 2026-11-02。
     * Windows 版 composer.cpp の MARKS・HarmonyOS 版 Brackets.ets と同じ)。英数字は空
     */
    private val MARKS = listOf(
        listOf("・", "／", "/"), listOf("、", "，", ","), listOf("。", "．", "."), listOf("ー", "－", "-", "―", "‐"), listOf("～", "〜", "~"),
        listOf("￥", "＼", "\\"), listOf("＊", "*", "※", "×"), listOf("＂", "\"", "“", "”"), listOf("＇", "'", "‘", "’"),
    )

    private fun marks(reading: String): List<String> {
        if (reading.length != 1) return emptyList()
        val group = MARKS.firstOrNull { reading in it } ?: run {
            val ch = reading[0]
            val half = if (ch in '！'..'～') ch - 0xFEE0 else ch
            if (half <= ' ' || half > '~' || half.isLetterOrDigit()) return emptyList()
            listOf((half + 0xFEE0).toString(), half.toString())
        }
        return listOf(reading) + group.filter { it != reading }
    }
}
