package com.shunti.japaneseime

/**
 * フリックガイド (十字ガイド) の幾何。押しているキーの中央と上下左右にキー大のセルを出し、
 * 現在の選択をハイライトする。ターン中は現在のノードを中央に、曲げる先を角／辺の小さいセルに出す。
 * 画面端・分割・片手でも切れないよう、全体の外接矩形がビューの中に入るまで平行移動する。
 */
object FlickGuide {

    /** ガイドのセル1つ。[dx]/[dy] は中央セル中心からの倍率 (十字は ±1、角バッジは ±0.72 など) */
    class Cell(
        val label: String,
        val dx: Float,
        val dy: Float,
        val selected: Boolean,
        val small: Boolean = false,
    )

    /** 配置済みのセル (中心座標と大きさ) */
    class Placed(val label: String, val cx: Float, val cy: Float, val w: Float, val h: Float, val selected: Boolean, val small: Boolean)

    /**
     * [cells] を中央 ([centerX], [centerY])・セル寸法 [cellW]×[cellH] で配置し、
     * 外接矩形が [margin] を残して [viewW]×[viewH] の中に入るよう全体をずらす。
     * [offsetY] は指で隠れないよう全体を上下へずらす量 (負で上へ)。ずらした後も画面端クランプは効く。
     * 小さいセル (ターンの角バッジ) は一辺がセル寸法の小さい方の 0.62 倍の正方形。
     */
    fun place(
        cells: List<Cell>,
        centerX: Float,
        centerY: Float,
        cellW: Float,
        cellH: Float,
        viewW: Float,
        viewH: Float,
        margin: Float,
        offsetY: Float = 0f,
    ): List<Placed> {
        if (cells.isEmpty()) return emptyList()
        val badge = minOf(cellW, cellH) * 0.62f
        val raw = cells.map { c ->
            val w = if (c.small) badge else cellW
            val h = if (c.small) badge else cellH
            Placed(c.label, centerX + c.dx * cellW, centerY + offsetY + c.dy * cellH, w, h, c.selected, c.small)
        }
        val minX = raw.minOf { it.cx - it.w / 2 }
        val maxX = raw.maxOf { it.cx + it.w / 2 }
        val minY = raw.minOf { it.cy - it.h / 2 }
        val maxY = raw.maxOf { it.cy + it.h / 2 }
        var shiftX = 0f
        var shiftY = 0f
        if (minX < margin) shiftX = margin - minX
        if (maxX + shiftX > viewW - margin) shiftX = viewW - margin - maxX
        if (minY < margin) shiftY = margin - minY
        if (maxY + shiftY > viewH - margin) shiftY = viewH - margin - maxY
        // ずらしても入り切らない (セル3つ分より狭い) ときは左上寄せで切れを最小にする
        if (minX + shiftX < margin) shiftX = margin - minX
        if (minY + shiftY < margin) shiftY = margin - minY
        return raw.map { Placed(it.label, it.cx + shiftX, it.cy + shiftY, it.w, it.h, it.selected, it.small) }
    }

    /** 十字ガイドのセル。向きは 0 中央・1 左・2 上・3 右・4 下。無い向き (null) はセルを出さない */
    fun cross(labels: Map<Int, String?>, selectedDir: Int): List<Cell> {
        val effective = if (labels[selectedDir] == null) 0 else selectedDir
        return labels.entries.mapNotNull { (dir, label) ->
            if (label == null) return@mapNotNull null
            val (dx, dy) = when (dir) {
                1 -> -1f to 0f
                2 -> 0f to -1f
                3 -> 1f to 0f
                4 -> 0f to 1f
                else -> 0f to 0f
            }
            Cell(label, dx, dy, selected = dir == effective)
        }
    }
}
