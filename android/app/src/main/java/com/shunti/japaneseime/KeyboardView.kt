package com.shunti.japaneseime

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs

/**
 * フリックのキーボード (HarmonyOS 版の FlickKeyboardView / AlphabetFlickKeyboardView / NumericPadView を 1 つに)。
 * 5 列 × 4 段: 左の列 [取消, ◀, 記号, あA]、中央の 3 列はフリックのキー (表は Tables)、右の列 [⌫, ▶, 空白, 確定]。
 * 描画も当たり判定も自前 (部品を使わない。軽さ優先)。
 */
@SuppressLint("ViewConstructor")
class KeyboardView(
    context: Context,
    private val h: InputHandler,
    private val tables: Tables,
    private val haptic: () -> Unit,
    private val special: (String) -> Unit,   // 長押しの操作 ("onehand-left" / "onehand-right")
) : View(context) {

    var theme: Map<String, Int> = tables.LIGHT_THEME
        set(v) { field = v; applyTheme(); invalidate() }

    private val dp = resources.displayMetrics.density
    var thresholdDp = SmallSettings.FLICK_DEFAULT  // フリック感度 (設定)。KkcIme が決める
    private val threshold get() = thresholdDp * dp
    var longMs = SmallSettings.LONG_DEFAULT.toLong()  // 長押し判定 (設定)。KkcIme が決める
    var rowH = 56 * dp
    var hints = true   // フリックの上下左右の小さい字を出すか (設定)
    var guide = true   // フリックガイド (十字ガイド) を出すか (設定)。KkcIme が決める
    var guideAbove = true   // ガイドを指で隠れないよう押したキーの上へ1段ずらすか (設定)。KkcIme が決める
    var split = false  // 分割表示 (8列+中央ギャップ)。KkcIme が画面幅と設定から決める
        set(v) { if (field != v) { field = v; invalidate() } }
    var gapPercent = Settings.GAP_DEFAULT  // 分割ギャップ (全幅に対する%)。KkcIme が決める
        set(v) { if (field != v) { field = v; invalidate() } }
    var leftNumber = false  // 左数字表示 (左3列を数字表に差し替え)。KkcIme が決める
        set(v) { if (field != v) { field = v; invalidate() } }
    var leftNumberToggle = false  // ↔入口の表示 (左数字OFFでも入口として出す)。KkcIme が決める
        set(v) { if (field != v) { field = v; invalidate() } }
    var turnFlick = false   // ターンフリック (既定オフ)。KkcIme が決める
    var trimFlick = true    // トリムフリック (ターンON時のみ)
    var turnNumbers = true  // ターン数字 (ターンON時のみ)

    private val bg = Paint()
    private val keyPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val big = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = JpFont.get(context) }
    private val small = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = JpFont.get(context) }
    private val hint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = JpFont.get(context) }
    private val rect = RectF()

    // 押しているキー (行, 列)。列は 0..4 (0 と 4 が左右の機能キー)
    private var activeRow = -1
    private var activeCol = -1
    private var activeId = -1   // 押しているキーの指
    private var startX = 0f
    private var startY = 0f
    private var flickDir = 0   // 0 タップ, 1 左, 2 上, 3 右, 4 下
    private var turn: TurnEngine? = null          // ターンフリック判定中 (かなキーだけ)
    private var turnRoot: TurnNode? = null        // ターン中の根 (ガイドが十字か追従表示かの判別)
    private var trim: List<TrimTracker> = emptyList()  // トリム判定中 (分割時は左右ブロック分)
    private val turnRoots = HashMap<String, TurnNode?>()
    private var lastAlpha = ""  // 英字: 最後に打った小文字 (a/A キーで大文字にする)

    private val timers = Handler(Looper.getMainLooper())
    private var repeating: Runnable? = null

    init {
        applyTheme()
    }

    private fun applyTheme() {
        bg.color = theme.getValue("panelBg")
        big.color = theme.getValue("textPrimary")
        small.color = theme.getValue("textPrimary")
        big.textSize = 22 * dp
        small.textSize = 13 * dp
        hint.textSize = 10 * dp
    }

    private fun grid(): List<List<Tables.FlickKey>> = when {
        h.subMode == InputHandler.SubMode.NUMERIC -> tables.NUM_FLICK_GRID
        h.inputMode == InputHandler.InputMode.ALPHANUMERIC -> tables.ALPHA_GRID
        else -> tables.FLICK_GRID
    }

    /** 表示列のキー。左数字中は左ブロック (表示列1..3) だけ数字表に差し替え、右ブロックはかなのまま */
    private fun keyFor(r: Int, displayCol: Int): Tables.FlickKey? {
        val logical = SplitGeometry.flickLogicalCol(displayCol, split)
        val g = if (leftNumber && displayCol in 1..3) tables.NUM_FLICK_GRID else grid()
        return g.getOrNull(r)?.getOrNull(logical - 1)
    }

    /** ↔キーの場所 (右ブロック下段左端 = ゛の重複スロット)。入力中は゛に戻る */
    private fun isToggleSlot(r: Int, displayCol: Int): Boolean =
        leftNumberToggle && split && r == 3 && displayCol == 4 && h.inputState == InputHandler.InputState.IDLE

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), (rowH * 4 + 8 * dp).toInt())
    }

    private fun colW() = width * SplitGeometry.flickColumnWidth(split, gapPercent)
    private fun colCount() = if (split) 8 else 5
    private fun isSide(c: Int) = c == 0 || c == colCount() - 1

    // ---------------------------------------------------------------- 表示
    private fun sideLabel(row: Int, col: Int): String = if (col == 0) when (row) {
        0 -> "取消"
        1 -> "◀"
        2 -> "記号"
        else -> when {
            // 数字パッドに回さない設定なら 1 は書かない (ユーザー 2026-10-14)
            h.subMode == InputHandler.SubMode.NUMERIC -> "1あA"
            h.inputMode == InputHandler.InputMode.ALPHANUMERIC -> if (h.settings.numericPad) "A1あ" else "Aあ"
            else -> if (h.settings.numericPad) "あA1" else "あA"
        }
    } else when (row) {
        0 -> "⌫"
        1 -> "▶"
        2 -> h.spaceLabel("空白")
        else -> h.enterLabel()
    }

    /** 英数モードの句読点キーは半角 (HarmonyOS 版 jpToAsciiPunct) */
    private fun punct(s: String) = if (h.inputMode == InputHandler.InputMode.ALPHANUMERIC) ASCII_PUNCT[s] ?: s else s

    private fun keyText(key: Tables.FlickKey, dir: Int): String = when (key.special) {
        "punct" -> punct(key.at(dir))
        "case" -> "a/A"
        else -> key.at(dir)
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bg)
        val w = colW()
        val k = fitScale(w - 6 * dp, rowH - 6 * dp, 66 * dp, 61 * dp)   // 基準は幅 360dp・高さ 100% のキー
        big.textSize = 22 * dp * k
        small.textSize = 13 * dp * k
        hint.textSize = 10 * dp * k
        for (r in 0 until 4) for (c in 0 until colCount()) {
            val left = width * SplitGeometry.flickColumnLeft(c, split, gapPercent)
            rect.set(left + 3 * dp, 4 * dp + r * rowH + 3 * dp, left + w - 3 * dp, 4 * dp + (r + 1) * rowH - 3 * dp)
            val active = r == activeRow && c == activeCol
            val side = isSide(c)
            val key = if (side) null else keyFor(r, c)
            val special = side || isToggleSlot(r, c) || key?.special == "dakuten" || key?.special == "case"
            keyPaint.color = theme.getValue(
                when {
                    active && !side -> "accentSoft"
                    active -> "funcBg"
                    c == colCount() - 1 && r == 3 && h.inputState != InputHandler.InputState.IDLE -> "accent"
                    special -> "specialBg"
                    else -> "keyBg"
                },
            )
            canvas.drawRoundRect(rect, 8 * dp, 8 * dp, keyPaint)
            val cx = rect.centerX()
            val cy = rect.centerY()
            if (key == null) {
                val s = sideLabel(r, c)
                val p = if (s.length > 1 && s != "◀" && s != "▶") small else big
                p.color = theme.getValue(if (c == colCount() - 1 && r == 3 && h.inputState != InputHandler.InputState.IDLE) "onAccent" else "textPrimary")
                canvas.drawText(s, cx, cy - (p.descent() + p.ascent()) / 2, p)
                continue
            }
            // 中央の字 (押している間はフリックの向きの字)。ターン中は現在の選択。↔スロットは入力中だけ゛に戻る
            val center = when {
                isToggleSlot(r, c) -> "↔"
                active && turn != null -> turn!!.node.label
                else -> keyText(key, if (active) flickDir else 0)
            }
            val p = if (center.length > 1) small else big
            p.color = theme.getValue("textPrimary")
            canvas.drawText(center, cx, cy - (p.descent() + p.ascent()) / 2, p)
            // ターン中: 子の角マーク (゛゜小・う・数字) を角／辺に出す。ヒント設定がオフでも出す
            // (フリックガイドがオンのときはガイド側のバッジで出すのでキー上には出さない)
            if (active && turn != null && !guide) {
                for ((_, child) in turn!!.node.children) {
                    val at = child.guideAt ?: continue
                    if (child.style == GuideStyle.BUBBLE) continue
                    hint.color = theme.getValue("accentStrong")
                    val x = cx + at.dx * rect.width() * 0.38f
                    val y = cy + at.dy * rect.height() * 0.36f
                    canvas.drawText(child.mark, x, y - (hint.descent() + hint.ascent()) / 2, hint)
                }
                continue
            }
            // 上下左右の小さいヒント
            if (isToggleSlot(r, c) || key.special == "case" || (!hints && !active) || (active && guide)) continue
            val dx = rect.width() * 0.34f
            val dy = rect.height() * 0.32f
            for (d in 1..4) {
                val s = when (d) {
                    1 -> key.left
                    2 -> key.up
                    3 -> key.right
                    else -> key.down
                } ?: continue
                hint.color = theme.getValue(if (active && flickDir == d) "accentStrong" else "textSecondary")
                val x = cx + when (d) { 1 -> -dx; 3 -> dx; else -> 0f }
                val y = cy + when (d) { 2 -> -dy; 4 -> dy; else -> 0f }
                canvas.drawText(if (key.special == "punct") punct(s) else s, x, y - (hint.descent() + hint.ascent()) / 2, hint)
            }
        }
        if (guide) drawFlickGuide(canvas, w, k)
    }

    /**
     * フリックガイド: 押しているキーの十字ガイド (中央＋上下左右、選択をハイライト)。
     * ターン中は根では十字、曲げた先では現在の選択を中央に大きく、曲げる先 (゛゜小・う・数字など) を
     * 角／辺の小さいセルで出す。画面端・分割・片手でも切れないよう全体をビュー内へ寄せる。
     */
    private fun drawFlickGuide(canvas: Canvas, colW: Float, k: Float) {
        val r = activeRow
        val c = activeCol
        if (r !in 0..3 || c < 0 || isSide(c) || isToggleSlot(r, c)) return
        val key = keyFor(r, c) ?: return
        if (key.special == "case") return
        val left = width * SplitGeometry.flickColumnLeft(c, split, gapPercent)
        val cx = left + colW / 2
        val cy = 4 * dp + r * rowH + rowH / 2
        val cellW = colW - 6 * dp
        val cellH = rowH - 6 * dp
        val t = turn
        val cells = when {
            t != null && t.node !== turnRoot -> {
                // 曲げた先: 現在の選択が中央、子は角／辺のバッジ
                val list = mutableListOf(FlickGuide.Cell(t.node.label, 0f, 0f, selected = true))
                for ((_, child) in t.node.children) {
                    val at = child.guideAt ?: continue
                    list.add(FlickGuide.Cell(child.mark, at.dx * 0.72f, at.dy * 0.72f, selected = false, small = true))
                }
                list
            }
            t != null -> {
                // ターンの根: 通常フリック先の十字 (子の字はノードのラベル)
                val labels = HashMap<Int, String?>()
                labels[0] = t.node.label
                for ((dir, child) in t.node.children) {
                    val d = when (dir) {
                        Dir8.W -> 1
                        Dir8.N -> 2
                        Dir8.E -> 3
                        Dir8.S -> 4
                        else -> continue
                    }
                    labels[d] = child.label
                }
                FlickGuide.cross(labels, flickDir)
            }
            else -> FlickGuide.cross(
                mapOf(
                    0 to keyText(key, 0),
                    1 to key.left?.let { keyText(key, 1) },
                    2 to key.up?.let { keyText(key, 2) },
                    3 to key.right?.let { keyText(key, 3) },
                    4 to key.down?.let { keyText(key, 4) },
                ),
                flickDir,
            )
        }
        if (cells.size <= 1 && t == null) return   // フリック先が無いキーでは出さない
        // 上へずらす設定なら全体を1段分上げ、中央セルが押したキーの上の段に来るようにする
        // (下セルが押したキーの位置。最上段など入り切らない所は画面端クランプで戻る)
        val placed = FlickGuide.place(
            cells, cx, cy, cellW, cellH, width.toFloat(), height.toFloat(), 2 * dp,
            offsetY = if (guideAbove) -rowH else 0f,
        )
        // 影 (ガイドが下のキーと混ざらないように)
        keyPaint.color = theme.getValue("panelBg")
        for (cell in placed) {
            rect.set(cell.cx - cell.w / 2, cell.cy - cell.h / 2 + 2 * dp, cell.cx + cell.w / 2, cell.cy + cell.h / 2 + 2 * dp)
            canvas.drawRoundRect(rect, 8 * dp, 8 * dp, keyPaint)
        }
        for (cell in placed) {
            rect.set(cell.cx - cell.w / 2, cell.cy - cell.h / 2, cell.cx + cell.w / 2, cell.cy + cell.h / 2)
            keyPaint.color = theme.getValue(if (cell.selected) "accent" else "keyBg")
            canvas.drawRoundRect(rect, 8 * dp, 8 * dp, keyPaint)
            val p = when {
                cell.small -> small
                cell.label.length > 1 -> small
                else -> big
            }
            p.textSize = (if (cell.small) 15f else if (cell.label.length > 1) 13f else 22f) * dp * k
            p.color = theme.getValue(if (cell.selected) "onAccent" else "textPrimary")
            canvas.drawText(cell.label, cell.cx, cell.cy - (p.descent() + p.ascent()) / 2, p)
        }
        // 字の大きさをキー描画用に戻す (次の onDraw で当て直すが、念のため)
        big.textSize = 22 * dp * k
        small.textSize = 13 * dp * k
    }

    // ---------------------------------------------------------------- 操作
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                // 2 本目の指が触れたら、前の指のキーをその時点で確定して、新しい指に移る (速く打つと指が重なる)
                if (e.actionMasked == MotionEvent.ACTION_POINTER_DOWN) release(e)
                val i = e.actionIndex
                activeId = e.getPointerId(i)
                activeRow = ((e.getY(i) - 4 * dp) / rowH).toInt().coerceIn(0, 3)
                // 分割時の中央ギャップはデッドゾーン (隣キーを発火させない)
                activeCol = if (width > 0) SplitGeometry.flickColumnAt(e.getX(i) / width, split, gapPercent) ?: -1 else -1
                startX = e.getX(i)
                startY = e.getY(i)
                flickDir = 0
                if (activeCol >= 0) {
                    haptic()
                    onDown(activeRow, activeCol)
                    startTurnOrTrim(activeRow, activeCol, e.getX(i), e.getY(i), e.eventTime)
                }
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> {
                val i = e.findPointerIndex(activeId)
                if (i >= 0) {
                    val d = dir(e.getX(i) - startX, e.getY(i) - startY)
                    if (d != 0) cancelLong()   // 指をずらしたら長押しではない
                    if (d != flickDir) {
                        flickDir = d
                        invalidate()
                    }
                    // ターン／トリムには履歴点も含めて全点を渡す (速い動きで曲がりを見落とさない)
                    var changed = false
                    for (hIdx in 0 until e.historySize) {
                        changed = feedTurnOrTrim(e.getHistoricalX(i, hIdx), e.getHistoricalY(i, hIdx), e.getHistoricalEventTime(hIdx)) || changed
                    }
                    changed = feedTurnOrTrim(e.getX(i), e.getY(i), e.eventTime) || changed
                    if (trim.any { it.armed }) cancelLong()
                    if (changed) invalidate()
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                if (e.getPointerId(e.actionIndex) == activeId) release(e)   // 前の指が後から離れたときは確定済み
                invalidate()
            }
            MotionEvent.ACTION_CANCEL -> {
                stopRepeat()
                cancelLong()
                turn = null
                turnRoot = null
                trim = emptyList()
                activeRow = -1
                activeCol = -1
                activeId = -1
                invalidate()
            }
        }
        return true
    }

    /** 押している指のキーを確定する (フリックの向きは、その指のいまの位置で決める) */
    private fun release(e: MotionEvent) {
        stopRepeat()
        cancelLong()
        val i = e.findPointerIndex(activeId)
        if (activeRow >= 0 && activeCol >= 0 && !longFired && i >= 0) {
            val t = turn
            when {
                trim.any { it.armed } -> {
                    h.handleDirectKana(TurnTables.TRIM_OUTPUT)
                    lastAlpha = ""
                }
                t != null -> {
                    val out = t.release(e.eventTime).output
                    if (out.isNotEmpty()) h.handleDirectKana(out)
                    lastAlpha = ""
                }
                else -> onUp(activeRow, activeCol, dir(e.getX(i) - startX, e.getY(i) - startY))
            }
        }
        turn = null
        turnRoot = null
        trim = emptyList()
        activeRow = -1
        activeCol = -1
        activeId = -1
    }

    /** ターン対象のかなキーか (かなフリックの文字キーだけ。英字・数字・句読点・゛・左数字の左ブロックは対象外) */
    private fun turnRootFor(r: Int, displayCol: Int): TurnNode? {
        if (!turnFlick || isSide(displayCol) || isToggleSlot(r, displayCol)) return null
        if (h.inputMode != InputHandler.InputMode.HIRAGANA || h.subMode != InputHandler.SubMode.KANA) return null
        if (leftNumber && displayCol in 1..3) return null
        val key = keyFor(r, displayCol) ?: return null
        if (key.special != null) return null
        val parts = listOf(key.center, key.left, key.up, key.right, key.down)
        if (parts.any { it != null && it.length != 1 }) return null
        val labels = parts.joinToString("") { it ?: " " }
        val cacheKey = labels + if (turnNumbers) ":n" else ":"
        return turnRoots.getOrPut(cacheKey) { TurnTables.build(labels, numbers = turnNumbers) }
    }

    private fun startTurnOrTrim(r: Int, displayCol: Int, x: Float, y: Float, time: Long) {
        turn = null
        turnRoot = null
        trim = emptyList()
        turnRootFor(r, displayCol)?.let { root ->
            turnRoot = root
            turn = TurnEngine(root, TurnEngine.Thresholds(
                flick = threshold,
                turn = TurnEngine.turnThresholdDp(thresholdDp.toFloat()) * dp,
                noise = TurnEngine.NOISE_DP * dp,
                keyHeight = rowH,
            )).also { it.down(x, y, time) }
            return
        }
        // トリム: 外周の機能キー (⌫・◀・▶ を除く) から文字キー領域へ滑らせる
        if (!turnFlick || !trimFlick || !isSide(displayCol)) return
        if (h.inputMode != InputHandler.InputMode.HIRAGANA || h.subMode != InputHandler.SubMode.KANA) return
        val logical = SplitGeometry.flickLogicalCol(displayCol, split)
        if ((logical == 4 && r == 0) || r == 1) return   // ⌫・◀・▶ からは始まらない
        val top = 4 * dp
        val bottom = top + rowH * 4
        val w = colW()
        val areas = if (!split) {
            listOf(TrimTracker.Area(w, top, w * 4, bottom))
        } else {
            val rightLeft = width * SplitGeometry.flickColumnLeft(4, true, gapPercent)
            listOf(
                TrimTracker.Area(w, top, w * 4, bottom),
                TrimTracker.Area(rightLeft, top, rightLeft + w * 3, bottom),
            )
        }
        val th = TrimTracker.Thresholds(flick = threshold, depth = TrimTracker.depthDp(thresholdDp.toFloat()) * dp)
        trim = areas.map { TrimTracker(it, th, x, y) }
    }

    private fun feedTurnOrTrim(x: Float, y: Float, time: Long): Boolean {
        var changed = false
        turn?.let { val before = it.node; it.move(x, y, time); if (it.node !== before) changed = true }
        for (t in trim) if (t.move(x, y)) changed = true
        return changed
    }

    // 長押し: 記号 → 片手 (左)、空白 → 片手 (右)。もう一度で元に戻る (HarmonyOS 版と同じキー)
    private var longFired = false
    private var longPress: Runnable? = null

    private fun armLong(action: String) {
        val r = Runnable {
            longFired = true
            haptic()
            special(action)
        }
        longPress = r
        timers.postDelayed(r, longMs)
    }

    private fun cancelLong() {
        longPress?.let { timers.removeCallbacks(it) }
        longPress = null
    }

    private fun armEnterLong() {
        if (!h.hasComposing) return   // 未確定が無ければ長押しを取らず、離した時点で通常の⏎
        val r = Runnable {
            longFired = true
            haptic()
            h.handleEnterLongPress()
        }
        longPress = r
        timers.postDelayed(r, longMs)
    }

    /** 押した瞬間に動くキー: ⌫ と ◀ ▶ (押し続けると繰り返す)。記号・空白は長押しを待つ */
    private fun onDown(r: Int, displayCol: Int) {
        val c = SplitGeometry.flickLogicalCol(displayCol, split)
        longFired = false
        when {
            c == 0 && r == 2 -> armLong("onehand-left")
            c == 4 && r == 2 -> armLong("onehand-right")
            c == 4 && r == 3 -> armEnterLong()   // ⏎長押し: 未確定があれば残りを全部確定
        }
        when {
            c == 4 && r == 0 -> startRepeat(500, 100, 100) { h.handleBackspace() }
            c == 0 && r == 1 -> startRepeat(400, 110, 40) { h.handleCursorLeft() }
            c == 4 && r == 1 -> startRepeat(400, 110, 40) { h.handleCursorRight() }
        }
    }

    private fun onUp(r: Int, displayCol: Int, d: Int) {
        val c = SplitGeometry.flickLogicalCol(displayCol, split)
        if (isToggleSlot(r, displayCol)) {
            h.toggleLeftNumber()
            lastAlpha = ""
            return
        }
        if (c == 0) {
            when (r) {
                0 -> h.undoLastDeletion()
                2 -> {
                    h.commitTopCandidate()
                    h.subMode = InputHandler.SubMode.SYMBOL
                    h.updateView()
                }
                3 -> h.cycleInputMode()
            }
            lastAlpha = ""
            return
        }
        if (c == 4) {
            when (r) {
                2 -> h.handleSpaceKey()
                3 -> h.handleEnterKey()
            }
            if (r != 0) lastAlpha = ""
            return
        }
        val key = keyFor(r, displayCol) ?: return
        when {
            leftNumber && displayCol in 1..3 -> {
                // 左ブロック (数字とフリック記号) は未確定化が既定 (直接確定への切替は InputHandler 側の1箇所)
                h.handleLeftNumberKey(key.at(d))
                lastAlpha = ""
            }
            key.special == "dakuten" -> when (d) {   // 上 = ゜、下 = 小 (キーに出している字のとおり)。タップと左右は順に切り替え
                2 -> h.handleVariantTo(InputHandler.Variant.HANDAKU)
                4 -> h.handleVariantTo(InputHandler.Variant.SMALL)
                else -> h.handleVariantCycle()
            }
            key.special == "case" -> {
                // 直前に打った小文字を大文字に打ち直す
                if (lastAlpha.isNotEmpty()) {
                    h.latinWordDropLast()
                    h.handleBackspace()
                    h.handleKeyPress(lastAlpha.uppercase())   // 入力中なら読みに足す (確定すると入力中の字を置き換えてしまう)
                    lastAlpha = ""
                }
            }
            key.special == "punct" -> {
                val p = punct(key.at(d))
                h.handlePunctKey(p)
            }
            h.subMode == InputHandler.SubMode.NUMERIC -> {
                val s = key.at(d)
                if (h.inputState == InputHandler.InputState.IDLE) h.insertText(s) else h.handleDirectKana(s)
            }
            h.inputMode == InputHandler.InputMode.ALPHANUMERIC -> {
                val s = key.at(d).let { if (it.length == 1 && it[0].isLetter()) it.lowercase() else it }
                if (h.inputState == InputHandler.InputState.IDLE) h.insertLatinFlick(s) else h.handleKeyPress(s)
                lastAlpha = if (s.length == 1 && s[0] in 'a'..'z') s else ""
            }
            else -> h.handleDirectKana(key.at(d))
        }
    }

    private fun startRepeat(delay: Long, interval: Long, fast: Long, action: () -> Unit) {
        action()
        val started = System.currentTimeMillis()
        val r = object : Runnable {
            override fun run() {
                action()
                timers.postDelayed(this, if (System.currentTimeMillis() - started > delay + 600) fast else interval)
            }
        }
        repeating = r
        timers.postDelayed(r, delay)
    }

    private fun stopRepeat() {
        repeating?.let { timers.removeCallbacks(it) }
        repeating = null
    }

    private fun dir(dx: Float, dy: Float): Int {
        if (abs(dx) < threshold && abs(dy) < threshold) return 0
        return if (abs(dx) >= abs(dy)) (if (dx > 0) 3 else 1) else (if (dy < 0) 2 else 4)
    }

    companion object {
        private val ASCII_PUNCT = mapOf("、" to ",", "。" to ".", "！" to "!", "？" to "?", "…" to "...")
    }
}

/**
 * キーの字の縮め方。字の大きさは幅 360dp の画面の標準の高さで合わせてある。フローティング (幅 72%・高さ 85%) や
 * 幅の狭い画面・低くした設定でキーが小さくなると、字の大きさが同じままなので上下左右のヒントが真ん中の字に埋もれた
 * (ユーザー 2026-11-26)。キーが基準より小さいときだけ、小さい方の比で字とヒントの位置を縮める (大きくはしない)
 */
internal fun fitScale(keyW: Float, keyH: Float, refW: Float, refH: Float): Float =
    minOf(1f, keyW / refW, keyH / refH).coerceAtLeast(0.55f)
