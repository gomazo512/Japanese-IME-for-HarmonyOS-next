package com.shunti.japaneseime

/**
 * フリックガイドの幾何 (Mozkey 仕様)。
 *
 * 押したキーを中心に、キーと同寸のセルを上下左右のキー位置へ出す十字ガイド。
 * セルの中心間隔はキー配置のピッチそのものなので、隣のキーと重なる位置・間隔になる。
 * ターン中も十字は残り、選択中の泡が現在の選択 (例: にゅ) を表示し、
 * 曲げる先は泡の外側の小さいセル (ゃ ゅ ょ) と角の丸い印 (゛ ゜ 小・う・数字) で出す。
 * 「キーの上に出す」がオンのときは Gboard 式で、押した直後は角丸四角のガイドの
 * 中に十字 (中央＋上下左右) を出し、フリックで文字を選んだら選択中の字だけを
 * 大きな角丸四角でキーの上に出す ([gboardCross] / [gboardSelected])。
 * ガイドはキーの形状でキーの1.5倍の大きさとし、下端は一つ上のキーの
 * 下端のラインに一致させる (2026-12-28 和之さん要望)。
 * ターン中は選択中の複合字 (にゃ・のう等) を大きな角丸四角に出し、曲げる先は
 * 縁の小さい印で出す。配置は [placeAbove] で、ビュー内座標のまま上へずらし、
 * 候補帯へはみ出せる範囲 (overflowTop) に収まるよう全体を寄せる。
 * オフのときは Mozkey と同じく、キーボードのビュー内座標でそのまま描く
 * ([placeAtKey])。
 * どちらもポップアップを使わない。ポップアップは親ウィンドウの decor 基準で
 * 配置されるのに画面座標を渡していたため位置が下へずれ (上へのずらしが相殺
 * されてキーと同じ位置に見えた)、表示中の setContentView は無効で中身の
 * 差し替えが効かず、窓の位置・寸法更新だけが効いて選択の変化が描き直され
 * なかったため (2026-12-28 実機報告)。ビュー内描画なら
 * 位置はビュー内座標そのままで、選択の変化は通常の再描画でそのまま追従する。
 */
object FlickGuide {

    /**
     * ガイド中心の上へのずらし量: ガイドの下端が、一つ上のキーの下端
     * (押したキー中心から見て -[pitchY] + [cellH]/2) に一致する位置。
     */
    private fun aboveOffsetY(guideH: Float, cellH: Float, pitchY: Float): Float =
        -pitchY + cellH / 2 - guideH / 2

    /** ガイドの大きさはキーの1.5倍 */
    private const val GUIDE_SCALE = 1.5f

    /** Gboard 式ガイドのセル一式と、押したキー中心からの上へのずらし量 (px、負で上) */
    class Gboard(val cells: List<Cell>, val offsetY: Float)

    /**
     * Gboard 式の押下直後表示: 角丸四角のガイド ([Kind.PANEL]) の中に十字の字を置く。
     * 中央の字は大きく、上下左右の字は小さく内側に寄せる。
     * 向きは 0 中央・1 左・2 上・3 右・4 下。無い向き (null) は字を出さない。
     */
    fun gboardCross(
        labels: Map<Int, String?>,
        cellW: Float,
        cellH: Float,
        pitchY: Float,
    ): Gboard {
        val guideW = cellW * GUIDE_SCALE
        val guideH = cellH * GUIDE_SCALE
        val armX = guideW * 0.32f
        val armY = guideH * 0.30f
        val cells = mutableListOf(
            Cell("", 0f, 0f, guideW, guideH, selected = false, kind = Kind.PANEL),
        )
        for ((dir, label) in labels) {
            if (label == null) continue
            val (dx, dy) = when (dir) {
                1 -> -armX to 0f
                2 -> 0f to -armY
                3 -> armX to 0f
                4 -> 0f to armY
                else -> 0f to 0f
            }
            cells.add(
                Cell(
                    label, dx, dy,
                    if (dir == 0) guideW * 0.55f else guideW * 0.30f,
                    if (dir == 0) cellH else cellH * 0.5f,
                    selected = dir == 0, kind = Kind.LABEL,
                ),
            )
        }
        return Gboard(cells, aboveOffsetY(guideH, cellH, pitchY))
    }

    /**
     * Gboard 式の選択表示: 選択中の字 ([label]、ターン中は にゃ・のう 等の複合字) を
     * 大きな角丸四角 ([Kind.BIG_PANEL]) でキーの上に出す。ターンで曲げる先
     * ([marks] は印の字と向き) は縁の小さい印で出す。
     */
    fun gboardSelected(
        label: String,
        marks: List<Pair<String, Dir8>>,
        cellW: Float,
        cellH: Float,
        pitchY: Float,
    ): Gboard {
        val guideW = cellW * GUIDE_SCALE
        val guideH = cellH * GUIDE_SCALE
        val cells = mutableListOf(
            Cell(label, 0f, 0f, guideW, guideH, selected = true, kind = Kind.BIG_PANEL),
        )
        val markSize = cellH * 0.38f
        for ((mark, dir) in marks.distinct()) {
            cells.add(
                Cell(
                    mark, dir.dx * guideW / 2, dir.dy * guideH / 2,
                    markSize, markSize, selected = false, kind = Kind.MARK,
                ),
            )
        }
        return Gboard(cells, aboveOffsetY(guideH, cellH, pitchY))
    }

    /**
     * 「キーの上に出す」オン時の配置 (ビュー内座標)。[cells] の中心を押したキー
     * ([centerX], [centerY]) から [offsetY] (負で上) ずらして置き、外接矩形が
     * キーボード幅 [viewW] と、ビューの上へはみ出せる量 [overflowTop] (候補帯など)
     * の中に入るよう全体を寄せる。形は崩さない (縮めない)。
     * 最上段のキーでは上端が候補帯の上端で止まるため、下端のラインは
     * 一つ上のキー位置まで届かず下へ寄る (描ける範囲の上限)。
     */
    fun placeAbove(
        cells: List<Cell>,
        centerX: Float,
        centerY: Float,
        offsetY: Float,
        viewW: Float,
        overflowTop: Float,
    ): List<Placed> {
        if (cells.isEmpty()) return emptyList()
        val raw = cells.map { c ->
            Placed(c.label, centerX + c.dx, centerY + offsetY + c.dy, c.w, c.h, c.selected, c.kind)
        }
        val minX = raw.minOf { it.cx - it.w / 2 }
        val maxX = raw.maxOf { it.cx + it.w / 2 }
        val minY = raw.minOf { it.cy - it.h / 2 }
        var shiftX = 0f
        if (minX < 0f) shiftX = -minX
        if (maxX + shiftX > viewW) shiftX = viewW - maxX
        if (minX + shiftX < 0f) shiftX = -minX   // 幅より広いときは左寄せ
        val shiftY = if (minY < -overflowTop) -overflowTop - minY else 0f
        return raw.map { Placed(it.label, it.cx + shiftX, it.cy + shiftY, it.w, it.h, it.selected, it.kind) }
    }

    enum class Kind {
        /** キー大の泡 (中央と上下左右) */
        BUBBLE,

        /** 泡の外側の小さいセル (ゃ ゅ ょ)。一辺はキー高さの 0.6 倍 */
        CELL,

        /** 角／辺の丸い印 (゛ ゜ 小・う・数字)。直径はキー高さの 0.35 倍 */
        MARK,

        /** Gboard 式ガイドの角丸四角そのもの (字は [LABEL] で重ねる) */
        PANEL,

        /** Gboard 式ガイドの中の字 (背景なし。選択中＝中央の字は大きく描く) */
        LABEL,

        /** Gboard 式の選択表示の大きな角丸四角 (選択中の字を中に入れる) */
        BIG_PANEL,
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
