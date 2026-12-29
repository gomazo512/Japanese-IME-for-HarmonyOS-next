package com.shunti.japaneseime

import android.graphics.Canvas
import android.graphics.Paint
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
 * ⌫ が最上段で上2セルが窓の外へ出て見切れる配列では、上方向の2セルだけ
 * 表示を下側へ開く (指の動きは上のまま。選択中のセルはアクセント色で追える)。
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
    fun zone(dx: Float, dy: Float, keyW: Float, keyH: Float): Zone {
        if (keyW <= 0f || keyH <= 0f) return Zone.CENTER
        val left = -dx / keyW
        val up = -dy / keyH
        if (left < 0.5f && up < 0.5f) {
            // 中央セル。右・下へ大きく外れたら対象外 (離しても削除しない)
            return if (dx / keyW > 0.5f || dy / keyH > 0.5f) Zone.NONE else Zone.CENTER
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
     * 指の向きどおり上へ出す。判定 [zone] は変えないので指は上へ滑らせる。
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
    private var moved = false   // 長押し前に大きくずれた (離しても削除しない)
    private val timers = Handler(Looper.getMainLooper())
    private var longPress: Runnable? = null
    private var forwardRepeat: Runnable? = null

    /** ⌫ を押した。center/key は ⌫ キーの中心と寸法 (この View の座標) */
    fun down(x: Float, y: Float, cx: Float, cy: Float, w: Float, hgt: Float) {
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
        val r = Runnable {
            if (!isDown) return@Runnable
            armed = true
            haptic()
            invalidate()
        }
        longPress = r
        timers.postDelayed(r, h.settings.longPressMs.toLong())
    }

    fun move(x: Float, y: Float) {
        if (!isDown) return
        if (!armed) {
            // 長押し前に隣へ滑ったら長押しではない (誤爆防止。離しても削除しない)
            if (abs(x - downX) > keyW * 0.5f || abs(y - downY) > keyH * 0.5f) {
                moved = true
                longPress?.let { timers.removeCallbacks(it) }
                longPress = null
            }
            return
        }
        val next = BackspaceSlide.zone(x - centerX, y - centerY, keyW, keyH)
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

    /** 指を離した。長押し成立前なら通常の ⌫ 1回、成立後はスライドキーを閉じるだけ */
    fun up() {
        if (!isDown) return
        val wasArmed = armed
        val wasMoved = moved
        reset()
        if (!wasArmed && !wasMoved) h.handleBackspace()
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
     * スライドキーの描画 (画像の形: ⌫ を中心に左2セル・上2セルの L 字)。
     * 選択中のセルはアクセント色。はみ出しは親側でクリッピングを切ってあるが、
     * IME 窓の外は描けないため、最上段では上2セルだけ下側へ開く
     * ([BackspaceSlide.upCellsBelow])。近いセルが下1段目、遠いセルが下2段目。
     */
    fun draw(canvas: Canvas, theme: Map<String, Int>, dp: Float, textPaint: Paint, viewHeight: Float) {
        if (!isDown || !armed) return
        val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1 * dp
            color = theme.getValue("textSecondary")
        }
        val rect = RectF()
        val upRow = if (BackspaceSlide.upCellsBelow(centerY, keyH, viewHeight)) 1 else -1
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
            val label = when (z) {
                BackspaceSlide.Zone.CENTER -> "⌫"
                BackspaceSlide.Zone.LEFT_WORD -> "◀◀⌫"
                BackspaceSlide.Zone.LEFT_ALL -> "│◀⌫"
                BackspaceSlide.Zone.UP_FORWARD -> "⌫▶"
                BackspaceSlide.Zone.UP_ALL -> "⌫▶│"
                BackspaceSlide.Zone.NONE -> ""
            }
            textPaint.textAlign = Paint.Align.CENTER
            textPaint.textSize = minOf(keyH * 0.42f, keyW * 0.34f)
            textPaint.color = theme.getValue(if (selected) "onAccent" else "textPrimary")
            canvas.drawText(label, cx, cy - (textPaint.descent() + textPaint.ascent()) / 2, textPaint)
        }
    }
}
