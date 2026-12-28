package com.shunti.japaneseime

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.ColorDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.PopupWindow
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
    var guideAbove = true   // ガイドを Gboard 式 (円形十字→選択字の大きな円) でキーの上に出すか (設定)。KkcIme が決める
    var split = false  // 分割表示 (8列+中央ギャップ)。KkcIme が画面幅と設定から決める
        set(v) { if (field != v) { field = v; invalidate() } }
    var gapPercent = Settings.GAP_DEFAULT  // 分割ギャップ (全幅に対する%)。KkcIme が決める
        set(v) { if (field != v) { field = v; invalidate() } }
    var leftNumber = false  // 左数字表示 (左右5列: 左=機能+数字3+括弧、右=機能+かな3+機能)。KkcIme が決める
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
    private val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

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
    private var guidePopup: PopupWindow? = null       // ガイドのポップアップ (候補帯より上へはみ出せる)
    private var guideShownSignature: String? = null   // 表示中ガイドの署名 (変わったら中身を作り直す)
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

    /** 左数字の5列表示が効いているか (分割時のみ) */
    private val leftNum get() = leftNumber && split

    /**
     * 表示列のキー。左数字中は左ブロック (表示列1..3=数字表、4=括弧列) と
     * 右ブロックのかな (表示列6..8)。右ブロック左端 (表示列5) は機能列でキー表を持たない。
     */
    private fun keyFor(r: Int, displayCol: Int): Tables.FlickKey? {
        if (leftNum) return when (displayCol) {
            in 1..3 -> tables.NUM_FLICK_GRID.getOrNull(r)?.getOrNull(displayCol - 1)
            4 -> BRACKET_COLUMN.getOrNull(r)
            in 6..8 -> tables.FLICK_GRID.getOrNull(r)?.getOrNull(displayCol - 6)
            else -> null
        }
        val logical = SplitGeometry.flickLogicalCol(displayCol, split)
        return grid().getOrNull(r)?.getOrNull(logical - 1)
    }

    /** ↔キーの場所 (右ブロック下段左端。左数字時は内側機能列、通常分割時は゛の重複スロット)。入力中は゛に戻る */
    private fun isToggleSlot(r: Int, displayCol: Int): Boolean =
        leftNumberToggle && split && r == 3 && displayCol == (if (leftNum) 5 else 4) &&
            h.inputState == InputHandler.InputState.IDLE

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), (rowH * 4 + 8 * dp).toInt())
    }

    private fun colW() = width * SplitGeometry.flickColumnWidth(split, gapPercent, leftNum)
    private fun colCount() = when {
        leftNum -> 10
        split -> 8
        else -> 5
    }
    private fun isSide(c: Int) = c == 0 || c == colCount() - 1
    /** 左数字時の右ブロック左端の機能列 (取消・◀・&・↔) */
    private fun isInnerFunc(c: Int) = leftNum && c == 5

    // ---------------------------------------------------------------- 表示
    private fun sideLabel(row: Int, col: Int): String = if (isInnerFunc(col)) when (row) {
        0 -> "取消"
        1 -> "◀"
        2 -> "&"
        else -> if (h.inputState == InputHandler.InputState.IDLE) "↔" else "゛"
    } else if (col == 0) when (row) {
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
            val left = width * SplitGeometry.flickColumnLeft(c, split, gapPercent, leftNum)
            rect.set(left + 3 * dp, 4 * dp + r * rowH + 3 * dp, left + w - 3 * dp, 4 * dp + (r + 1) * rowH - 3 * dp)
            val active = r == activeRow && c == activeCol
            val side = isSide(c)
            val key = if (side || isInnerFunc(c)) null else keyFor(r, c)
            val special = side || isInnerFunc(c) || isToggleSlot(r, c) || key?.special == "dakuten" || key?.special == "case"
            keyPaint.color = theme.getValue(
                when {
                    active && !side -> "accentSoft"
                    active -> "funcBg"
                    c == colCount() - 1 && r == 3 -> "accent"   // 改行／確定キーは常時アクセント色 (2026-12-27)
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
                p.color = theme.getValue(if (c == colCount() - 1 && r == 3) "onAccent" else "textPrimary")
                canvas.drawText(s, cx, cy - (p.descent() + p.ascent()) / 2, p)
                continue
            }
            // 中央の字 (押している間はフリックの向きの字)。ターン中は現在の選択。↔スロットは入力中だけ゛に戻る
            val center = when {
                isToggleSlot(r, c) -> "↔"
                active && guide -> keyText(key, 0)   // ガイド表示中は押したキーは根の字のまま (選択はガイド側)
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
     * フリックガイド (Mozkey 仕様): 押したキーを中心にキー同寸の十字セルを出し、選択セルは
     * アクセント色で塗りつぶし、他は通常キー色＋枠線。ターン中も十字は残り、選択中の泡が
     * 現在の選択を表示し、曲げる先は小さいセルと角の丸い印で出す。トリム中は指の下の
     * 文字キーに「っ」の泡を出す。
     *
     * 「キーの上に出す」がオフのときは Mozkey と同じ方式で、ポップアップを使わず
     * ビュー内座標のまま描く。中央セルは押したキーにぴったり重なり、選択の変化は
     * 通常の再描画 (フリック方向・ターン選択が変わるたびの invalidate) で追従する。
     * 上下の泡は候補帯・下余白へはみ出せるよう、親側でクリッピングを切ってある
     * (KkcIme の frame / block / root)。はみ出し量はウィンドウ内位置から求める。
     * オン (キーの上) のときは Gboard 式で、押した直後は円形ガイドの中に十字を、
     * 文字を選んだら選択中の字 (ターン中は にゃ・のう 等) を大きな円でキーの上に
     * 出す。ポップアップ表示で、ポップアップが出せないときの代替としてビュー内にも描く。
     */
    private class GuideSpec(
        val cells: List<FlickGuide.Cell>,
        val cx: Float,
        val cy: Float,
        val cellH: Float,
        val offsetY: Float = 0f,   // オン時の上へのずらし量 (負で上)。オフは0
    )

    /** いま出すガイドのセルと中心 (ビュー内座標)。出さないときは null */
    private fun guideSpec(colW: Float): GuideSpec? {
        val cellW = colW - 6 * dp
        val cellH = rowH - 6 * dp
        // トリム: 成立中は指の下の文字キーに「っ」の選択泡 (Mozkey と同じ)
        val armedTrim = trim.firstOrNull { it.armed }
        if (armedTrim != null) {
            val c = if (width > 0) SplitGeometry.flickColumnAt(armedTrim.x / width, split, gapPercent, leftNum) else null
            if (c == null || isSide(c) || isInnerFunc(c)) return null
            val r = ((armedTrim.y - 4 * dp) / rowH).toInt().coerceIn(0, 3)
            val cx = width * SplitGeometry.flickColumnLeft(c, split, gapPercent, leftNum) + colW / 2
            val cy = 4 * dp + r * rowH + rowH / 2
            if (guideAbove) {
                val g = FlickGuide.gboardSelected(TurnTables.TRIM_OUTPUT, emptyList(), cellW, cellH, rowH)
                return GuideSpec(g.cells, cx, cy, cellH, g.offsetY)
            }
            return GuideSpec(
                listOf(FlickGuide.Cell(TurnTables.TRIM_OUTPUT, 0f, 0f, cellW, cellH, selected = true)),
                cx, cy, cellH,
            )
        }
        val r = activeRow
        val c = activeCol
        if (r !in 0..3 || c < 0 || isSide(c) || isInnerFunc(c) || isToggleSlot(r, c)) return null
        val key = keyFor(r, c) ?: return null
        if (key.special == "case") return null
        val left = width * SplitGeometry.flickColumnLeft(c, split, gapPercent, leftNum)
        val cx = left + colW / 2
        val cy = 4 * dp + r * rowH + rowH / 2
        val t = turn
        if (guideAbove) {
            // Gboard 式: 押した直後 (根のまま) は円形ガイドの中に十字、文字を
            // 選んだら選択中の字を大きな円で出す。ターン中は複合字 (にゃ・のう等)
            // を出し、曲げる先は円の縁の印で出す
            val g = if (t != null) {
                val path = t.path()
                if (path.size <= 1) {
                    val root = path[0]
                    val labels = mutableMapOf<Int, String?>(0 to root.label)
                    for ((dir, child) in root.children) {
                        if (child.style != GuideStyle.BUBBLE) continue
                        val d = when (dir) {
                            Dir8.W -> 1; Dir8.N -> 2; Dir8.E -> 3; Dir8.S -> 4; else -> continue
                        }
                        labels[d] = child.label
                    }
                    if (labels.size <= 1) return null
                    FlickGuide.gboardCross(labels, cellW, cellH, rowH)
                } else {
                    val current = path.last()
                    val marks = current.children.values
                        .filter { it.style != GuideStyle.BUBBLE && it.guideAt != null }
                        .map { it.mark to it.guideAt!! }
                    FlickGuide.gboardSelected(current.label, marks, cellW, cellH, rowH)
                }
            } else {
                val labels = mapOf(
                    0 to keyText(key, 0),
                    1 to key.left?.let { keyText(key, 1) },
                    2 to key.up?.let { keyText(key, 2) },
                    3 to key.right?.let { keyText(key, 3) },
                    4 to key.down?.let { keyText(key, 4) },
                )
                if (labels.values.count { it != null } <= 1) return null
                val selected = if (flickDir == 0) null else labels[flickDir]
                if (selected == null) {
                    FlickGuide.gboardCross(labels, cellW, cellH, rowH)
                } else {
                    FlickGuide.gboardSelected(selected, emptyList(), cellW, cellH, rowH)
                }
            }
            return GuideSpec(g.cells, cx, cy, cellH, g.offsetY)
        }
        val cells = if (t != null) {
            FlickGuide.turn(t.path(), cellW, cellH, colW, rowH, 6 * dp)
        } else {
            FlickGuide.cross(
                mapOf(
                    0 to keyText(key, 0),
                    1 to key.left?.let { keyText(key, 1) },
                    2 to key.up?.let { keyText(key, 2) },
                    3 to key.right?.let { keyText(key, 3) },
                    4 to key.down?.let { keyText(key, 4) },
                ),
                flickDir, cellW, cellH, colW, rowH,
            )
        }
        if (cells.size <= 1 && t == null) return null   // フリック先が無いキーでは出さない
        return GuideSpec(cells, cx, cy, cellH)
    }

    /**
     * ガイドのビュー内描画。
     * オフ (キー位置) ではこれが本表示で、ポップアップは使わない (Mozkey 方式)。
     * 配置はビュー内座標そのままなので中央セルが押したキーとずれず、onDraw の
     * たびにいまのフリック方向・ターン選択で描くため指に追従する。
     * オン (キーの上) ではポップアップが出せないときの代替だけにする。ポップアップ
     * 表示中にも描くと、座標系の違いでずれたガイドが二重に見える
     * (2026-12-27 実機報告)。
     */
    private fun drawFlickGuide(canvas: Canvas, colW: Float, k: Float) {
        if (guideAbove && guidePopup?.isShowing == true) return
        val spec = guideSpec(colW) ?: return
        val placed = if (!guideAbove) {
            // はみ出し可能量は IME ウィンドウ内での位置から求める (Mozkey の
            // overflowTop / overflowBottom 相当。上は候補帯など、下は下余白)
            val loc = IntArray(2)
            getLocationInWindow(loc)
            val overflowTop = loc[1].toFloat().coerceAtLeast(0f)
            val overflowBottom = (rootView.height - loc[1] - height).toFloat().coerceAtLeast(0f)
            FlickGuide.placeAtKey(
                spec.cells, spec.cx, spec.cy,
                width.toFloat(), height.toFloat(), overflowTop, overflowBottom, spec.cellH,
            )
        } else {
            val loc = IntArray(2)
            getLocationOnScreen(loc)
            val dm = resources.displayMetrics
            FlickGuide.place(
                spec.cells, loc[0] + spec.cx, loc[1] + spec.cy,
                dm.widthPixels.toFloat(), dm.heightPixels.toFloat(), 2 * dp,
                offsetY = spec.offsetY,
            ).map {
                FlickGuide.Placed(it.label, it.cx - loc[0], it.cy - loc[1], it.w, it.h, it.selected, it.kind)
            }
        }
        drawGuideCells(canvas, placed, spec.cellH, theme, dp, big, small, keyPaint, outline, rect)
        // 字の大きさをキー描画用に戻す (次の onDraw で当て直すが、念のため)
        big.textSize = 22 * dp * k
        small.textSize = 13 * dp * k
    }

    /**
     * ガイドのポップアップをいまの状態に合わせる (押す・動かす・離すのたびに呼ぶ)。
     * 中心は対象キーの中心＋上へのずらし (Gboard 式の円の分) で、配置のクランプは画面全体に対してだけ行うため、
     * 上の段のキーでも候補帯・アプリ側へはみ出して表示される。
     */
    private fun updateGuidePopup() {
        // オフ (キー位置) はビュー内描画が本表示でポップアップを使わない (Mozkey 方式)
        if (!guide || !guideAbove || width == 0) {
            dismissGuidePopup()
            return
        }
        val spec = guideSpec(colW())
        if (spec == null || windowToken == null) {
            dismissGuidePopup()
            return
        }
        val loc = IntArray(2)
        getLocationOnScreen(loc)
        val dm = resources.displayMetrics
        val placed = FlickGuide.place(
            spec.cells,
            loc[0] + spec.cx,
            loc[1] + spec.cy,
            dm.widthPixels.toFloat(), dm.heightPixels.toFloat(), 2 * dp,
            offsetY = spec.offsetY,
        )
        if (placed.isEmpty()) {
            dismissGuidePopup()
            return
        }
        val minX = placed.minOf { it.cx - it.w / 2 }
        val minY = placed.minOf { it.cy - it.h / 2 }
        val maxX = placed.maxOf { it.cx + it.w / 2 }
        val maxY = placed.maxOf { it.cy + it.h / 2 }
        val w = (maxX - minX).toInt().coerceAtLeast(1)
        val h = (maxY - minY).toInt().coerceAtLeast(1)
        // showAtLocation の座標は画面座標そのもの。親ウィンドウの位置を引くと
        // その分だけ上へずれて画面の上の方に出る (2026-12-28 実機報告)
        val (popX, popY) = FlickGuide.popupOrigin(minX, minY)
        val signature = "$popX,$popY,$w,$h;" + FlickGuide.signature(placed)
        if (guidePopup?.isShowing == true && signature == guideShownSignature) return
        // 選択が変わっても寸法・位置が同じだと update と invalidate だけでは
        // 描き直されず、最初に選んだ文字のまま追従しなかった (2026-12-27〜28
        // 実機報告)。署名が変わったら中身のビューごと作り直して必ず描かせる
        val overlay = GuideOverlayView(context)
        overlay.setData(
            theme, dp, spec.cellH,
            placed.map {
                FlickGuide.Placed(it.label, it.cx - minX, it.cy - minY, it.w, it.h, it.selected, it.kind)
            },
        )
        try {
            val popup = guidePopup
            if (popup != null && popup.isShowing) {
                popup.contentView = overlay
                popup.update(popX, popY, w, h)
            } else {
                guidePopup = PopupWindow(overlay, w, h, false).apply {
                    isTouchable = false
                    isFocusable = false
                    isOutsideTouchable = false
                    isClippingEnabled = false   // 画面端・キーボードの外へはみ出してよい
                    // IME から出すポップアップは attached dialog 型にしないと
                    // IME ウィンドウの下に回って見えなくなる
                    windowLayoutType = android.view.WindowManager.LayoutParams.TYPE_APPLICATION_ATTACHED_DIALOG
                    setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
                    elevation = 8 * dp
                    showAtLocation(this@KeyboardView, Gravity.NO_GRAVITY, popX, popY)
                }
            }
            guideShownSignature = signature
        } catch (e: RuntimeException) {
            // 窓が出せない環境ではビュー内描画へ落とす
            dismissGuidePopup()
            invalidate()
        }
    }

    private fun dismissGuidePopup() {
        guidePopup?.let { if (it.isShowing) it.dismiss() }
        guidePopup = null
        guideShownSignature = null
    }

    override fun onDetachedFromWindow() {
        dismissGuidePopup()
        super.onDetachedFromWindow()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility != VISIBLE) dismissGuidePopup()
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
                activeCol = if (width > 0) SplitGeometry.flickColumnAt(e.getX(i) / width, split, gapPercent, leftNum) ?: -1 else -1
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
                    // トリム成立中は「っ」泡が指の下のキーへ移るので、成立状態が
                    // 変わらなくても移動のたびに描き直して追従させる
                    if (changed || (guide && trim.any { it.armed })) invalidate()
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
        updateGuidePopup()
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
        if (leftNum && displayCol in 1..5) return null   // 数字・括弧・内側機能列にはターンなし (かな6..8のみ)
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
        val logical = SplitGeometry.flickLogicalCol(displayCol, split, leftNum)
        if ((logical == 4 && r == 0) || r == 1) return   // ⌫・◀・▶ からは始まらない
        val top = 4 * dp
        val bottom = top + rowH * 4
        val w = colW()
        fun area(fromCol: Int, toColExclusive: Int): TrimTracker.Area {
            val left = width * SplitGeometry.flickColumnLeft(fromCol, split, gapPercent, leftNum)
            val right = width * SplitGeometry.flickColumnLeft(toColExclusive - 1, split, gapPercent, leftNum) + w
            return TrimTracker.Area(left, top, right, bottom)
        }
        val areas = when {
            !split -> listOf(area(1, 4))
            leftNum -> listOf(area(1, 5), area(6, 9))   // 左=数字+括弧、右=かな (内側機能列は除く)
            else -> listOf(area(1, 4), area(4, 7))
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
        longFired = false
        val leftSide = displayCol == 0
        val rightSide = displayCol == colCount() - 1
        when {
            leftSide && r == 2 -> armLong("onehand-left")
            rightSide && r == 2 -> armLong("onehand-right")
            rightSide && r == 3 -> armEnterLong()   // ⏎長押し: 未確定があれば残りを全部確定
        }
        when {
            rightSide && r == 0 -> startRepeat(500, 100, 100) { h.handleBackspace() }
            (leftSide || isInnerFunc(displayCol)) && r == 1 -> startRepeat(400, 110, 40) { h.handleCursorLeft() }
            rightSide && r == 1 -> startRepeat(400, 110, 40) { h.handleCursorRight() }
        }
    }

    private fun onUp(r: Int, displayCol: Int, d: Int) {
        if (isToggleSlot(r, displayCol)) {
            h.toggleLeftNumber()
            lastAlpha = ""
            return
        }
        if (isInnerFunc(displayCol)) {
            // 右ブロック左端の機能列 (Mozkey形): 取消・◀ (押下時リピート)・&・↔ (入力中は゛)
            when (r) {
                0 -> h.undoLastDeletion()
                2 -> h.handleLeftNumberKey("&")
                3 -> when (d) {
                    2 -> h.handleVariantTo(InputHandler.Variant.HANDAKU)
                    4 -> h.handleVariantTo(InputHandler.Variant.SMALL)
                    else -> h.handleVariantCycle()
                }
            }
            lastAlpha = ""
            return
        }
        if (displayCol == 0) {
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
        if (displayCol == colCount() - 1) {
            when (r) {
                2 -> h.handleSpaceKey()
                3 -> h.handleEnterKey()
            }
            if (r != 0) lastAlpha = ""
            return
        }
        val key = keyFor(r, displayCol) ?: return
        when {
            leftNum && displayCol in 1..4 -> {
                // 左ブロック (数字・フリック記号・括弧列) は未確定化が既定 (直接確定への切替は InputHandler 側の1箇所)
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

        /**
         * 左数字時の左ブロック右端の括弧列 (Mozkey形)。タップで組、左右フリックで片側だけ。
         * 組の確定時は既存の括弧自動組入でカーソルが間に入る。最下段は・ (左右に…／／)。
         */
        private val BRACKET_COLUMN = listOf(
            Tables.FlickKey("（）", "（", null, "）", null, null),
            Tables.FlickKey("「」", "「", null, "」", null, null),
            Tables.FlickKey("【】", "【", null, "】", null, null),
            Tables.FlickKey("・", "…", null, "／", null, null),
        )
    }
}

/**
 * キーの字の縮め方。字の大きさは幅 360dp の画面の標準の高さで合わせてある。フローティング (幅 72%・高さ 85%) や
 * 幅の狭い画面・低くした設定でキーが小さくなると、字の大きさが同じままなので上下左右のヒントが真ん中の字に埋もれた
 * (ユーザー 2026-11-26)。キーが基準より小さいときだけ、小さい方の比で字とヒントの位置を縮める (大きくはしない)
 */
internal fun fitScale(keyW: Float, keyH: Float, refW: Float, refH: Float): Float =
    minOf(1f, keyW / refW, keyH / refH).coerceAtLeast(0.55f)

/**
 * ガイドのセル描画: 選択はアクセント塗りつぶし、他は通常キー色＋枠線。印は丸。
 * Gboard 式 (円形十字・大きな円) は特殊キー色の円に通常文字色で描く。
 */
private fun drawGuideCells(
    canvas: Canvas,
    placed: List<FlickGuide.Placed>,
    cellH: Float,
    theme: Map<String, Int>,
    dp: Float,
    big: Paint,
    small: Paint,
    keyPaint: Paint,
    outline: Paint,
    rect: RectF,
) {
    outline.strokeWidth = 1 * dp
    for (cell in placed) {
        rect.set(cell.cx - cell.w / 2, cell.cy - cell.h / 2, cell.cx + cell.w / 2, cell.cy + cell.h / 2)
        when (cell.kind) {
            FlickGuide.Kind.DISC, FlickGuide.Kind.BIG_CIRCLE -> {
                keyPaint.color = theme.getValue("specialBg")
                canvas.drawCircle(cell.cx, cell.cy, cell.w / 2, keyPaint)
                outline.color = theme.getValue("textSecondary")
                canvas.drawCircle(cell.cx, cell.cy, cell.w / 2, outline)
            }
            FlickGuide.Kind.LABEL -> Unit   // 円の中の字だけ (背景なし)
            FlickGuide.Kind.MARK -> {
                keyPaint.color = theme.getValue(if (cell.selected) "accent" else "keyBg")
                canvas.drawCircle(cell.cx, cell.cy, cell.w / 2, keyPaint)
                outline.color = theme.getValue(if (cell.selected) "onAccent" else "textSecondary")
                canvas.drawCircle(cell.cx, cell.cy, cell.w / 2, outline)
            }
            else -> {
                keyPaint.color = theme.getValue(if (cell.selected) "accent" else "keyBg")
                canvas.drawRoundRect(rect, 8 * dp, 8 * dp, keyPaint)
                if (!cell.selected) {
                    outline.color = theme.getValue("textSecondary")
                    canvas.drawRoundRect(rect, 8 * dp, 8 * dp, outline)
                }
            }
        }
        if (cell.label.isEmpty()) continue
        // 字の大きさは Mozkey と同じくキー高さの 0.42 倍を上限に、セル高さの 0.62 倍まで。
        // 印は直径の 0.625 倍。Gboard 式は中央・大きな円の字を大きく、円の中の
        // 上下左右の字を小さくする。長い字 (にゅ等) はセル幅に収まるまで縮める
        val p = if (cell.label.length > 1 && cell.kind != FlickGuide.Kind.BUBBLE &&
            cell.kind != FlickGuide.Kind.BIG_CIRCLE) small else big
        var size = when (cell.kind) {
            FlickGuide.Kind.MARK -> cell.w * 0.625f
            FlickGuide.Kind.LABEL -> if (cell.selected) cellH * 0.5f else cellH * 0.34f
            FlickGuide.Kind.BIG_CIRCLE -> minOf(cellH * 0.62f, cell.w * 0.5f)
            else -> minOf(cellH * 0.42f, cell.h * 0.62f)
        }
        p.textSize = size
        val maxWidth = cell.w - 6 * dp
        val measured = p.measureText(cell.label)
        if (measured > maxWidth && measured > 0f) {
            size *= maxWidth / measured
            p.textSize = size
        }
        p.color = theme.getValue(
            when {
                cell.kind == FlickGuide.Kind.LABEL || cell.kind == FlickGuide.Kind.BIG_CIRCLE ->
                    "textPrimary"
                cell.selected -> "onAccent"
                else -> "textPrimary"
            },
        )
        canvas.drawText(cell.label, cell.cx, cell.cy - (p.descent() + p.ascent()) / 2, p)
    }
}

/** フリックガイドのポップアップの中身。配置済みセルをそのまま描く (触れない表示専用) */
private class GuideOverlayView(context: Context) : View(context) {
    private var theme: Map<String, Int> = emptyMap()
    private var dp = resources.displayMetrics.density
    private var cellH = 0f
    private var placed: List<FlickGuide.Placed> = emptyList()
    private val big = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = JpFont.get(context) }
    private val small = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = JpFont.get(context) }
    private val keyPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val rect = RectF()

    fun setData(theme: Map<String, Int>, dp: Float, cellH: Float, placed: List<FlickGuide.Placed>) {
        this.theme = theme
        this.dp = dp
        this.cellH = cellH
        this.placed = placed
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        if (theme.isEmpty() || placed.isEmpty()) return
        drawGuideCells(canvas, placed, cellH, theme, dp, big, small, keyPaint, outline, rect)
    }
}
