package com.shunti.japaneseime

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import kotlin.math.abs

/**
 * バックスペースの長押しスライド (和之さん指示 2026-12-29)。
 *
 * 短く押して離すと通常の ⌫ (1文字削除)。長押し判定時間まで押し続けると、
 * 押している間は ⌫ の繰り返し削除をせず、左と上にスライドキーを出す。
 * 指を離すとスライドキーは消えて元のキーボードに戻る。
 *
 *  - 左隣: カーソル前の文／単語単位を1回削除 (中央へ戻して再度左へで次を削除)
 *  - もう一段左: カーソル左側を全削除
 *  - 上: 押している間、カーソル右側を1文字ずつ削除
 *  - もう一段上: カーソル右側を全削除
 *
 * ⌫ が最上段で上2セルが窓の外へ出て見切れる配列では、右削除の2セルだけ
 * 表示を下側へ開き、指の動きも表示に合わせて下へ滑らせる
 * (表示だけ反転して判定を上のままにすると、下のセルへ滑らせても
 * 選択されず動作しない。和之さん実機報告 2026-12-29)。
 *
 * 削除の実体と取消記録は InputHandler 側。ここは判定・繰り返し・描画だけ。
 */
object BackspaceSlide {
    enum class Zone { CENTER, LEFT_WORD, LEFT_ALL, UP_FORWARD, UP_ALL, NONE }

    /**
     * ⌫ キー中心からのずれ (dx, dy) とキー寸法からスライド先を決める。
     * 隣のセルの中心へ半分以上進んだらそのセル、1.5キー分以上で遠いセル。
     * 斜めのときはキー寸法で割った進み具合の大きい方を取る。右・下は対象外。
     */
    fun zone(dx: Float, dy: Float, keyW: Float, keyH: Float, upCellsBelow: Boolean = false): Zone {
        if (keyW <= 0f || keyH <= 0f) return Zone.CENTER
        // 右削除セルを下側へ開いているときは、指も下へ滑らせる (判定の上下を反転)
        val dyEff = if (upCellsBelow) -dy else dy
        val left = -dx / keyW
        val up = -dyEff / keyH
        if (left < 0.5f && up < 0.5f) {
            // 中央セル。右・反対側へ大きく外れたら対象外 (離しても削除しない)
            return if (dx / keyW > 0.5f || dyEff / keyH > 0.5f) Zone.NONE else Zone.CENTER
        }
        return if (left >= up) {
            if (left >= 1.5f) Zone.LEFT_ALL else Zone.LEFT_WORD
        } else {
            if (up >= 1.5f) Zone.UP_ALL else Zone.UP_FORWARD
        }
    }

    /**
     * 上方向の2セルを表示だけ下側へ開くか。
     * 上2セルがこの View の中へ収まらず、下2セルなら収まる場合だけ反転する
     * (フリック・GODAN の最上段 ⌫)。上に収まる配列 (QWERTY・記号パレット) は
     * 指の向きどおり上へ出す。下へ開くときは判定 [zone] の上下も反転し、
     * 指は表示された下のセルへ滑らせる。
     */
    fun upCellsBelow(centerY: Float, keyH: Float, viewHeight: Float): Boolean {
        if (keyH <= 0f || viewHeight <= 0f) return false
        val fitsAbove = centerY - 2.5f * keyH >= 0f
        val fitsBelow = centerY + 2.5f * keyH <= viewHeight
        return !fitsAbove && fitsBelow
    }

    private val SENTENCE_END = setOf('。', '！', '？', '!', '?')
    private val CLAUSE_END = setOf('、', '，', ',', '；', ';', '：', ':')

    /**
     * カーソル前の文／単語単位の長さ (UTF-16 コード単位)。
     *
     * 決め方 (和之さんへの確認事項として報告する前提の既定):
     *  - 末尾の空白・改行だけの並びは、その並びを消す
     *  - 文末記号 (。！？) で終わる場合は、その文全体 (前の文末記号・改行の次から)
     *  - 日本語を含む場合は、直前の句読点・改行の次からカーソルまで (文／節単位)。
     *    ただし長すぎる場合は直近の単語らしい並びに絞る
     *  - 英数字は単語 (英数字と _ の並び)、それ以外は同じ種類の字の並び
     */
    fun deleteBeforeUnitLength(text: String): Int {
        if (text.isEmpty()) return 0
        // 末尾の空白・改行の並び
        var end = text.length
        while (end > 0 && (text[end - 1] == ' ' || text[end - 1] == '\t' || text[end - 1] == '　')) end--
        if (end == 0) return text.length
        if (text[end - 1] == '\n') {
            var start = end
            while (start > 0 && text[start - 1] == '\n') start--
            return text.length - start
        }
        val body = text.substring(0, end)
        val trailing = text.length - end
        // 文末記号で終わる: その文全体
        if (body.last() in SENTENCE_END) {
            val prev = body.dropLast(1).lastIndexOfAny(charArrayOf('。', '！', '？', '!', '?', '\n'))
            return trailing + (body.length - (prev + 1))
        }
        // 日本語を含む: 直前の句読点・改行の次から (文／節単位)
        if (body.any { it.code in 0x3040..0x30FF || it.code in 0x4E00..0x9FFF }) {
            val prev = body.lastIndexOfAny(charArrayOf('。', '！', '？', '!', '?', '、', '，', ',', '；', ';', '：', ':', '\n', ' ', '　'))
            val segLen = body.length - (prev + 1)
            if (segLen in 1..60) return trailing + segLen
            // 長い文は直近の並びに絞る (下の種類別へ)
        }
        // 単語／同じ種類の並び
        val kind = kindOf(body.last())
        var start = body.length
        while (start > 0 && kindOf(body[start - 1]) == kind) start--
        // 英数字の単語の前に空白があれば一緒に消す (hello world -> " world")
        if (kind == Kind.ALNUM) {
            var s = start
            while (s > 0 && (body[s - 1] == ' ' || body[s - 1] == '\t' || body[s - 1] == '　')) s--
            if (s > 0) start = s
        }
        return trailing + (body.length - start)
    }

    private enum class Kind { ALNUM, HIRAGANA, KATAKANA, KANJI, OTHER }

    private fun kindOf(c: Char): Kind = when {
        c.isLetterOrDigit() && c.code < 0x3000 || c == '_' -> Kind.ALNUM
        c.code in 0x3040..0x309F -> Kind.HIRAGANA
        c.code in 0x30A0..0x30FF || c.code in 0x31F0..0x31FF -> Kind.KATAKANA
        c.code in 0x4E00..0x9FFF -> Kind.KANJI
        else -> Kind.OTHER
    }
}

/**
 * ⌫ 長押しスライドの操作状態。各キーボード表示 (フリック・QWERTY・GODAN・
 * 記号パレット) が1つずつ持ち、⌫ を押した指の動きを渡す。
 */
class BackspaceSlideController(
    private val h: InputHandler,
    private val haptic: () -> Unit,
    // 拡張オフ時の従来動作で押し続けたら繰り返すか (記号パレットは従来どおり繰り返さない)
    private val repeatWhenOff: Boolean = true,
    private val invalidate: () -> Unit,
) {
    var isDown = false
        private set
    var armed = false   // 長押し成立 (スライドキー表示中)
        private set
    var zone = BackspaceSlide.Zone.CENTER
        private set

    private var downX = 0f
    private var downY = 0f
    private var centerX = 0f
    private var centerY = 0f
    private var keyW = 0f
    private var keyH = 0f
    private var upBelow = false   // 右削除セルを下側へ開くか (down 時点で確定)
    private var lastX = 0f
    private var lastY = 0f
    private var moved = false   // 長押し前に大きくずれた (離しても削除しない)
    private var slideEnabled = false   // 押した時点の設定 (拡張オンか)。押している間は切り替えない
    private val timers = Handler(Looper.getMainLooper())
    private var longPress: Runnable? = null
    private var forwardRepeat: Runnable? = null
    private var offRepeat: Runnable? = null

    /** ⌫ を押した。center/key は ⌫ キーの中心と寸法、viewHeight はこの View の高さ (この View の座標) */
    fun down(x: Float, y: Float, cx: Float, cy: Float, w: Float, hgt: Float, viewHeight: Float = 0f) {
        cancelTimers()
        isDown = true
        armed = false
        moved = false
        zone = BackspaceSlide.Zone.CENTER
        downX = x
        downY = y
        centerX = cx
        centerY = cy
        keyW = w
        keyH = hgt
        upBelow = BackspaceSlide.upCellsBelow(cy, hgt, viewHeight)
        lastX = x
        lastY = y
        slideEnabled = h.settings.backspaceSlide
        if (!slideEnabled) {
            // 拡張オフ: 従来どおり押した瞬間に1文字消し、押し続けたら繰り返す
            h.handleBackspace()
            if (repeatWhenOff) {
                val rep = object : Runnable {
                    override fun run() {
                        if (!isDown) return
                        h.handleBackspace()
                        timers.postDelayed(this, 100)
                    }
                }
                offRepeat = rep
                timers.postDelayed(rep, 500)
            }
            return
        }
        val r = Runnable {
            if (!isDown) return@Runnable
            armed = true
            haptic()
            // 長押し成立前に既にセルへ滑らせていたら、その位置で選択する
            applyZone(lastX, lastY)
            invalidate()
        }
        longPress = r
        timers.postDelayed(r, h.settings.longPressMs.toLong())
    }

    fun move(x: Float, y: Float) {
        if (!isDown) return
        lastX = x
        lastY = y
        if (!slideEnabled) return
        if (!armed) {
            if (abs(x - downX) > keyW * 0.5f || abs(y - downY) > keyH * 0.5f) {
                moved = true   // 離しても通常の⌫にはしない
                // スライド先のセルへ向かう動きでは長押しを取り消さない
                // (成立した時点でその位置を選択する)。対象外へ外れたら取り消す
                if (BackspaceSlide.zone(x - centerX, y - centerY, keyW, keyH, upBelow) == BackspaceSlide.Zone.NONE) {
                    longPress?.let { timers.removeCallbacks(it) }
                    longPress = null
                }
            }
            return
        }
        applyZone(x, y)
    }

    private fun applyZone(x: Float, y: Float) {
        val next = BackspaceSlide.zone(x - centerX, y - centerY, keyW, keyH, upBelow)
        if (next == zone) return
        zone = next
        stopForwardRepeat()
        when (next) {
            BackspaceSlide.Zone.LEFT_WORD -> if (h.deleteBeforeWord()) haptic()
            BackspaceSlide.Zone.LEFT_ALL -> if (h.deleteBeforeAll()) haptic()
            BackspaceSlide.Zone.UP_ALL -> if (h.deleteAfterAll()) haptic()
            BackspaceSlide.Zone.UP_FORWARD -> {
                if (h.deleteAfterChar()) haptic()
                startForwardRepeat()
            }
            else -> Unit
        }
        invalidate()
    }

    /** 指を離した。拡張オンで長押し成立前なら通常の ⌫ 1回、成立後はスライドキーを閉じるだけ。
     *  拡張オフでは押した瞬間に消えているので、離しても何もしない */
    fun up() {
        if (!isDown) return
        val wasArmed = armed
        val wasMoved = moved
        val wasEnabled = slideEnabled
        reset()
        if (wasEnabled && !wasArmed && !wasMoved) h.handleBackspace()
        invalidate()
    }

    fun cancel() {
        if (!isDown) return
        reset()
        invalidate()
    }

    private fun reset() {
        cancelTimers()
        isDown = false
        armed = false
        moved = false
        zone = BackspaceSlide.Zone.CENTER
    }

    private fun cancelTimers() {
        longPress?.let { timers.removeCallbacks(it) }
        longPress = null
        offRepeat?.let { timers.removeCallbacks(it) }
        offRepeat = null
        stopForwardRepeat()
    }

    private fun stopForwardRepeat() {
        forwardRepeat?.let { timers.removeCallbacks(it) }
        forwardRepeat = null
    }

    /** 上スライド中: 押している間、右側を1文字ずつ消し続ける */
    private fun startForwardRepeat() {
        val started = System.currentTimeMillis()
        val r = object : Runnable {
            override fun run() {
                if (!isDown || !armed || zone != BackspaceSlide.Zone.UP_FORWARD) return
                h.deleteAfterChar()
                val elapsed = System.currentTimeMillis() - started
                timers.postDelayed(this, if (elapsed > 900) 50 else 90)
            }
        }
        forwardRepeat = r
        timers.postDelayed(r, 350)
    }

    /**
     * スライドキーの描画 (画像の形: ⌫ を中心に左2セル・右削除2セルの L 字)。
     * 選択中のセルはアクセント色。はみ出しは親側でクリッピングを切ってあるが、
     * IME 窓の外は描けないため、最上段では右削除2セルだけ下側へ開く
     * ([BackspaceSlide.upCellsBelow])。近いセルが下1段目、遠いセルが下2段目で、
     * 指の判定も下向きに反転している。アイコンは文字でなく図形で描く
     * (右削除は ⌫ を左右反転した形。和之さん指示 2026-12-29)。
     */
    fun draw(canvas: Canvas, theme: Map<String, Int>, dp: Float, viewHeight: Float) {
        if (!isDown || !armed) return
        val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1 * dp
            color = theme.getValue("textSecondary")
        }
        val rect = RectF()
        val upRow = if (upBelow || BackspaceSlide.upCellsBelow(centerY, keyH, viewHeight)) 1 else -1
        val cells = listOf(
            Triple(BackspaceSlide.Zone.CENTER, 0, 0),
            Triple(BackspaceSlide.Zone.LEFT_WORD, -1, 0),
            Triple(BackspaceSlide.Zone.LEFT_ALL, -2, 0),
            Triple(BackspaceSlide.Zone.UP_FORWARD, 0, upRow),
            Triple(BackspaceSlide.Zone.UP_ALL, 0, upRow * 2),
        )
        for ((z, col, row) in cells) {
            val cx = centerX + col * keyW
            val cy = centerY + row * keyH
            rect.set(cx - keyW / 2 + 2.5f * dp, cy - keyH / 2 + 3 * dp, cx + keyW / 2 - 2.5f * dp, cy + keyH / 2 - 3 * dp)
            val selected = z == zone
            fill.color = theme.getValue(if (selected) "accent" else "specialBg")
            canvas.drawRoundRect(rect, 8 * dp, 8 * dp, fill)
            if (!selected) canvas.drawRoundRect(rect, 8 * dp, 8 * dp, outline)
            val iconColor = theme.getValue(if (selected) "onAccent" else "textPrimary")
            val cellColor = theme.getValue(if (selected) "accent" else "specialBg")
            drawCellIcon(canvas, z, cx, cy, rect.width(), rect.height(), iconColor, cellColor, dp)
        }
    }

    /**
     * セルのアイコンを図形で描く。⌫ の形は左向きの五角形に ×、
     * カーソル右側の削除はそれを左右反転した右向きの形 (画像のとおり)。
     * 左の文／単語は二重山括弧＋⌫、左全削除は縦棒＋⌫、
     * 右全削除は反転⌫＋縦棒を添える。
     */
    private fun drawCellIcon(
        canvas: Canvas, z: BackspaceSlide.Zone, cx: Float, cy: Float,
        cellW: Float, cellH: Float, iconColor: Int, cellColor: Int, dp: Float,
    ) {
        if (z == BackspaceSlide.Zone.NONE) return
        val mirrored = z == BackspaceSlide.Zone.UP_FORWARD || z == BackspaceSlide.Zone.UP_ALL
        val extra = z != BackspaceSlide.Zone.CENTER && z != BackspaceSlide.Zone.UP_FORWARD
        var ih = minOf(cellH * 0.46f, cellW * 0.52f)
        var bw = ih * 1.35f          // ⌫ 図形の幅
        var ew = if (extra) ih * 0.62f else 0f   // 山括弧／縦棒の幅
        var gap = if (extra) ih * 0.20f else 0f
        val total = bw + ew + gap
        val budget = cellW * 0.84f
        if (total > budget && total > 0f) {
            val s = budget / total
            ih *= s; bw *= s; ew *= s; gap *= s
        }
        val left = cx - (bw + ew + gap) / 2f
        val shapeLeft = if (mirrored) left else left + ew + gap
        if (extra) {
            val ex = if (mirrored) left + bw + gap else left
            val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = maxOf(1.6f * dp, ih * 0.14f)
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
                color = iconColor
            }
            if (z == BackspaceSlide.Zone.LEFT_WORD) {
                // 二重山括弧 «
                for (i in 0..1) {
                    val x0 = ex + ew * (0.15f + 0.42f * i)
                    val path = Path().apply {
                        moveTo(x0 + ew * 0.34f, cy - ih * 0.34f)
                        lineTo(x0, cy)
                        lineTo(x0 + ew * 0.34f, cy + ih * 0.34f)
                    }
                    canvas.drawPath(path, stroke)
                }
            } else {
                // 縦棒 │ (行頭／行末まで)
                val bx = ex + ew / 2f
                canvas.drawLine(bx, cy - ih * 0.42f, bx, cy + ih * 0.42f, stroke)
            }
        }
        // ⌫ 図形 (mirrored のときは左右反転)
        val top = cy - ih / 2f
        val bottom = cy + ih / 2f
        val point = bw * 0.32f
        val path = Path()
        if (!mirrored) {
            path.moveTo(shapeLeft, cy)
            path.lineTo(shapeLeft + point, top)
            path.lineTo(shapeLeft + bw, top)
            path.lineTo(shapeLeft + bw, bottom)
            path.lineTo(shapeLeft + point, bottom)
        } else {
            path.moveTo(shapeLeft + bw, cy)
            path.lineTo(shapeLeft + bw - point, top)
            path.lineTo(shapeLeft, top)
            path.lineTo(shapeLeft, bottom)
            path.lineTo(shapeLeft + bw - point, bottom)
        }
        path.close()
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = iconColor }
        canvas.drawPath(path, fillPaint)
        // × は四角い部分の中央に、セルの色で抜く
        val xcx = shapeLeft + if (mirrored) bw * 0.42f else bw * 0.58f
        val xr = ih * 0.20f
        val xStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = maxOf(1.6f * dp, ih * 0.13f)
            strokeCap = Paint.Cap.ROUND
            color = cellColor
        }
        canvas.drawLine(xcx - xr, cy - xr, xcx + xr, cy + xr, xStroke)
        canvas.drawLine(xcx - xr, cy + xr, xcx + xr, cy - xr, xStroke)
    }
}
