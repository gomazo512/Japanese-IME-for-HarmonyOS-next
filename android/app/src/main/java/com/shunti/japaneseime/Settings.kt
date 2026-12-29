package com.shunti.japaneseime

import android.content.Context
import android.content.SharedPreferences
import android.content.res.Configuration
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

/** アプリの設定 (端末の中の SharedPreferences にだけ保存)。キーボードは開くたびに読み直す */
class Settings(context: Context) {
    private val p: SharedPreferences = context.getSharedPreferences("shunti", Context.MODE_PRIVATE)

    init {
        // 高さの基準を 1.2 倍にした (前の 120% が今の 100%)。前に保存した値は、同じ高さになるよう 1 度だけ換算する
        if (!p.getBoolean("heightBase2", false)) {
            val e = p.edit().putBoolean("heightBase2", true)
            if (p.contains("heightPercent")) {
                val v = (p.getInt("heightPercent", 100) / 1.2f / 5).let { Math.round(it) * 5 }
                e.putInt("heightPercent", v.coerceIn(HEIGHT_MIN, HEIGHT_MAX))
            }
            e.apply()
        }
    }

    var haptic: Boolean
        get() = p.getBoolean("haptic", true)
        set(v) = p.edit().putBoolean("haptic", v).apply()

    /** 振動の強さ: 0 弱, 1 中, 2 強 */
    var hapticStrength: Int
        get() = p.getInt("hapticStrength", 0)
        set(v) = p.edit().putInt("hapticStrength", v).apply()

    /** テーマ: 0 端末に合わせる, 1 ライト, 2 ダーク, 3 以降はプリセット (Themes.DEFS の順) */
    var theme: Int
        get() = Themes.clamp(p.getInt("theme", 0))
        set(v) = p.edit().putInt("theme", Themes.clamp(v)).apply()

    /** キーボードと候補のフォント: 0 標準 (同梱 BIZ UDP), 1 明朝・セリフ, 2 等幅, 3 ファイルから選んだもの */
    var fontChoice: Int
        get() = p.getInt("fontChoice", 0).coerceIn(0, 3)
        set(v) = p.edit().putInt("fontChoice", v.coerceIn(0, 3)).apply()

    /** ファイルから選んだフォントの表示名 (実体は filesDir/custom_font.bin へ写して保存) */
    var customFontName: String
        get() = p.getString("customFontName", "") ?: ""
        set(v) = p.edit().putString("customFontName", v).apply()

    /** キーの枠 (既定オン): オフにすると通常キー・機能キーの背景を地の色にし、文字だけ見せる */
    var keyFrame: Boolean
        get() = p.getBoolean("keyFrame", true)
        set(v) = p.edit().putBoolean("keyFrame", v).apply()

    /** キーボードの高さ (100 = 標準)。画面×向き別に記憶し、向き別値が無ければ従来の画面別値→共通値へフォールバック */
    fun heightPercentFor(profile: SizeAdjust.Profile): Int =
        intFor("heightPercent", profile, 100).coerceIn(HEIGHT_MIN, HEIGHT_MAX)
    fun setHeightPercent(profile: SizeAdjust.Profile, v: Int) =
        putIntFor("heightPercent", profile, v.coerceIn(HEIGHT_MIN, HEIGHT_MAX))

    private fun intFor(base: String, profile: SizeAdjust.Profile, default: Int): Int = SizeAdjust.resolve(
        if (p.contains(SizeAdjust.key(base, profile))) p.getInt(SizeAdjust.key(base, profile), default) else null,
        if (p.contains(SizeAdjust.legacyKey(base, profile.screen))) p.getInt(SizeAdjust.legacyKey(base, profile.screen), default) else null,
        if (p.contains(base)) p.getInt(base, default) else null,
        default,
    )
    private fun putIntFor(base: String, profile: SizeAdjust.Profile, v: Int) =
        p.edit().putInt(SizeAdjust.key(base, profile), v).apply()
    private fun floatFor(base: String, profile: SizeAdjust.Profile, default: Float): Float = SizeAdjust.resolve(
        if (p.contains(SizeAdjust.key(base, profile))) p.getFloat(SizeAdjust.key(base, profile), default) else null,
        if (p.contains(SizeAdjust.legacyKey(base, profile.screen))) p.getFloat(SizeAdjust.legacyKey(base, profile.screen), default) else null,
        if (p.contains(base)) p.getFloat(base, default) else null,
        default,
    )
    private fun putFloatFor(base: String, profile: SizeAdjust.Profile, v: Float) =
        p.edit().putFloat(SizeAdjust.key(base, profile), v).apply()

    /** キーボードの下の余白 (dp)。画面下のボタンとキーが重なる端末で足す */
    var bottomExtraDp: Int
        get() = p.getInt("bottomExtraDp", 0)
        set(v) = p.edit().putInt("bottomExtraDp", v).apply()

    /** フリックの上下左右の小さい字 */
    var flickHints: Boolean
        get() = p.getBoolean("flickHints", true)
        set(v) = p.edit().putBoolean("flickHints", v).apply()

    /** フリックガイド: 押しているキーに十字ガイドを出す (既定オン)。ターン中は現在の選択と曲げる先に追従 */
    var flickGuide: Boolean
        get() = p.getBoolean("flickGuide", true)
        set(v) = p.edit().putBoolean("flickGuide", v).apply()

    /** フリックガイドを選択字のキー同寸の角丸四角でキーの上に出す (押下直後も同じ表示。既定オン) */
    var flickGuideAbove: Boolean
        get() = p.getBoolean("flickGuideAbove", true)
        set(v) = p.edit().putBoolean("flickGuideAbove", v).apply()

    /** GODAN の左右を逆にする (機能キーを左に) */
    var godanMirror: Boolean
        get() = p.getBoolean("godanMirror", false)
        set(v) = p.edit().putBoolean("godanMirror", v).apply()

    /** かなの配列: "FLICK" (フリック)・"QWERTY" (ローマ字)・"GODAN" (母音と子音、ローマ字) */
    var kanaLayout: String
        get() = p.getString("kanaLayout", "FLICK") ?: "FLICK"
        set(v) = p.edit().putString("kanaLayout", v).apply()

    /** 英字の配列: "QWERTY" か "FLICK" */
    var alphaLayout: String
        get() = p.getString("alphaLayout", "QWERTY") ?: "QWERTY"
        set(v) = p.edit().putString("alphaLayout", v).apply()

    /** 長い入力の扱い: false = 保留 (既定。前の方は候補を持たせて入力中のまま)、true = オート確定 (前の方から次々に確定) */
    /** 提案 (打ち間違いの直し・日付・住所・絵文字・顔文字・かっこ など) を候補に混ぜず、候補の帯の上の行に分けて出す */
    /** 提案を選んだ回数 (表記 -> 回数)。よく選ぶ提案を前に */
    val suggestUse: Map<String, Int>
        get() = runCatching {
            val o = org.json.JSONObject(p.getString("suggestUse", "{}") ?: "{}")
            o.keys().asSequence().associateWith { o.getInt(it) }
        }.getOrDefault(emptyMap())

    fun recordSuggestUse(t: String) {
        val m = suggestUse.toMutableMap()
        m[t] = (m[t] ?: 0) + 1
        p.edit().putString("suggestUse", org.json.JSONObject(m as Map<*, *>).toString()).apply()
    }

    var separateSuggest: Boolean
        get() = true   // 設定は廃止 (2026-10-14)
        set(v) = p.edit().putBoolean("separateSuggest", v).apply()

    /** 差別的・不適切とされる語も候補に出す (既定オン。ユーザー 2026-10-13) */
    var allowSlurs: Boolean
        get() = true   // 常に出す (設定は廃止、2026-10-13)
        set(v) = p.edit().putBoolean("allowSlurs", v).apply()

    /** ライブ変換: 入力中の文字を、確定を押す前から AI の 1 位で見せる (確定でそのまま確定。PC 版と同じ、2026-10-24) */
    var liveDisplay: Boolean
        get() = p.getBoolean("liveDisplay", false)
        set(v) = p.edit().putBoolean("liveDisplay", v).apply()

    /** 句読点 (、。！？…) を入力中の文字に足す (issue #88。Gboard・ATOK と同じ。既定はオン)。オフなら未確定を先に確定してから句読点を入れる */
    var punctComposing: Boolean
        get() = p.getBoolean("punctComposing", true)
        set(v) = p.edit().putBoolean("punctComposing", v).apply()

    /** ライブ変換の遅延: 打つ手が止まってから変換する (PC 版の live_wait と同じ。2026-12-06) */
    var liveWait: Boolean
        get() = p.getBoolean("liveWait", false)
        set(v) = p.edit().putBoolean("liveWait", v).apply()

    /** グライド入力 (既定オフ): QWERTY のキーをなぞって入力する (ローマ字・英語。HarmonyOS 版と同じ。2026-12-08) */
    var glideEnabled: Boolean
        get() = p.getBoolean("glideEnabled", false)
        set(v) = p.edit().putBoolean("glideEnabled", v).apply()
    /** 声の入力 (2026-12-09)。オンなら何も入力していない時に候補バーの左端にマイクのボタン */
    /** 声の入力の学習 (β、12/09。既定はオフ) */
    var voiceLearn: Boolean
        get() = p.getBoolean("voiceLearn", false)
        set(v) = p.edit().putBoolean("voiceLearn", v).apply()
    var voiceEnabled: Boolean
        get() = p.getBoolean("voiceEnabled", false)
        set(v) = p.edit().putBoolean("voiceEnabled", v).apply()

    /** AI学習 (既定オフ): 確定した文から、変換の点に上乗せする小さいモデルを端末の中で育てる (PC 版と同じ) */
    var aiLearn: Boolean
        get() = p.getBoolean("aiLearn", false)
        set(v) = p.edit().putBoolean("aiLearn", v).apply()

    /** 未知語を覚える (既定オン): 組み立てた未知語・推し量った読み・新語追加・準候補をまとめて止める */
    var learnUnknownWords: Boolean
        get() = p.getBoolean("learnUnknownWords", true)
        set(v) = p.edit().putBoolean("learnUnknownWords", v).apply()

    /** 読みを推し量って覚える (既定オン): 消した読み・文の途中で消した続きから読みを推し量って覚える */
    var inferReadings: Boolean
        get() = p.getBoolean("inferReadings", true)
        set(v) = p.edit().putBoolean("inferReadings", v).apply()

    var liveCommit: Boolean
        get() = false   // 設定は廃止 (2026-10-14)
        set(v) = p.edit().putBoolean("liveCommit", v).apply()

    /** 変換モデル: "standard" (S8、既定) か "light" (XS5、性能の低い端末向け) */
    var model: String
        get() = p.getString("model", "standard") ?: "standard"
        set(v) = p.edit().putString("model", v).apply()

    /** 変換モデルの資産の名前 */
    val modelFile: String get() = if (model == "light") "kkc_model_light.bin" else "kkc_model.bin"

    /** あA キーで 日本語 → 英字 → 数字パッド と回すか (HarmonyOS 版と同じく既定はオフ) */
    var numericPad: Boolean
        get() = p.getBoolean("numericPad", false)
        set(v) = p.edit().putBoolean("numericPad", v).apply()

    /** ?123キーを数字パッドにする (既定オフ。和之さん指示 2026-12-29、旧称「?123キーを特殊配列にする」)。
     *  オンで数字パッド (数字・記号の配列)、
     *  オフのときはQWERTYの枠のまま、英文字部分 (Q〜M) を記号キーに替えた配列を出す
     *  (割り当てのない qwer は入力できない)。
     *  あA1循環・数値欄の数字段は数字入力のため、設定によらず従来どおり */
    var numSymbolSpecial: Boolean
        get() = p.getBoolean("numSymbolSpecial", false)
        set(v) = p.edit().putBoolean("numSymbolSpecial", v).apply()

    // 通常幅・位置の設定は廃止 (非分割かつ片手オフは100%固定)。旧 widthPercent/offsetPercent の保存値は読まない

    /** 分割の中央ギャップ (全幅に対する%、既定20、10〜70)。メイン画面でのみ実質有効。画面×向き別記憶の形に揃える */
    fun gapPercentFor(profile: SizeAdjust.Profile): Int = intFor("gapPercent", profile, GAP_DEFAULT).coerceIn(GAP_MIN, GAP_MAX)
    fun setGapPercent(profile: SizeAdjust.Profile, v: Int) = putIntFor("gapPercent", profile, v.coerceIn(GAP_MIN, GAP_MAX))

    /** 片手モードの幅 (20〜100%、既定80%)。画面×向き別記憶 */
    fun oneHandWidthPercentFor(profile: SizeAdjust.Profile): Int =
        intFor("oneHandWidthPercent", profile, ONE_HAND_PERCENT).coerceIn(ONE_HAND_WIDTH_MIN, 100)
    fun setOneHandWidthPercent(profile: SizeAdjust.Profile, v: Int) =
        putIntFor("oneHandWidthPercent", profile, v.coerceIn(ONE_HAND_WIDTH_MIN, 100))

    /** フローティングの幅 (30〜100%、既定72%)。画面×向き別記憶 */
    fun floatWidthPercentFor(profile: SizeAdjust.Profile): Int =
        intFor("floatWidthPercent", profile, FLOAT_PERCENT).coerceIn(WIDTH_MIN, 100)
    fun setFloatWidthPercent(profile: SizeAdjust.Profile, v: Int) =
        putIntFor("floatWidthPercent", profile, v.coerceIn(WIDTH_MIN, 100))

    /** 片手モード: "off" / "left" / "right" */
    var oneHanded: String
        get() = p.getString("oneHanded", "off") ?: "off"
        set(v) = p.edit().putString("oneHanded", v).apply()

    /** 片手モードでQWERTYキー及び?123キーは除外する (既定オフ。和之さん指示 2026-12-29)。
     *  オフのときはQWERTY・?123配列も片手モードに寄せ、オンのときは幅100%にする
     *  (分割キーボードの除外がオフで分割条件を満たせば、その全幅の中で分割する) */
    var oneHandExcludeQwertyNumSymbol: Boolean
        get() = p.getBoolean("oneHandExcludeQwertyNumSymbol", false)
        set(v) = p.edit().putBoolean("oneHandExcludeQwertyNumSymbol", v).apply()

    /** 分割キーボードでQWERTYキー及び?123キーは除外する (既定オフ。和之さん指示 2026-12-29)。
     *  オフのときはQWERTY・?123配列も分割し、
     *  オンのときは分割せず幅100%にする。片手モード中は片手側の設定が優先する */
    var tabletExcludeQwertyNumSymbol: Boolean
        get() = p.getBoolean("tabletExcludeQwertyNumSymbol", false)
        set(v) = p.edit().putBoolean("tabletExcludeQwertyNumSymbol", v).apply()

    /** 分割キーボード (既定オン): 画面幅がしきい値超で左右に分けて中央にギャップを置く。片手・フローティング中は効かない */
    var splitKeyboard: Boolean
        get() = p.getBoolean("splitKeyboard", true)
        set(v) = p.edit().putBoolean("splitKeyboard", v).apply()

    /** 分割キーボードが有効になる画面幅のしきい値 (dp、300〜1000、既定600)。これを超えたら分割。
     *  画面×向き別記憶のカバー/メイン境界 (短辺600dp) は変わらない */
    var splitMinWidthDp: Int
        get() = SplitGeometry.clampSplitMinWidth(p.getInt("splitMinWidthDp", SplitGeometry.SPLIT_MIN_WIDTH_DP))
        set(v) = p.edit().putInt("splitMinWidthDp", SplitGeometry.clampSplitMinWidth(v)).apply()

    /** フローティング (画面の上の好きな所に小さく出す) と、その位置 (画面に対する割合) */
    var floating: Boolean
        get() = p.getBoolean("floating", false)
        set(v) = p.edit().putBoolean("floating", v).apply()
    fun floatXFor(profile: SizeAdjust.Profile): Float = floatFor("floatX", profile, 0.12f)
    fun setFloatX(profile: SizeAdjust.Profile, v: Float) = putFloatFor("floatX", profile, v)
    fun floatYFor(profile: SizeAdjust.Profile): Float = floatFor("floatY", profile, 0.45f)
    fun setFloatY(profile: SizeAdjust.Profile, v: Float) = putFloatFor("floatY", profile, v)

    /** フリック感度: 判定距離 (dp)。小さいほど敏感。既定20 = 現行値。GODAN (22dp固定) は対象外 */
    var flickThresholdDp: Int
        get() = SmallSettings.snapFlick(p.getInt("flickThresholdDp", SmallSettings.FLICK_DEFAULT))
        set(v) = p.edit().putInt("flickThresholdDp", SmallSettings.snapFlick(v)).apply()

    /** 長押し判定時間 (ms、200〜1000・50刻み、既定450 = 現行)。◀▶のリピート開始遅延は対象外。⌫長押しスライドと定型文つまみの長押しもこの時間 */
    var longPressMs: Int
        get() = SmallSettings.clampLong(p.getInt("longPressMs", SmallSettings.LONG_DEFAULT))
        set(v) = p.edit().putInt("longPressMs", SmallSettings.clampLong(v)).apply()

    /** バックスペースキーの拡張 (既定オフ): オンで⌫長押しスライドキー (文／単語・全削除・右側削除)。
     *  オフの間は従来どおり、押した瞬間に1文字消して押し続けると繰り返し削除する */
    var backspaceSlide: Boolean
        get() = p.getBoolean("backspaceSlide", false)
        set(v) = p.edit().putBoolean("backspaceSlide", v).apply()

    /** 候補バーの行数 (1〜3、既定1)・文字サイズ (12〜24sp、既定18)・行の高さ (32〜56dp、既定44) */
    var candidateRows: Int
        get() = SmallSettings.clampCandRows(p.getInt("candidateRows", 1))
        set(v) = p.edit().putInt("candidateRows", SmallSettings.clampCandRows(v)).apply()
    var candidateTextSp: Int
        get() = SmallSettings.clampCandText(p.getInt("candidateTextSp", SmallSettings.CAND_TEXT_DEFAULT))
        set(v) = p.edit().putInt("candidateTextSp", SmallSettings.clampCandText(v)).apply()
    var candidateRowDp: Int
        get() = SmallSettings.clampCandRow(p.getInt("candidateRowDp", SmallSettings.CAND_ROW_DEFAULT))
        set(v) = p.edit().putInt("candidateRowDp", SmallSettings.clampCandRow(v)).apply()

    /** 英字の表記違い候補 (既定オフ)。英字入力のときだけ候補帯に出し、タップで直前の単語を置き換える。
     *  パスワード・TYPE_NULL・メール・URL欄では出さない */
    var latinVariants: Boolean
        get() = p.getBoolean("latinVariants", false)
        set(v) = p.edit().putBoolean("latinVariants", v).apply()

    /** クリップボード履歴 (既定オン)。オフの間は新規コピーを記録せず、貼り付けチップも出さない (既存履歴は消さない) */
    var clipHistoryEnabled: Boolean
        get() = p.getBoolean("clipHistoryEnabled", true)
        set(v) = p.edit().putBoolean("clipHistoryEnabled", v).apply()

    /** クリップボード履歴の保持期間 (時間、1/24/168/720、既定720=30日=現行)。固定したものは対象外 */
    var clipRetentionHours: Int
        get() = ClipRetention.snap(p.getInt("clipRetentionHours", ClipRetention.DEFAULT_HOURS))
        set(v) = p.edit().putInt("clipRetentionHours", ClipRetention.snap(v)).apply()

    /** 撮影したスクリーンショットを候補帯に出す (既定オフ)。オンにしたときだけ写真の権限を求める */
    var screenshotCandidateEnabled: Boolean
        get() = p.getBoolean("screenshotCandidateEnabled", false)
        set(v) = p.edit().putBoolean("screenshotCandidateEnabled", v).apply()

    /** 候補に出した直近スクリーンショットの印。同じ撮影をキーボードを開くたびに出し直さない */
    var lastScreenshotCandidateKey: String
        get() = p.getString("lastScreenshotCandidateKey", "") ?: ""
        set(v) = p.edit().putString("lastScreenshotCandidateKey", v).apply()

    /** ターンフリック (既定オフ): かなフリックで指を曲げて濁音・半濁音・小書き・拗音を打つ */
    var turnFlick: Boolean
        get() = p.getBoolean("turnFlick", false)
        set(v) = p.edit().putBoolean("turnFlick", v).apply()

    /** トリムフリック (既定オン、ターンON時のみ): 外周の機能キーから文字キーへ滑らせて「っ」 */
    var trimFlick: Boolean
        get() = p.getBoolean("trimFlick", true)
        set(v) = p.edit().putBoolean("trimFlick", v).apply()

    /** ターン数字 (既定オン、ターンON時のみ): 下フリックから左へ曲げてそのキーの数字 */
    var turnNumbers: Boolean
        get() = p.getBoolean("turnNumbers", true)
        set(v) = p.edit().putBoolean("turnNumbers", v).apply()

    fun isDark(context: Context): Boolean = when (theme) {
        1 -> false
        2 -> true
        // プリセットは明暗が決まっている (さくら・抹茶・ラベンダーは明、ミッドナイト・Dracula は暗)
        in 3 until Themes.COUNT -> Themes.presetDark(theme) ?: false
        else -> (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    }

    val prefs get() = p

    companion object {
        const val HEIGHT_MIN = 60   // 高さの下限 (%)。和之さん指示 2026-12-29
        const val HEIGHT_MAX = 130
        const val WIDTH_MIN = 30          // フローティング幅の下限 (%)。和之さん指示 2026-12-29
        const val ONE_HAND_WIDTH_MIN = 20 // 片手幅の下限 (%)。和之さん指示 2026-12-29
        const val ONE_HAND_PERCENT = 80   // 片手モードの幅の既定 (20〜100%で調整可)
        const val FLOAT_PERCENT = 72      // フローティングの幅の既定 (30〜100%で調整可)
        const val GAP_MIN = 10            // 分割ギャップの下限 (%)
        const val GAP_MAX = 70            // 分割ギャップの上限 (%)。和之さん指示 2026-12-29
        const val GAP_DEFAULT = 20
    }
}

/**
 * キーを押したときの振動。振動モーターを直接鳴らすので、端末の「タッチ時の振動」の設定に関係なく鳴る
 * (VIBRATE はインストール時に自動で許可される権限で、確認の画面は出ない)。
 */
class Haptics(context: Context) {
    private val vib: Vibrator? =
        if (Build.VERSION.SDK_INT >= 31) (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
        else @Suppress("DEPRECATION") (context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator)

    /** strength: 0 弱 (カチッ), 1 中 (クリック), 2 強 (重いクリック) */
    fun tick(strength: Int) {
        val v = vib ?: return
        if (!v.hasVibrator()) return
        val effect = if (Build.VERSION.SDK_INT >= 29) {
            VibrationEffect.createPredefined(
                when (strength) {
                    2 -> VibrationEffect.EFFECT_HEAVY_CLICK
                    1 -> VibrationEffect.EFFECT_CLICK
                    else -> VibrationEffect.EFFECT_TICK
                },
            )
        } else {
            VibrationEffect.createOneShot(longArrayOf(10, 20, 35)[strength.coerceIn(0, 2)], VibrationEffect.DEFAULT_AMPLITUDE)
        }
        runCatching { v.vibrate(effect) }
    }
}
