package com.shunti.japaneseime

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.text.TextPaint
import android.text.TextUtils
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration

/**
 * 定型文の貼り付け一覧 (A案: キーボード面を置き換える専用パネル)。
 * 設定済みだけを名前で出す (未設定は出さない)。名前を押すと本文を貼り付けて元の配列へ戻る。
 * 分割時は中央ギャップを空けて左5件・右5件、通常は2列×5行で10件全部見える。
 * 片手幅など狭いときは1列で上下に動かせる。描画も当たり判定も自前 (MenuView と同じ形)。
 */
@SuppressLint("ViewConstructor")
class TemplatePanelView(context: Context, private val host: Host, private val haptic: () -> Unit) : View(context) {

    interface Host {
        /** 貼り付け一覧に出す分 (設定済みだけ、枠の順) */
        val templateEntries: List<TemplatePhrases.Entry>
        fun pasteTemplate(entry: TemplatePhrases.Entry)
        fun closeTemplates()
        fun openTemplateEdit()
    }

    var theme: Map<String, Int> = emptyMap()
        set(v) { field = v; invalidate() }
    var totalH = 0f

    /** 分割表示 (左5件・右5件、中央ギャップには何も置かない)。KkcIme が決める */
    var split = false
        set(v) { if (field != v) { field = v; invalidate() } }
    var gapPercent = SplitGeometry.GAP_DEFAULT_PERCENT
        set(v) { if (field != v) { field = v; invalidate() } }

    private val dp = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = JpFont.get(context) }
    private var hits: List<Pair<RectF, () -> Unit>> = emptyList()
    private var pressed: RectF? = null

    // 1列のときだけ上下に動かす
    private var scrollY0 = 0f
    private var maxScroll = 0f
    private var listTop = 0f
    private var downY = 0f
    private var lastY = 0f
    private var dragging = false
    private val slop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), totalH.toInt())
    }

    override fun onDraw(canvas: Canvas) {
        paint.color = theme.getValue("panelBg")
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        val out = ArrayList<Pair<RectF, () -> Unit>>()
        val entries = host.templateEntries
        val headerH = 40 * dp
        // 見出し (分割時は左ブロック) と閉じる (右端)
        val headRight = if (split) 6 * dp + (width - 12 * dp) * SplitGeometry.menuBlockWidth(true, gapPercent)
        else width - 96 * dp
        label(canvas, "定型文", RectF(12 * dp, 4 * dp, headRight, headerH), 15f, "textPrimary", center = false)
        val close = RectF(width - 90 * dp, 6 * dp, width - 6 * dp, headerH - 2 * dp)
        paint.color = theme.getValue(if (close == pressed) "funcBg" else "specialBg")
        canvas.drawRoundRect(close, 8 * dp, 8 * dp, paint)
        label(canvas, "閉じる", close, 13f, "textPrimary", center = true)
        out.add(close to { host.closeTemplates() })

        listTop = headerH + 2 * dp
        if (entries.isEmpty()) {
            maxScroll = 0f
            scrollY0 = 0f
            label(
                canvas, "定型文がありません",
                RectF(12 * dp, listTop, width - 12 * dp, listTop + 32 * dp), 14f, "textSecondary", center = false,
            )
            // 分割時は左ブロックの中に収める (中央ギャップを跨がない)
            val editRight = if (split) 6 * dp + (width - 12 * dp) * SplitGeometry.menuBlockWidth(true, gapPercent) - 6 * dp
            else width - 12 * dp
            val edit = RectF(12 * dp, listTop + 40 * dp, minOf(editRight, 12 * dp + 220 * dp), listTop + 88 * dp)
            paint.color = theme.getValue(if (edit == pressed) "funcBg" else "accentSoft")
            canvas.drawRoundRect(edit, 8 * dp, 8 * dp, paint)
            label(canvas, "定型文編集を開く", edit, 14f, "accentStrong", center = true)
            out.add(edit to { host.openTemplateEdit() })
            hits = out
            return
        }

        val usableW = width - 12 * dp
        val areaH = height - listTop - 4 * dp
        when {
            split -> {
                // 左ブロックに先頭5件、右ブロックに残り (枠の順のまま上から)
                maxScroll = 0f
                scrollY0 = 0f
                val rowH = areaH / 5f
                val blockW = usableW * SplitGeometry.menuBlockWidth(true, gapPercent)
                for ((i, e) in entries.withIndex()) {
                    val col = if (i < 5) 0 else 1
                    val row = if (i < 5) i else i - 5
                    val l = 6 * dp + usableW * SplitGeometry.menuClipColumnLeft(col, true, gapPercent)
                    val r = RectF(l + 3 * dp, listTop + row * rowH + 3 * dp, l + blockW - 3 * dp, listTop + (row + 1) * rowH - 3 * dp)
                    cell(canvas, e, r, out)
                }
            }
            width >= 300 * dp -> {
                // 2列×5行で10件全部見える (左→右の順)
                maxScroll = 0f
                scrollY0 = 0f
                val rowH = areaH / 5f
                val colW = usableW / 2f
                for ((i, e) in entries.withIndex()) {
                    val l = 6 * dp + (i % 2) * colW
                    val r = RectF(l + 3 * dp, listTop + (i / 2) * rowH + 3 * dp, l + colW - 3 * dp, listTop + (i / 2 + 1) * rowH - 3 * dp)
                    cell(canvas, e, r, out)
                }
            }
            else -> {
                // 狭い (片手幅30%など): 1列で上下に動かせる
                val rowH = 52 * dp
                maxScroll = maxOf(0f, entries.size * rowH + 4 * dp - areaH)
                scrollY0 = scrollY0.coerceIn(0f, maxScroll)
                canvas.save()
                canvas.clipRect(0f, listTop, width.toFloat(), height.toFloat())
                for ((i, e) in entries.withIndex()) {
                    val ry = listTop - scrollY0 + i * rowH
                    if (ry + rowH < listTop) continue
                    if (ry > height) break
                    val r = RectF(9 * dp, ry + 3 * dp, width - 9 * dp, ry + rowH - 3 * dp)
                    cell(canvas, e, r, out)
                    // 欄の外に出た行は押せない (cell が足した当たりを外す)
                    if (r.top < listTop || r.bottom > height) out.removeAt(out.size - 1)
                }
                canvas.restore()
            }
        }
        hits = out
    }

    private fun cell(canvas: Canvas, e: TemplatePhrases.Entry, r: RectF, out: ArrayList<Pair<RectF, () -> Unit>>) {
        paint.color = theme.getValue(if (r == pressed) "funcBg" else "keyBg")
        canvas.drawRoundRect(r, 8 * dp, 8 * dp, paint)
        label(canvas, e.name, RectF(r.left + 10 * dp, r.top, r.right - 6 * dp, r.bottom), 15f, "textPrimary", center = false)
        out.add(r to { host.pasteTemplate(e) })
    }

    private fun label(canvas: Canvas, s: String, r: RectF, sp: Float, color: String, center: Boolean) {
        text.textSize = sp * dp
        text.color = theme.getValue(color)
        text.textAlign = if (center) Paint.Align.CENTER else Paint.Align.LEFT
        if (center) while (text.measureText(s) > r.width() - 8 * dp && text.textSize > 9 * dp) text.textSize -= dp
        val t = TextUtils.ellipsize(s, text, r.width() - 8 * dp, TextUtils.TruncateAt.END).toString()
        canvas.drawText(t, if (center) r.centerX() else r.left, r.centerY() - (text.descent() + text.ascent()) / 2, text)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downY = e.y; lastY = e.y
                dragging = false
                pressed = hits.firstOrNull { it.first.contains(e.x, e.y) }?.first
                if (pressed != null) haptic()
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> {
                if (!dragging && downY >= listTop && kotlin.math.abs(e.y - downY) > slop && maxScroll > 0) {
                    dragging = true
                    pressed = null
                }
                if (dragging) {
                    scrollY0 = (scrollY0 - (e.y - lastY)).coerceIn(0f, maxScroll)
                    invalidate()
                }
                lastY = e.y
            }
            MotionEvent.ACTION_UP -> {
                if (!dragging) {
                    val hit = hits.firstOrNull { it.first.contains(e.x, e.y) }
                    if (hit != null && hit.first == pressed) hit.second()
                }
                pressed = null
                dragging = false
                invalidate()
            }
            MotionEvent.ACTION_CANCEL -> {
                pressed = null
                dragging = false
                invalidate()
            }
        }
        return true
    }

    /** 開き直したら一覧の頭から */
    fun reset() {
        scrollY0 = 0f
        pressed = null
    }
}
