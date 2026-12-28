package com.shunti.japaneseime

/**
 * フリックガイドの幾何 (Mozkey 仕様)。
 *
 * 押したキーを中心に、キーと同寸のセルを上下左右のキー位置へ出す十字ガイド。
 * セルの中心間隔はキー配置のピッチそのものなので、隣のキーと重なる位置・間隔になる。
 * ターン中も十字は残り、選択中の泡が現在の選択 (例: にゅ) を表示し、
 * 曲げる先は泡の外側の小さいセル (ゃ ゅ ょ) と角の丸い印 (゛ ゜ 小・う・数字) で出す。
 * 表示はポップアップで候補帯・キーボードの上へはみ出せる。配置のクランプは画面全体に対してだけ行う。
 */
object FlickGuide {

    /** 「キーの上に出す」時のずらし量 (段数)。中央セルが押したキーの2段上に来て、十字全体が指より上になる */
    const val ABOVE_OFFSET_ROWS = 2f

    /** 上部表示オンなら [rowPitch] の2段分上へ、オフならずらさない */
    fun aboveOffsetY(rowPitch: Float, enabled: Boolean): Float =
        if (enabled) -ABOVE_OFFSET_ROWS * rowPitch else 0f

    /**
     * ポップアップへ渡す原点。attached dialog 型でも showAtLocation の座標は
     * 画面座標そのもので、親ウィンドウの画面位置を引くとその分だけ上へずれて
     * 画面の上の方に出てしまう (2026-12-28 実機報告: 上部表示オン／オフとも
     * 変な位置)。配置原点 ([screenX], [screenY]) をそのまま渡す。
     */
    fun popupOrigin(screenX: Float, screenY: Float): Pair<Int, Int> =
        screenX.toInt() to screenY.toInt()

    /**
     * 配置済みガイドの署名。選択・字・位置・寸法のどれかが変われば変わる。
     * ポップアップは署名が変わったときだけ中身を作り直す (同じ寸法・位置の
     * update と invalidate だけでは選択の変化が描き直されず、最初に選んだ
     * 文字のまま追従しないことがあった。2026-12-27〜28 実機報告)。
     */
    fun signature(placed: List<Placed>): String =
        placed.joinToString(";") {
            "${it.label},${it.cx.toInt()},${it.cy.toInt()},${it.w.toInt()},${it.h.toInt()},${it.selected},${it.kind}"
        }

    enum class Kind {
        /** キー大の泡 (中央と上下左右) */
        BUBBLE,

        /** 泡の外側の小さいセル (ゃ ゅ ょ)。一辺はキー高さの 0.6 倍 */
        CELL,

        /** 角／辺の丸い印 (゛ ゜ 小・う・数字)。直径はキー高さの 0.35 倍 */
        MARK,
    }

    /** ガイドのセル1つ。[dx]/[dy] は中央セル中心からの距離 (px)、[w]/[h] は寸法 (px) */
    class Cell(
        val label: String,
        val dx: Float,
        val dy: Float,
        val w: Float,
        val h: Float,
        val selected: Boolean,
        val kind: Kind = Kind.BUBBLE,
    )

    /** 配置済みのセル (中心座標と大きさ) */
    class Placed(
        val label: String,
        val cx: Float,
        val cy: Float,
        val w: Float,
        val h: Float,
        val selected: Boolean,
        val kind: Kind,
    )

    /**
     * [cells] を中央 ([centerX], [centerY]) に配置し、外接矩形が [margin] を残して
     * [viewW]×[viewH] の中に入るよう全体をずらす。
     * [offsetY] は指で隠れないよう全体を上下へずらす量 (負で上へ)。ずらした後も画面端クランプは効く。
     */
    fun place(
        cells: List<Cell>,
        centerX: Float,
        centerY: Float,
        viewW: Float,
        viewH: Float,
        margin: Float,
        offsetY: Float = 0f,
    ): List<Placed> {
        if (cells.isEmpty()) return emptyList()
        val raw = cells.map { c ->
            Placed(c.label, centerX + c.dx, centerY + offsetY + c.dy, c.w, c.h, c.selected, c.kind)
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
        return raw.map { Placed(it.label, it.cx + shiftX, it.cy + shiftY, it.w, it.h, it.selected, it.kind) }
    }

    /**
     * 十字ガイドのセル。向きは 0 中央・1 左・2 上・3 右・4 下。無い向き (null) はセルを出さない。
     * セル寸法はキーと同じ [cellW]×[cellH]、中心間隔はキー配置の [pitchX]/[pitchY]。
     */
    fun cross(
        labels: Map<Int, String?>,
        selectedDir: Int,
        cellW: Float,
        cellH: Float,
        pitchX: Float,
        pitchY: Float,
    ): List<Cell> {
        val effective = if (labels[selectedDir] == null) 0 else selectedDir
        return labels.entries.mapNotNull { (dir, label) ->
            if (label == null) return@mapNotNull null
            val (dx, dy) = when (dir) {
                1 -> -pitchX to 0f
                2 -> 0f to -pitchY
                3 -> pitchX to 0f
                4 -> 0f to pitchY
                else -> 0f to 0f
            }
            Cell(label, dx, dy, cellW, cellH, selected = dir == effective)
        }
    }

    /**
     * ターン中のガイド (Mozkey の drawTurnGuide 相当)。
     * 根の十字はそのまま出し、通った第一方向の泡を選択表示にして現在の選択の字を入れる。
     * 曲げる先は、セル判定の枝では泡の外側の小さいセルと角の印、それ以外では角の印で出す。
     * [gap] はキー同士の間隔 (セルを泡の外へ置くときの隙間)。
     */
    fun turn(
        path: List<TurnNode>,
        cellW: Float,
        cellH: Float,
        pitchX: Float,
        pitchY: Float,
        gap: Float,
    ): List<Cell> {
        if (path.isEmpty()) return emptyList()
        val root = path[0]
        val first = path.getOrNull(1)
        val current = path.last()
        val bubbles = mutableListOf<Cell>()
        val cells = mutableListOf<Cell>()
        val marks = mutableListOf<Cell>()

        var anchor = root
        var anchorDx = 0f
        var anchorDy = 0f
        for ((dir, child) in root.children) {
            if (child.style != GuideStyle.BUBBLE) continue
            val onPath = child === first
            if (onPath) {
                anchor = child
                anchorDx = dir.dx * pitchX
                anchorDy = dir.dy * pitchY
            }
            bubbles.add(
                Cell(
                    if (onPath) current.label else child.label,
                    dir.dx * pitchX, dir.dy * pitchY, cellW, cellH, selected = onPath,
                ),
            )
        }
        // 中央: 第一方向の泡へ進んだら根の字のまま未選択。斜め等で根から直接曲げたら
        // 中央自体が現在の選択を表示して選択表示になる (Mozkey と同じ)
        val diagonal = anchor === root && first != null
        bubbles.add(
            0,
            Cell(
                if (diagonal) current.label else root.label,
                0f, 0f, cellW, cellH, selected = first == null || diagonal,
            ),
        )

        val anchorIndex = path.indexOf(anchor)
        if (!anchor.cellMode) {
            val next = path.getOrNull(anchorIndex + 1)
            for (child in anchor.children.values) {
                if (child.style != GuideStyle.CORNER_MARK) continue
                val corner = child.guideAt ?: continue
                marks.add(mark(child.mark, anchorDx, anchorDy, cellW, cellH, corner, cellH, child === next))
            }
            return bubbles + marks
        }

        // セル判定の枝: 通ったセルは選択表示、現在の子のセルは未選択で、どちらも泡の外側
        for (i in anchorIndex + 1 until path.size) {
            val node = path[i]
            if (node.style != GuideStyle.CELL) continue
            val side = node.guideAt ?: continue
            cells.add(cell(node.mark, anchorDx, anchorDy, cellW, cellH, side, gap, selected = true))
        }
        for (child in current.children.values) {
            if (child.style != GuideStyle.CELL) continue
            val side = child.guideAt ?: continue
            cells.add(cell(child.mark, anchorDx, anchorDy, cellW, cellH, side, gap, selected = false))
        }
        // 印は親 (泡→セル) の角に付く。場所で選ぶ印 (う・数字) は押したキーの横の泡位置の辺に付く
        var parentDx = anchorDx
        var parentDy = anchorDy
        var parentW = cellW
        var parentH = cellH
        for (i in anchorIndex + 1 until path.size) {
            val node = path[i]
            when (node.style) {
                GuideStyle.CELL -> {
                    val side = node.guideAt ?: continue
                    val c = cell(node.mark, anchorDx, anchorDy, cellW, cellH, side, gap, selected = true)
                    parentDx = c.dx; parentDy = c.dy; parentW = c.w; parentH = c.h
                }
                GuideStyle.CORNER_MARK -> {
                    val corner = node.guideAt ?: continue
                    marks.add(mark(node.mark, parentDx, parentDy, parentW, parentH, corner, cellH, selected = true))
                }
                GuideStyle.PLACE_MARK -> {
                    val side = node.guideAt ?: continue
                    marks.add(placeMark(node.mark, side, cellW, cellH, pitchX, pitchY, selected = true))
                }
                GuideStyle.BUBBLE -> Unit
            }
        }
        for (child in current.children.values) {
            when (child.style) {
                GuideStyle.CORNER_MARK -> {
                    val corner = child.guideAt ?: continue
                    marks.add(mark(child.mark, parentDx, parentDy, parentW, parentH, corner, cellH, selected = false))
                }
                GuideStyle.PLACE_MARK -> {
                    val side = child.guideAt ?: continue
                    marks.add(placeMark(child.mark, side, cellW, cellH, pitchX, pitchY, selected = false))
                }
                else -> Unit
            }
        }
        return bubbles + cells + marks
    }

    private fun sign(v: Float): Float = when {
        v > 0f -> 1f
        v < 0f -> -1f
        else -> 0f
    }

    /** 泡 ([anchorDx], [anchorDy]・[cellW]×[cellH]) の [side] の外側の小さいセル (一辺はキー高さの 0.6 倍) */
    private fun cell(
        label: String,
        anchorDx: Float,
        anchorDy: Float,
        cellW: Float,
        cellH: Float,
        side: Dir8,
        gap: Float,
        selected: Boolean,
    ): Cell {
        val size = cellH * 0.6f
        val dx = anchorDx + sign(side.dx) * (cellW / 2 + gap + size / 2)
        val dy = anchorDy + sign(side.dy) * (cellH / 2 + gap + size / 2)
        return Cell(label, dx, dy, size, size, selected, Kind.CELL)
    }

    /** 親 ([parentDx], [parentDy]・[parentW]×[parentH]) の [corner] に食い込む丸い印 (直径はキー高さの 0.35 倍) */
    private fun mark(
        label: String,
        parentDx: Float,
        parentDy: Float,
        parentW: Float,
        parentH: Float,
        corner: Dir8,
        cellH: Float,
        selected: Boolean,
    ): Cell {
        val diameter = cellH * 0.35f
        val radius = diameter / 2
        val dx = parentDx + sign(corner.dx) * (parentW / 2 - radius * 0.35f)
        val dy = parentDy + sign(corner.dy) * (parentH / 2 - radius * 0.35f)
        return Cell(label, dx, dy, diameter, diameter, selected, Kind.MARK)
    }

    /** 場所で選ぶ印: 押したキーの [side] の泡位置の外側の辺の中央に付く丸い印 */
    private fun placeMark(
        label: String,
        side: Dir8,
        cellW: Float,
        cellH: Float,
        pitchX: Float,
        pitchY: Float,
        selected: Boolean,
    ): Cell {
        val diameter = cellH * 0.35f
        val radius = diameter / 2
        val dx = sign(side.dx) * (pitchX + cellW / 2 - radius * 0.35f)
        val dy = sign(side.dy) * (pitchY + cellH / 2 - radius * 0.35f)
        return Cell(label, dx, dy, diameter, diameter, selected, Kind.MARK)
    }
}
