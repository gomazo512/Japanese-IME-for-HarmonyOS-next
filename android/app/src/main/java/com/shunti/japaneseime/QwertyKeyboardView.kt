package com.shunti.japaneseime

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.View

/**
 * QWERTY のキーボード (HarmonyOS 版 components/KeyboardView.ets)。かなモードではローマ字で打つ。
 * 5 段: 数字 / q〜p / a〜l (かなでは最後に ー) / ⇧ z〜m ⌫ / [あA1] [?123] [、] [空白] [。] [確定]。モードキーは設定ONで あA1/A1あ の3状態循環 (数字段は分割時?123配列)、OFFで あA/Aあ の2状態。
 * ?123 で数字・記号配列 (4段、SplitGeometry.numSymbolRows) に切り替わり、!?# で記号パレット、あいうで戻る。
 * 設定「?123キーを数字パッドにする」オフのときは、?123でQWERTY枠の記号配列 (5段、
 * SplitGeometry.qwertySymbolRows、qwerと⇧は無効) が出て、ABCで戻る。
 * 非分割?123の左縦列 (演算子と括弧) は縦スクロールでき、ドラッグで括弧が現れる (タップは入力)。
 * 配置の表は Tables (HarmonyOS 版から生成)。描画も当たり判定も自前。
 */
@SuppressLint("ViewConstructor")
class QwertyKeyboardView(
    context: Context,
    private val h: InputHandler,
    private val tables: Tables,
    private val haptic: () -> Unit,
    private val special: (String) -> Unit,   // 長押しの操作 ("onehand-left" / "onehand-right" / "templates")
) : View(context) {

    var theme: Map<String, Int> = tables.LIGHT_THEME
        set(v) { field = v; invalidate() }
    var totalH = 0f
    var split = false  // 分割表示 (中央ギャップ)。KkcIme が画面幅と設定から決める
        set(v) { if (field != v) { field = v; invalidate() } }
    var gapPercent = Settings.GAP_DEFAULT  // 分割ギャップ (全幅に対する%)。KkcIme が決める。調整バーのドラッグで即時反映するため変更で再描画する
        set(v) { if (field != v) { field = v; invalidate() } }
    var longMs = SmallSettings.LONG_DEFAULT.toLong()  // 長押し判定 (設定)。KkcIme が決める
        set(v) { if (field != v) { field = v; invalidate() } }

    private val dp = resources.displayMetrics.density
    private val keyPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = JpFont.get(context) }
    private val rect = RectF()

    /** キー 1 つ: 表示・動作・幅 (1 = 普通のキー)。hFrac/yOffFrac/advance/scrollColumn は非分割?123の左縦列用 */
    private class Key(
        val label: String, val action: String, val w: Float = 1f,
        val hFrac: Float = 1f, val yOffFrac: Float = 0f, val advance: Boolean = true,
        val scrollColumn: Boolean = false,
    )

    // 非分割?123左縦列のスクロール量 (行高単位、0〜1.5)。?123を開くたび先頭 (+-*/) に戻す
    private var leftScrollRows = 0f
    private var scrollCandidate = false   // 左縦列を押している (タップかスクロールか未確定)
    private var scrolling = false         // 左縦列をドラッグ中 (離してもキーを打たない)
    private var scrollStartY = 0f
    private var scrollStartRows = 0f

    private var shift = 0   // 0 なし, 1 次の 1 字だけ大文字, 2 ずっと大文字
    private var pressed: Key? = null
    private var activeId = -1   // 押しているキーの指
    private var laidOut: List<Pair<Key, RectF>> = emptyList()
    private val timers = Handler(Looper.getMainLooper())
    private var repeating: Runnable? = null
    // ⌫長押しスライド (左=文/単語・左全削除、上=右1字ずつ・右全削除)
    private val backspaceSlide = BackspaceSlideController(h, haptic) { invalidate() }

    private val kana get() = h.inputMode == InputHandler.InputMode.HIRAGANA

    // ---- グライド入力 (HarmonyOS 版 KeyboardView.ets の onGlideTouch と同じ。2026-12-08) ----
    /** 設定のグライド入力 (既定オフ) */
    var glide = false
    private var gTrack = false       // 字のキーの上で押して、なぞりを集めている
    private var gActive = false      // なぞりと決まった (このあと指を離してもキーの打鍵にしない)
    private var gPts = ArrayList<Float>()   // 軌跡 (x, y の並び、この View の座標)
    private var gX0 = 0f
    private var gY0 = 0f
    private var gBusy = false        // 途中結果を計算中 (重なったら次の分は飛ばす)
    private var gPrevAt = 0L
    private var gSeq = 0             // なぞりの番号 (前のなぞりの途中結果が遅れて届いたら捨てる)
    private var glidePrev = ""       // 途中結果 (今指を離したら入る語)。指の上に浮かせる
    private var glidePrevX = 0f
    private var glidePrevY = 0f
    private val trailPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }
    private val trailPath = Path()

    /** なぞりで解くキー (かなは ー も)。英字の形では ー が無い */
    private fun glideKeys() = if (kana) GLIDE_KEYS else GLIDE_KEYS.replace("-", "")

    private fun glideRect(c: Char): RectF? = laidOut.firstOrNull { it.first.action == "char:$c" }?.second

    /** キーの横の間隔 (q と w の中心の距離) */
    private fun keyPitch(): Float {
        val q = glideRect('q')
        val w = glideRect('w')
        return if (q != null && w != null) w.centerX() - q.centerX() else width / 10f
    }

    private fun onGlideKey(x: Float, y: Float): Boolean {
        val k = keyAt(x, y) ?: return false
        return k.action.startsWith("char:") && k.action.substring(5).let { it.length == 1 && it[0] in glideKeys() }
    }

    private fun resetGlide() {
        gTrack = false
        gActive = false
        gSeq++
        glidePrev = ""
    }

    /** キーの中心と軌跡を、キーの横の間隔を 1 にした単位にする。返り値 = (キーの文字, キーの中心, 軌跡) */
    private fun glideArgs(): Triple<String, FloatArray, FloatArray> {
        val p = keyPitch()
        val ks = StringBuilder()
        val kxy = ArrayList<Float>()
        for (c in glideKeys()) {
            val r = glideRect(c) ?: continue
            ks.append(c)
            kxy.add(r.centerX() / p)
            kxy.add(r.centerY() / p)
        }
        return Triple(ks.toString(), kxy.toFloatArray(), FloatArray(gPts.size) { gPts[it] / p })
    }

    private fun caps() = if (shift == 2) 2 else if (shift == 1) 1 else 0

    /** 途中結果: 0.1 秒ごとに、今までの軌跡で解いて指の上に出す。計算中なら飛ばす */
    private fun updateGlidePreview() {
        val now = System.currentTimeMillis()
        if (gBusy || now - gPrevAt < 100 || gPts.size < 8) return
        gBusy = true
        gPrevAt = now
        val seq = gSeq
        val (ks, kxy, pts) = glideArgs()
        val lx = gPts[gPts.size - 2]
        val ly = gPts[gPts.size - 1]
        h.glidePreview(ks, kxy, pts, caps()) { t ->
            gBusy = false
            if (seq != gSeq || !gActive) return@glidePreview
            glidePrev = t
            glidePrevX = maxOf(48 * dp, lx)
            glidePrevY = maxOf(34 * dp, ly - 1.1f * keyPitch())   // 上の段でも欄の外に切れないように
            invalidate()
        }
    }

    private fun finishGlide() {
        val (ks, kxy, pts) = glideArgs()
        haptic()
        // 英字の大文字: Shift なら頭だけ、Caps Lock なら全部 (Shift はキーを打った時と同じく 1 回で戻す)
        val c = caps()
        if (shift == 1) shift = 0
        h.handleGlide(ks, kxy, pts, c)
    }

    private fun drawGlide(canvas: Canvas) {
        if (!gActive || gPts.size < 4) return
        trailPath.reset()
        val from = maxOf(0, gPts.size - 120) and 1.inv()
        trailPath.moveTo(gPts[from], gPts[from + 1])
        var i = from + 2
        while (i + 1 < gPts.size) { trailPath.lineTo(gPts[i], gPts[i + 1]); i += 2 }
        trailPaint.color = theme.getValue("accent")
        trailPaint.alpha = 153   // 0.6
        trailPaint.strokeWidth = 5 * dp
        canvas.drawPath(trailPath, trailPaint)
        if (glidePrev.isEmpty()) return
        text.textSize = 18 * dp
        val tw = text.measureText(glidePrev)
        val bh = 18 * dp + 8 * dp
        rect.set(glidePrevX - tw / 2 - 12 * dp, glidePrevY - bh, glidePrevX + tw / 2 + 12 * dp, glidePrevY)
        keyPaint.color = theme.getValue("candidateBg")
        keyPaint.setShadowLayer(4 * dp, 0f, 1 * dp, theme.getValue("shadowColor"))
        canvas.drawRoundRect(rect, 16 * dp, 16 * dp, keyPaint)
        keyPaint.clearShadowLayer()
        text.color = theme.getValue("textPrimary")
        canvas.drawText(glidePrev, rect.centerX(), rect.centerY() - (text.descent() + text.ascent()) / 2, text)
    }

    private fun rows(): List<List<Key>> {
        if (h.subMode == InputHandler.SubMode.NUMSYMBOL) {
            if (h.numSymbolQwertyLayout) {
                val modeLabel = LeftNumberState.modeKeyLabel(kana, h.settings.numericPad, leftNumberActive = h.leftNumberActive)
                val space = if (!kana) "space" else h.spaceLabel("空白")
                return SplitGeometry.qwertySymbolRows(split, kana, modeLabel, space, h.enterLabel(), gapPercent)
                    .map { row -> row.map { Key(it.label, it.action, it.weight) } }
            }
            return SplitGeometry.numSymbolRows(split, h.spaceLabel("␣"), h.enterLabel(), gapPercent, leftScrollRows)
                .map { row -> row.map { Key(it.label, it.action, it.weight, it.hFrac, it.yOffFrac, it.advance, it.scrollColumn) } }
        }
        if (split) {
            val modeLabel = LeftNumberState.modeKeyLabel(kana, h.settings.numericPad, leftNumberActive = h.leftNumberActive)
            val space = if (!kana) "space" else h.spaceLabel("空白")
            return SplitGeometry.qwertySplitRows(kana, modeLabel, space, h.enterLabel(), if (shift == 2) "⇪" else "⇧", gapPercent)
                .map { row -> row.map { Key(it.label, it.action, it.weight) } }
        }
        val r = tables.QWERTY_ROWS
        val row1 = if (kana) r[1] else tables.QWERTY_ROW1_ALPHANUMERIC
        fun letters(l: List<String>) = l.map { Key(it, "char:$it") }
        val modeLabel = LeftNumberState.modeKeyLabel(kana, h.settings.numericPad, leftNumberActive = h.leftNumberActive)
        val space = when {
            !kana -> "space"
            else -> h.spaceLabel("空白")
        }
        return listOf(
            tables.QWERTY_NUMBER_ROW.map { Key(it, "digit:$it") },
            letters(r[0]),
            letters(row1),
            listOf(Key(if (shift == 2) "⇪" else "⇧", "shift", 1.5f)) + letters(r[2]) + Key("⌫", "del", 1.5f),
            // ◄/► はスペースの右に並べる (長押しで続けて動く)。幅の合計は 10
            listOf(
                Key(modeLabel, "mode", 1.3f), Key("?123", "symbol", 1.1f), Key(if (kana) "、" else ",", "punct:" + if (kana) "、" else ",", 0.9f),
                Key(space, "space", 2.6f), Key("◀", "left", 0.9f), Key("▶", "right", 0.9f),
                Key(if (kana) "。" else ".", "punct:" + if (kana) "。" else ".", 0.9f),
                Key(h.enterLabel(), "enter", 1.4f),
            ),
        )
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), totalH.toInt())
    }

    override fun onDraw(canvas: Canvas) {
        keyPaint.color = theme.getValue("panelBg")
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), keyPaint)
        val rs = rows()
        val rowH = (height - 8 * dp) / rs.size
        val unit = width / if (split) SplitGeometry.qwertySplitTotal(gapPercent) else 10f
        val out = ArrayList<Pair<Key, RectF>>()
        for ((ri, row) in rs.withIndex()) {
            val total = row.filter { it.advance }.sumOf { it.w.toDouble() }.toFloat()
            var x = (width - total * unit) / 2   // 9 字の段は真ん中に寄せる
            val top = 4 * dp + ri * rowH
            for (k in row) {
                if (k.action == "gap") { x += k.w * unit; continue }   // 中央ギャップ: 描かず当たり判定にも入れない
                val r = RectF(x, top + k.yOffFrac * rowH, x + k.w * unit, top + (k.yOffFrac + k.hFrac) * rowH)
                // 左縦列は上3行分の枠で切り取る (枠外のキーは描かず、当たらない)
                val hit = if (k.scrollColumn) {
                    RectF(r.left, maxOf(r.top, 4 * dp), r.right, minOf(r.bottom, 4 * dp + 3 * rowH))
                } else r
                if (hit.height() > 0f) out.add(k to hit)
                if (k.scrollColumn) {
                    canvas.save()
                    canvas.clipRect(r.left, 4 * dp, r.right, 4 * dp + 3 * rowH)
                }
                rect.set(r.left + 2.5f * dp, r.top + 3 * dp, r.right - 2.5f * dp, r.bottom - 3 * dp)
                val special = !k.action.startsWith("char:") && !k.action.startsWith("digit:") && k.action != "space"
                // 左縦列はスクロールでキーが作り直されるため、押下表示はラベルで照合する
                val isPressed = k === pressed ||
                    (k.scrollColumn && pressed?.scrollColumn == true && k.label == pressed?.label)
                val disabled = k.action.startsWith("disabled:")
                keyPaint.color = theme.getValue(
                    when {
                        disabled -> "specialBg"   // 割り当てのないキー (qwer・⇧) は薄く、押下表示もしない
                        isPressed -> if (special) "funcBg" else "accentSoft"
                        k.action == "enter" -> "accent"   // 改行／確定キーは常時アクセント色 (2026-12-27)
                        k.action == "shift" && shift > 0 -> "accent"
                        special -> "specialBg"
                        else -> "keyBg"
                    },
                )
                canvas.drawRoundRect(rect, 7 * dp, 7 * dp, keyPaint)
                val onAccent = k.action == "enter" || (k.action == "shift" && shift > 0)
                text.color = theme.getValue(when {
                    disabled -> "textSecondary"
                    onAccent -> "onAccent"
                    else -> "textPrimary"
                })
                val label = if (k.action.startsWith("char:") && shift > 0) k.label.uppercase() else k.label
                // 文字サイズはキー矩形に対する比率で決める (Gboard の文字比率、QwertyTextSize)
                text.textSize = QwertyTextSize.forLabel(label, rect.width(), rect.height())
                canvas.drawText(label, rect.centerX(), rect.centerY() - (text.descent() + text.ascent()) / 2, text)
                if (k.scrollColumn) canvas.restore()
                if (k.advance) x += k.w * unit
            }
        }
        laidOut = out
        drawGlide(canvas)
        backspaceSlide.draw(canvas, theme, dp, height.toFloat())
    }

    private fun keyAt(x: Float, y: Float) = laidOut.firstOrNull { it.second.contains(x, y) }?.first

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                // 2 本目の指が触れたら、前の指のキーをその時点で確定して、新しい指に移る (速く打つと指が重なる)
                if (e.actionMasked == MotionEvent.ACTION_POINTER_DOWN) {
                    // 2 本目の指 (速い打鍵) が来たらなぞりはやめる。なぞりと決まった後なら前の指は打鍵にしない
                    if (gActive) pressed = null
                    if (scrolling) {   // スクロール中に2本目が来たら、その場で寄せて終わる (打鍵にしない)
                        leftScrollRows = SplitGeometry.snapNumSymbolLeftScroll(leftScrollRows)
                        pressed = null
                    }
                    scrollCandidate = false
                    scrolling = false
                    resetGlide()
                    release()
                }
                val i = e.actionIndex
                activeId = e.getPointerId(i)
                pressed = keyAt(e.getX(i), e.getY(i))
                // 左縦列はタップ (入力) と縦ドラッグ (スクロール) の両方を受ける
                scrollCandidate = pressed?.scrollColumn == true
                scrolling = false
                scrollStartY = e.getY(i)
                scrollStartRows = leftScrollRows
                if (e.actionMasked == MotionEvent.ACTION_DOWN && glide && !split) {   // 分割時はギャップを跨げないのでグライド無効 (設定は保持)
                    resetGlide()
                    gTrack = onGlideKey(e.getX(i), e.getY(i))
                    gPts = arrayListOf(e.getX(i), e.getY(i))
                    gX0 = e.getX(i)
                    gY0 = e.getY(i)
                }
                if (pressed?.action?.startsWith("disabled:") != true) haptic()
                longFired = false
                when (pressed?.action) {
                    "del" -> {
                        // ⌫長押しスライド。短押しは離した時点で通常の⌫、長押し中は繰り返し削除しない
                        val r = laidOut.firstOrNull { it.first === pressed }?.second
                        if (r != null) backspaceSlide.down(e.getX(i), e.getY(i), r.centerX(), r.centerY(), r.width(), r.height(), height.toFloat())
                    }
                    "left" -> startRepeat { h.handleCursorLeft() }
                    "right" -> startRepeat { h.handleCursorRight() }
                    "mode" -> armLong("templates")        // あA1/あA長押しで定型文一覧 (未確定中も取り、離しても循環させない)
                    "symbol" -> armLong("onehand-left")    // 長押しで片手 (左)。もう一度で元に戻る
                    "space" -> armLong("onehand-right")    // 長押しで片手 (右)
                    "enter" -> armEnterLong()   // ⏎長押し: 未確定があれば残りを全部確定
                }
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> {
                val i = e.findPointerIndex(activeId)
                if (backspaceSlide.isDown && i >= 0) {
                    backspaceSlide.move(e.getX(i), e.getY(i))
                    return true
                }
                // 押したまま隣のキーへずらしたら、離した所のキーにする (打ち間違いを直せる)
                if (gTrack && i >= 0) {
                    // 途中の点 (履歴) も拾う (速くなぞると 1 回の MOVE に何点も入る)
                    for (hh in 0 until e.historySize) { gPts.add(e.getHistoricalX(i, hh)); gPts.add(e.getHistoricalY(i, hh)) }
                    gPts.add(e.getX(i))
                    gPts.add(e.getY(i))
                    if (!gActive && Math.hypot((e.getX(i) - gX0).toDouble(), (e.getY(i) - gY0).toDouble()) > GLIDE_START * keyPitch()) {
                        gActive = true
                        cancelLong()
                        pressed = null
                    }
                    if (gActive) {
                        updateGlidePreview()
                        invalidate()
                        return true
                    }
                }
                // 左縦列: 縦に一定以上動いたらスクロールと決め、キーの打鍵にはしない
                if (scrollCandidate && i >= 0) {
                    val dy = e.getY(i) - scrollStartY
                    if (!scrolling && Math.abs(dy) > SCROLL_SLOP_DP * dp) {
                        scrolling = true
                        cancelLong()
                        pressed = null
                    }
                    if (scrolling) {
                        val rowH = (height - 8 * dp) / 4f   // ?123配列は4段
                        leftScrollRows = SplitGeometry.clampNumSymbolLeftScroll(scrollStartRows - dy / rowH)
                        invalidate()
                        return true
                    }
                }
                val k = if (i >= 0) keyAt(e.getX(i), e.getY(i)) else null
                if (k != null && k !== pressed && pressed?.action !in setOf("del", "left", "right")) {
                    cancelLong()
                    pressed = k
                    invalidate()
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                if (gActive && e.getPointerId(e.actionIndex) == activeId) {   // なぞりの終わり: キーの打鍵にしない
                    gPts.add(e.getX(e.actionIndex))
                    gPts.add(e.getY(e.actionIndex))
                    pressed = null
                    release()
                    finishGlide()
                    resetGlide()
                    invalidate()
                    return true
                }
                if (scrolling && e.getPointerId(e.actionIndex) == activeId) {   // スクロールの終わり: キー刻みに寄せ、打鍵にしない
                    leftScrollRows = SplitGeometry.snapNumSymbolLeftScroll(leftScrollRows)
                    scrolling = false
                    scrollCandidate = false
                    pressed = null
                    activeId = -1
                    invalidate()
                    return true
                }
                scrollCandidate = false
                gTrack = false
                if (e.getPointerId(e.actionIndex) == activeId) release()   // 前の指が後から離れたときは確定済み
                invalidate()
            }
            MotionEvent.ACTION_CANCEL -> {
                backspaceSlide.cancel()
                if (scrolling) leftScrollRows = SplitGeometry.snapNumSymbolLeftScroll(leftScrollRows)
                scrollCandidate = false
                scrolling = false
                resetGlide()
                stopRepeat()
                cancelLong()
                pressed = null
                activeId = -1
                invalidate()
            }
        }
        return true
    }

    /** 押している指のキーを確定する */
    private fun release() {
        stopRepeat()
        cancelLong()
        if (backspaceSlide.isDown) {
            backspaceSlide.up()   // 短押しは通常の⌫、長押し後はスライドキーを閉じるだけ
            pressed = null
            activeId = -1
            return
        }
        if (!longFired) pressed?.let { press(it) }
        pressed = null
        activeId = -1
    }

    private fun press(k: Key) {
        val a = k.action
        when {
            a.startsWith("char:") -> {
                val c = a.substring(5)
                h.handleKeyPress(if (shift > 0) c.uppercase() else c)   // かなでも Shift で大文字 (そこから英字のまま、PC と同じ)
                if (shift == 1) shift = 0
            }
            a.startsWith("punct:") && kana -> h.handlePunctKey(a.substringAfter(':'))
            a.startsWith("digit:") || a.startsWith("punct:") -> {
                val c = a.substringAfter(':')
                when {
                    !kana -> h.handleKeyPress(c)
                    h.inputState == InputHandler.InputState.IDLE -> h.insertText(c)
                    else -> h.handleDirectKana(c)
                }
            }
            a == "shift" -> shift = (shift + 1) % 3
            a == "space" -> h.handleSpaceKey()
            a == "enter" -> h.handleEnterKey()
            a == "mode" -> h.cycleInputMode()   // 設定ONで あA1/A1あ の3状態循環、OFFで2状態
            a == "symbol" -> {
                h.commitTopCandidate()
                leftScrollRows = 0f   // 左縦列は先頭 (+-*/) から
                h.openNumSymbol()
            }
            a.startsWith("sym:") -> h.insertSymbol(a.substring(4))   // 括弧は自動組入 (insertText) が効く
            a == "palette" -> {
                h.commitTopCandidate()
                h.subMode = InputHandler.SubMode.SYMBOL
                h.updateView()
            }
            a == "back" -> h.returnToMainLayout()   // あA1循環で入った?123からはかなへ抜ける
        }
    }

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

    private fun startRepeat(action: () -> Unit) {
        action()
        val r = object : Runnable {
            override fun run() {
                action()
                timers.postDelayed(this, 100)
            }
        }
        repeating = r
        timers.postDelayed(r, 500)
    }

    private fun stopRepeat() {
        repeating?.let { timers.removeCallbacks(it) }
        repeating = null
    }

    companion object {
        private const val GLIDE_KEYS = "qwertyuiopasdfghjkl-zxcvbnm"
        // 押した所からキーの横の間隔のこの倍だけ動いたらなぞりとみなす (打鍵のずれでは届かない)
        private const val GLIDE_START = 0.8
        // 左縦列で縦にこのdp以上動いたらスクロールとみなす (タップのずれでは届かない)
        private const val SCROLL_SLOP_DP = 10f
    }
}
