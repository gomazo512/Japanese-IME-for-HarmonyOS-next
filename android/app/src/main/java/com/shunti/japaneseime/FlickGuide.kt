package com.shunti.japaneseime

/**
 * フリックガイドの幾何 (Mozkey 仕様)。
 *
 * 押したキーを中心に、キーと同寸のセルを上下左右のキー位置へ出す十字ガイド。
 * セルの中心間隔はキー配置のピッチそのものなので、隣のキーと重なる位置・間隔になる。
 * ターン中も十字は残り、選択中の泡が現在の選択 (例: にゅ) を表示し、
 * 曲げる先は泡の外側の小さいセル (ゃ ゅ ょ) と角の丸い印 (゛ ゜ 小・う・数字) で出す。
 * 「キーの上に出す」がオンのときは Gboard 式で、押した直後は円形ガイドの中に
 * 十字 (中央＋上下左右) を出し、フリックで文字を選んだら選択中の字だけを大きな
 * 円でキーの上に出す ([gboardCross] / [gboardSelected]、2026-12-28 和之さん要望)。
 * ターン中は選択中の複合字 (にゃ・のう等) を大きな円に出し、曲げる先は円の縁の
 * 小さい印で出す。ポップアップで候補帯・キーボードの上へはみ出せる
 * (配置のクランプは画面全体に対してだけ行う)。
 * オフのときは Mozkey と同じくポップアップを使わず、キーボードのビュー内座標で
 * そのまま描く ([placeAtKey])。ポップアップ座標の変換が入らない分、中央セルが
 * 押したキーとぴったり重なり、選択の変化は通常の再描画でそのまま追従する
 * (2026-12-28 実機報告: ポップアップ表示では位置が少し下にずれ、指の操作に
 * 追従しなかった)。
 */
object FlickGuide {

    /** Gboard 式の円形十字ガイド: 円の中心を押したキーから何段分上へずらすか */
    const val GBOARD_CROSS_SHIFT_ROWS = 0.8f

    /** Gboard 式の選択表示: 大きな円の中心を押したキーから何段分上へずらすか */
    const val GBOARD_SELECTED_SHIFT_ROWS = 1.05f

    /** Gboard 式ガイドのセル一式と、押したキー中心からの上へのずらし量 (px、負で上) */
    class Gboard(val cells: List<Cell>, val offsetY: Float)

    /**
     * Gboard 式の押下直後表示: 円形ガイド ([Kind.DISC]) の中に十字の字を置く。
     * 中央の字は大きく、上下左右の字は小さく円の内側に寄せる。
     * 向きは 0 中央・1 左・2 上・3 右・4 下。無い向き (null) は字を出さない。
     */
    fun gboardCross(
        labels: Map<Int, String?>,
        cellW: Float,
        cellH: Float,
        pitchY: Float,
    ): Gboard {
        val diameter = maxOf(cellW, pitchY) * 1.35f
        val arm = diameter * 0.33f
        val cells = mutableListOf(
            Cell("", 0f, 0f, diameter, diameter, selected = false, kind = Kind.DISC),
        )
        for ((dir, label) in labels) {
            if (label == null) continue
            val (dx, dy) = when (dir) {
                1 -> -arm to 0f
                2 -> 0f to -arm
                3 -> arm to 0f
                4 -> 0f to arm
                else -> 0f to 0f
            }
            cells.add(
                Cell(
                    label, dx, dy,
                    if (dir == 0) diameter * 0.55f else diameter * 0.42f,
                    if (dir == 0) cellH else cellH * 0.62f,
                    selected = dir == 0, kind = Kind.LABEL,
                ),
            )
        }
        return Gboard(cells, -GBOARD_CROSS_SHIFT_ROWS * pitchY)
    }

    /**
     * Gboard 式の選択表示: 選択中の字 ([label]、ターン中は にゃ・のう 等の複合字) を
     * 大きな円 ([Kind.BIG_CIRCLE]) でキーの上に出す。ターンで曲げる先 ([marks] は
     * 印の字と向き) は円の縁の小さい印で出す。
     */
    fun gboardSelected(
        label: String,
        marks: List<Pair<String, Dir8>>,
        cellW: Float,
        cellH: Float,
        pitchY: Float,
    ): Gboard {
        val diameter = maxOf(cellW, pitchY) * 1.25f
        val cells = mutableListOf(
            Cell(label, 0f, 0f, diameter, diameter, selected = true, kind = Kind.BIG_CIRCLE),
        )
        val markSize = cellH * 0.38f
        for ((mark, dir) in marks.distinct()) {
            cells.add(
                Cell(
                    mark, dir.dx * diameter / 2, dir.dy * diameter / 2,
                    markSize, markSize, selected = false, kind = Kind.MARK,
                ),
            )
        }
        return Gboard(cells, -GBOARD_SELECTED_SHIFT_ROWS * pitchY)
    }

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

        /** Gboard 式の円形ガイドの円そのもの (字は [LABEL] で重ねる) */
        DISC,

        /** Gboard 式の円の中の字 (背景なし。選択中＝中央の字は大きく描く) */
        LABEL,

        /** Gboard 式の選択表示の大きな円 (選択中の字を中に入れる) */
        BIG_CIRCLE,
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
     * 「キーの上に出す」オフ時の配置 (Mozkey の drawFlickPreview / drawTurnGuide 方式)。
     * 中央セルは押したキーの中心 ([centerX], [centerY]、ビュー内座標) にそのまま重ね、
     * 全体をずらすクランプはしない。はみ出しの扱いも Mozkey と同じで、
     * 左右はセルごとにキーボード幅 [viewW] の中へ寄せ、上下はビュー外へ出てよい量
     * ([overflowTop] = 候補帯などビューの上にある描画可能域、[overflowBottom] = 下の余白)
     * を超える泡・セルだけを、キー側の辺を固定して高さを縮める (下限はキー高さ
     * [cellH] の 0.45 倍。Mozkey の minimum と同じ)。印は描画可能域の中へ寄せる。
     */
    fun placeAtKey(
        cells: List<Cell>,
        centerX: Float,
        centerY: Float,
        viewW: Float,
        viewH: Float,
        overflowTop: Float,
        overflowBottom: Float,
        cellH: Float,
    ): List<Placed> {
        val topLimit = -overflowTop
        val bottomLimit = viewH + overflowBottom
        val minH = cellH * 0.45f
        return cells.map { c ->
            var cx = centerX + c.dx
            var cy = centerY + c.dy
            var h = c.h
            if (c.kind == Kind.MARK) {
                val r = c.w / 2
                cx = cx.coerceIn(r, (viewW - r).coerceAtLeast(r))
                cy = cy.coerceIn(topLimit + r, (bottomLimit - r).coerceAtLeast(topLimit + r))
            } else {
                if (cx - c.w / 2 < 0f) cx = c.w / 2
                if (cx + c.w / 2 > viewW) cx = viewW - c.w / 2
                val top = cy - h / 2
                val bottom = cy + h / 2
                if (top < topLimit) {
                    // 上の泡: 下辺 (キー側) を固定して縮める。入り切らなければ下限で止める
                    h = (bottom - topLimit).coerceAtLeast(minH.coerceAtMost(c.h))
                    cy = bottom - h / 2
                } else if (bottom > bottomLimit) {
                    // 下の泡: 上辺 (キー側) を固定して縮める
                    h = (bottomLimit - top).coerceAtLeast(minH.coerceAtMost(c.h))
                    cy = top + h / 2
                }
            }
            Placed(c.label, cx, cy, c.w, h, c.selected, c.kind)
        }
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
