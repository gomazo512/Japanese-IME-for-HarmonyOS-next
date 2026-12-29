package com.shunti.japaneseime

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.inputmethodservice.InputMethodService
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputContentInfo
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import java.util.concurrent.Executors

/**
 * shunti IME (Android 版)。入力の決まりは HarmonyOS 版の移植 (InputHandler)、変換は AI 変換 (shuntelligence) だけ。
 * 画面: 上に候補の帯 (入力中は変換の候補、確定の後は絵文字とクリップボード。右端に ⚙)、
 * 下にキーボード (フリック / QWERTY / 記号・絵文字の一覧 / メニュー のどれか)。
 * 置き方は 3 通り: 普通 (幅と左右の位置を設定で変えられる)・片手 (左か右に寄せる)・フローティング (画面の上の好きな所)。
 */
class KkcIme : InputMethodService(), InputHandler.Host, MenuView.Host, VoicePanel.Host, TemplatePanelView.Host {
    companion object {
        const val AI_LEARN_FILE = "ai_learn.bin"   // AI学習で育てた中身 (filesDir の中。学習のリセットで消す)
        private const val EXTRA_SENSITIVE = "android.content.extra.IS_SENSITIVE"   // ClipDescription.EXTRA_IS_SENSITIVE (API 33)
        private const val MIC_MARK = "\u0001mic\u0001"   // 声の入力のマイクのチップ (絵文字は使わず、ic_mic を描く)
        private const val CLIP_PREFIX = "\u0001clip\u0001"   // 候補の帯の中で、貼り付けのチップを見分ける印 (表示はしない)
    }

    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private var engine: Engine? = null
    override var ai: AiConverter? = null
        private set

    private lateinit var tables: Tables
    private lateinit var learning: Learning
    private lateinit var recent: RecentSymbols
    private lateinit var input: InputHandler
    private lateinit var settings: Settings
    private lateinit var haptics: Haptics
    private var viewSig = ""   // 画面の作りに効く設定。変わったら作り直す

    private var bar: LinearLayout? = null
    // 提案の行 (候補の帯の上。提案があるときだけ出す)
    private var suggBox: FrameLayout? = null
    private var suggRow: LinearLayout? = null
    private var suggKey = ""
    private val suggShow = Runnable { showSuggestions() }
    private var scroll: HorizontalScrollView? = null
    private var candStrip: LinearLayout? = null   // 候補の帯 + ⚙ (行数・行高で高さが変わる)
    private var candGear: TextView? = null
    private var flick: KeyboardView? = null
    private var qwerty: QwertyKeyboardView? = null
    private var godan: GodanKeyboardView? = null
    private var palette: PaletteView? = null
    private var lastSub: InputHandler.SubMode? = null
    private var menuReturnSub = InputHandler.SubMode.KANA   // ⚙メニューを開く前の配列 (閉じたらここへ戻る)
    private var menu: MenuView? = null
    private var templateReturnSub = InputHandler.SubMode.KANA   // 定型文一覧を開く前の配列 (閉じたらここへ戻る)
    private var templatePanel: TemplatePanelView? = null
    private var voicePanel: VoicePanel? = null
    private var root: FrameLayout? = null
    // サイズ調整バー (⚙メニューから開く。ドラッグ中はプレビュー値、離したら画面別に自動保存)
    private var sizeAdjustShowing = false
    private var adjustBar: LinearLayout? = null
    private var adjustSplitBtn: TextView? = null
    private var adjustWidthBtn: TextView? = null
    private var adjustHeightBtn: TextView? = null
    private var previewHeight: Int? = null
    private var previewGap: Int? = null
    private var previewOneHandWidth: Int? = null
    private var previewFloatWidth: Int? = null
    private var block: LinearLayout? = null   // 候補の帯 + キーボード (片手・フローティングで動かす塊)
    private var sidePane: LinearLayout? = null   // 片手の空いた側 (幅調整で塊と一緒に動かす)
    private var theme: Map<String, Int> = emptyMap()
    private var navInset = 0   // 画面下のナビゲーションバーの高さ (最後に分かった値)
    // 左右の余白 (横向きのナビゲーションバー・カットアウト分)。回転で辺が反転するので
    // 画面×向きが変わったら捨てる (古い辺に残ると反対側が切れたままになる)
    private var sideInsetL = 0
    private var sideInsetR = 0
    private var sideInsetProfile: SizeAdjust.Profile? = null

    // クリップボード: 履歴は ClipStore (文・画像・動画を保存。2026-11-05)。fresh = まだ貼っていない新しいコピー
    private lateinit var clipStore: ClipStore
    private val clipWorker = Executors.newSingleThreadExecutor()   // 画像・動画の写しを取る (変換の worker を待たせない)
    private var freshClip: ClipStore.Clip? = null
    // 声の入力 (2026-12-09): 何も入力していない時に候補バーの左端にマイク。結果は候補バーに並べ、押すと確定
    private var voice: VoiceEngine? = null
    private var voiceCands: List<String> = emptyList()
    // 声の入力の画面をキーボードの場所に出しているか (録音・変換中・結果)。取り消しか確定で false に戻る
    private var voiceShowing = false
    private var voiceLearn: VoiceLearn? = null
    private val thumbs = android.util.LruCache<Long, android.graphics.Bitmap>(40)
    private var clipboard: ClipboardManager? = null
    private val clipListener = ClipboardManager.OnPrimaryClipChangedListener { readClip() }

    override val ic: InputConnection? get() = currentInputConnection
    override val editorInfo: EditorInfo? get() = currentInputEditorInfo

    override fun onCreate() {
        super.onCreate()
        tables = Tables.load(assets)
        learning = Learning.get(this)
        SentenceFlow.init(this)
        settings = Settings(this)
        UnknownWordsStore.get(this)
        UnknownWordLearner.learn = settings.learnUnknownWords
        UnknownWordLearner.infer = settings.inferReadings
        haptics = Haptics(this)
        recent = RecentSymbols(getSharedPreferences("shunti", MODE_PRIVATE), tables.DEFAULT_RECENT_SYMBOLS)
        voiceLearn = VoiceLearn(this)
        voice = VoiceEngine(this).also { v ->
            v.onChange = { syncVoicePanel(); render() }
            v.onLevels = { lv -> voicePanel?.setLevels(lv, v.recordedSec) }
            v.onResult = { c ->
                voiceCands = c
                if (c.isEmpty()) {
                    android.widget.Toast.makeText(this, "聞き取れませんでした", android.widget.Toast.LENGTH_SHORT).show()
                    voiceShowing = false
                } else voicePanel?.showResult(c, v.tree)
                render()
            }
        }
        input = InputHandler(this, tables, learning, settings, UserDict.get(this))
        clipStore = ClipStore.get(this)
        clipboard = (getSystemService(CLIPBOARD_SERVICE) as? ClipboardManager)?.also { it.addPrimaryClipChangedListener(clipListener) }
        openEngine()
    }

    private var engineModel = ""   // 開いているモデルの資産の名前

    // 辞書とモデルは裏で開く (開くまでは、かなとカタカナだけを出す)。設定で変換モデルを替えたときも開き直す
    private fun openEngine() {
        val file = settings.modelFile
        if (file == engineModel) return
        engineModel = file
        worker.execute {
            val e = Engine.open(assets, tables.SLURS, model = file)
            main.post {
                if (worker.isShutdown) {   // 開いている間に IME が終わった
                    e?.close()
                    return@post
                }
                val old = engine
                engine = e
                e?.setSuggest(settings.separateSuggest)
                e?.allowSlurs = settings.allowSlurs
                ai = if (e != null) AiConverter(e, worker, main).also { a -> a.keysFor = { k -> input.keysFor(k) }; a.learnedTop = { r, l, lid -> learning.top(r, l, lid) } } else null
                // 品詞の記録の無い (前の版の) 学習の表記は、読みと表記だけで網をたどって品詞を決める (PC 版と同じ。2026-11-09)
                learning.lidResolver = ai?.let { a -> { r: String, s: String -> a.resolveLid(r, s) } }
                ai?.setAiLearn(aiLearnPath())
                if (settings.glideEnabled) ai?.glidePrepare(0)   // グライド入力の辞書の木を前もって (なぞった時に待たせない)
                userSynced = -1   // 新しいエンジンにユーザー辞書を入れ直す
                sentForms = null
                syncUserWords()
                if (input.composingText.isNotEmpty()) input.updateCandidates()
                // 前のエンジンは、作業用のスレッドに残っている変換が済んでから閉じる (スレッドは 1 本なので順番どおり)
                if (old != null) worker.execute { old.close() }
            }
        }
    }

    override fun onDestroy() {
        clipboard?.removePrimaryClipChangedListener(clipListener)
        UnknownWordsStore.get(this).saveNow()
        learning.save()
        recent.save()
        ai = null   // この後に届く変換の結果で、閉じたエンジンを使わないように
        worker.execute { engine?.close() }
        worker.shutdown()
        clipWorker.shutdown()
        super.onDestroy()
    }

    /** 横向きでも全画面の入力欄 (抽出画面) にしない */
    override fun onEvaluateFullscreenMode() = false

    // ---------------------------------------------------------------- 画面の組み立て
    /** いまのサイズ記憶の単位 (カバー/メイン × 縦向き/横向き)。画面は短辺600dpで分け、横向きのカバーとメインを混ぜない */
    private fun sizeProfile() = SizeAdjust.profile(
        resources.configuration.smallestScreenWidthDp, resources.configuration.screenWidthDp,
        resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE,
    )
    private fun heightPercent() = previewHeight ?: settings.heightPercentFor(sizeProfile())
    private fun gapPercent() = previewGap ?: settings.gapPercentFor(sizeProfile())
    private fun oneHandWidthPercent() = previewOneHandWidth ?: settings.oneHandWidthPercentFor(sizeProfile())
    private fun floatWidthPercent() = previewFloatWidth ?: settings.floatWidthPercentFor(sizeProfile())

    private fun sig() = listOf(
        settings.isDark(this), sizeProfile(), heightPercent(), settings.flickHints, settings.flickGuide, settings.flickGuideAbove, gapPercent(), settings.bottomExtraDp,
        settings.oneHanded, settings.floating, settings.splitKeyboard, settings.splitMinWidthDp,
        settings.oneHandExcludeQwertyNumSymbol, settings.tabletExcludeQwertyNumSymbol,
        resources.configuration.orientation, resources.configuration.screenWidthDp,
        oneHandWidthPercent(), floatWidthPercent(),
        settings.flickThresholdDp, settings.longPressMs, settings.candidateRows, settings.candidateTextSp, settings.candidateRowDp,
        settings.turnFlick, settings.trimFlick, settings.turnNumbers,
        settings.theme, settings.keyFrame, JpFont.cacheKey(this),
    ).joinToString("/")

    /** いま出している画面の種類 (実効幅の判定用) */
    private fun currentMode(): SplitGeometry.Mode {
        if (voiceShowing) return SplitGeometry.Mode.VOICE
        val layout = if (input.inputMode == InputHandler.InputMode.HIRAGANA) settings.kanaLayout else settings.alphaLayout
        return when (input.subMode) {
            InputHandler.SubMode.MENU -> SplitGeometry.Mode.MENU
            InputHandler.SubMode.TEMPLATE -> SplitGeometry.Mode.TEMPLATE
            InputHandler.SubMode.SYMBOL -> SplitGeometry.Mode.SYMBOL
            // ?123の数字・記号配列。片手・タブレットの除外設定で実効幅が変わる (和之さん指示 2026-12-29)
            InputHandler.SubMode.NUMSYMBOL -> SplitGeometry.Mode.NUMSYMBOL
            InputHandler.SubMode.EMOJI -> SplitGeometry.Mode.EMOJI
            InputHandler.SubMode.KANA -> when (layout) {
                "QWERTY" -> SplitGeometry.Mode.QWERTY
                "GODAN" -> SplitGeometry.Mode.GODAN
                else -> SplitGeometry.Mode.FLICK
            }
            else -> SplitGeometry.Mode.FLICK
        }
    }

    private fun effectiveWidth() = SplitGeometry.effectiveWidth(
        currentMode(), settings.splitKeyboard, resources.configuration.screenWidthDp,
        if (settings.floating) "off" else settings.oneHanded, settings.floating,
        oneHandWidthPercent(), floatWidthPercent(), settings.splitMinWidthDp,
        settings.oneHandExcludeQwertyNumSymbol, settings.tabletExcludeQwertyNumSymbol,
    )

    /**
     * モード切替で実効幅が変わる (QWERTY・記号・絵文字は全幅、分割時は全幅) ため、表示のたびに塊の幅・左余白を当て直す。
     * 片手・フローティング中も幅調整のプレビューで塊の幅を当て直す。分割表示とグライドの有効・無効もここで合わせる
     */
    /**
     * 塊の幅の分母にする可用幅 (px)。表示全体ではなく IME 窓の実幅から左右余白を引く
     * (カバー横向きで右端キーが見切れた件。窓が全面なら余白が、窓自体が狭ければ実幅が効く)。
     * フローティングは窓が全面前提の現行維持だが、実幅が分かる場合はそれを超えない。
     */
    private fun availableWidth(): Int {
        val r = root
        val padL = if (settings.floating) 0 else sideInsetL
        val padR = if (settings.floating) 0 else sideInsetR
        return SplitGeometry.availableWidth(r?.width ?: 0, padL, padR, resources.displayMetrics.widthPixels)
    }

    /** 分割が効く画面か (設定・画面幅・片手・フローティングから)。左数字と数字パッド置き換えの判定に使う */
    private fun splitEligibleNow(): Boolean = SplitGeometry.splitEligible(
        settings.splitKeyboard, resources.configuration.screenWidthDp,
        if (settings.floating) "off" else settings.oneHanded, settings.floating, settings.splitMinWidthDp,
    )

    private fun applyEffectiveWidth() {
        val eff = effectiveWidth()
        flick?.split = eff.split && currentMode() == SplitGeometry.Mode.FLICK
        flick?.gapPercent = gapPercent()
        qwerty?.gapPercent = gapPercent()
        // 左数字: 分割が効く画面かどうかを渡し、表示フラグを合わせる (状態自体は InputHandler が保持)
        input.updateLeftNumberEligible(splitEligibleNow())
        flick?.leftNumber = input.leftNumberVisible
        flick?.leftNumberToggle = input.leftNumberToggleVisible
        qwerty?.split = eff.split && (currentMode() == SplitGeometry.Mode.QWERTY || currentMode() == SplitGeometry.Mode.NUMSYMBOL)
        qwerty?.glide = settings.glideEnabled && qwerty?.split != true
        // ⚙メニューも分割時は左右分割。片手・フローティング中は eff.split=false で、塊ごと寄せ・窓内になる
        menu?.split = eff.split && currentMode() == SplitGeometry.Mode.MENU
        menu?.gapPercent = gapPercent()
        templatePanel?.split = eff.split && currentMode() == SplitGeometry.Mode.TEMPLATE
        templatePanel?.gapPercent = gapPercent()
        updateAdjustBar()
        val b = block ?: return
        val screenW = availableWidth()
        val w = (screenW * eff.widthPercent / 100).coerceAtLeast(0)
        val lp = b.layoutParams as? FrameLayout.LayoutParams ?: return
        if (settings.floating) {
            // 幅だけ当て直し、位置は保存位置へ寄せ直す (はみ出し防止)
            if (lp.width != w) {
                lp.width = w
                b.layoutParams = lp
                b.post { placeFloating() }
            }
            return
        }
        val left = (screenW - w) * eff.offsetPercent / 100
        if (lp.width != w || lp.leftMargin != left) {
            lp.width = w
            lp.leftMargin = left
            b.layoutParams = lp
        }
        // 片手の空いた側も塊の幅に合わせて動かす
        sidePane?.let { pane ->
            val plp = pane.layoutParams as? FrameLayout.LayoutParams ?: return@let
            val paneLeft = if (settings.oneHanded == "left") w else 0
            if (plp.width != screenW - w || plp.leftMargin != paneLeft) {
                plp.width = screenW - w
                plp.leftMargin = paneLeft
                pane.layoutParams = plp
            }
        }
    }

    /**
     * 上に出すガイド用にキーボードの上へ確保する余白の高さ (px)。
     * 最上段のキーでもガイドがキーと被らないよう、候補帯など既存の高さで
     * 足りない分を空ける ([FlickGuide.aboveReserve])。調整バーと、提案を
     * 分けて出さないときの提案行は出入りするので既存の高さに数えない
     * (出ている間は余白が余るだけ)。ガイドを使わない設定では0。
     */
    private fun guideReserveHeight(rowH: Float, dp: Float): Int {
        if (!settings.flickGuide || !settings.flickGuideAbove) return 0
        val existing = (if (settings.floating) 20 * dp else 0f) +
            (if (settings.separateSuggest) 34 * dp else 0f) +
            settings.candidateRows * settings.candidateRowDp * dp
        return Math.ceil(FlickGuide.aboveReserve(rowH, dp, existing).toDouble()).toInt()
    }

    override fun onCreateInputView(): View {
        val dp = resources.displayMetrics.density
        // 初期幅は暫定値 (root 未レイアウト)。レイアウト/insets 到着時に applyEffectiveWidth で当て直す。
        // 左右余白のキャッシュは同じ画面×向きのときだけ使う (回転で辺が反転するため)
        if (sideInsetProfile != sizeProfile()) { sideInsetL = 0; sideInsetR = 0; sideInsetProfile = sizeProfile() }
        val screenW = SplitGeometry.availableWidth(
            0, if (settings.floating) 0 else sideInsetL, if (settings.floating) 0 else sideInsetR,
            resources.displayMetrics.widthPixels,
        )
        viewSig = sig()
        theme = Themes.colors(settings.theme, tables, settings.isDark(this))
        // キーの枠オフ: キーボード配列と記号パレットだけ塗りを地の色にし、候補帯・メニュー等はそのまま
        val kbTheme = if (settings.keyFrame) theme else Themes.frameless(theme)
        val floating = settings.floating
        val side = if (floating) "off" else settings.oneHanded
        val landscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val scale = heightPercent() / 100f * (if (floating) 0.85f else 1f)
        // 1 行の高さ (設定の 100% のとき)。以前の 120% を標準にした (前の標準は低すぎた)
        val rowH = (if (landscape) 53 else 67) * dp * scale
        val kbH = rowH * 4 + 8 * dp

        val kb = KeyboardView(this, input, tables, ::tick, ::special).also {
            it.theme = kbTheme
            it.hints = settings.flickHints
            it.guide = settings.flickGuide
            it.guideAbove = settings.flickGuideAbove
            it.rowH = rowH
            it.thresholdDp = settings.flickThresholdDp
            it.longMs = settings.longPressMs.toLong()
            it.turnFlick = settings.turnFlick
            it.trimFlick = settings.trimFlick
            it.turnNumbers = settings.turnNumbers
        }
        val qw = QwertyKeyboardView(this, input, tables, ::tick, ::special).also { it.theme = kbTheme; it.totalH = kbH; it.glide = settings.glideEnabled; it.longMs = settings.longPressMs.toLong() }
        val gd = GodanKeyboardView(this, input, tables, ::tick, ::special).also { it.theme = kbTheme; it.totalH = kbH; it.mirror = settings.godanMirror; it.longMs = settings.longPressMs.toLong() }
        val pal = PaletteView(this, input, tables, recent, ::tick).also { it.theme = kbTheme; it.totalH = kbH }
        val mv = MenuView(this, this, ::tick).also { it.theme = theme; it.totalH = kbH }
        val tp = TemplatePanelView(this, this, ::tick).also { it.theme = theme; it.totalH = kbH }
        val vp = VoicePanel(this, ::tick).also { it.host = this; it.theme = theme; it.totalH = kbH; it.visibility = View.GONE; it.learn = voiceLearn }
        val frame = FrameLayout(this).apply {
            // フリックガイド (キーの上に出す=オフ) が候補帯・下余白へはみ出して描けるよう
            // クリッピングを切る (Mozkey と同じ。ガイドはビュー内描画で、親が切ると
            // 最上段の上泡・最下段の下泡が欠ける)
            clipChildren = false
            clipToPadding = false
            addView(kb)
            addView(qw)
            addView(gd)
            addView(pal)
            addView(mv)
            addView(tp)
            addView(vp)
        }
        // 候補の帯 (横に動かせる) と、右端の ⚙
        val b = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val sc = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(b)
        }
        val gear = TextView(this).apply {
            text = "⚙"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            setTextColor(theme.getValue("textSecondary"))
            gravity = Gravity.CENTER
            setOnClickListener {
                tick()
                input.commitTopCandidate()
                if (input.subMode == InputHandler.SubMode.MENU) {
                    input.subMode = menuReturnSub
                } else {
                    // 定型文一覧から開いたら、メニューを閉じたとき一覧の前の配列へ戻る
                    menuReturnSub = if (input.subMode == InputHandler.SubMode.TEMPLATE) templateReturnSub else input.subMode
                    input.subMode = InputHandler.SubMode.MENU
                    menu?.reset()
                }
                render()
            }
            // 長押しでフローティングの切り替え
            setOnLongClickListener {
                tick()
                toggleFloating()
                true
            }
        }
        val stripH = (settings.candidateRows * settings.candidateRowDp * dp).toInt()
        val strip = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(sc, LinearLayout.LayoutParams(0, stripH, 1f))
            addView(gear, LinearLayout.LayoutParams((44 * dp).toInt(), stripH))
        }
        // 提案の行: 「提案」+ 札を横に (はみ出したら横に動かせる)。打ち間違いの直しは左寄せ、ほかは右寄せ
        val sRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val sScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            isFillViewport = true
            addView(sRow, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
        val sBox = FrameLayout(this).apply {
            visibility = suggHidden()
            addView(sScroll, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
        sidePane = null
        val adjBar = buildAdjustBar(dp)
        val blk = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false   // フリックガイドのはみ出し描画用 (frame と同じ理由)
            clipToPadding = false
            setBackgroundColor(theme.getValue("panelBg"))
            if (floating) addView(DragHandle(), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (20 * dp).toInt()))
            // 最上段のガイドがキーと被らないための余白 (不足分だけ。guideReserveHeight)
            addView(
                View(this@KkcIme).apply { tag = "guideReserve" },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, guideReserveHeight(rowH, dp)),
            )
            addView(adjBar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (42 * dp).toInt()))
            addView(sBox, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (34 * dp).toInt()))
            addView(strip)
            addView(frame)
        }
        val r = FrameLayout(this).apply {
            clipChildren = false   // フリックガイドのはみ出し描画用 (frame と同じ理由)
            clipToPadding = false
        }
        if (floating) {
            // 窓は画面いっぱいの高さにして中は透明。触れられるのはキーボードの所だけ (onComputeInsets)
            val w = screenW * floatWidthPercent() / 100
            r.minimumHeight = resources.displayMetrics.heightPixels
            blk.elevation = 8 * dp
            r.addView(blk, FrameLayout.LayoutParams(w, ViewGroup.LayoutParams.WRAP_CONTENT))
            r.post { placeFloating() }
        } else {
            val eff = effectiveWidth()
            val w = screenW * eff.widthPercent / 100
            val left = (screenW - w) * eff.offsetPercent / 100
            r.setBackgroundColor(theme.getValue("panelBg"))
            r.addView(blk, FrameLayout.LayoutParams(w, ViewGroup.LayoutParams.WRAP_CONTENT).apply { leftMargin = left })
            if (side != "off") {
                // 空いた側: 反対側へ寄せる・片手をやめる
                val pane = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    addView(sideButton("⇆") { toggleOneHanded(if (side == "left") "right" else "left") })
                    addView(sideButton("⤢") { toggleOneHanded(side) })
                }
                sidePane = pane
                r.addView(pane, FrameLayout.LayoutParams(screenW - w, ViewGroup.LayoutParams.MATCH_PARENT).apply {
                    leftMargin = if (side == "left") w else 0
                })
            }
            // 画面下のナビゲーションバー (キーボードを隠す・切り替えるボタン) にキーが重ならないよう、窓がバーに重なる分だけ下を空ける。
            // 窓に届く insets は「バーが窓に重なっている量」なので、窓がもとからバーの上に置かれる端末 (Android 14 以前の多く) では 0 になり、
            // 何も空けない。決め打ちの最低値は置かない (Xperia 1 II でバーの上に 2 重の空白ができた)。
            // ボタンの当たる範囲 (tappableElement) がバーの高さより大きく知らされる端末もあるので、大きい方を使う。
            // 設定の「キーボードの下の余白」はその上に足す。作り直した画面には知らせが来ないことがあるので、最後に分かった値を先に当てておく
            // 左右も同じ理屈: 横向きではナビゲーションバー・カットアウトが左右の辺に来て、
            // 窓がその下まで広がると右端キーが見切れる (カバー横向きで実測)。辺ごとに
            // ナビバーとカットアウトの大きい方を余白にし、塊の幅は可用幅 (実幅-左右余白) で決める。
            // ジェスチャー判定域 (systemGestures) は含めない (不必要に狭くなる)
            val extra = (settings.bottomExtraDp * dp).toInt()
            fun pad(nav: Int) = nav + extra
            r.setPadding(sideInsetL, 0, sideInsetR, pad(navInset))
            r.setOnApplyWindowInsetsListener { v, insets ->
                if (root !== r) return@setOnApplyWindowInsetsListener insets   // 作り直しで捨てた旧画面
                val bottom: Int
                val leftI: Int
                val rightI: Int
                if (android.os.Build.VERSION.SDK_INT >= 30) {
                    val nav = insets.getInsets(android.view.WindowInsets.Type.navigationBars())
                    val cut = insets.getInsets(android.view.WindowInsets.Type.displayCutout())
                    bottom = maxOf(nav.bottom, insets.getInsets(android.view.WindowInsets.Type.tappableElement()).bottom)
                    leftI = SplitGeometry.sideInset(nav.left, cut.left)
                    rightI = SplitGeometry.sideInset(nav.right, cut.right)
                } else {
                    @Suppress("DEPRECATION")
                    run {
                        bottom = insets.systemWindowInsetBottom
                        leftI = insets.systemWindowInsetLeft
                        rightI = insets.systemWindowInsetRight
                    }
                }
                navInset = bottom
                sideInsetL = leftI
                sideInsetR = rightI
                sideInsetProfile = sizeProfile()
                v.setPadding(leftI, 0, rightI, pad(bottom))
                applyEffectiveWidth()   // 可用幅が変わるので塊の幅・位置を当て直す
                insets
            }
            // root の実幅が決まった・変わったとき (初回レイアウト、回転、窓の置き方変化) も当て直す
            r.addOnLayoutChangeListener { _, l, _, rr, _, ol, _, orr, _ ->
                if (root === r && rr - l != orr - ol) applyEffectiveWidth()
            }
            r.post { r.requestApplyInsets() }
        }
        adjustBar = adjBar
        bar = b
        scroll = sc
        candStrip = strip
        candGear = gear
        suggBox = sBox
        suggRow = sRow
        suggKey = ""
        flick = kb
        qwerty = qw
        godan = gd
        palette = pal
        menu = mv
        templatePanel = tp
        voicePanel = vp
        if (voiceShowing && voiceCands.isNotEmpty()) vp.showResult(voiceCands, voice?.tree) else syncVoicePanel()
        block = blk
        root = r
        styleNavBar()
        render()
        return r
    }

    /**
     * ナビゲーションバーの下地をキーボードと続いて見えるようにする。
     * targetSdk 35 以降の Android 15 以降は画面の端まで描く決まり (edge-to-edge) で、3 ボタンのときだけ
     * システムがバーの裏に半透明の暗い幕を掛ける (ジェスチャーのときは掛けない)。キーボードは下の余白を自分の色で塗っているので、
     * 幕を外せば続いて見える。Android 14 以前はバーの色そのものをキーボードの色にする。
     * ボタンの色も背景の明るさに合わせる (明るいテーマで白いボタンだと見えない)
     */
    @Suppress("DEPRECATION")
    private fun styleNavBar() {
        val w = window?.window ?: return
        val sdk = android.os.Build.VERSION.SDK_INT
        if (sdk >= 29) w.isNavigationBarContrastEnforced = false
        if (sdk < 35) w.navigationBarColor = theme.getValue("panelBg")
        val light = !settings.isDark(this)
        if (sdk >= 30) {
            val flag = android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            w.insetsController?.setSystemBarsAppearance(if (light) flag else 0, flag)
        } else {
            val v = w.decorView
            v.systemUiVisibility = if (light) v.systemUiVisibility or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
            else v.systemUiVisibility and View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR.inv()
        }
    }

    private fun sideButton(label: String, onClick: () -> Unit) = TextView(this).apply {
        val dp = resources.displayMetrics.density
        text = label
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
        setTextColor(theme.getValue("textSecondary"))
        gravity = Gravity.CENTER
        setPadding(0, (14 * dp).toInt(), 0, (14 * dp).toInt())
        setOnClickListener {
            tick()
            onClick()
        }
    }

    // ---------------------------------------------------------------- フローティング
    /** 保存した位置 (画面に対する割合) に置く。画面からはみ出さないように */
    private fun placeFloating() {
        val r = root ?: return
        val b = block ?: return
        if (r.width == 0 || b.width == 0) {   // まだ大きさが決まっていない: 決まってから置く
            r.post { placeFloating() }
            return
        }
        val lp = b.layoutParams as FrameLayout.LayoutParams
        lp.leftMargin = (settings.floatXFor(sizeProfile()) * r.width).toInt().coerceIn(0, maxOf(0, r.width - b.width))
        lp.topMargin = (settings.floatYFor(sizeProfile()) * r.height).toInt().coerceIn(0, maxOf(0, r.height - b.height))
        b.layoutParams = lp
    }

    /**
     * フローティングの上端のつまみ: ドラッグで動かし、離したら位置を覚える。
     * 画面の下の端より先まで押し込んで離すと、フローティングをやめて下に戻す (押し込んでいる間は薄く出す)
     */
    private inner class DragHandle : View(this@KkcIme) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        private var sx = 0f
        private var sy = 0f
        private var ml = 0
        private var mt = 0
        private var dock = false

        override fun onDraw(canvas: Canvas) {
            val dp = resources.displayMetrics.density
            p.color = theme.getValue("textSecondary")
            canvas.drawRoundRect(width / 2f - 20 * dp, height / 2f - 2 * dp, width / 2f + 20 * dp, height / 2f + 2 * dp, 2 * dp, 2 * dp, p)
        }

        @android.annotation.SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(e: MotionEvent): Boolean {
            val r = root ?: return true
            val b = block ?: return true
            val lp = b.layoutParams as FrameLayout.LayoutParams
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    sx = e.rawX; sy = e.rawY; ml = lp.leftMargin; mt = lp.topMargin
                    dock = false
                }
                MotionEvent.ACTION_MOVE -> {
                    val maxTop = maxOf(0, r.height - b.height)
                    val want = (mt + (e.rawY - sy)).toInt()
                    lp.leftMargin = (ml + (e.rawX - sx)).toInt().coerceIn(0, maxOf(0, r.width - b.width))
                    lp.topMargin = want.coerceIn(0, maxTop)
                    b.layoutParams = lp
                    dock = want > maxTop + 48 * resources.displayMetrics.density
                    b.alpha = if (dock) 0.55f else 1f
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (dock && e.actionMasked == MotionEvent.ACTION_UP) {
                        toggleFloating()   // 下に戻す
                        return true
                    }
                    b.alpha = 1f
                    if (r.width > 0 && r.height > 0) {
                        settings.setFloatX(sizeProfile(), lp.leftMargin.toFloat() / r.width)
                        settings.setFloatY(sizeProfile(), lp.topMargin.toFloat() / r.height)
                    }
                }
            }
            return true
        }
    }

    /**
     * フローティングのとき: 入力欄のアプリは画面いっぱいのまま (キーボードの分を縮めない)、
     * 触れて反応するのはキーボードの所だけにする。ほかは下のアプリに触れる
     */
    override fun onComputeInsets(outInsets: Insets) {
        super.onComputeInsets(outInsets)
        val r = root ?: return
        val b = block ?: return
        if (!settings.floating || r.height == 0) return
        val loc = IntArray(2)
        b.getLocationInWindow(loc)
        val rootLoc = IntArray(2)
        r.getLocationInWindow(rootLoc)
        val bottom = rootLoc[1] + r.height
        outInsets.contentTopInsets = bottom
        outInsets.visibleTopInsets = bottom
        outInsets.touchableInsets = Insets.TOUCHABLE_INSETS_REGION
        outInsets.touchableRegion.set(Rect(loc[0], loc[1], loc[0] + b.width, loc[1] + b.height))
    }

    // ---------------------------------------------------------------- 入力欄の出入り
    /** キーボードを開くたびに、設定画面で変えた見た目を反映し、新しいコピーがないか見る */
    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        if (root != null && !sizeAdjustShowing && sig() != viewSig) setInputView(onCreateInputView())
        styleNavBar()   // 開くたびに当て直す (窓を作り直すと戻ることがある)
        readClip()
        checkRecentScreenshot()   // 設定オン＋写真の権限があるときだけ、直近の撮影を候補に出す
        openEngine()   // 設定で変換モデルを替えた (同じなら何もしない)
        engine?.setSuggest(settings.separateSuggest)
        engine?.allowSlurs = settings.allowSlurs
        ai?.setAiLearn(aiLearnPath())   // 設定で変えた・学習のリセットで消された
        applyEffectiveWidth()   // 分割・実効幅・グライド (設定で変えた分を当て直す)
        if (settings.glideEnabled) ai?.glidePrepare(0)
        Suppressed.load(this)   // 設定の画面で戻した候補を読み直す
        UnknownWordLearner.learn = settings.learnUnknownWords
        UnknownWordLearner.infer = settings.inferReadings
        if (settings.learnUnknownWords) UnknownWordLearner.registerLearnedWords()
        if (!settings.learnUnknownWords) UnknownWordLearner.abandonRun()
        if ((!settings.learnUnknownWords || !settings.inferReadings) && (input.pendingInferred != null || input.pendingEditActive)) input.cancelPendingInferred()
        if (settings.voiceEnabled && hasMic()) voice?.prepare()   // 声の部品を前もって開く (初回は音素の辞書を作る)
        syncUserWords()
    }

    /** キーボードが出ている間に撮影して戻ってきた場合も拾う (同じ撮影は一度だけ) */
    override fun onWindowShown() {
        super.onWindowShown()
        if (::settings.isInitialized) checkRecentScreenshot()
    }

    /** AI学習の保存先 (オフなら null) */
    private fun aiLearnPath(): String? = if (settings.aiLearn) java.io.File(filesDir, AI_LEARN_FILE).path else null

    private var userSynced = -1

    private var learnSynced = -1
    private var sentForms: String? = null   // 最後に網に入れた語 (新しいエンジンでは null に戻す)

    /** ユーザー辞書か、学習で 2 回以上選んだ語が変わっていたら、変換の網に入れ直す (変換と同じ裏のスレッドで) */
    private fun syncUserWords() {
        val e = engine ?: return
        val dict = UserDict.get(this)
        val v = dict.version
        if (v == userSynced && learning.version == learnSynced) return
        userSynced = v
        learnSynced = learning.version
        val forms = dict.engineForms() + learning.strongForms()
        // 学習のたびに版は変わるが、網に入れる語はたいてい同じ。同じなら入れ直さない (変換の控えも捨てずに済む)
        val key = forms.joinToString("\u0001") { "${it.reading}\u0002${it.surface}\u0002${it.tmplReading}\u0002${it.tmplSurface}\u0002${it.lid}" }
        if (key == sentForms) return
        sentForms = key
        worker.execute {
            e.setUserWords(forms)
            main.post { ai?.clearCache() }
        }
    }

    override fun onStartInput(attribute: EditorInfo?, restarting: Boolean) {
        super.onStartInput(attribute, restarting)
        input.onInputStart(attribute, restarting)
    }

    /** キーボードだけを隠したとき (ナビゲーションバーの ∨ など)。標準の処理より先に、入力中の文字を確定して状態を空にする */
    override fun onFinishInputView(finishingInput: Boolean) {
        if (!finishingInput) input.onViewHidden()
        if (input.subMode == InputHandler.SubMode.TEMPLATE) input.subMode = templateReturnSub   // 一覧は持ち越さない
        voice?.cancel()
        voiceCands = emptyList()
        voiceShowing = false
        super.onFinishInputView(finishingInput)
    }

    /** 入力欄の未確定の範囲が変わった (アプリの送信ボタンで欄が空になったときなど) */
    override fun onUpdateSelection(oldSelStart: Int, oldSelEnd: Int, newSelStart: Int, newSelEnd: Int, candidatesStart: Int, candidatesEnd: Int) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        input.onHostCursor(newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        input.onFieldComposing(candidatesStart, candidatesEnd)
        input.onHostSelection(newSelStart, newSelEnd)
    }

    override fun onFinishInput() {
        super.onFinishInput()
        input.onInputStop()
        recent.save()
    }

    /** キーの長押しの操作 (KeyboardView / QwertyKeyboardView から) */
    private fun special(action: String) {
        when (action) {
            "onehand-left" -> toggleOneHanded("left")
            "onehand-right" -> toggleOneHanded("right")
            "templates" -> openTemplates()
        }
    }

    /** キーに触れた瞬間の振動 (設定でオフにできる) */
    private fun tick() {
        if (settings.haptic) haptics.tick(settings.hapticStrength)
    }

    // ---------------------------------------------------------------- クリップボード
    private var lastClip: String? = null
    @Volatile private var lastClipStamp = 0L   // スクリーンショット確認 (裏のスレッド) でも読む
    private var lastMediaKey: String? = null   // 取り込み中・取り込み済みの画像等 (失敗したら外して次回開いたときに再試行)

    /**
     * 新しくコピーされた文を履歴に足し、候補の帯に貼り付けのチップを出す (読めるのは選ばれているキーボードのときだけ)。
     * 同じ文をもう一度コピーしたときも出す (コピーした時刻で見分ける。前は文が同じだと出なかった)
     */
    private fun readClip() {
        if (!settings.clipHistoryEnabled) {   // 履歴オフ: 記録せず、貼り付けチップも出さない (既存履歴は消さない)
            if (freshClip != null) { freshClip = null; render() }
            return
        }
        val clip = runCatching { clipboard?.primaryClip }.getOrNull() ?: return
        if (clip.itemCount == 0) return
        val desc = clip.description
        val stamp = desc?.timestamp ?: 0L
        val items = (0 until clip.itemCount).map { clip.getItemAt(it) }
        // 自分が貼り付けのために入れ直した写し: 履歴には足さない
        if (items.any { it.uri?.authority == "$packageName.clips" }) {
            lastClipStamp = stamp
            return
        }
        // パスワードなど、コピーした側が機密の印を付けたもの (Android 13 から): 履歴に入れず、中身も帯に出さない
        if (desc?.extras?.getBoolean(EXTRA_SENSITIVE) == true) {
            if (stamp != lastClipStamp) { lastClipStamp = stamp; freshClip = null; render() }
            return
        }
        // 画像・動画・ファイル: 写しを取ってから履歴と帯に出す (読む権限はクリップボードを読んだ今だけなので、すぐに)。
        // スクリーンショットのコピー等で先頭の項目・種類が文でも、後ろの画像項目を取りこぼさない
        val declared = desc?.let { d -> (0 until d.mimeTypeCount).map { d.getMimeType(it) } } ?: emptyList()
        val media = items.firstNotNullOfOrNull { item ->
            val uri = item.uri?.takeIf { it.scheme == "content" } ?: return@firstNotNullOfOrNull null
            val mime = ClipIntake.mediaMime(declared, runCatching { contentResolver.getType(uri) }.getOrNull())
                ?: return@firstNotNullOfOrNull null
            uri to mime
        }
        if (media != null) {
            val (uri, mime) = media
            val key = "$stamp|$uri"
            if (key == lastMediaKey) return
            lastMediaKey = key
            lastClipStamp = stamp
            clipWorker.execute {
                val c = runCatching { clipStore.addMedia(contentResolver, uri, mime) }.getOrNull()
                main.post {
                    if (c != null) freshClip = c
                    else if (lastMediaKey == key) lastMediaKey = null   // 読めなかったら次回開いたときに再試行する
                    render()
                }
            }
            return
        }
        val item = items.firstOrNull { it.text != null || it.htmlText != null } ?: items[0]
        val t = runCatching { item.coerceToText(this)?.toString() }.getOrNull()
        if (t.isNullOrEmpty() || (t == lastClip && stamp == lastClipStamp)) return
        lastClip = t
        lastClipStamp = stamp
        freshClip = clipStore.addText(t)
        render()
    }

    private var screenshotCheckInFlight = false

    private fun hasScreenshotPermission(): Boolean =
        ScreenshotCandidate.hasPermission(android.os.Build.VERSION.SDK_INT) {
            checkSelfPermission(it) == android.content.pm.PackageManager.PERMISSION_GRANTED
        }

    /**
     * 撮影しただけのスクリーンショットを候補帯に出す (設定で明示オン＋写真の権限があるときだけ)。
     * 直近5分以内の Screenshots フォルダ等の最新1枚を、貼り付け用の写しとして履歴へ取り込んで
     * freshClip にする。同じ撮影は一度だけ。撮影より後のコピーがあればそちらを優先する。
     * 部分許可 (選んだ写真だけ) では、選ばれた中に含まれる場合だけ見つかる。
     */
    private fun checkRecentScreenshot() {
        if (screenshotCheckInFlight || !settings.screenshotCandidateEnabled || !hasScreenshotPermission()) return
        screenshotCheckInFlight = true
        clipWorker.execute {
            val found = runCatching { queryRecentScreenshot() }.getOrNull()
            if (found == null) {
                main.post { screenshotCheckInFlight = false }
                return@execute
            }
            val (uri, mime, takenMs, key) = found
            val now = System.currentTimeMillis()
            if (!ScreenshotCandidate.shouldShow(
                    settings.screenshotCandidateEnabled, hasScreenshotPermission(), takenMs, now,
                    key, settings.lastScreenshotCandidateKey, lastClipStamp,
                )
            ) {
                // 撮影より後のコピーが勝った場合は、後から出し直さないよう印だけ付ける
                if (key != settings.lastScreenshotCandidateKey && lastClipStamp > takenMs)
                    settings.lastScreenshotCandidateKey = key
                main.post { screenshotCheckInFlight = false }
                return@execute
            }
            val c = runCatching { clipStore.addMedia(contentResolver, uri, mime, fromScreenshot = true) }.getOrNull()
            main.post {
                screenshotCheckInFlight = false
                if (c == null) return@post   // 読めなかったら印を付けず、次に開いたときに再試行
                settings.lastScreenshotCandidateKey = key
                // 取り込み中に新しいコピーが来ていたら、候補はそちらを優先する (写しは履歴に残る)
                if (settings.screenshotCandidateEnabled && lastClipStamp <= takenMs) {
                    freshClip = c
                    render()
                }
            }
        }
    }

    /** 直近のスクリーンショット1枚 (URI・種類・撮影時刻ms・印)。無ければ null */
    private fun queryRecentScreenshot(): ScreenshotFound? {
        val now = System.currentTimeMillis()
        val sinceSec = (now - ScreenshotCandidate.RECENT_MS) / 1000
        val images = android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val sdk29 = android.os.Build.VERSION.SDK_INT >= 29
        val pathCol = if (sdk29) android.provider.MediaStore.Images.Media.RELATIVE_PATH
            else @Suppress("DEPRECATION") android.provider.MediaStore.Images.Media.DATA
        val projection = arrayOf(
            android.provider.MediaStore.Images.Media._ID,
            android.provider.MediaStore.Images.Media.DISPLAY_NAME,
            pathCol,
            android.provider.MediaStore.Images.Media.DATE_ADDED,
            android.provider.MediaStore.Images.Media.DATE_MODIFIED,
            android.provider.MediaStore.Images.Media.MIME_TYPE,
            android.provider.MediaStore.Images.Media.SIZE,
        )
        // 写真全体ではなく、直近のスクリーンショットらしいものだけを問い合わせる
        val selection = "${android.provider.MediaStore.Images.Media.DATE_ADDED} >= ? AND (" +
            "$pathCol LIKE ? OR ${android.provider.MediaStore.Images.Media.DISPLAY_NAME} LIKE ? OR " +
            "${android.provider.MediaStore.Images.Media.DISPLAY_NAME} LIKE ?)"
        val args = arrayOf(sinceSec.toString(), "%Screenshots%", "Screenshot%", "スクリーンショット%")
        val sort = "${android.provider.MediaStore.Images.Media.DATE_ADDED} DESC, " +
            "${android.provider.MediaStore.Images.Media.DATE_MODIFIED} DESC"
        contentResolver.query(images, projection, selection, args, sort)?.use { cur ->
            var scanned = 0
            while (cur.moveToNext() && scanned++ < 20) {
                val id = cur.getLong(0)
                val name = cur.getString(1)
                val path = cur.getString(2)
                if (!ScreenshotCandidate.isScreenshotPath(path, name)) continue
                val addedMs = cur.getLong(3) * 1000
                val takenMs = if (addedMs > 0) addedMs else cur.getLong(4) * 1000
                if (!ScreenshotCandidate.isRecent(takenMs, now)) continue
                val mime = cur.getString(5)?.takeIf { it.startsWith("image/") } ?: "image/*"
                val uri = android.content.ContentUris.withAppendedId(images, id)
                return ScreenshotFound(uri, mime, takenMs, ScreenshotCandidate.key(id, takenMs, cur.getLong(6)))
            }
        }
        return null
    }

    private data class ScreenshotFound(val uri: android.net.Uri, val mime: String, val takenMs: Long, val key: String)

    /** 履歴の見本 (小さい絵)。画像・動画だけ */
    override fun clipThumb(c: ClipStore.Clip): android.graphics.Bitmap? {
        if (c.kind == 0) return null
        thumbs.get(c.id)?.let { return it }
        val f = clipStore.thumbOf(c) ?: return null
        return android.graphics.BitmapFactory.decodeFile(f.absolutePath)?.also { thumbs.put(c.id, it) }
    }

    /** 長押しで出す大きな見本 (画像は大きめに読み直す。動画は 1 コマ) */
    override fun clipPreview(c: ClipStore.Clip): android.graphics.Bitmap? =
        if (c.kind == 1) clipStore.fileOf(c)?.let { ClipStore.decodeSampled(it, 1080) } ?: clipThumb(c) else clipThumb(c)

    override fun pasteClip(c: ClipStore.Clip) {
        if (c.kind == 0) paste(c.text) else pasteMedia(c)
    }

    override fun toggleClipPin(c: ClipStore.Clip) {
        clipStore.togglePin(c.id)
        menu?.invalidate()
    }

    override fun removeClip(c: ClipStore.Clip) {
        clipStore.remove(c.id)
        if (freshClip?.id == c.id) freshClip = null
        menu?.invalidate()
    }

    override fun clearClips() {
        clipStore.clear(all = false)
        if (freshClip?.pinned != true) freshClip = null
        menu?.invalidate()
    }

    /**
     * 画像・動画を貼る: 入力欄が受け取れる種類なら、写しをそのまま渡す (commitContent。チャットの画像など)。
     * 受け取れない欄では、写しをクリップボードに入れ直して、アプリに貼り付けを頼む (アプリが受け取れれば入る)
     */
    private fun pasteMedia(c: ClipStore.Clip) {
        val f = clipStore.fileOf(c) ?: return
        input.commitShown()
        val uri = android.net.Uri.parse("content://$packageName.clips/${f.name}")
        val label = c.name.ifEmpty { if (c.kind == 1) "画像" else if (c.kind == 2) "動画" else "ファイル" }
        val desc = ClipDescription(label, arrayOf(c.mime))
        val accepts = currentInputEditorInfo?.contentMimeTypes.orEmpty().any { ClipDescription.compareMimeTypes(c.mime, it) }
        val ok = accepts && currentInputConnection?.commitContent(InputContentInfo(uri, desc), InputConnection.INPUT_CONTENT_GRANT_READ_URI_PERMISSION, null) == true
        if (!ok) {
            runCatching { clipboard?.setPrimaryClip(ClipData(desc, ClipData.Item(uri))) }
            val pasted = currentInputConnection?.performContextMenuAction(android.R.id.paste) == true
            if (!pasted) android.widget.Toast.makeText(this, "クリップボードに入れました。入力欄の長押しから貼り付けてください", android.widget.Toast.LENGTH_SHORT).show()
        }
        freshClip = null
        closeMenu()
    }

    // ---------------------------------------------------------------- MenuView.Host
    override val oneHanded get() = if (settings.floating) "off" else settings.oneHanded
    override val floating get() = settings.floating
    override val splitTile get() = SplitGeometry.menuSplitTile(
        settings.splitKeyboard, resources.configuration.screenWidthDp, settings.oneHanded, settings.floating, settings.splitMinWidthDp,
        settings.oneHandExcludeQwertyNumSymbol, settings.tabletExcludeQwertyNumSymbol,
    )
    override val themeLabel get() = Themes.shortLabel(settings.theme)
    override val clipHistory: List<ClipStore.Clip> get() = clipStore.list()

    private fun rebuild() {
        // 作り直しても配列は変えない。⚙メニューから片手・フローティングを選んだときは開く前の配列へ戻る
        if (input.subMode == InputHandler.SubMode.MENU) input.subMode = menuReturnSub
        if (input.subMode == InputHandler.SubMode.TEMPLATE) input.subMode = templateReturnSub
        setInputView(onCreateInputView())
    }

    override fun toggleOneHanded(side: String) {
        settings.oneHanded = if (settings.oneHanded == side && !settings.floating) "off" else side
        settings.floating = false
        rebuild()
    }

    override fun toggleFloating() {
        settings.floating = !settings.floating
        rebuild()
    }

    override fun toggleSplit() {
        applySplitToggle()
        setInputView(onCreateInputView())   // メニューを開いたまま分割だけ切り替える
    }

    /**
     * 分割ON/OFF。広い画面で片手・フローティングに抑えられているときは、それらを解除して分割を効かせる
     * (「分割 ON」表示なのに効いていない状態で押したら、効くようにする)。
     * 塊の置き方が変わる場合は作り直しが要るので true を返す。
     */
    private fun applySplitToggle(): Boolean {
        val t = SizeAdjust.splitToggle(
            settings.splitKeyboard, resources.configuration.screenWidthDp, settings.oneHanded, settings.floating,
            SplitGeometry.fullWidthMode(currentMode(), settings.oneHandExcludeQwertyNumSymbol), settings.splitMinWidthDp,
        )
        settings.splitKeyboard = t.splitKeyboard
        if (t.clearOneHanded) settings.oneHanded = "off"
        if (t.clearFloating) settings.floating = false
        return t.rebuild
    }

    override fun openSizeAdjust() {
        input.subMode = menuReturnSub   // メニューを閉じて開く前の配列へ戻り、その配列のまま調整バーを出す
        sizeAdjustShowing = true
        adjustBar?.visibility = View.VISIBLE
        render()
        updateAdjustBar()
    }

    private fun closeSizeAdjust() {
        sizeAdjustShowing = false
        adjustBar?.visibility = View.GONE
        viewSig = sig()   // 保存済みの値で作り直しを走らせない
    }

    /** 調整バーの部品: 分割ON/OFF・幅ハンドル・高さハンドル・完了 */
    private fun buildAdjustBar(dp: Float): LinearLayout {
        fun btn(weight: Float) = TextView(this).apply {
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(theme.getValue("textPrimary"))
            setBackgroundColor(theme.getValue("specialBg"))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, weight).apply {
                setMargins((3 * dp).toInt(), (3 * dp).toInt(), (3 * dp).toInt(), (3 * dp).toInt())
            }
        }
        val splitBtn = btn(1f).apply {
            setOnClickListener {
                tick()
                if (applySplitToggle()) {
                    // 片手・フローティングを解除した: 塊の置き方が変わるので作り直す (調整バーは表示のまま)
                    setInputView(onCreateInputView())
                } else {
                    applyEffectiveWidth()
                }
                viewSig = sig()
                render()
            }
        }
        val widthBtn = btn(1.4f)
        val heightBtn = btn(1.4f)
        val doneBtn = btn(0.8f).apply {
            text = "完了"
            setOnClickListener { tick(); closeSizeAdjust() }
        }
        // 高さ: 上下ドラッグ (上へ引くと高く)。絶対座標で測る (震え防止)
        var hStartY = 0f; var hStartV = 100
        heightBtn.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { hStartY = e.rawY; hStartV = heightPercent(); tick() }
                MotionEvent.ACTION_MOVE -> {
                    previewHeight = SizeAdjust.dragValue(hStartV, -(e.rawY - hStartY) / dp, 2f, Settings.HEIGHT_MIN, Settings.HEIGHT_MAX)
                    applyHeightPreview()
                    updateAdjustBar()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    previewHeight?.let { settings.setHeightPercent(sizeProfile(), it) }
                    previewHeight = null
                    viewSig = sig()
                    updateAdjustBar()
                }
            }
            true
        }
        // 幅: 分割時は中央幅 (ギャップ)、片手中は片手幅、フローティング中はフローティング幅。非分割かつ片手オフは100%固定で無効
        var wStartX = 0f; var wStartV = 100; var wKind = SizeAdjust.WidthHandle.DISABLED_FULL
        widthBtn.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    wKind = widthHandleKind()
                    wStartX = e.rawX
                    wStartV = when (wKind) {
                        SizeAdjust.WidthHandle.CENTRAL -> gapPercent()
                        SizeAdjust.WidthHandle.ONE_HAND -> oneHandWidthPercent()
                        SizeAdjust.WidthHandle.FLOATING -> floatWidthPercent()
                        else -> 100
                    }
                    if (wKind != SizeAdjust.WidthHandle.DISABLED_FULL) tick()
                }
                MotionEvent.ACTION_MOVE -> {
                    val delta = (e.rawX - wStartX) / dp
                    when (wKind) {
                        SizeAdjust.WidthHandle.CENTRAL -> {
                            previewGap = SizeAdjust.dragValue(wStartV, delta, 4f, Settings.GAP_MIN, Settings.GAP_MAX)
                            applyEffectiveWidth()
                        }
                        SizeAdjust.WidthHandle.ONE_HAND -> {
                            // 右寄せ片手は自由端が左にあるので、左へ引くと広くする
                            val d = if (settings.oneHanded == "right") -delta else delta
                            previewOneHandWidth = SizeAdjust.dragValue(wStartV, d, 4f, Settings.ONE_HAND_WIDTH_MIN, 100)
                            applyEffectiveWidth()
                        }
                        SizeAdjust.WidthHandle.FLOATING -> {
                            previewFloatWidth = SizeAdjust.dragValue(wStartV, delta, 4f, Settings.WIDTH_MIN, 100)
                            applyEffectiveWidth()
                        }
                        else -> {}
                    }
                    updateAdjustBar()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    previewGap?.let { settings.setGapPercent(sizeProfile(), it) }
                    previewOneHandWidth?.let { settings.setOneHandWidthPercent(sizeProfile(), it) }
                    previewFloatWidth?.let { settings.setFloatWidthPercent(sizeProfile(), it) }
                    previewGap = null; previewOneHandWidth = null; previewFloatWidth = null
                    viewSig = sig()
                    updateAdjustBar()
                }
            }
            true
        }
        adjustSplitBtn = splitBtn; adjustWidthBtn = widthBtn; adjustHeightBtn = heightBtn
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            visibility = if (sizeAdjustShowing) View.VISIBLE else View.GONE
            addView(splitBtn); addView(widthBtn); addView(heightBtn); addView(doneBtn)
        }
    }

    private fun widthHandleKind(): SizeAdjust.WidthHandle = SizeAdjust.widthHandle(
        currentMode(),
        SplitGeometry.splitEligibleForMode(currentMode(), settings.splitKeyboard, resources.configuration.screenWidthDp,
            if (settings.floating) "off" else settings.oneHanded, settings.floating, settings.splitMinWidthDp,
            settings.oneHandExcludeQwertyNumSymbol, settings.tabletExcludeQwertyNumSymbol),
        settings.oneHanded, settings.floating,
        settings.oneHandExcludeQwertyNumSymbol, settings.tabletExcludeQwertyNumSymbol,
    )

    /** 高さプレビュー: 全Viewの行高を書き換えて即時反映 (作り直しなし) */
    private fun applyHeightPreview() {
        val dp = resources.displayMetrics.density
        val landscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val scale = heightPercent() / 100f * (if (settings.floating) 0.85f else 1f)
        val rowH = (if (landscape) 53 else 67) * dp * scale
        val kbH = rowH * 4 + 8 * dp
        flick?.rowH = rowH
        // 段高が変わると最上段ガイド用の余白も変わるので追従させる
        block?.findViewWithTag<View>("guideReserve")?.let {
            val h = guideReserveHeight(rowH, dp)
            if (it.layoutParams.height != h) {
                it.layoutParams.height = h
                it.requestLayout()
            }
        }
        qwerty?.totalH = kbH; godan?.totalH = kbH; palette?.totalH = kbH; menu?.totalH = kbH; templatePanel?.totalH = kbH; voicePanel?.totalH = kbH
        for (v in listOf(flick, qwerty, godan, palette, menu, templatePanel, voicePanel)) { v?.requestLayout(); v?.invalidate() }
        block?.requestLayout()
    }

    private fun updateAdjustBar() {
        if (!sizeAdjustShowing) return
        adjustSplitBtn?.text = if (settings.splitKeyboard) "▦ 分割 ON" else "▦ 分割 OFF"
        adjustHeightBtn?.text = "↕ 高さ ${heightPercent()}%"
        val wb = adjustWidthBtn ?: return
        val kind = widthHandleKind()
        wb.text = when (kind) {
            SizeAdjust.WidthHandle.CENTRAL -> "◀ 中央幅 ${gapPercent()}% ▶"
            SizeAdjust.WidthHandle.ONE_HAND -> "◀ 片手幅 ${oneHandWidthPercent()}% ▶"
            SizeAdjust.WidthHandle.FLOATING -> "◀ 幅 ${floatWidthPercent()}% ▶"
            SizeAdjust.WidthHandle.DISABLED_FULL -> "全幅 100%"
        }
        val enabled = kind != SizeAdjust.WidthHandle.DISABLED_FULL
        wb.setTextColor(theme.getValue(if (enabled) "textPrimary" else "textSecondary"))
    }

    override fun cycleTheme() {
        settings.theme = (settings.theme + 1) % Themes.COUNT   // プリセットも含めて回す
        setInputView(onCreateInputView())   // メニューを開いたまま色だけ変える
    }

    override fun openApp(section: String?) {
        closeMenu()
        startActivity(Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (section != null) putExtra("section", section)
        })
    }

    override fun showImePicker() {
        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker()
    }

    private fun paste(text: String) {
        input.commitShown()   // 入力中の残りがあれば、見えている形で先に確定する (貼り付けが読みを置き換えないように)
        input.insertText(text, raw = true)
        freshClip = null
        closeMenu()
    }

    /**
     * 候補の帯の「貼り付け」(新しいコピーを読めなかったときに出す): 入力欄のアプリに貼り付けを頼む (長押しメニューの
     * 「貼り付け」と同じ)。アプリ自身がクリップボードを読むので、キーボードがクリップボードを読めないとき
     * (端末の設定や機種によって止められることがある) でも貼り付けられる。頼めない入力欄では、読めればキーボードから入れる
     */
    private fun hasMic() = checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED

    /** マイクを押した: 権限が無ければ設定の画面で求める。あれば録音の開始・停止 */
    private fun onMic() {
        if (!hasMic()) {
            startActivity(Intent(this, MainActivity::class.java).putExtra("section", "mic").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        }
        if (voice?.state == VoiceEngine.State.RECORDING) { voice?.toggle(); return }
        voiceCands = emptyList()
        voiceShowing = true
        voice?.prepare { voiceLearn?.reload(settings.voiceLearn) }   // 設定と記録を読み直して、聞き間違いの癖をエンジンに当てる (部品を開いた後)
        voice?.toggle()
        syncVoicePanel()
        render()
    }

    /** 声の画面を録音・変換の状態に合わせる (結果は onResult が出す) */
    private fun syncVoicePanel() {
        val p = voicePanel ?: return
        when (voice?.state) {
            VoiceEngine.State.RECORDING -> p.showRecording()
            VoiceEngine.State.BUSY -> p.showBusy("変換中…")
            VoiceEngine.State.LOADING -> p.showBusy("準備中… (初回は数十秒かかります)")
            // 部品を開けなかったら「準備中」のまま残さず理由を出す (2026-12-27)
            else -> if (voiceShowing && voice?.openFailed == true) p.showBusy("音声入力の部品を開けませんでした") else {}
        }
    }

    override fun voiceStop() {
        if (voice?.state == VoiceEngine.State.RECORDING) voice?.toggle()
    }

    override fun voiceCancel() {
        voice?.cancel()
        voiceCands = emptyList()
        voiceShowing = false
        render()
    }

    override fun voiceCommit(text: String) {
        currentInputConnection?.commitText(text, 1)
        voiceCands = emptyList()
        voiceShowing = false
        render()
    }

    private fun pasteFromClipboard() {
        input.commitShown()   // 入力中の残りは先に確定する (paste と同じ)
        // アプリが貼り付けた字は、取消キーで戻せるように後から記録する (記録していなくて戻せなかった。ユーザー 2026-11-03)
        input.expectAppPaste()
        val ok = currentInputConnection?.performContextMenuAction(android.R.id.paste) == true
        if (!ok) {
            val t = runCatching { clipboard?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString() }
                .getOrNull()
            if (!t.isNullOrEmpty()) input.insertText(t, raw = true)
        }
        freshClip = null
        render()
    }

    override fun closeMenu() {
        input.subMode = if (input.subMode == InputHandler.SubMode.TEMPLATE) templateReturnSub else menuReturnSub
        render()
    }

    // ---------------------------------------------------------------- 定型文 (A案)
    /** あA1/あa長押し: 未確定文字がなければ定型文一覧を開く (パスワード欄でも有効) */
    private fun openTemplates() {
        if (!TemplatePhrases.canOpen(input.hasUnconfirmed)) {
            android.widget.Toast.makeText(this, "未確定文字があるため定型文を貼れません", android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        if (input.subMode != InputHandler.SubMode.TEMPLATE) templateReturnSub = input.subMode
        templatePanel?.reset()
        input.subMode = InputHandler.SubMode.TEMPLATE
        render()
    }

    override val templateEntries: List<TemplatePhrases.Entry>
        get() = TemplatePhrases.pasteList(TemplateStore.load(this))   // 編集直後でも最新を読む。未設定は出さない

    override fun pasteTemplate(entry: TemplatePhrases.Entry) {
        if (!input.pasteTemplate(entry.body)) {
            android.widget.Toast.makeText(this, "未確定文字があるため定型文を貼れません", android.widget.Toast.LENGTH_SHORT).show()
        }
        input.subMode = templateReturnSub
        render()
    }

    override fun closeTemplates() {
        input.subMode = templateReturnSub
        render()
    }

    override fun openTemplateEdit() = openApp("templates")

    // ---------------------------------------------------------------- InputHandler.Host
    override fun post(r: () -> Unit) {
        main.post(r)
    }

    override fun postDelayed(ms: Long, r: () -> Unit) {
        main.postDelayed(r, ms)
    }

    override fun learningChanged() = syncUserWords()

    override fun saveUnknownWords() {
        UnknownWordsStore.get(this).scheduleSave()
    }

    override fun saveUnknownWordsNow() {
        UnknownWordsStore.get(this).saveNow()
    }

    override fun toast(message: String) {
        android.widget.Toast.makeText(this, message, android.widget.Toast.LENGTH_SHORT).show()
    }

    /**
     * 提案が無いときの提案の行。提案を分けて出す設定では場所を空けたまま (INVISIBLE) にする:
     * 出し入れでキーボードの高さが変わると、打っている最中にキーが上下してフリックが暴発した (ユーザー 2026-10-09)
     */
    private fun suggHidden(): Int = if (settings.separateSuggest) View.INVISIBLE else View.GONE

    private fun showSuggestions() {
        val box = suggBox ?: return
        val row = suggRow ?: return
        val sg = input.suggestions
        if (sg.isEmpty() || input.inputState != InputHandler.InputState.COMPOSING) { box.visibility = suggHidden(); return }
        val dp = resources.displayMetrics.density
        val accent = theme.getValue("accent")
        row.removeAllViews()
        row.addView(TextView(this).apply {
            text = "提案"
            typeface = JpFont.get(context)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setTextColor(accent)
            setPadding((8 * dp).toInt(), 0, (6 * dp).toInt(), 0)
        })
        val top = input.candidates.firstOrNull() ?: ""
        for ((i, s) in sg.withIndex()) {
            val shown = when {
                s.first == 1 -> "$top→${s.second}"
                s.first == 6 && s.second.startsWith(top) -> s.second.substring(top.length)
                else -> s.second
            }
            row.addView(TextView(this).apply {
                text = shown
                typeface = JpFont.get(context)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setTextColor(accent)
                setPadding((10 * dp).toInt(), (2 * dp).toInt(), (10 * dp).toInt(), (2 * dp).toInt())
                background = android.graphics.drawable.GradientDrawable().apply {
                    cornerRadius = 12 * dp
                    setStroke((1 * dp).toInt().coerceAtLeast(1), accent)
                }
                setOnClickListener {
                    tick()
                    input.commitSuggestion(i)
                    render()
                }
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = (6 * dp).toInt() })
        }
        // 打ち間違いの直しは入力中の文字に近い左、日付・絵文字などは右に寄せる
        row.gravity = Gravity.CENTER_VERTICAL or (if (sg.first().first == 1) Gravity.START else Gravity.END)
        (row.layoutParams as? FrameLayout.LayoutParams)?.let { it.width = ViewGroup.LayoutParams.MATCH_PARENT; row.layoutParams = it }
        box.visibility = View.VISIBLE
        // 右から引き出すように出る
        box.translationX = box.width.takeIf { it > 0 }?.toFloat() ?: (200 * dp)
        box.alpha = 0f
        box.animate().translationX(0f).alpha(1f).setDuration(220).start()
    }

    private fun pendingButton(label: String, primary: Boolean, onClick: () -> Unit): TextView {
        val dp = resources.displayMetrics.density
        return TextView(this).apply {
            text = label
            typeface = JpFont.get(context)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(theme.getValue(if (primary) "onAccent" else "textPrimary"))
            gravity = Gravity.CENTER
            setPadding((12 * dp).toInt(), 0, (12 * dp).toInt(), 0)
            background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = 16 * dp
                setColor(theme.getValue(if (primary) "accent" else "candidateBg"))
                if (!primary) setStroke((1 * dp).toInt().coerceAtLeast(1), theme.getValue("textSecondary"))
            }
            setOnClickListener {
                tick()
                onClick()
            }
        }
    }

    private fun renderPendingConfirm(b: LinearLayout, p: UnknownWordLearner.PendingProposal) {
        val dp = resources.displayMetrics.density
        b.orientation = LinearLayout.HORIZONTAL
        applyCandidateBarHeight(1)
        b.removeAllViews()
        b.addView(TextView(this).apply {
            text = "新語追加"
            typeface = JpFont.get(context)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(theme.getValue("accent"))
            gravity = Gravity.CENTER_VERTICAL
            setPadding((8 * dp).toInt(), 0, (4 * dp).toInt(), 0)
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, (44 * dp).toInt()))
        b.addView(TextView(this).apply {
            text = inferredNotice(p.surface, p.reading)
            typeface = JpFont.get(context)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(theme.getValue("textPrimary"))
            maxLines = 2
            setSingleLine(false)
            ellipsize = null
            setMaxWidth((resources.displayMetrics.widthPixels * 0.8f).toInt())
            gravity = Gravity.CENTER_VERTICAL
            setPadding((8 * dp).toInt(), 0, (8 * dp).toInt(), 0)
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, (44 * dp).toInt()))
        fun addButton(label: String, primary: Boolean, onClick: () -> Unit) {
            val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, (32 * dp).toInt()).apply {
                gravity = Gravity.CENTER_VERTICAL
                marginEnd = (6 * dp).toInt()
            }
            b.addView(pendingButton(label, primary, onClick), lp)
        }
        addButton("キャンセル", false) { input.cancelPendingInferred() }
        addButton("追加", true) { input.confirmPendingInferred() }
        addButton("編集", false) { input.beginPendingInferredEdit() }
        suggBox?.visibility = View.GONE
        scroll?.scrollTo(0, 0)
    }

    private fun pendingField(label: String, value: String, target: String): TextView {
        val dp = resources.displayMetrics.density
        val selected = input.pendingEditTarget == target
        return TextView(this).apply {
            text = if (value.isEmpty()) label else value
            typeface = JpFont.get(context)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setTextColor(theme.getValue(if (selected) "accent" else "textPrimary"))
            maxLines = 1
            gravity = Gravity.CENTER_VERTICAL
            setPadding((10 * dp).toInt(), 0, (10 * dp).toInt(), 0)
            background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = 10 * dp
                setColor(theme.getValue("candidateBg"))
                val stroke = ((if (selected) 2 else 1) * dp).toInt().coerceAtLeast(1)
                setStroke(stroke, theme.getValue(if (selected) "accent" else "textSecondary"))
            }
            setOnClickListener {
                tick()
                input.selectPendingEditTarget(target)
            }
        }
    }

    private fun renderPendingEdit(b: LinearLayout) {
        val dp = resources.displayMetrics.density
        b.orientation = LinearLayout.HORIZONTAL
        applyCandidateBarHeight(1)
        b.removeAllViews()
        b.addView(TextView(this).apply {
            text = "新語追加"
            typeface = JpFont.get(context)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(theme.getValue("accent"))
            gravity = Gravity.CENTER_VERTICAL
            setPadding((8 * dp).toInt(), 0, (4 * dp).toInt(), 0)
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, (44 * dp).toInt()))
        fun addField(label: String, value: String, target: String, widthDp: Int) {
            val lp = LinearLayout.LayoutParams((widthDp * dp).toInt(), (34 * dp).toInt()).apply {
                gravity = Gravity.CENTER_VERTICAL
                marginEnd = (6 * dp).toInt()
            }
            b.addView(pendingField(label, value, target), lp)
        }
        addField("読み", input.pendingEditReading, "reading", 96)
        addField("単語", input.pendingEditSurface, "surface", 120)
        fun addButton(label: String, primary: Boolean, onClick: () -> Unit) {
            val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, (32 * dp).toInt()).apply {
                gravity = Gravity.CENTER_VERTICAL
                marginEnd = (6 * dp).toInt()
            }
            b.addView(pendingButton(label, primary, onClick), lp)
        }
        addButton("キャンセル", false) { input.cancelPendingInferred() }
        addButton("追加", true) { input.confirmPendingInferredEdit() }
        suggBox?.visibility = View.GONE
        scroll?.scrollTo(0, 0)
    }

    /** 候補の帯の高さを行数×行高に合わせる (⚙も帯全体の高さに) */
    private fun applyCandidateBarHeight(rows: Int) {
        val dp = resources.displayMetrics.density
        val h = (rows * settings.candidateRowDp * dp).toInt()
        scroll?.layoutParams = LinearLayout.LayoutParams(0, h, 1f)
        candGear?.layoutParams = LinearLayout.LayoutParams((44 * dp).toInt(), h)
    }

    override fun render() {
        val b = bar ?: return
        // 表示する画面を決める前に分割可否を渡す (数字パッド→?123配列の切り替えを1画面遅らせない)
        input.updateLeftNumberEligible(splitEligibleNow())
        val sub = input.subMode
        // 記号の一覧を開いた時だけ「最近使った記号」の並びを決め直す (HarmonyOS 版 SymbolView.aboutToAppear と同じ)
        if (sub == InputHandler.SubMode.SYMBOL && lastSub != InputHandler.SubMode.SYMBOL) recent.snapshot()
        lastSub = sub
        val layout = if (input.inputMode == InputHandler.InputMode.HIRAGANA) settings.kanaLayout else settings.alphaLayout
        val shown: View? = when (sub) {
            InputHandler.SubMode.MENU -> menu
            InputHandler.SubMode.TEMPLATE -> templatePanel
            InputHandler.SubMode.SYMBOL, InputHandler.SubMode.EMOJI -> palette
            InputHandler.SubMode.NUMSYMBOL -> qwerty
            InputHandler.SubMode.KANA -> when (layout) {
                "QWERTY" -> qwerty
                "GODAN" -> godan
                else -> flick
            }
            else -> flick
        }
        val shownV: View? = if (voiceShowing) voicePanel else shown
        voicePanel?.visibility = if (voiceShowing) View.VISIBLE else View.GONE
        godan?.mirror = settings.godanMirror   // 設定の変更を毎回読む (キーボードを作り直さなくても効くように)
        for (v in listOf(flick, qwerty, godan, palette, menu, templatePanel)) {
            v?.visibility = if (v === shownV) View.VISIBLE else if (v === flick) View.INVISIBLE else View.GONE
            if (v === shownV) v?.invalidate()
        }
        applyEffectiveWidth()

        val pending = input.pendingInferred
        if (pending != null && !input.pendingEditActive && input.inputState == InputHandler.InputState.IDLE) {
            renderPendingConfirm(b, pending)
            return
        }
        if (input.pendingEditActive && input.inputState == InputHandler.InputState.IDLE) {
            renderPendingEdit(b)
            return
        }

        // 候補の帯: 入力中は変換の候補。そうでなければ貼り付け (新しいコピー) と、確定の後の絵文字
        val dp = resources.displayMetrics.density
        val inBunsetsu = input.inputState == InputHandler.InputState.BUNSETSU
        val sel = if (input.inputState == InputHandler.InputState.SELECTING || inBunsetsu) input.selectedCandidateIndex else -1

        val chips = ArrayList<Pair<String, () -> Unit>>()
        var micAt = -1
        var clipAt = -1   // 新しいコピーのチップの位置 (画像・動画は見本付きピル型で出す)
        val suggAt = HashSet<Int>()   // 提案のチップ (強調色に ✦)
        if (input.inputState != InputHandler.InputState.IDLE) {
            for ((i, s) in input.candidates.withIndex()) chips.add((if (s == input.typoTop) "“$s”" else s) to { input.commitCandidate(i) })
            // 提案は別の行をやめて候補の帯に強調色で。候補と交互に 1 つずつ (2 位の後ろから): ひと固めにすると惜しい 2 位以降が
            // 遠くなった (HarmonyOS 版と同じ。ユーザー 2026-10-14)
            if (input.inputState == InputHandler.InputState.COMPOSING && chips.isNotEmpty()) {
                val frontCount = input.suggestionExtraFrom.coerceIn(0, input.suggestions.size)
                for (j in 0 until frontCount) {
                    val at = 2 + 2 * j
                    if (at > chips.size) break
                    val g = input.suggestions[j]
                    // 地味に (2026-10-14): 打ち間違いの直しは “ ” で囲んだ普通の字、ほかは強調色の字だけ (枠なし)
                    val shown = if (g.first == 1) "“${g.second}”" else g.second
                    chips.add(at, shown to { input.commitSuggestion(j) })
                    suggAt.add(at)
                }
                val extraFrom = frontCount
                val extraAfter = input.suggestionExtraAfter
                if (extraFrom < input.suggestions.size && extraAfter > 0) {
                    val k = extraAfter.coerceAtMost(input.candidates.size)
                    var cnt = 0
                    var pos = chips.size
                    for (i in chips.indices) {
                        if (i !in suggAt) {
                            cnt++
                            if (cnt == k) { pos = i + 1; break }
                        }
                    }
                    val extraCount = input.suggestions.size - extraFrom
                    for (offset in 0 until extraCount) {
                        val j = extraFrom + offset
                        val g = input.suggestions[j]
                        val shown = if (g.first == 1) "“${g.second}”" else g.second
                        chips.add(pos + offset, shown to { input.commitSuggestion(j) })
                    }
                    val shifted = HashSet<Int>()
                    for (x in suggAt) shifted.add(if (x >= pos) x + extraCount else x)
                    for (offset in 0 until extraCount) shifted.add(pos + offset)
                    suggAt.clear()
                    suggAt.addAll(shifted)
                }
            }
        } else {
            // 声の入力: 左端にマイク (録音中は止めるボタン)。結果の文はその後ろに並べる
            if (settings.voiceEnabled) {
                val label = when (voice?.state) {
                    VoiceEngine.State.RECORDING -> "止める"
                    VoiceEngine.State.BUSY -> "変換中…"
                    VoiceEngine.State.LOADING -> "準備中…"
                    else -> MIC_MARK
                }
                chips.add(label to { onMic() })
                micAt = chips.size - 1
            }
            freshClip?.let { c ->
                val preview = if (c.kind == 0) {
                    c.text.replace('\n', ' ').let { if (it.length > 14) it.take(14) + "…" else it }
                } else ClipIntake.preview(c.kind, c.name, c.fromScreenshot)
                chips.add(CLIP_PREFIX + preview to { pasteClip(c) })
                clipAt = chips.size - 1
            }
            for (v in input.latinVariantChips) chips.add(v to { input.commitLatinVariant(v) })
            for ((i, s) in input.predictions.withIndex()) chips.add(s to { input.commitPrediction(i) })
            // 新しいコピーのチップが無いときも、帯の端にいつも貼り付け (アイコンだけ) を置く (中身を読めない端末でも、ここから貼り付けられる)
            if (freshClip == null) chips.add(CLIP_PREFIX to { pasteFromClipboard() })
        }
        b.removeAllViews()
        // 候補のチップ (提案を除く) が何番目の候補か。長押しの「候補から削除」用 (HarmonyOS 版と同じ)
        val candAt = HashMap<Int, Int>()
        if (input.inputState != InputHandler.InputState.IDLE) {
            var k = 0
            for (i in chips.indices) if (i !in suggAt) candAt[i] = k++
        }
        val chipViews = ArrayList<TextView>()
        for ((i, c) in chips.withIndex()) {
            val candIndex = candAt[i]
            val surface = if (candIndex != null) input.candidates.getOrNull(candIndex) else null
            val tv = TextView(this).apply {
                // 貼り付けチップは Gboard のようにピル型で出す。「貼り付け」の字は付けず、
                // 画像・動画は見本+名前、文はクリップボードのアイコン+冒頭の文
                val isClipChip = c.first.startsWith(CLIP_PREFIX)
                val fresh = if (i == clipAt) freshClip else null
                val thumb = fresh?.let { clipThumb(it) }
                val pillLabel = if (isClipChip) ClipChip.label(c.first.removePrefix(CLIP_PREFIX)) else null
                val pillThumb = pillLabel != null && fresh != null && ClipChip.showsThumbnail(fresh.kind, thumb != null)
                text = if (c.first == MIC_MARK) "" else pillLabel ?: c.first
                if (c.first == MIC_MARK) setCompoundDrawablesRelativeWithIntrinsicBounds(
                    getDrawable(R.drawable.ic_mic)?.mutate()?.apply { setTint(theme.getValue("accent")) }, null, null, null)
                // 全角英数字だけのチップ (英字表記違いの全角形・変換候補の１２３等) は端末標準フォントで描く。
                // 同梱フォントでは全角英数字も半角と同じ字幅になり、半角候補と見分けられないため
                typeface = if (CandidateChipFont.isFullwidthAlnum(text.toString()))
                    android.graphics.Typeface.SANS_SERIF else JpFont.get(context)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, settings.candidateTextSp.toFloat())
                setTextColor(theme.getValue(if (i == sel) "onAccent" else if (i == micAt) "accent" else "textPrimary"))
                val isQuasi = surface != null && input.quasiCandidates.contains(surface)
                if (isQuasi) {
                    val bg = android.graphics.drawable.GradientDrawable().apply {
                        cornerRadius = 18 * dp
                        setColor(theme.getValue(if (i == sel) "accent" else "candidateBg"))
                        setStroke((1 * dp).toInt().coerceAtLeast(1), theme.getValue("textSecondary"), 2 * dp, 2 * dp)
                    }
                    background = bg
                } else if (i == sel) {
                    setBackgroundColor(theme.getValue("accent"))
                } else if (i in suggAt) {
                    // 提案は青枠を残す (消すと余計に浮いた。ユーザー 2026-10-14)
                    background = android.graphics.drawable.InsetDrawable(android.graphics.drawable.GradientDrawable().apply {
                        cornerRadius = 18 * dp
                        setStroke((1 * dp).toInt().coerceAtLeast(1), theme.getValue("accent"))
                    }, 0, (6 * dp).toInt(), 0, (6 * dp).toInt())
                }
                if (pillLabel != null) {
                    if (pillThumb && thumb != null) {
                        val sizePx = (ClipChip.thumbDp(settings.candidateRowDp) * dp).toInt()
                        setCompoundDrawablesRelativeWithIntrinsicBounds(
                            ClipThumbDrawable(thumb, sizePx, 6 * dp), null, null, null)
                    } else {
                        setCompoundDrawablesRelativeWithIntrinsicBounds(
                            getDrawable(R.drawable.ic_clipboard)?.mutate()?.apply {
                                setTint(theme.getValue("accent"))
                            }, null, null, null)
                    }
                    compoundDrawablePadding = (8 * dp).toInt()
                    background = android.graphics.drawable.InsetDrawable(
                        android.graphics.drawable.GradientDrawable().apply {
                            cornerRadius = 18 * dp
                            setColor(theme.getValue("candidateBg"))
                        }, 0, (4 * dp).toInt(), 0, (4 * dp).toInt())
                    contentDescription = if (pillLabel.isEmpty()) "貼り付け" else "貼り付け: $pillLabel"
                }
                if (surface != null && input.inferredCandidates.contains(surface)) {
                    val dotPx = (5 * dp).toInt().coerceAtLeast(1)
                    val dot = android.graphics.drawable.GradientDrawable().apply {
                        shape = android.graphics.drawable.GradientDrawable.OVAL
                        setColor(theme.getValue(if (i == sel) "onAccent" else "accent"))
                        setBounds(0, 0, dotPx, dotPx)
                    }
                    setCompoundDrawablesRelative(dot, null, null, null)
                    compoundDrawablePadding = (4 * dp).toInt()
                }
                when {
                    pillThumb -> setPadding((6 * dp).toInt(), 0, (14 * dp).toInt(), 0)
                    pillLabel.isNullOrEmpty() -> setPadding((12 * dp).toInt(), 0, (12 * dp).toInt(), 0)
                    else -> setPadding((10 * dp).toInt(), 0, (14 * dp).toInt(), 0)
                }
                gravity = Gravity.CENTER_VERTICAL
                setOnClickListener {
                    tick()
                    c.second()
                }
                candIndex?.let { ci ->
                    val cand = input.candidates.getOrNull(ci) ?: return@let
                    setOnLongClickListener { v ->
                        tick()
                        android.widget.PopupMenu(this@KkcIme, v).apply {
                            menu.add("「$cand」を候補から削除")
                            setOnMenuItemClickListener {
                                val removed = input.suppressCandidate(ci, cand, this@KkcIme)
                                if (removed.isNotEmpty()) android.widget.Toast.makeText(this@KkcIme,
                                    "「$removed」を候補から削除しました (設定の「削除した候補」から戻せます)", android.widget.Toast.LENGTH_SHORT).show()
                                render()
                                true
                            }
                        }.show()
                        true
                    }
                }
            }
            chipViews.add(tv)
        }
        // 行数・行高 (設定)。1行は現行どおり横スクロール、2〜3行は折り返して帯が高くなる。
        // 提案チップも同じ帯に入る (提案別行と両立。合計の高さは行数×行高)
        val rows = settings.candidateRows
        val rowH = (settings.candidateRowDp * dp).toInt()
        applyCandidateBarHeight(rows)
        if (rows <= 1) {
            b.orientation = LinearLayout.HORIZONTAL
            for (tv in chipViews) b.addView(tv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, rowH))
        } else {
            b.orientation = LinearLayout.VERTICAL
            // ⚙44dp + 残りが候補帯。幅変更直後の旧 scroll 幅に頼らず可用幅から決める
            val avail = (availableWidth() * effectiveWidth().widthPercent / 100 - (44 * dp).toInt())
                .coerceAtLeast((80 * dp).toInt())
            val widths = chipViews.map { tv ->
                val drawW = tv.compoundDrawablesRelative.filterNotNull()
                    .sumOf { it.intrinsicWidth.coerceAtLeast(0) } +
                    if (tv.compoundDrawablesRelative.any { it != null }) tv.compoundDrawablePadding else 0
                (tv.paint.measureText(tv.text.toString()) + tv.paddingLeft + tv.paddingRight + drawW).toInt()
            }
            for (rowIdx in CandidatePacking.pack(widths, avail, rows)) {
                val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                for (i in rowIdx) row.addView(chipViews[i], LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, rowH))
                b.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, rowH))
            }
        }
        suggBox?.visibility = View.GONE   // 提案の行は使わない (候補の帯に入れた)
        // 選んでいる候補が見えるように (1行のときだけ横スクロールで寄せる)
        if (sel >= 0 && rows <= 1) b.post { b.getChildAt(sel)?.let { scroll?.smoothScrollTo(maxOf(0, it.left - (40 * dp).toInt()), 0) } }
        else scroll?.scrollTo(0, 0)
    }
}
