package com.shunti.japaneseime

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.text.method.LinkMovementMethod
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import kotlin.math.roundToInt

/**
 * アプリの画面 = 設定画面。キーボードを使えるようにする手順、試し打ち、振動・見た目・学習の設定、ライセンスなど。
 * 部品は Android 標準のものだけ (AndroidX を使わない)。設定はキーボードを次に開いたときに反映される。
 */
class MainActivity : Activity() {
    private lateinit var settings: Settings
    private lateinit var haptics: Haptics
    private lateinit var col: LinearLayout
    private lateinit var step1: TextView
    private lateinit var step2: TextView
    private lateinit var scroll: ScrollView
    private lateinit var dictSection: View
    private lateinit var templateSection: View
    private lateinit var templateList: LinearLayout
    private val templateRows = ArrayList<View>()   // 定型文の行 (長押しスライド並び替えでずらすため)
    private lateinit var dictReading: EditText
    private lateinit var dictList: LinearLayout
    /** 辞書の一覧で見ているパック: null = すべて、"" = 未収録、それ以外 = そのパック (PC 版の設定と同じ見方。2026-12-26) */
    private var dictPack: String? = null
    private var dictPackNew: String? = null   // 作ったばかりでまだ語の無いパック (語を入れるまで一覧に出す)
    private lateinit var dictPackChips: LinearLayout
    private lateinit var dictPackOps: LinearLayout
    private lateinit var dictTarget: TextView
    private lateinit var dictCount: TextView
    private lateinit var dictFileResult: TextView
    private lateinit var suppList: LinearLayout
    private lateinit var screenshotSwitch: Switch
    // モダンUI (2026-12-29、Sweet IME 参考): ホーム (状態・試し打ち・設定一覧) とカテゴリ別ページ
    private lateinit var homePage: LinearLayout
    private lateinit var settingsList: LinearLayout
    private var currentCard: LinearLayout? = null
    private val pages = ArrayList<LinearLayout>()
    private val summaries = ArrayList<Pair<TextView, () -> String>>()
    private val dp get() = resources.displayMetrics.density

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        settings = Settings(this)
        haptics = Haptics(this)
        col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(20), px(20), px(20), px(40))
        }
        scroll = ScrollView(this).apply {
            setBackgroundColor(bgColor())
            addView(col)
            // 画面の端まで描く端末 (Android 15 以降) で、状態バーとナビゲーションバーに重ならないように
            setOnApplyWindowInsetsListener { v, insets ->
                if (android.os.Build.VERSION.SDK_INT >= 30) {
                    val b = insets.getInsets(android.view.WindowInsets.Type.systemBars())
                    v.setPadding(b.left, b.top, b.right, b.bottom)
                }
                insets
            }
        }
        setContentView(scroll)
        build()
        // Android 16 (targetSdk 36) では予測戻るが既定有効で onBackPressed が呼ばれないため、API 33+ はコールバックで受ける
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            onBackInvokedDispatcher.registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT) {
                if (pages.any { it.visibility == View.VISIBLE }) showHome() else finish()
            }
        }
        val restored = savedInstanceState?.getInt("page", -1) ?: -1
        if (restored in pages.indices) showPage(pages[restored]) else jumpTo(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        jumpTo(intent)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("page", pages.indexOfFirst { it.visibility == View.VISIBLE })
    }

    /** キーボードのメニューの「辞書に登録」から来たときは、ユーザー辞書の所へ */
    private fun jumpTo(intent: Intent?) {
        // キーボードのマイクから来た (録音の権限が無い): 権限を求める
        if (intent?.getStringExtra("section") == "mic") {
            if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED)
                requestPermissions(arrayOf(android.Manifest.permission.RECORD_AUDIO), REQ_MIC)
            return
        }
        // キーボードのメニューの「定型文編集」から来たときは、定型文の一覧 (10件全部) の所へ
        if (intent?.getStringExtra("section") == "templates") {
            refreshTemplates()
            showPage(templateSection)
            return
        }
        if (intent?.getStringExtra("section") != "dict") return
        showPage(dictSection)
        dictReading.requestFocus()
    }

    private fun hasScreenshotPermission(): Boolean =
        ScreenshotCandidate.hasPermission(android.os.Build.VERSION.SDK_INT) {
            checkSelfPermission(it) == android.content.pm.PackageManager.PERMISSION_GRANTED
        }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQ_SCREENSHOT) return
        // 全許可でも部分許可 (選んだ写真だけ) でもよい。どちらも無ければオフに戻す
        if (!hasScreenshotPermission()) {
            settings.screenshotCandidateEnabled = false
            if (::screenshotSwitch.isInitialized) screenshotSwitch.isChecked = false
            android.widget.Toast.makeText(this, "写真へのアクセスが許可されなかったため、オフに戻しました", android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    override fun onResume() {
        super.onResume()
        updateSteps()
        refreshSummaries()
        refreshTemplates()
        refreshSuppressed()   // キーボードで消した候補を読み直す
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) updateSteps()   // キーボードの選択の画面から戻ったとき
    }

    private fun px(v: Int) = (v * dp).toInt()

    // ---------------------------------------------------------------- 画面の組み立て
    private fun build() {
        homePage = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        addRow(homePage)
        homePage.addView(text("shunti IME", 32f, bold = true))
        homePage.addView(text("文脈を読む AI 変換（shuntelligence）で打つ、日本語のフリックキーボード。変換は端末の中だけで行い、通信はしません。", 14f, secondary = true))

        // 状態カード: 有効化・切り替えの手順と主ボタン
        val status = homeCard()
        step1 = text("", 15f)
        status.addView(step1)
        step2 = text("", 15f)
        status.addView(step2)
        status.addView(filledButton("キーボードを切り替える") { (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker() }, lp(top = 12))
        status.addView(button("キーボードの設定を開く") { startActivity(Intent(android.provider.Settings.ACTION_INPUT_METHOD_SETTINGS)) }, lp(top = 10))

        homePage.addView(accentLabel("試し打ち"), lp(top = 28))
        val trial = homeCard(top = 10)
        trial.addView(editText().apply {
            hint = "ここをタップして入力してみてください"
            minLines = 2
            gravity = Gravity.TOP
        })

        homePage.addView(accentLabel("設定"), lp(top = 28))
        settingsList = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(8), px(6), px(8), px(6))
            background = rounded(cardColor(), 24)
        }
        homePage.addView(settingsList, lp(top = 10))
        homePage.addView(text("設定はキーボードを次に表示したときに反映されます。", 13f, secondary = true), lp(top = 16))

        section("入力", "あ") { kanaLabel() + "・英字 " + if (settings.alphaLayout == "FLICK") "フリック" else "QWERTY" }
        addRow(text("かなの配列", 14f, secondary = true))
        val kanaLayouts = listOf("FLICK", "QWERTY", "GODAN")
        addRow(radios(listOf("フリック", "QWERTY (ローマ字)", "GODAN (ローマ字)"), kanaLayouts.indexOf(settings.kanaLayout).coerceAtLeast(0)) {
            settings.kanaLayout = kanaLayouts[it]
        })
        addRow(switch("GODAN を左右反転", settings.godanMirror) { settings.godanMirror = it }, lp(top = 4))
        addRow(text("英字の配列", 14f, secondary = true), lp(top = 8))
        addRow(radios(listOf("QWERTY", "フリック"), if (settings.alphaLayout == "FLICK") 1 else 0) {
            settings.alphaLayout = if (it == 1) "FLICK" else "QWERTY"
        })
        // ライブ変換 (入力中の文字も変換して表示): PC 版と同じ オフ・遅延 (打つ手が止まってから)・常時 (2026-12-06)
        addRow(text("ライブ変換 (入力中の文字も変換して表示)", 14f, secondary = true), lp(top = 8))
        addRow(radios(listOf("オフ", "遅延", "常時"), if (!settings.liveDisplay) 0 else if (settings.liveWait) 1 else 2) {
            settings.liveDisplay = it > 0
            settings.liveWait = it == 1
        })
        addRow(text("遅延は、打つ手が止まってから変換します。", 12f, secondary = true))
        addRow(switch("句読点を入力中の文字にする", settings.punctComposing) { settings.punctComposing = it }, lp(top = 8))
        addRow(text("オンにすると、何も打っていない時の句読点 (、。！？…) もすぐには確定せず、続けて打った字と一緒に確定します。", 12f, secondary = true))
        addRow(switch("グライド入力", settings.glideEnabled) { settings.glideEnabled = it }, lp(top = 8))
        addRow(text("QWERTY のキーをなぞって入力する (ローマ字・英語)", 12f, secondary = true))
        addRow(switch("声の入力", settings.voiceEnabled) {
            settings.voiceEnabled = it
            if (it && checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED)
                requestPermissions(arrayOf(android.Manifest.permission.RECORD_AUDIO), REQ_MIC)
        }, lp(top = 8))
        addRow(text("何も入力していない時、候補バーの左端にマイクが出ます。押して話し、もう一度押すと変換します。声はこの端末の中だけで変換し、外には送りません。初めて使う時は準備に 30 秒ほどかかります", 12f, secondary = true))
        addRow(switch("声の入力の学習", settings.voiceLearn) { settings.voiceLearn = it }, lp(top = 8))
        addRow(text("文節の候補を選び直すと、その語と聞き間違いの癖を少しずつ覚えます", 12f, secondary = true))
        addRow(button("声の学習をリセット") {
            AlertDialog.Builder(this)
                .setMessage("声の入力で覚えた語と聞き間違いの癖をすべて消しますか？")
                .setPositiveButton("消す") { _, _ -> java.io.File(filesDir, "voice_learn.tsv").delete() }
                .setNegativeButton("やめる", null)
                .show()
        }, lp(top = 4))
        addRow(switch("あA キーで数字パッドにも切り替える", settings.numericPad) { settings.numericPad = it }, lp(top = 8))
        addRow(text("オンにすると、あA キーで 日本語 → 英字 → 数字 → 日本語 と回ります。", 12f, secondary = true))
        addRow(switch("?123キーを数字パッドにする", settings.numSymbolSpecial) { settings.numSymbolSpecial = it }, lp(top = 8))
        addRow(text("オンのときは、QWERTYの?123キーで数字パッド (数字・記号の配列) が出ます。オフのときは、QWERTYの枠のまま英文字部分が記号キーに替わった配列が出ます (qwer は入力できません)。どちらの配列も、片手モードと分割キーボードでの幅は下の除外設定で決まります。あAキーで回る数字段と数値欄では、オフでも従来どおり数字が出ます。", 12f, secondary = true))
        // フリック感度: 右ほど敏感 (判定距離が短い)。保存値は判定距離dp
        val flickLabel = text("", 14f, secondary = true)
        fun showFlick(dp: Int) { flickLabel.text = "フリック感度  ${dp}dp${if (dp == SmallSettings.FLICK_DEFAULT) " (標準)" else ""}" }
        showFlick(settings.flickThresholdDp)
        addRow(flickLabel, lp(top = 12))
        addRow(seekBar().apply {
            max = SmallSettings.FLICK_CHOICES.size - 1
            progress = SmallSettings.FLICK_CHOICES.size - 1 - SmallSettings.FLICK_CHOICES.indexOf(settings.flickThresholdDp)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar, p: Int, fromUser: Boolean) {
                    val v = SmallSettings.FLICK_CHOICES[SmallSettings.FLICK_CHOICES.size - 1 - p]
                    showFlick(v)
                    if (fromUser) settings.flickThresholdDp = v
                }
                override fun onStartTrackingTouch(s: SeekBar) {}
                override fun onStopTrackingTouch(s: SeekBar) {}
            })
        })
        addRow(text("右へ行くほど短い移動でフリックと判定します。かな・英字フリックと数字パッドに効きます (GODAN は対象外)。", 12f, secondary = true))
        addRow(slider("長押し判定時間", "ms", SmallSettings.LONG_MIN, SmallSettings.LONG_MAX, 50, settings.longPressMs) {
            settings.longPressMs = it
        }, lp(top = 8))
        addRow(text("記号・空白の長押し (片手切替)、確定キーの長押し (残りを全部確定)、⌫の長押し (スライドキー表示)、定型文のつまみの長押し (並び替え) の判定時間です。◀▶ の繰り返し開始は変わりません。", 12f, secondary = true))
        addRow(switch("バックスペースキーの拡張", settings.backspaceSlide) { settings.backspaceSlide = it }, lp(top = 8))
        addRow(text("オンにすると、⌫を長押ししている間スライドキーが出て、左へ滑らせると文／単語単位・左側全部、上 (最上段では下) へ滑らせるとカーソル右側を1文字ずつ・右側全部を消せます。オフの間は従来どおり、押し続けると繰り返し削除します。", 12f, secondary = true))
        addRow(switch("英字の表記違い候補", settings.latinVariants) { settings.latinVariants = it }, lp(top = 8))
        addRow(text("英字を打つと候補帯に大文字・小文字・全角の形が出て、タップで直前の単語を置き換えます。パスワード・メール・URL の欄では出しません。", 12f, secondary = true))
        addRow(switch("ターンフリック", settings.turnFlick) { settings.turnFlick = it }, lp(top = 8))
        addRow(text("かなフリックで指を曲げて、濁音・半濁音・小書き (ぁ・ゃ など)・拗音を打てます。あ段は右上 (ぱ は左上) へ斜めにフリックします。曲げる先はキーの角に表示されます。", 12f, secondary = true))
        addRow(switch("トリムフリック", settings.trimFlick) { settings.trimFlick = it }, lp(top = 8))
        addRow(text("キーボードの外周の機能キー (⌫・◀・▶ を除く) から文字キーの上へ指を滑らせて離すと「っ」を入力します。ターンフリックがオンのときのみ有効です。", 12f, secondary = true))
        addRow(switch("ターンフリックの数字入力", settings.turnNumbers) { settings.turnNumbers = it }, lp(top = 8))
        addRow(text("お段の方向 (下) へフリックしてから左へ曲げて、左の数字の位置まで動かすと半角の数字を入力します (あ＝1、か＝2 … わ＝0)。ターンフリックがオンのときのみ有効です。", 12f, secondary = true))

        section("変換", "変") { if (settings.model == "light") "軽量 (XS5)" else "標準 (S8)" }
        addRow(text("変換モデル", 14f, secondary = true))
        addRow(radios(listOf("標準 (S8)", "軽量 (XS5)"), if (settings.model == "light") 1 else 0) {
            settings.model = if (it == 1) "light" else "standard"
        })
        addRow(text("変換が遅いと感じる端末では軽量にしてください。次にキーボードを開いたときから変わります。", 12f, secondary = true))

        section("振動", "振") { if (settings.haptic) "オン・" + listOf("弱", "中", "強")[settings.hapticStrength.coerceIn(0, 2)] else "オフ" }
        val strength = radios(listOf("弱", "中", "強"), settings.hapticStrength) {
            if (!settings.haptic) return@radios
            settings.hapticStrength = it
            haptics.tick(it)   // 強さを選んだら一度鳴らす
        }
        addRow(switch("キー入力時の振動", settings.haptic) {
            settings.haptic = it
            setEnabledRecursive(strength, it); strength.alpha = if (it) 1f else 0.4f
            if (it) haptics.tick(settings.hapticStrength)
        })
        addRow(text("強さ", 14f, secondary = true), lp(top = 8))
        addRow(strength)
        setEnabledRecursive(strength, settings.haptic); strength.alpha = if (settings.haptic) 1f else 0.4f
        addRow(text("端末の「タッチ時の振動」の設定に関係なく鳴ります。", 12f, secondary = true))

        // テーマとフォント (B案、Sweet IME 参考): ミニキーボードのプレビューでテーマを選び、
        // フォントは見本文字付きで標準/明朝・セリフ/等幅/ファイル、加えてキーの枠オン/オフ
        section("テーマとフォント", "色") {
            Themes.label(settings.theme) + "・" + fontLabel()
        }
        addRow(accentLabel("キーボードと候補のフォント"))
        val fontSample = text("あいうえお　日本語　Aa 123", 20f).apply {
            typeface = JpFont.get(this@MainActivity)   // 見本だけ設定どおりのフォントで描く
        }
        addRow(fontSample, lp(top = 6))
        java.io.File(filesDir, "custom_font.tmp").delete()   // 取り込み中断の残骸掃除
        val customExists = JpFont.customFile(this).isFile
        addRow(radios(
            listOf("標準", "明朝・セリフ", "等幅", if (customExists) "カスタム" else "ファイルから選ぶ"),
            settings.fontChoice,
        ) { pick ->
            if (pick == 3 && !JpFont.customFile(this).isFile) {
                // まだファイルが無いときは選択にせず、ファイル選択を開く (取り込めたら選び直す)
                startActivityForResult(
                    Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"),
                    REQ_FONT,
                )
            } else {
                settings.fontChoice = pick
                fontSample.typeface = JpFont.get(this)
            }
        }, lp(top = 4))
        addRow(filledButton("フォントファイルを選ぶ (TTF・OTF)") {
            startActivityForResult(
                Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"),
                REQ_FONT,
            )
        }, lp(top = 10))
        if (customExists) {
            addRow(text("選択中ファイル: " + settings.customFontName.ifEmpty { "(名前なし)" } +
                "。アプリ内へ写して保存するので、元のファイルを消しても使えます。足りない字は同梱フォントで補います" + if (android.os.Build.VERSION.SDK_INT >= 29) "。" else " (Android 10以降)。", 12f, secondary = true))
            addRow(button("カスタムフォントを消す") {
                AlertDialog.Builder(this)
                    .setTitle("カスタムフォントを消す")
                    .setMessage("取り込んだフォントを消して、標準フォントに戻しますか？")
                    .setPositiveButton("消す") { _, _ ->
                        JpFont.customFile(this).delete()
                        settings.customFontName = ""
                        if (settings.fontChoice == 3) settings.fontChoice = 0
                        recreate()
                    }
                    .setNegativeButton("やめる", null)
                    .show()
            })
        } else {
            addRow(text("明朝・セリフと等幅は端末内蔵の書体を使います (日本語の字形は端末により変わります)。ファイルはアプリ内へ写して保存し、足りない字は同梱フォントで補います" + if (android.os.Build.VERSION.SDK_INT >= 29) "。" else " (Android 10以降)。", 12f, secondary = true))
        }
        addRow(accentLabel("テーマ"), lp(top = 20))
        addRow(themePreviewGrid(), lp(top = 8))
        addRow(text("テーマはキーボードと候補帯の色です。設定画面自体の色は端末のナイトモードに合わせます。キーボードの ⚙ メニューのテーマでも順に切り替えられます。", 12f, secondary = true))
        addRow(accentLabel("キー"), lp(top = 20))
        addRow(switch("キーの枠", settings.keyFrame) { settings.keyFrame = it }, lp(top = 4))
        addRow(text("キーの背景を表示します。オフにすると、押したキーと改行などの強調キーのほかは文字だけを表示します。", 12f, secondary = true))

        section("見た目", "見") { "サイズ・分割・片手・候補バー" }
        // 高さ・幅・位置・分割ギャップはカバー/メイン×縦向き/横向き別に記憶する。ここでは開いている画面と向きの値を編集する
        val profile = SizeAdjust.profile(
            resources.configuration.smallestScreenWidthDp, resources.configuration.screenWidthDp,
            resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE,
        )
        val scLabel = " (${SizeAdjust.profileLabel(profile)})"
        // 分割の中央の空きはメイン画面の値。カバー画面で開いたときはメイン画面・縦向きを編集する
        val gapProfile = if (profile.screen == SizeAdjust.ScreenClass.MAIN) profile
            else SizeAdjust.Profile(SizeAdjust.ScreenClass.MAIN, SizeAdjust.OrientationClass.PORTRAIT)
        addRow(text("キーボードの高さ・幅・位置は、カバー画面とメイン画面、それぞれ縦向きと横向きで別々に覚えます。いまは${SizeAdjust.profileLabel(profile)}の値を編集しています。", 12f, secondary = true))
        val hLabel = text("", 14f, secondary = true)
        fun showH(v: Int) { hLabel.text = "キーボードの高さ$scLabel  $v%" }
        showH(settings.heightPercentFor(profile))
        addRow(hLabel, lp(top = 12))
        addRow(seekBar().apply {
            max = (Settings.HEIGHT_MAX - Settings.HEIGHT_MIN) / 5
            progress = (settings.heightPercentFor(profile) - Settings.HEIGHT_MIN) / 5
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar, p: Int, fromUser: Boolean) {
                    val v = Settings.HEIGHT_MIN + p * 5
                    showH(v)
                    if (fromUser) settings.setHeightPercent(profile, v)
                }
                override fun onStartTrackingTouch(s: SeekBar) {}
                override fun onStopTrackingTouch(s: SeekBar) {}
            })
        })
        addRow(slider("キーボードの下の余白 (画面下のボタンと重なるとき)", "dp", 0, 48, 4, settings.bottomExtraDp) {
            settings.bottomExtraDp = it
        }, lp(top = 8))
        addRow(text("非分割で片手モードがオフのときは、幅は画面いっぱい (100%) 固定です。狭くしたいときは片手モードかフローティングを使ってください。", 12f, secondary = true), lp(top = 8))
        addRow(slider("分割の中央の空き (${SizeAdjust.profileLabel(gapProfile)})", "%", Settings.GAP_MIN, Settings.GAP_MAX, 1, settings.gapPercentFor(gapProfile)) {
            settings.setGapPercent(gapProfile, it)
        }, lp(top = 8))
        addRow(text("片手モード", 14f, secondary = true), lp(top = 12))
        addRow(radios(listOf("オフ", "左手", "右手"), listOf("off", "left", "right").indexOf(settings.oneHanded).coerceAtLeast(0)) {
            settings.oneHanded = listOf("off", "left", "right")[it]
            if (it != 0) settings.floating = false
        })
        addRow(slider("片手モードの幅$scLabel", "%", Settings.ONE_HAND_WIDTH_MIN, 100, 5, settings.oneHandWidthPercentFor(profile)) { settings.setOneHandWidthPercent(profile, it) }, lp(top = 8))
        addRow(switch("片手モードでQWERTYキー及び?123キーは除外する", settings.oneHandExcludeQwertyNumSymbol) { settings.oneHandExcludeQwertyNumSymbol = it }, lp(top = 8))
        addRow(text("既定はオフで、オフのときはQWERTYと?123の配列も片手モードに寄ります。オンにすると、片手モードの間も幅100%になります (分割キーボードの除外がオフで分割条件を満たせば、その中で分割します)。", 12f, secondary = true))
        addRow(switch("フローティング (画面の上の好きな所に小さく出す)", settings.floating) { settings.floating = it }, lp(top = 8))
        addRow(slider("フローティングの幅$scLabel", "%", Settings.WIDTH_MIN, 100, 5, settings.floatWidthPercentFor(profile)) { settings.setFloatWidthPercent(profile, it) }, lp(top = 8))
        addRow(text("フローティングは上端のつまみで動かせます。片手・フローティングは、キーボードの ⚙ からも切り替えられます。", 12f, secondary = true))
        addRow(switch("分割キーボード (広い画面で左右に分ける)", settings.splitKeyboard) { settings.splitKeyboard = it }, lp(top = 8))
        addRow(slider("分割が有効になる画面幅 (これを超えたら分割)", "dp",
            SplitGeometry.SPLIT_MIN_WIDTH_MIN, SplitGeometry.SPLIT_MIN_WIDTH_MAX, 10, settings.splitMinWidthDp) {
            settings.splitMinWidthDp = it
        }, lp(top = 8))
        addRow(switch("分割キーボードでQWERTYキー及び?123キーは除外する", settings.tabletExcludeQwertyNumSymbol) { settings.tabletExcludeQwertyNumSymbol = it }, lp(top = 8))
        addRow(text("既定はオフで、オフのときはQWERTYと?123の配列も左右に分かれます。オンにすると、分割せず幅100%になります。片手モードの間は片手側の除外設定が優先します。", 12f, secondary = true))
        addRow(text("分割が有効になる画面幅の既定は600dpです。画面幅がこの値を超えると、フリック等を左右に分けて中央に空きを作ります。フローティングの間は効きません。片手の間は、片手の除外がオンで分割キーボードの除外がオフのQWERTY・?123を除き、分割は効きません。記号・絵文字の一覧は片手の設定によらず画面いっぱいに広がり、かなフリックへ戻ると片手に戻ります。キーボードの ⚙ からも切り替えられます。⚙メニューの分割は実際に効いているときだけオン表示になり、片手の除外だけがオンの間は「分割 (QWERTY・?123のみ)」と表示されます。カバー画面とメイン画面で別々に覚える高さなどの境目 (短辺600dp) は、この設定では変わりません。", 12f, secondary = true))
        addRow(switch("フリックの上下左右の字を出す", settings.flickHints) { settings.flickHints = it }, lp(top = 8))
        addRow(switch("フリックガイドを出す", settings.flickGuide) { settings.flickGuide = it }, lp(top = 8))
        addRow(text("フリックのキーを押している間、上下左右の字を十字ガイドで大きく出し、今選んでいる字を色で示します。ターンフリック中は現在の選択と、曲げる先の印に追従します。", 12f, secondary = true))
        addRow(switch("フリックガイドをキーの上に出す", settings.flickGuideAbove) { settings.flickGuideAbove = it }, lp(top = 8))
        addRow(text("Gboardと同じように、キーを押した直後は円形ガイドの中に上下左右の字を出し、フリックで文字を選ぶと選んだ字だけを大きな円でキーの上に出します。ターンフリック中は「にゃ」「のう」のような複合字が出ます。オフのときはキー位置に十字ガイドを出します。", 12f, secondary = true))
        addRow(slider("候補バーの行数", "行", SmallSettings.CAND_ROWS_MIN, SmallSettings.CAND_ROWS_MAX, 1, settings.candidateRows) {
            settings.candidateRows = it
        }, lp(top = 8))
        addRow(slider("候補の文字サイズ", "sp", SmallSettings.CAND_TEXT_MIN, SmallSettings.CAND_TEXT_MAX, 1, settings.candidateTextSp) {
            settings.candidateTextSp = it
        }, lp(top = 8))
        addRow(slider("候補バーの行の高さ", "dp", SmallSettings.CAND_ROW_MIN, SmallSettings.CAND_ROW_MAX, 2, settings.candidateRowDp) {
            settings.candidateRowDp = it
        }, lp(top = 8))
        addRow(text("候補を2〜3行にすると帯が高くなります。提案の表示と両立します。見た目の変更は、キーボードを次に開いたときに反映されます。", 12f, secondary = true))

        // 定型文 (A案): 枠は10件固定で追加ボタンは無い。未設定は空欄で出し、押すと編集画面になる
        section("定型文", "定") { "設定済み " + TemplateStore.load(this).count { it.isSet } + " / 10 件" }
        templateSection = pages.last()
        addRow(text(
            "あA1／あaキーの長押しで一覧を開き、名前を選ぶと本文を貼り付けます (未確定文字がある間は開きません。パスワード欄でも使えます)。" +
                "枠は10件で、未設定の枠は空欄です。枠を押すと編集でき、編集画面で削除すると未設定に戻ります。左のつまみ (⋮⋮) を長押しして上下にスライドすると並び替えできます (貼り付け一覧の順も変わります)。",
            13f, secondary = true,
        ))
        val templateCard = card("定型文一覧")
        // ドラッグ中の行の影が一覧・カードの縁で切れないようにする (行本体は一覧内に収まる)
        templateCard.clipToPadding = false
        templateList = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
        }
        templateCard.addView(templateList)
        refreshTemplates()

        section("ユーザー辞書", "辞") { UserDict.get(this).list(null).size.toString() + " 件" }
        dictSection = pages.last()
        addRow(text(
            "登録した単語は、AI 変換が文の中でもほかの語と比べて選びます (しゅんてぃはすごい → shuntiはすごい)。" +
                "動詞・形容詞は活用した形 (ググれば・ググった) でも変換されます。",
            13f, secondary = true,
        ))
        // HarmonyOS 版の設定と同じく、まとまりごとに角の丸いカードに分ける (ユーザー 2026-12-26「ボタンの重なり・場所が分かりにくい」)
        // 1. パック: 横に並んだ札から選ぶ。選んだパックの操作はその下に
        val packCard = card("パック")
        packCard.addView(text("見るパックを選びます。登録と取り込みは、選んでいるパックに入ります。", 12f, secondary = true))
        dictPackChips = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        packCard.addView(android.widget.HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(dictPackChips)
        }, lp(top = 8))
        dictPackOps = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        dictPackOps.addView(flatButton("名前を変える") { renamePack() }, weighted())
        dictPackOps.addView(flatButton("パックを消す", danger = true) { deletePack() }, weighted(left = 8))
        packCard.addView(dictPackOps, lp(top = 8))

        // 2. 登録
        val addCard = card("単語を登録")
        dictTarget = text("", 12f, secondary = true)
        addCard.addView(dictTarget)
        dictReading = editText().apply { hint = "読み (ひらがな)"; setSingleLine() }
        val dictWord = editText().apply { hint = "単語"; setSingleLine() }
        addCard.addView(dictReading)
        addCard.addView(dictWord)
        val posKeys = UserDict.POS_LABELS.keys.toList()
        var pos = "noun"
        var group = "godan"
        val groupRow = chipGroup(listOf("五段 (書く・ググる)", "一段 (食べる)"), 0) { group = if (it == 1) "ichidan" else "godan" }
        groupRow.visibility = View.GONE
        addCard.addView(text("品詞", 13f, secondary = true), lp(top = 8))
        addCard.addView(chipGroup(UserDict.POS_LABELS.values.toList(), 0) {
            pos = posKeys[it]
            groupRow.visibility = if (pos == "verb") View.VISIBLE else View.GONE
        })
        addCard.addView(groupRow, lp(top = 8))
        val dictError = text("", 13f, secondary = true)
        addCard.addView(filledButton("登録") {
            val err = UserDict.get(this).add(dictReading.text.toString(), dictWord.text.toString(), pos, group, dictPack ?: "")
            dictError.text = err ?: ""
            if (err == null) {
                dictReading.setText("")
                dictWord.setText("")
                refreshDict()
            }
        }, lp(top = 12))
        addCard.addView(dictError)

        // 3. 一覧: 行を押すと「移す・削除」を選ぶ (ボタンを行に並べない)
        val listCard = card("登録した単語")
        dictCount = text("", 12f, secondary = true)
        listCard.addView(dictCount)
        dictList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        listCard.addView(dictList)

        // 4. ファイル (issue #87)。形は userdict.json・読み<TAB>単語<TAB>品詞・CSV (MS-IME・Google 日本語入力・PC 版の書き出しも)
        val fileCard = card("ファイル")
        fileCard.addView(text("MS-IME・Google 日本語入力・PC 版の書き出したファイルを読めます。書き出しは、いま見ているパックの分です。", 12f, secondary = true))
        val io = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        io.addView(flatButton("取り込む") {
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), REQ_DICT_IMPORT)
        }, weighted())
        io.addView(flatButton("書き出す") {
            if (UserDict.get(this).list(dictPack).isEmpty()) { dictFileResult.text = "書き出す語がありません"; return@flatButton }
            chooseExportFormat()
        }, weighted(left = 8))
        fileCard.addView(io, lp(top = 8))
        dictFileResult = text("", 13f, secondary = true)
        fileCard.addView(dictFileResult)
        dictIoResult = dictFileResult
        refreshDict()

        // 削除した候補 (2026-12-09、HarmonyOS 版と同じ): キーボードで候補を長押しして消したものを戻す
        section("削除した候補", "削") { "候補を長押しして消したもの" }
        addRow(text("キーボードで候補を長押しして「候補から削除」したものです。戻すとまた出ます。ここで足すこともできます。読みを空けると、読みに関係なくその表記を含む候補を出しません。", 14f, secondary = true))
        val supRead = editText().apply { hint = "読み (空けるとすべての読み)"; setSingleLine() }
        val supWord = editText().apply { hint = "出さない表記"; setSingleLine() }
        val supErr = text("", 12f, secondary = true)
        addRow(supRead, lp(top = 4))
        addRow(supWord)
        addRow(button("足す") {
            val err = Suppressed.addManual(this, supRead.text.toString(), supWord.text.toString())
            supErr.text = err ?: ""
            if (err == null) { supRead.setText(""); supWord.setText(""); refreshSuppressed() }
        }, lp(top = 4))
        addRow(supErr)
        suppList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        addRow(suppList)
        refreshSuppressed()

        section("学習・クリップボード", "学") { "AI学習 " + if (settings.aiLearn) "オン" else "オフ" }
        addRow(text("選んだ候補を覚えて、次から前に出します。覚えた中身はこの端末の中だけに保存します。", 14f, secondary = true))
        addRow(switch("AI学習 (確定した文から、この端末の中で変換を育てます)", settings.aiLearn) { settings.aiLearn = it }, lp(top = 4))
        addRow(text("最初はオフです。次にキーボードを開いたときから変わります。", 12f, secondary = true))
        val inferSwitch = switch("読みを推し量って覚える", settings.inferReadings) { settings.inferReadings = it }
        fun syncInferEnabled() {
            val on = settings.learnUnknownWords
            inferSwitch.isEnabled = on
            inferSwitch.alpha = if (on) 1f else 0.4f
        }
        addRow(switch("未知語を覚える", settings.learnUnknownWords) {
            settings.learnUnknownWords = it
            syncInferEnabled()
        }, lp(top = 8))
        addRow(text("組み立てた未知語を覚えます (読みを推し量る動き・新語追加もまとめて止めます)", 12f, secondary = true))
        addRow(inferSwitch, lp(top = 8))
        addRow(text("消した読みや文の途中で消した続きから読みを推し量って覚えます", 12f, secondary = true))
        syncInferEnabled()
        addRow(button("学習をリセット") {
            AlertDialog.Builder(this)
                .setTitle("学習をリセット")
                .setMessage("覚えた変換をすべて消します。元に戻せません。")
                .setPositiveButton("消す") { _, _ ->
                    Learning.get(this).apply { clear(); save() }
                    UnknownWordsStore.get(this).clear()
                    // AI学習の中身も、どのモデルの分も (ai_learn.bin・ai_learn_<モデルの印>.bin・表記ごとの点数 ai_words.bin。キーボードは次に開いたときに初めの値に戻る)
                    filesDir.listFiles()?.filter { (it.name.startsWith("ai_learn") && it.name.endsWith(".bin")) || it.name == "ai_words.bin" }?.forEach { it.delete() }
                    SentenceFlow.init(this); SentenceFlow.clear()
                }
                .setNegativeButton("やめる", null)
                .show()
        })
        addRow(switch("クリップボードの履歴", settings.clipHistoryEnabled) { settings.clipHistoryEnabled = it }, lp(top = 8))
        addRow(text("コピーした文・画像・動画を履歴に残して、⚙ メニューから貼り付けられるようにします。オフの間は新しく記録せず、貼り付けのチップも出ません (今ある履歴は消えません)。", 12f, secondary = true))
        screenshotSwitch = switch("撮影したスクリーンショットを候補に出す", settings.screenshotCandidateEnabled) {
            settings.screenshotCandidateEnabled = it
            // 権限を求めるのは、ここでオンにしたときだけ (既定オフ。オフの間は写真を見ない)
            if (it && !hasScreenshotPermission())
                requestPermissions(ScreenshotCandidate.permissionsToRequest(android.os.Build.VERSION.SDK_INT).toTypedArray(), REQ_SCREENSHOT)
        }
        addRow(screenshotSwitch, lp(top = 8))
        addRow(text("オンにすると写真へのアクセスを求めます。撮影後5分以内のスクリーンショットだけを候補の帯に出し、そのまま貼り付けられます (貼り付け用の写しはクリップボード履歴に保存します)。「選んだ写真だけ」の許可では、選んだ中にスクリーンショットが含まれる場合だけ出ます。", 12f, secondary = true))
        addRow(text("クリップボード履歴の保持期間", 14f, secondary = true), lp(top = 8))
        addRow(radios(listOf("1時間", "1日", "7日", "30日"),
            ClipRetention.CHOICES_HOURS.indexOf(settings.clipRetentionHours).coerceAtLeast(0)) {
            settings.clipRetentionHours = ClipRetention.CHOICES_HOURS[it]
            ClipStore.get(this).refresh()   // 短くしたら古いものをその場で消す
        })
        addRow(text("固定したものは、保持期間を過ぎても消えません。", 12f, secondary = true))
        addRow(button("クリップボードの履歴を消す") {
            AlertDialog.Builder(this)
                .setTitle("クリップボードの履歴を消す")
                .setMessage("保存したクリップボードの履歴 (固定したものも含む) をすべて消します。元に戻せません。")
                .setPositiveButton("消す") { _, _ -> ClipStore.get(this).clear(all = true) }
                .setNegativeButton("やめる", null)
                .show()
        })

        section("応援する", "応") { "開発の応援" }
        addRow(text("shunti IME は無料です。気に入ったら、開発の応援をしてもらえるとうれしいです。", 14f, secondary = true))
        addRow(button("Buy Me a Coffee") { open("https://buymeacoffee.com/shunti") })
        addRow(button("GitHub Sponsors") { open("https://github.com/sponsors/shuntilettuce") })

        section("このアプリについて", "i") { "バージョン " + packageManager.getPackageInfo(packageName, 0).versionName }
        val ver = packageManager.getPackageInfo(packageName, 0).versionName
        addRow(text("バージョン $ver", 14f, secondary = true))
        // 更新の確認: アプリは通信しない (権限も無い) ので、Android 版の Release の一覧をブラウザで開いて、版を見比べてもらう (ユーザー 2026-11-05)
        addRow(button("github release") { open("https://github.com/shuntilettuce/Japanese-IME-for-HarmonyOS-next/releases?q=android&expanded=true") })
        addRow(button("ライセンス") { showDoc("ライセンス", "licenses.txt") })
        addRow(button("プライバシーポリシー") { showDoc("プライバシーポリシー", "privacy.txt") })
        addRow(button("ソースコード (GitHub)") { open("https://github.com/shuntilettuce/Japanese-IME-for-HarmonyOS-next") })
    }

    private fun open(url: String) {
        runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
    }

    /** 定型文の一覧: 10枠全部を出す。未設定は空欄、設定済みは名前と本文の冒頭。枠を押すと編集画面、つまみ長押しスライドで並び替え */
    private fun refreshTemplates() {
        if (!::templateList.isInitialized) return
        val entries = TemplateStore.load(this)
        templateList.removeAllViews()
        templateRows.clear()
        for ((i, e) in entries.withIndex()) {
            if (i > 0) templateList.addView(View(this).apply { setBackgroundColor(themeColor(android.R.attr.colorControlHighlight)) },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(1)))
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = px(52)
                setPadding(px(4), px(6), px(4), px(6))
                background = selectableBg()
                isClickable = true
                setOnClickListener { editTemplate(i) }
            }
            val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            // 未設定は名前も本文も空欄のまま (行の高さだけ保つ)
            texts.addView(text(e.name, 15f, bold = e.isSet))
            if (e.isSet) texts.addView(text(e.body.replace('\n', ' '), 12f, secondary = true).apply {
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            })
            // 並び替え用のつまみ (UIでよく見るドラッグハンドル)。左側に置き、長押しして上下にスライドする
            val handle = text("⋮⋮", 18f, secondary = true).apply {
                gravity = Gravity.CENTER
                isClickable = true
                isFocusable = true
                contentDescription = (if (e.isSet) "「${e.name}」" else "未設定の枠") + "の並び替え。長押しして上下にスライド"
                layoutParams = LinearLayout.LayoutParams(px(44), px(44))
            }
            row.addView(handle)
            row.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(text("›", 18f, secondary = true))
            templateList.addView(row)
            templateRows.add(row)
            attachTemplateDrag(handle, row, i)
        }
    }

    /**
     * 定型文の並び替え: つまみ (⋮⋮) を長押しして上下にスライドすると、行が指についてきて
     * 間の行がずれる。離した位置へ移して保存する (未設定の枠も移せる)。
     * 長押し前に指をずらしたら一覧のスクロールに譲る。
     */
    private fun attachTemplateDrag(handle: View, row: View, index: Int) {
        var startRawY = 0f
        var armed = false
        var target = index
        var longPress: Runnable? = null
        fun cancelLong() {
            longPress?.let { handle.removeCallbacks(it) }
            longPress = null
        }
        handle.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startRawY = event.rawY
                    armed = false
                    target = index
                    val r = Runnable {
                        armed = true
                        if (settings.haptic) haptics.tick(settings.hapticStrength)
                        // 前面表示は elevation (Z順序) だけで行う。bringToFront は LinearLayout の
                        // 子順を変えて行の配置自体が末尾へ移り、ドラッグ中に消えるため使わない。
                        // 背景は通常透明なので、透けないようカード地より一段明るい不透明色にする
                        row.background = rounded(if (isDark()) 0xFF454B57.toInt() else 0xFFFFFFFF.toInt(), 12)
                        row.elevation = px(6).toFloat()
                        // スライド中は親のスクロールに取られないようにする
                        var parent = row.parent
                        while (parent != null) {
                            parent.requestDisallowInterceptTouchEvent(true)
                            parent = parent.parent
                        }
                    }
                    longPress = r
                    handle.postDelayed(r, settings.longPressMs.toLong())
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dy = event.rawY - startRawY
                    if (!armed) {
                        if (kotlin.math.abs(dy) > px(10)) cancelLong()   // スクロールに譲る
                        return@setOnTouchListener true
                    }
                    // 行間ピッチは行の高さ + 区切り線 (1dp)
                    val pitch = row.height.coerceAtLeast(1) + px(1)
                    target = (index + (dy / pitch).roundToInt()).coerceIn(0, templateRows.size - 1)
                    row.translationY = dy.coerceIn(-index * pitch.toFloat(), (templateRows.size - 1 - index) * pitch.toFloat())
                    for ((j, other) in templateRows.withIndex()) {
                        if (j == index) continue
                        other.translationY = when {
                            target > index && j in (index + 1)..target -> -pitch.toFloat()
                            target < index && j in target until index -> pitch.toFloat()
                            else -> 0f
                        }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    cancelLong()
                    if (armed) {
                        armed = false
                        if (target != index) {
                            TemplateStore.save(this, TemplatePhrases.reordered(TemplateStore.load(this), index, target))
                        }
                        refreshTemplates()
                    }
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    cancelLong()
                    if (armed) {
                        armed = false
                        refreshTemplates()
                    }
                    true
                }
                else -> false
            }
        }
    }

    /** 定型文の編集画面: 名前と本文を直して保存、または削除して未設定に戻す */
    private fun editTemplate(index: Int) {
        val entry = TemplateStore.load(this).getOrElse(index) { TemplatePhrases.EMPTY }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(20), px(8), px(20), px(4))
        }
        val nameEdit = editText().apply {
            hint = "名前 (${TemplatePhrases.NAME_MAX}文字まで)"
            setSingleLine()
            setText(entry.name)
            setSelection(text.length)
        }
        val bodyEdit = editText().apply {
            hint = "本文 (${TemplatePhrases.BODY_MAX}文字まで)"
            minLines = 5
            gravity = Gravity.TOP
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
            setText(entry.body)
        }
        val error = text("", 13f, secondary = true)
        box.addView(nameEdit)
        box.addView(bodyEdit, lp(top = 8))
        box.addView(error)
        val dialog = AlertDialog.Builder(this)
            .setTitle("定型文を編集")
            .setView(ScrollView(this).apply { addView(box) })
            .setPositiveButton("保存", null)
            .setNeutralButton("削除", null)
            .setNegativeButton("キャンセル", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val err = TemplatePhrases.validate(nameEdit.text.toString(), bodyEdit.text.toString())
                if (err != null) {
                    error.text = err
                    return@setOnClickListener
                }
                val entries = TemplatePhrases.replaced(
                    TemplateStore.load(this), index,
                    TemplatePhrases.cleaned(nameEdit.text.toString(), bodyEdit.text.toString()),
                )
                TemplateStore.save(this, entries)
                refreshTemplates()
                dialog.dismiss()
            }
            val deleteBtn = dialog.getButton(AlertDialog.BUTTON_NEUTRAL)
            deleteBtn.isEnabled = entry.isSet || entry.name.isNotEmpty() || entry.body.isNotEmpty()
            deleteBtn.setOnClickListener {
                AlertDialog.Builder(this)
                    .setTitle("定型文を削除")
                    .setMessage("この枠を未設定に戻します。本文も消えます。")
                    .setPositiveButton("削除") { _, _ ->
                        TemplateStore.save(this, TemplatePhrases.cleared(TemplateStore.load(this), index))
                        refreshTemplates()
                        dialog.dismiss()
                    }
                    .setNegativeButton("やめる", null)
                    .show()
            }
        }
        dialog.show()
    }

    /** 登録した単語の一覧 (新しいものが上。それぞれ削除できる) */
    private fun refreshSuppressed() {
        if (!::suppList.isInitialized) return
        Suppressed.load(this)
        suppList.removeAllViews()
        val rows = Suppressed.rows()
        if (rows.isEmpty()) { suppList.addView(text("ありません", 13f, secondary = true)); return }
        suppList.addView(button("すべて戻す") { Suppressed.restoreAll(this); refreshSuppressed() }, lp(top = 4))
        for ((r, w) in rows) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            row.addView(text(if (r.isEmpty()) "(すべての読み) → $w" else "$r → $w", 15f), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(button("戻す") {
                Suppressed.restore(this, r, w)
                refreshSuppressed()
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            suppList.addView(row)
        }
    }

    private var dictIoResult: TextView? = null

    @Deprecated("Activity の結果 (この画面は androidx を使っていない)")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data
        if (resultCode != RESULT_OK || uri == null) {
            // フォント選択をやめたときは、チップの選択表示を設定どおりに戻す
            if (requestCode == REQ_FONT) recreate()
            return
        }
        val out = dictIoResult
        when (requestCode) {
            REQ_DICT_IMPORT -> {
                val bytes = runCatching { contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull()
                if (bytes == null) { out?.text = "ファイルを読めませんでした"; return }
                val (n, bad) = UserDict.get(this).importText(decodeText(bytes), dictPack ?: "")
                if (n > 0 && dictPack == dictPackNew) dictPackNew = null
                out?.text = buildString {
                    append("$n 語を登録しました。")
                    if (bad.isNotEmpty()) {
                        append(" 登録できなかった行: ${bad.size}")
                        for (b in bad.take(5)) append("\n").append(b)
                        if (bad.size > 5) append("\n…")
                    }
                }
                refreshDict()
            }
            REQ_FONT -> importFont(uri)
            REQ_DICT_EXPORT -> {
                val dict = UserDict.get(this)
                val ok = runCatching {
                    contentResolver.openOutputStream(uri, "wt")?.use { it.write(dict.exportBytes(exportFormat, dictPack)) } != null
                }.getOrDefault(false)
                out?.text = if (ok) "${dict.list(dictPack).size} 語を書き出しました。" else "書き出せませんでした"
            }
        }
    }

    /** 文字コードを見て読む: UTF-16 (BOM あり。MS-IME の一覧の出力) か UTF-8 */
    private fun decodeText(b: ByteArray): String = when {
        b.size >= 2 && b[0] == 0xFF.toByte() && b[1] == 0xFE.toByte() -> String(b, 2, b.size - 2, Charsets.UTF_16LE)
        b.size >= 2 && b[0] == 0xFE.toByte() && b[1] == 0xFF.toByte() -> String(b, 2, b.size - 2, Charsets.UTF_16BE)
        else -> String(b, Charsets.UTF_8)
    }

    private fun packLabel(p: String?) = when (p) { null -> "すべて"; "" -> "未収録"; else -> p }

    private fun allPacks(): List<String> = (UserDict.get(this).packs() + listOfNotNull(dictPackNew)).distinct().sorted()

    private fun askPackName(title: String, initial: String, done: (String) -> Unit) {
        val edit = editText().apply { hint = "パックの名前"; setText(initial) }
        AlertDialog.Builder(this).setTitle(title).setView(edit)
            .setPositiveButton("OK") { _, _ -> edit.text.toString().trim().takeIf { it.isNotEmpty() }?.let(done) }
            .setNegativeButton("キャンセル", null).show()
    }

    private fun renamePack() {
        val from = dictPack ?: return
        if (from.isEmpty()) return
        askPackName("パックの名前を変える", from) { to ->
            UserDict.get(this).renamePack(from, to)
            if (dictPackNew == from) dictPackNew = to
            dictPack = to
            refreshDict()
        }
    }

    private fun deletePack() {
        val name = dictPack ?: return
        if (name.isEmpty()) return
        val n = UserDict.get(this).list(name).size
        AlertDialog.Builder(this).setTitle("パック「$name」を消す")
            .setMessage("中の $n 語も消しますか？\n「語は残す」を選ぶと、語は未収録に戻します。")
            .setPositiveButton("語も消す") { _, _ -> dropPack(name, true) }
            .setNeutralButton("語は残す") { _, _ -> dropPack(name, false) }
            .setNegativeButton("キャンセル", null).show()
    }

    private fun dropPack(name: String, withWords: Boolean) {
        val dict = UserDict.get(this)
        if (withWords) for (e in dict.list(name)) UnknownWordsStore.get(this).forget(e.reading, e.word)
        dict.removePack(name, withWords)
        if (dictPackNew == name) dictPackNew = null
        dictPack = null
        refreshDict()
    }

    /** 語を別のパックへ移す */
    private fun moveEntry(e: UserDict.Entry) {
        val packs = allPacks().filter { it != e.pack }
        val items = (if (e.pack.isNotEmpty()) listOf("未収録") else emptyList()) + packs + "新しいパック…"
        AlertDialog.Builder(this).setTitle("「${e.word}」を移す").setItems(items.toTypedArray()) { _, i ->
            val pick = items[i]
            when {
                i == items.size - 1 -> askPackName("新しいパック", "") { name -> UserDict.get(this).moveToPack(e, name); refreshDict() }
                pick == "未収録" && e.pack.isNotEmpty() && i == 0 -> { UserDict.get(this).moveToPack(e, ""); refreshDict() }
                else -> { UserDict.get(this).moveToPack(e, pick); if (pick == dictPackNew) dictPackNew = null; refreshDict() }
            }
        }.show()
    }

    private fun refreshDict() {
        dictList.removeAllViews()
        val dict = UserDict.get(this)
        if (dictPack == dictPackNew && dictPackNew != null && dict.list(dictPackNew).isNotEmpty()) dictPackNew = null
        if (dictPack != null && dictPack!!.isNotEmpty() && dictPack !in allPacks()) dictPack = null
        // パックの札
        dictPackChips.removeAllViews()
        val chips = listOf<String?>(null, "") + allPacks()
        for (p in chips) {
            val n = dict.list(p).size
            dictPackChips.addView(chip("${packLabel(p)}  $n", p == dictPack) { dictPack = p; refreshDict() }, chipLp())
        }
        dictPackChips.addView(chip("＋ 新しいパック", false) {
            askPackName("新しいパック", "") { name -> dictPackNew = name; dictPack = name; refreshDict() }
        }, chipLp())
        dictPackOps.visibility = if (dictPack.isNullOrEmpty()) View.GONE else View.VISIBLE
        dictTarget.text = "登録先: " + (if (dictPack.isNullOrEmpty()) "未収録" else "パック「$dictPack」")
        val shown = dict.list(dictPack)
        dictCount.text = "${packLabel(dictPack)}: ${shown.size} 語。押すと移す・削除を選べます。"
        for ((i, e) in shown.asReversed().withIndex()) {
            if (i > 0) dictList.addView(View(this).apply { setBackgroundColor(themeColor(android.R.attr.colorControlHighlight)) },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(1)))
            val posLabel = UserDict.POS_LABELS[e.pos] ?: "名詞"
            val g = if (e.pos == "verb") (if (e.group == "ichidan") "・一段" else "・五段") else ""
            val sub = posLabel + g + (if (dictPack == null && e.pack.isNotEmpty()) "  ·  ${e.pack}" else "")
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, px(10), 0, px(10))
                isClickable = true
                background = selectableBg()
                setOnClickListener { entryMenu(e) }
            }
            row.addView(text("${e.reading}  →  ${e.word}", 16f).apply { setPadding(0, 0, 0, 0) })
            row.addView(text(sub, 12f, secondary = true).apply { setPadding(0, px(2), 0, 0) })
            dictList.addView(row)
        }
        if (shown.isEmpty()) dictList.addView(text(if (dictPack == null) "まだ登録していません" else "このパックには語がありません", 13f, secondary = true))
    }

    private var exportFormat = UserDict.Format.MSIME

    /** 書き出しの形を選ぶ (PC 版と同じ 3 つ・同じ順) */
    private fun chooseExportFormat() {
        val items = arrayOf("MS-IME (.txt・UTF-16)", "CSV (.csv)", "Google 日本語入力・Mozc (.txt)")
        AlertDialog.Builder(this).setTitle("書き出す形").setItems(items) { _, i ->
            exportFormat = UserDict.Format.values()[i]
            val csv = exportFormat == UserDict.Format.CSV
            startActivityForResult(
                Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                    .setType(if (csv) "text/csv" else "text/plain")
                    .putExtra(Intent.EXTRA_TITLE, if (csv) "shunti-userdict.csv" else "shunti-userdict.txt"),
                REQ_DICT_EXPORT,
            )
        }.setNegativeButton("キャンセル", null).show()
    }

    private fun entryMenu(e: UserDict.Entry) {
        AlertDialog.Builder(this).setTitle("${e.reading} → ${e.word}")
            .setItems(arrayOf("別のパックへ移す", "削除")) { _, i ->
                if (i == 0) moveEntry(e) else {
                    UserDict.get(this).remove(e)
                    UnknownWordsStore.get(this).forget(e.reading, e.word)
                    refreshDict()
                }
            }.setNegativeButton("キャンセル", null).show()
    }

    /** 手順の状態: 有効にしたか・選んでいるか (設定の画面から戻るたびに見直す) */
    private fun updateSteps() {
        if (!::step1.isInitialized) return
        val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
        val enabled = imm.enabledInputMethodList.any { it.packageName == packageName }
        val cur = android.provider.Settings.Secure.getString(contentResolver, android.provider.Settings.Secure.DEFAULT_INPUT_METHOD) ?: ""
        val selected = cur.startsWith("$packageName/")
        step1.text = if (enabled) "✓ shunti IME を有効にしています" else "1. キーボードの一覧で shunti IME を有効にする"
        step2.text = if (selected) "✓ shunti IME を使っています" else "2. 入力欄をタップして、shunti IME に切り替える"
    }

    private fun showDoc(title: String, asset: String) {
        val body = runCatching { assets.open(asset).bufferedReader().readText() }.getOrDefault("")
        val tv = text(body, 13f).apply {
            setPadding(px(20), px(8), px(20), px(8))
            setTextIsSelectable(true)
            movementMethod = LinkMovementMethod.getInstance()
        }
        AlertDialog.Builder(this)
            .setTitle(title)
            .setView(ScrollView(this).apply { addView(tv) })
            .setPositiveButton("閉じる", null)
            .show()
    }


    private fun fontLabel() = when (settings.fontChoice) {
        1 -> "明朝・セリフ"
        2 -> "等幅"
        3 -> "カスタム"
        else -> "標準"
    }

    private var fontImporting = false

    /**
     * フォントファイルの取り込み: 上限まで読み、フォントとして読めることを確かめてから
     * アプリ内 (filesDir/custom_font.bin) へ写す。読めない・大きすぎるものは取り込まない。
     * 提供元が遅い場合に画面が固まらないよう、コピーと検証はバックグラウンドで行う。
     */
    private fun importFont(uri: Uri) {
        if (fontImporting) return
        fontImporting = true
        val name = runCatching {
            contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull() ?: ""
        android.widget.Toast.makeText(this, "フォントを取り込んでいます…", android.widget.Toast.LENGTH_SHORT).show()
        Thread {
            val tmp = java.io.File(filesDir, "custom_font.tmp")
            val copied = runCatching {
                contentResolver.openInputStream(uri)?.use { input ->
                    tmp.outputStream().use { out ->
                        val buf = ByteArray(64 * 1024)
                        var total = 0L
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            total += n
                            if (total > JpFont.CUSTOM_MAX_BYTES) return@runCatching false
                            out.write(buf, 0, n)
                        }
                        true
                    }
                } ?: false
            }.getOrDefault(false)
            val valid = copied && JpFont.isValidFontFile(tmp)
            // 置き換えは rename のみ (使用中のフォントファイルを切り詰めない)。失敗したら取り込まない
            val dest = JpFont.customFile(this)
            val moved = valid && runCatching {
                if (dest.exists()) dest.delete()
                tmp.renameTo(dest)
            }.getOrDefault(false)
            if (!moved) tmp.delete()
            runOnUiThread {
                fontImporting = false
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (moved) {
                    settings.customFontName = name
                    settings.fontChoice = 3
                    android.widget.Toast.makeText(this, "フォントを取り込みました。キーボードを次に表示したときに反映されます", android.widget.Toast.LENGTH_LONG).show()
                } else {
                    android.widget.Toast.makeText(
                        this,
                        if (copied && !valid) "フォントとして読めないファイルのため、取り込みませんでした"
                        else "ファイルを読めないか、大きすぎるため取り込みませんでした",
                        android.widget.Toast.LENGTH_LONG,
                    ).show()
                }
                recreate()   // 見本文字と選択表示を作り直す (開いていたページは復元される)
            }
        }.start()
    }

    /** テーマのプレビュー一覧: ミニキーボードを2列に並べ、選んでいるものに ✓ と枠を付ける */
    private fun themePreviewGrid(): View {
        val tables = Tables.load(assets)
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val cells = ArrayList<Pair<ThemePreviewView, TextView>>()
        fun refresh() {
            for ((i, cell) in cells.withIndex()) {
                val on = i == settings.theme
                cell.first.isChosen = on
                cell.first.invalidate()
                cell.second.text = (if (on) "✓ " else "") + Themes.label(i)
                cell.second.setTextColor(if (on) accentColor() else themeColor(android.R.attr.textColorPrimary))
                cell.second.typeface = if (on) Typeface.create(JpFont.standard(this), Typeface.BOLD) else JpFont.standard(this)
                cell.first.contentDescription = "テーマ " + Themes.label(i) + if (on) "、選択中" else "、未選択"
                if (android.os.Build.VERSION.SDK_INT >= 30)
                    cell.first.stateDescription = if (on) "選択中" else "未選択"
            }
        }
        var row: LinearLayout? = null
        for (i in 0 until Themes.COUNT) {
            if (i % 2 == 0) {
                row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                box.addView(row, if (i == 0) lp() else lp(top = 12))
            }
            val cell = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            val preview = ThemePreviewView(this).apply {
                colors = Themes.colors(i, tables, isDark())
                isClickable = true
                asRadio()
                setOnClickListener {
                    settings.theme = i
                    refresh()
                    refreshSummaries()
                }
            }
            val label = text(Themes.label(i), 15f).apply {
                gravity = Gravity.CENTER
                isClickable = true
                setOnClickListener { preview.performClick() }
            }
            cell.addView(preview, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(72)))
            cell.addView(label, lp(top = 4))
            cells.add(preview to label)
            row!!.addView(cell, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                if (i % 2 == 1) leftMargin = px(12)
            })
        }
        refresh()
        return box
    }

    /** ミニキーボードの見本: 地・通常キー・機能キー・強調キーの色だけを描く */
    private inner class ThemePreviewView(context: android.content.Context) : View(context) {
        var colors: Map<String, Int> = emptyMap()
        var isChosen: Boolean = false
        private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)

        override fun onDraw(canvas: android.graphics.Canvas) {
            if (colors.isEmpty()) return
            val inset = px(2).toFloat()
            val w = width - inset * 2
            val h = height - inset * 2
            paint.color = colors.getValue("panelBg")
            canvas.drawRoundRect(inset, inset, inset + w, inset + h, px(14).toFloat(), px(14).toFloat(), paint)
            val pad = px(8).toFloat()
            val gap = px(4).toFloat()
            val keyW = (w - pad * 2 - gap * 4) / 5
            val keyH = (h - pad * 2 - gap * 2) / 3
            for (r in 0..1) for (col in 0..4) {
                val x = inset + pad + col * (keyW + gap)
                val y = inset + pad + r * (keyH + gap)
                paint.color = colors.getValue("keyBg")
                canvas.drawRoundRect(x, y, x + keyW, y + keyH, px(6).toFloat(), px(6).toFloat(), paint)
                paint.color = colors.getValue("textSecondary")
                canvas.drawCircle(x + keyW / 2, y + keyH / 2, px(2).toFloat(), paint)
            }
            // 下段: 機能キー・空白・強調キー (改行)
            val y = inset + pad + 2 * (keyH + gap)
            val widths = floatArrayOf(keyW * 1.6f + gap, keyW * 1.6f + gap, 0f)
            widths[2] = w - pad * 2 - widths[0] - widths[1] - gap * 2
            var x = inset + pad
            for ((j, kw) in widths.withIndex()) {
                paint.color = colors.getValue(when (j) { 0 -> "specialBg"; 1 -> "keyBg"; else -> "accent" })
                canvas.drawRoundRect(x, y, x + kw, y + keyH, px(6).toFloat(), px(6).toFloat(), paint)
                x += kw + gap
            }
            if (isChosen) {
                paint.style = android.graphics.Paint.Style.STROKE
                paint.strokeWidth = px(2).toFloat()
                paint.color = accentColor()
                canvas.drawRoundRect(inset, inset, inset + w, inset + h, px(14).toFloat(), px(14).toFloat(), paint)
                paint.style = android.graphics.Paint.Style.FILL
            }
        }
    }

    // ---------------------------------------------------------------- 部品
    private fun lp(top: Int = 0) = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
        topMargin = px(top)
    }

    // ---- モダンUI: 色とページ遷移 ----
    private fun bgColor() = if (isDark()) 0xFF101216.toInt() else 0xFFF5F6F8.toInt()
    private fun cardColor() = if (isDark()) 0xFF22252D.toInt() else 0xFFFFFFFF.toInt()
    private fun tileColor() = if (isDark()) 0xFF333844.toInt() else 0xFFE8ECF5.toInt()
    private fun accentColor() = if (isDark()) 0xFFA8C7FA.toInt() else 0xFF3B5BDB.toInt()
    private fun dividerColor() = if (isDark()) 0xFF31343D.toInt() else 0xFFE3E6EC.toInt()
    private fun kanaLabel() = when (settings.kanaLayout) { "QWERTY" -> "QWERTY (ローマ字)"; "GODAN" -> "GODAN (ローマ字)"; else -> "フリック" }

    private fun accentLabel(s: String) = text(s, 15f, bold = true).apply { setTextColor(accentColor()) }

    /** ホームのカード (状態・試し打ち) */
    private fun homeCard(top: Int = 16): LinearLayout {
        val c = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(20), px(18), px(20), px(20))
            background = rounded(cardColor(), 24)
        }
        homePage.addView(c, lp(top = top))
        return c
    }

    /** 現在のカテゴリページのカードへ足す */
    private fun addRow(v: View) { currentCard?.addView(v) ?: col.addView(v) }
    private fun addRow(v: View, params: ViewGroup.LayoutParams) { currentCard?.addView(v, params) ?: col.addView(v, params) }

    /** 読み上げでボタンとして伝える (TextView のままでは役割が付かない) */
    private fun View.asButton() { accessibilityDelegate = object : View.AccessibilityDelegate() {
        override fun onInitializeAccessibilityNodeInfo(host: View, info: android.view.accessibility.AccessibilityNodeInfo) { super.onInitializeAccessibilityNodeInfo(host, info); info.className = "android.widget.Button" }
    } }
    private fun View.asRadio() { accessibilityDelegate = object : View.AccessibilityDelegate() {
        override fun onInitializeAccessibilityNodeInfo(host: View, info: android.view.accessibility.AccessibilityNodeInfo) { super.onInitializeAccessibilityNodeInfo(host, info); info.className = "android.widget.RadioButton" }
    } }

    private fun setEnabledRecursive(v: View, on: Boolean) {
        v.isEnabled = on
        if (v is ViewGroup) for (i in 0 until v.childCount) setEnabledRecursive(v.getChildAt(i), on)
    }

    private fun refreshSummaries() { for ((tv, f) in summaries) tv.text = runCatching { f() }.getOrDefault("") }

    private fun showPage(page: View) {
        homePage.visibility = View.GONE
        for (p in pages) p.visibility = if (p === page) View.VISIBLE else View.GONE
        scroll.post { scroll.scrollTo(0, 0) }
    }

    private fun showHome() {
        refreshSummaries()
        for (p in pages) p.visibility = View.GONE
        homePage.visibility = View.VISIBLE
        scroll.post { scroll.scrollTo(0, 0) }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (pages.any { it.visibility == View.VISIBLE }) showHome() else super.onBackPressed()
    }

    /**
     * カテゴリ1件: ホームの設定一覧にアイコン付きの行を足し、押すと開くページ (戻る+見出し+カード) を作る。
     * 以後の addRow はこのページのカードへ入る。summary はホーム行の副題で、戻るたびに読み直す。
     */
    private fun section(title: String, glyph: String, summary: () -> String) {
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
        }
        val back = text("‹  設定", 16f, bold = true).apply {
            setTextColor(accentColor())
            setPadding(0, px(10), px(16), px(10))
            minimumHeight = px(44)
            isClickable = true
            asButton()
            contentDescription = "設定の一覧に戻る"
            setOnClickListener { showHome() }
        }
        page.addView(back)
        page.addView(text(title, 28f, bold = true))
        val cardBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(20), px(14), px(20), px(20))
            background = rounded(cardColor(), 24)
        }
        page.addView(cardBox, lp(top = 16))
        col.addView(page)
        pages.add(page)
        currentCard = cardBox

        if (settingsList.childCount > 0) settingsList.addView(View(this).apply { setBackgroundColor(dividerColor()) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(1)).apply { leftMargin = px(72); rightMargin = px(12) })
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = px(68)
            setPadding(px(12), px(10), px(12), px(10))
            background = selectableBg()
            isClickable = true
            asButton()
            setOnClickListener { showPage(page) }
        }
        row.addView(text(glyph, 18f, bold = true).apply {
            gravity = Gravity.CENTER
            setTextColor(accentColor())
            background = rounded(tileColor(), 14)
            layoutParams = LinearLayout.LayoutParams(px(48), px(48))
        })
        val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(px(14), 0, 0, 0) }
        texts.addView(text(title, 17f, bold = true))
        val sub = text("", 13f, secondary = true)
        texts.addView(sub)
        summaries.add(sub to summary)
        row.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(text("›", 20f, secondary = true))
        settingsList.addView(row)
    }

    private fun isDark() = (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
        android.content.res.Configuration.UI_MODE_NIGHT_YES

    private fun themeColor(attr: Int): Int {
        val a = obtainStyledAttributes(intArrayOf(attr))
        val c = a.getColor(0, 0xFF888888.toInt())
        a.recycle()
        return c
    }

    private fun rounded(color: Int, radiusDp: Int, stroke: Int = 0) = android.graphics.drawable.GradientDrawable().apply {
        setColor(color)
        cornerRadius = px(radiusDp).toFloat()
        if (stroke != 0) setStroke(px(1), stroke)
    }

    private fun selectableBg(): android.graphics.drawable.Drawable? {
        val a = obtainStyledAttributes(intArrayOf(android.R.attr.selectableItemBackground))
        val d = a.getDrawable(0)
        a.recycle()
        return d
    }

    /** ページ内の小カード。見出しつきで現在のページに足し、中身を入れる箱を返す */
    private fun card(title: String): LinearLayout {
        val c = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(16), px(14), px(16), px(16))
            background = rounded(tileColor(), 20)
        }
        c.addView(text(title, 16f, bold = true))
        addRow(c, lp(top = 14))
        return c
    }

    /** 横に並べるボタン (幅を等分) */
    private fun flatButton(label: String, danger: Boolean = false, onClick: () -> Unit) = Button(this).apply {
        text = label
        typeface = JpFont.standard(context)
        isAllCaps = false
        val fg = if (danger) (if (isDark()) 0xFFFF8A80.toInt() else 0xFFB3261E.toInt()) else accentColor()
        setTextColor(fg)
        background = android.graphics.drawable.RippleDrawable(
            android.content.res.ColorStateList.valueOf(0x22888888), rounded(0, 28, stroke = fg), null)
        stateListAnimator = null
        setOnClickListener { onClick() }
    }

    /** 主のボタン: 強調色で塗る */
    private fun filledButton(label: String, onClick: () -> Unit) = TextView(this).apply {
        text = label
        typeface = Typeface.create(JpFont.standard(context), Typeface.BOLD)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        gravity = Gravity.CENTER
        setPadding(0, px(14), 0, px(14))
        minimumHeight = px(52)
        val accent = accentColor()
        background = android.graphics.drawable.RippleDrawable(
            android.content.res.ColorStateList.valueOf(0x33000000), rounded(accent, 28), null)
        setTextColor(onColor(accent))
        isClickable = true
        asButton()
        setOnClickListener { onClick() }
    }

    private fun onColor(c: Int): Int {
        val lum = 0.299 * android.graphics.Color.red(c) + 0.587 * android.graphics.Color.green(c) + 0.114 * android.graphics.Color.blue(c)
        return if (lum > 150) 0xFF111111.toInt() else 0xFFFFFFFF.toInt()
    }

    /** 札を並べて 1 つ選ぶ。幅に収まらない分は次の行へ折り返す (横スクロールの外に隠さない) */
    private fun chipGroup(labels: List<String>, selected: Int, onPick: (Int) -> Unit): View {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        var cur = selected
        val chips = labels.mapIndexed { i, l ->
            chip(l, i == cur) {
                if (cur != i) { cur = i; labels.indices.forEach { j -> styleChip(box, j, j == cur) } }
                onPick(i)
            }
        }
        // 行詰め: 使える幅は画面幅から外側の余白 (col 40dp + カード 40dp) を引いた分
        val room = resources.displayMetrics.widthPixels - px(80)
        val free = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        var row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        var used = 0
        for (c in chips) {
            c.measure(free, free)
            val w = c.measuredWidth + px(8)
            if (used > 0 && used + w > room) {
                box.addView(row)
                row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                used = 0
            }
            row.addView(c, chipLp())
            used += w
        }
        box.addView(row)
        return box
    }

    /** チップの選択状態だけを塗り替える (作り直すと読み上げのフォーカスが飛ぶため) */
    private fun styleChip(box: LinearLayout, index: Int, on: Boolean) {
        var n = 0
        for (r in 0 until box.childCount) {
            val row = box.getChildAt(r) as? LinearLayout ?: continue
            for (c in 0 until row.childCount) {
                if (n == index) applyChipStyle(row.getChildAt(c) as TextView, on)
                n++
            }
        }
    }

    private fun applyChipStyle(tv: TextView, on: Boolean) {
        val accent = accentColor()
        if (on) {
            tv.background = rounded(accent, 20)
            tv.setTextColor(onColor(accent))
            tv.typeface = Typeface.create(JpFont.standard(tv.context), Typeface.BOLD)
        } else {
            tv.background = rounded(tileColor(), 20)
            tv.setTextColor(themeColor(android.R.attr.textColorPrimary))
            tv.typeface = JpFont.standard(tv.context)
        }
        if (android.os.Build.VERSION.SDK_INT >= 30) tv.stateDescription = if (on) "選択中" else "未選択"
    }

    private fun weighted(left: Int = 0) = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = px(left) }

    /** パック・選択の札。選んでいるものは強調色で塗り、太字でも示す */
    private fun chip(label: String, on: Boolean, onClick: () -> Unit) = TextView(this).apply {
        text = label
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        gravity = Gravity.CENTER
        minimumHeight = px(44)
        setPadding(px(16), px(10), px(16), px(10))
        isClickable = true
        asRadio()
        applyChipStyle(this, on)
        setOnClickListener { onClick() }
    }

    private fun chipLp() = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { rightMargin = px(8) }

    private fun text(s: String, sp: Float, bold: Boolean = false, secondary: Boolean = false) = TextView(this).apply {
        text = s
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        typeface = if (bold) Typeface.create(JpFont.standard(context), Typeface.BOLD) else JpFont.standard(context)
        // 見出し・本文はテーマのはっきりした文字色、補足は薄い文字色
        val attr = obtainStyledAttributes(intArrayOf(if (secondary) android.R.attr.textColorSecondary else android.R.attr.textColorPrimary))
        attr.getColorStateList(0)?.let { setTextColor(it) }
        attr.recycle()
        setPadding(0, px(3), 0, px(3))
        setLineSpacing(0f, 1.15f)
    }

    /** 通常のボタン: 薄い地のピル型 */
    private fun button(label: String, onClick: () -> Unit) = TextView(this).apply {
        text = label
        typeface = Typeface.create(JpFont.standard(context), Typeface.BOLD)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        gravity = Gravity.CENTER
        minimumHeight = px(52)
        setPadding(px(16), px(13), px(16), px(13))
        setTextColor(themeColor(android.R.attr.textColorPrimary))
        background = android.graphics.drawable.RippleDrawable(
            android.content.res.ColorStateList.valueOf(0x22888888), rounded(tileColor(), 28), null)
        isClickable = true
        asButton()
        setOnClickListener { onClick() }
        layoutParams = lp(top = 10)
    }

    /** 入力欄: 薄い地・角丸 */
    private fun editText() = EditText(this).apply {
        typeface = JpFont.standard(context)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        setPadding(px(16), px(13), px(16), px(13))
        background = rounded(tileColor(), 16)
        setHintTextColor(themeColor(android.R.attr.textColorSecondary))
        setOnFocusChangeListener { _, has ->
            background = if (has) rounded(tileColor(), 16, stroke = accentColor()) else rounded(tileColor(), 16)
        }
    }

    /** つまみ: 強調色 */
    private fun seekBar() = SeekBar(this).apply {
        progressTintList = android.content.res.ColorStateList.valueOf(accentColor())
        thumbTintList = android.content.res.ColorStateList.valueOf(accentColor())
        setPadding(px(8), px(10), px(8), px(10))
    }

    @Suppress("DEPRECATION")
    private fun switch(label: String, on: Boolean, onChange: (Boolean) -> Unit) = Switch(this).apply {
        text = label
        typeface = JpFont.standard(context)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        isChecked = on
        minimumHeight = px(52)
        setPadding(0, px(10), 0, px(10))
        thumbTintList = android.content.res.ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
            intArrayOf(onColor(accentColor()), if (isDark()) 0xFF9AA0A6.toInt() else 0xFF80868B.toInt()))
        trackTintList = android.content.res.ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
            intArrayOf(accentColor(), if (isDark()) 0xFF3C4043.toInt() else 0xFFDADCE0.toInt()))
        setOnCheckedChangeListener { _, v -> onChange(v) }
    }

    /** 目盛りつきのつまみ。値は min..max を step 刻み。見出しの右に値をピルで出す */
    private fun slider(label: String, unit: String, min: Int, max: Int, step: Int, value: Int, onChange: (Int) -> Unit): View {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        head.addView(text(label, 15f), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val pill = text("", 14f, bold = true).apply {
            setTextColor(accentColor())
            background = rounded(tileColor(), 14)
            setPadding(px(12), px(4), px(12), px(4))
        }
        head.addView(pill)
        fun show(v: Int) { pill.text = "$v$unit" }
        show(value)
        box.addView(head)
        box.addView(seekBar().apply {
            contentDescription = label
            this.max = (max - min) / step
            progress = (value - min) / step
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar, p: Int, fromUser: Boolean) {
                    val v = min + p * step
                    show(v)
                    if (fromUser) onChange(v)
                }
                override fun onStartTrackingTouch(s: SeekBar) {}
                override fun onStopTrackingTouch(s: SeekBar) {}
            })
        })
        return box
    }

    /** 選ぶ部品: 札 (チップ) を横に並べて1つ選ぶ。はみ出すときは横に送れる */
    private fun radios(labels: List<String>, selected: Int, onPick: (Int) -> Unit): View =
        chipGroup(labels, selected, onPick)

    companion object {
        private const val REQ_MIC = 41
        private const val REQ_DICT_IMPORT = 42
        private const val REQ_DICT_EXPORT = 43
        private const val REQ_SCREENSHOT = 44
        private const val REQ_FONT = 45
    }
}
