package com.shunti.japaneseime

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Drawable

/**
 * 候補帯チップの見本 (サムネイル)。⚙ メニューのクリップボード行と同じく、
 * 正方形に切り抜いて角を丸める (MenuView.drawCover と同じ見え方)。
 */
class ClipThumbDrawable(
    private val bmp: Bitmap,
    private val sizePx: Int,
    private val radiusPx: Float,
) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    override fun getIntrinsicWidth(): Int = sizePx
    override fun getIntrinsicHeight(): Int = sizePx

    override fun draw(canvas: Canvas) {
        val box = RectF(bounds)
        if (box.width() <= 0f || box.height() <= 0f) return
        // 隙間なく埋まるよう中央を切り抜く (cover)
        val r = maxOf(box.width() / bmp.width, box.height() / bmp.height)
        val sw = (box.width() / r).toInt().coerceIn(1, bmp.width)
        val sh = (box.height() / r).toInt().coerceIn(1, bmp.height)
        val src = Rect((bmp.width - sw) / 2, (bmp.height - sh) / 2, (bmp.width + sw) / 2, (bmp.height + sh) / 2)
        canvas.save()
        canvas.clipPath(Path().apply { addRoundRect(box, radiusPx, radiusPx, Path.Direction.CW) })
        canvas.drawBitmap(bmp, src, box, paint)
        canvas.restore()
    }

    override fun setAlpha(alpha: Int) { paint.alpha = alpha }
    override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter }
    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
