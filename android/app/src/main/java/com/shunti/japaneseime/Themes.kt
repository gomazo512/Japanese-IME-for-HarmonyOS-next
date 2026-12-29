package com.shunti.japaneseime

/**
 * キーボードのテーマ (色の組)。設定値 `Settings.theme` の意味は従来どおり
 * 0=端末に合わせる / 1=ライト / 2=ダーク で、色は Tables の LIGHT_THEME / DARK_THEME
 * (HarmonyOS 版から生成される hmos_tables.json) を使う。3 以降は Android 側で定義する
 * プリセットで、生成ファイルには書かない (上書きで消えないようにするため)。
 * 色キーは Tables のテーマと同じ 16 件。全ビューがこの Map を受け取って描くので、
 * 組を足すだけで全配列に効く。設定画面自体の色は端末のナイトモード追随のままで連動しない。
 */
object Themes {
    /** 色キーの全件。プリセットはこの全件を持つこと (テストで担保) */
    val KEYS = listOf(
        "panelBg", "previewBg", "keyBg", "candidateBg", "specialBg", "funcBg", "cardBg",
        "accent", "accentSoft", "accentStrong", "textPrimary", "textSecondary",
        "onAccent", "divider", "shadowColor", "deleteRed",
    )

    class Def(val label: String, val shortLabel: String, val dark: Boolean?, val colors: Map<String, Int>?)

    private fun c(hex: Long) = hex.toInt()
    private fun palette(
        panelBg: Long, previewBg: Long, keyBg: Long, candidateBg: Long, specialBg: Long,
        funcBg: Long, cardBg: Long, accent: Long, accentSoft: Long, accentStrong: Long,
        textPrimary: Long, textSecondary: Long, onAccent: Long, divider: Long, deleteRed: Long,
    ): Map<String, Int> = mapOf(
        "panelBg" to c(panelBg), "previewBg" to c(previewBg), "keyBg" to c(keyBg),
        "candidateBg" to c(candidateBg), "specialBg" to c(specialBg), "funcBg" to c(funcBg),
        "cardBg" to c(cardBg), "accent" to c(accent), "accentSoft" to c(accentSoft),
        "accentStrong" to c(accentStrong), "textPrimary" to c(textPrimary),
        "textSecondary" to c(textSecondary), "onAccent" to c(onAccent),
        "divider" to c(divider), "shadowColor" to 0x0F142B1F, "deleteRed" to c(deleteRed),
    )

    /** 設定値の順。0〜2 は従来値 (保存済み設定がそのまま効く)、3 以降が追加プリセット */
    val DEFS: List<Def> = listOf(
        Def("端末に合わせる", "端末", null, null),
        Def("ライト", "ライト", false, null),
        Def("ダーク", "ダーク", true, null),
        // さくら: 明るいピンク地。強調は濃いピンクで白文字が読める濃さにした
        Def("さくら", "さくら", false, palette(
            0xFFFFF0F3, 0xFFFBE3E8, 0xFFFFFFFF, 0xFFFFF7F8, 0xFFF6D7DE,
            0xFFF2C4D0, 0xFFFFFFFF, 0xFFC2255C, 0xFFFBDCE5, 0xFFA61E4D,
            0xFF2B1A20, 0xFF6E4A56, 0xFFFFFFFF, 0xFFEFD0D8, 0xFFC92A1B,
        )),
        // 抹茶: 明るい緑地
        Def("抹茶", "抹茶", false, palette(
            0xFFEEF3E4, 0xFFE2EBCF, 0xFFFFFFFF, 0xFFF2F6E8, 0xFFDCE8C8,
            0xFFCEDDB2, 0xFFFFFFFF, 0xFF4C7A1F, 0xFFE0EDCB, 0xFF3A5F16,
            0xFF1E2A16, 0xFF4E5E40, 0xFFFFFFFF, 0xFFD8E2C6, 0xFFB3261E,
        )),
        // ラベンダー: 明るい紫地
        Def("ラベンダー", "ラベンダー", false, palette(
            0xFFF0EDFA, 0xFFE4DEF5, 0xFFFFFFFF, 0xFFF5F2FC, 0xFFDED6F2,
            0xFFCDC0EA, 0xFFFFFFFF, 0xFF6D4AC8, 0xFFE3DBF7, 0xFF5535A8,
            0xFF221A38, 0xFF574D78, 0xFFFFFFFF, 0xFFDCD4EF, 0xFFB3261E,
        )),
        // ミッドナイト: 濃い紺地
        Def("ミッドナイト", "ミッドナイト", true, palette(
            0xFF11182B, 0xFF0B1120, 0xFF1E2A47, 0xFF18233C, 0xFF2A3A5F,
            0xFF33477A, 0xFF1A2440, 0xFF5B8DEF, 0xFF24365E, 0xFFA9C6FF,
            0xFFF2F5FF, 0xFFB3C0DC, 0xFF0B1120, 0xFF2A3A5F, 0xFFFF8A7A,
        )),
        // Dracula: 既知の配色 (背景 #282A36・キー #44475A・ピンク #FF79C6)。
        // ピンク地では白文字が読めないため、強調キー上の文字だけ暗色にする
        Def("Dracula", "Dracula", true, palette(
            0xFF282A36, 0xFF21222C, 0xFF44475A, 0xFF343746, 0xFF44475A,
            0xFF424A6B, 0xFF343746, 0xFFFF79C6, 0xFF4A3550, 0xFFFFB3DE,
            0xFFF8F8F2, 0xFFC3C7E0, 0xFF282A36, 0xFF44475A, 0xFFFF8A8A,
        )),
    )

    val COUNT get() = DEFS.size

    fun clamp(id: Int) = id.coerceIn(0, DEFS.size - 1)
    fun label(id: Int) = DEFS[clamp(id)].label
    fun shortLabel(id: Int) = DEFS[clamp(id)].shortLabel

    /** プリセットが暗いテーマか。0〜2 (端末・ライト・ダーク) は null で、判定は呼び出し側 */
    fun presetDark(id: Int): Boolean? = DEFS[clamp(id)].dark?.takeIf { clamp(id) >= 3 }

    /** 実際に描く色の組。0 は端末の明暗 (systemDark)、1/2 はライト/ダーク、3 以降はプリセット */
    fun colors(id: Int, tables: Tables, systemDark: Boolean): Map<String, Int> = when (clamp(id)) {
        1 -> tables.LIGHT_THEME
        2 -> tables.DARK_THEME
        0 -> if (systemDark) tables.DARK_THEME else tables.LIGHT_THEME
        else -> DEFS[clamp(id)].colors ?: tables.LIGHT_THEME
    }

    /**
     * キーの枠オフ用: 通常キー・機能キーの塗りを地の色にして文字だけ見せる
     * (Sweet IME の「キーの枠」オフと同じ考え方)。押下表示 (accentSoft / funcBg のうち
     * 押下に使う分) と改行等の強調キー (accent) は残す。funcBg は押下表示にも使うため残し、
     * 通常時の機能キーは specialBg 側で地に溶ける。候補帯・メニュー等には適用しない。
     */
    fun frameless(colors: Map<String, Int>): Map<String, Int> {
        val panel = colors.getValue("panelBg")
        return colors + mapOf(
            "keyBg" to panel,
            "specialBg" to panel,
            "cardBg" to panel,
            "shadowColor" to 0,
        )
    }
}
