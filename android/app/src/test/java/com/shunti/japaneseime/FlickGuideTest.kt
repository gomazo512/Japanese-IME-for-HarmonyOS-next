package com.shunti.japaneseime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FlickGuideTest {

    private val labels = mapOf(0 to "あ", 1 to "い", 2 to "う", 3 to "え", 4 to "お")

    // セル寸法 94×74、ピッチ 100×80 (キー同寸セルが隣キー位置に間隔付きで並ぶ形)
    private fun cross(selectedDir: Int = 0) =
        FlickGuide.cross(labels, selectedDir, 94f, 74f, 100f, 80f)

    @Test
    fun crossPositionsAndSelection() {
        val cells = cross(selectedDir = 2)
        assertEquals(5, cells.size)
        val placed = FlickGuide.placeAbove(cells, 300f, 300f, 0f, 1000f, 1000f)
        val byLabel = placed.associateBy { it.label }
        assertEquals(300f, byLabel.getValue("あ").cx, 0.01f)
        assertEquals(200f, byLabel.getValue("い").cx, 0.01f)
        assertEquals(220f, byLabel.getValue("う").cy, 0.01f)
        assertEquals(400f, byLabel.getValue("え").cx, 0.01f)
        assertEquals(380f, byLabel.getValue("お").cy, 0.01f)
        // セルはキー同寸で、隣セルとの間にはキー間隔 (ピッチ−寸法) が空く
        assertEquals(94f, byLabel.getValue("あ").w, 0.01f)
        assertEquals(74f, byLabel.getValue("あ").h, 0.01f)
        assertEquals(6f, byLabel.getValue("え").cx - byLabel.getValue("え").w / 2 -
            (byLabel.getValue("あ").cx + byLabel.getValue("あ").w / 2), 0.01f)
        assertTrue(byLabel.getValue("う").selected)
        assertTrue(!byLabel.getValue("あ").selected)
    }

    @Test
    fun missingDirectionFallsBackToCenterSelection() {
        val cells = FlickGuide.cross(mapOf(0 to "a", 1 to "b", 2 to "c", 4 to "2"), 3, 94f, 74f, 100f, 80f)
        assertEquals(4, cells.size)
        assertTrue(cells.single { it.label == "a" }.selected)
    }

    @Test
    fun placeAboveClampsIntoKeyboardWidthAndOverflowTop() {
        // 左上端のキー: ガイドがキーボード幅と候補帯 (overflowTop) の中に入るよう
        // 全体が右下へ寄る。形は崩れない
        val g = FlickGuide.gboardCross(labels, 94f, 74f, 80f)
        val placed = FlickGuide.placeAbove(g.cells, 60f, 44f, g.offsetY, 500f, 60f)
        assertTrue(placed.all { it.cx - it.w / 2 >= -0.01f })
        assertTrue(placed.all { it.cx + it.w / 2 <= 500.01f })
        assertTrue(placed.all { it.cy - it.h / 2 >= -60.01f })
        val disc = placed.single { it.kind == FlickGuide.Kind.PANEL }
        assertEquals(94f * 1.5f, disc.w, 0.01f)   // キーの1.5倍
        assertEquals(74f * 1.5f, disc.h, 0.01f)
        // クランプされてもガイドの中心は押したキー (cy=44) より上に残る
        assertTrue(disc.cy < 44f)
        // 右端のキーでも幅の中へ寄る
        val right = FlickGuide.placeAbove(g.cells, 450f, 200f, g.offsetY, 500f, 200f)
        assertTrue(right.all { it.cx + it.w / 2 <= 500.01f })
        assertTrue(right.all { it.cx - it.w / 2 >= -0.01f })
    }

    @Test
    fun gboardCrossIsPanelWithCrossLabelsAboveKey() {
        // Gboard 式の押下直後: 角丸四角のガイドの中に十字 (中央な、上下左右ぬにねの)。
        // ガイドの下端は一つ上のキーの下端 (300-80+37=257) に一致する
        val na = mapOf(0 to "な", 1 to "に", 2 to "ぬ", 3 to "ね", 4 to "の")
        val g = FlickGuide.gboardCross(na, 94f, 74f, 80f)
        assertEquals(-80f + 37f - 74f * 1.5f / 2, g.offsetY, 0.01f)
        val placed = FlickGuide.placeAbove(g.cells, 300f, 300f, g.offsetY, 1000f, 1000f)
        val disc = placed.single { it.kind == FlickGuide.Kind.PANEL }
        assertEquals(300f, disc.cx, 0.01f)
        assertEquals(257f, disc.cy + disc.h / 2, 0.01f)
        assertEquals(94f * 1.5f, disc.w, 0.01f)   // キーの形状で1.5倍
        assertEquals(74f * 1.5f, disc.h, 0.01f)
        val byLabel = placed.filter { it.kind == FlickGuide.Kind.LABEL }.associateBy { it.label }
        assertEquals(setOf("な", "に", "ぬ", "ね", "の"), byLabel.keys)
        assertEquals(disc.cx, byLabel.getValue("な").cx, 0.01f)
        assertEquals(disc.cy, byLabel.getValue("な").cy, 0.01f)
        assertTrue(byLabel.getValue("な").selected)
        // 上下左右はガイドの内側に寄り、中央より小さいセル
        assertTrue(byLabel.getValue("ぬ").cy < disc.cy)
        assertTrue(byLabel.getValue("の").cy > disc.cy)
        assertTrue(byLabel.getValue("に").cx < disc.cx)
        assertTrue(byLabel.getValue("ね").cx > disc.cx)
        for (label in listOf("に", "ぬ", "ね", "の")) {
            val c = byLabel.getValue(label)
            assertTrue(kotlin.math.abs(c.cx - disc.cx) < disc.w / 2)
            assertTrue(kotlin.math.abs(c.cy - disc.cy) < disc.h / 2)
            assertTrue(!c.selected)
        }
        assertTrue(byLabel.getValue("な").w > byLabel.getValue("ね").w)
    }

    @Test
    fun gboardSelectedIsBigPanelAboveKey() {
        // Gboard 式の選択表示: のを選んだら「の」の大きな角丸四角だけがキーの上に出る
        val g = FlickGuide.gboardSelected("の", emptyList(), 94f, 74f, 80f)
        assertEquals(-80f + 37f - 74f * 1.5f / 2, g.offsetY, 0.01f)
        assertEquals(1, g.cells.size)
        val placed = FlickGuide.placeAbove(g.cells, 300f, 300f, g.offsetY, 1000f, 1000f)
        val big = placed.single()
        assertEquals(FlickGuide.Kind.BIG_PANEL, big.kind)
        assertEquals("の", big.label)
        assertTrue(big.selected)
        assertEquals(300f, big.cx, 0.01f)
        assertEquals(94f * 1.5f, big.w, 0.01f)   // キーの形状で1.5倍
        assertEquals(74f * 1.5f, big.h, 0.01f)
        // 下端は一つ上のキーの下端 (300-80+37=257) に一致し、十字表示と同じライン
        assertEquals(257f, big.cy + big.h / 2, 0.01f)
    }

    @Test
    fun gboardSelectedShowsTurnCompositeWithMarks() {
        // ターン中は複合字 (にゃ・のう) を大きな角丸四角に出し、曲げる先は縁の印で出す
        val nya = FlickGuide.gboardSelected(
            "にゃ", listOf("う" to Dir8.E, "う" to Dir8.E), 94f, 74f, 80f,
        )
        val placed = FlickGuide.placeAbove(nya.cells, 300f, 300f, nya.offsetY, 1000f, 1000f)
        assertEquals("にゃ", placed.single { it.kind == FlickGuide.Kind.BIG_PANEL }.label)
        // 同じ印は重複しない
        val marks = placed.filter { it.kind == FlickGuide.Kind.MARK }
        assertEquals(1, marks.size)
        assertEquals("う", marks.single().label)
        // 印はガイドの右の縁に付く
        val big = placed.single { it.kind == FlickGuide.Kind.BIG_PANEL }
        assertEquals(big.cx + big.w / 2, marks.single().cx, 0.01f)
        assertEquals(big.cy, marks.single().cy, 0.01f)
        val nou = FlickGuide.gboardSelected("のう", emptyList(), 94f, 74f, 80f)
        assertEquals("のう", nou.cells.single().label)
        // 押下直後の十字と選択後の大きな角丸四角は別表示 (ビュー内描画で
        // フリックのたびに描き直されるので、そのまま切り替わる)
        val cross = FlickGuide.gboardCross(
            mapOf(0 to "な", 1 to "に", 2 to "ぬ", 3 to "ね", 4 to "の"), 94f, 74f, 80f,
        )
        val crossPlaced = FlickGuide.placeAbove(cross.cells, 300f, 300f, cross.offsetY, 1000f, 1000f)
        assertTrue(crossPlaced.any { it.kind == FlickGuide.Kind.PANEL })
        assertTrue(placed.none { it.kind == FlickGuide.Kind.PANEL })
    }

    @Test
    fun placeAtKeyKeepsCenterExactlyOnKey() {
        // オフ (キー位置) は Mozkey 方式のビュー内配置。全体をずらすクランプを
        // しないので、中央セルは押したキーの中心とぴったり重なり、上下左右は
        // 隣キーの位置に来る (ポップアップ座標変換による下ずれが起きない)
        val placed = FlickGuide.placeAtKey(
            cross(selectedDir = 1), 250f, 200f,
            viewW = 500f, viewH = 328f, overflowTop = 80f, overflowBottom = 40f, cellH = 74f,
        )
        val byLabel = placed.associateBy { it.label }
        assertEquals(250f, byLabel.getValue("あ").cx, 0.01f)
        assertEquals(200f, byLabel.getValue("あ").cy, 0.01f)
        assertEquals(150f, byLabel.getValue("い").cx, 0.01f)
        assertEquals(120f, byLabel.getValue("う").cy, 0.01f)
        assertEquals(350f, byLabel.getValue("え").cx, 0.01f)
        assertEquals(280f, byLabel.getValue("お").cy, 0.01f)
        assertTrue(byLabel.getValue("い").selected)
        // 選択が変われば選択セルも変わる (再描画でそのまま追従する)
        val moved = FlickGuide.placeAtKey(
            cross(selectedDir = 4), 250f, 200f,
            viewW = 500f, viewH = 328f, overflowTop = 80f, overflowBottom = 40f, cellH = 74f,
        ).associateBy { it.label }
        assertTrue(moved.getValue("お").selected)
        assertTrue(!moved.getValue("い").selected)
        assertEquals(200f, moved.getValue("あ").cy, 0.01f)
    }

    @Test
    fun placeAtKeyShrinksTopAndBottomBubblesIntoOverflow() {
        // 最上段のキー: 上泡は候補帯 (overflowTop) の中へ、下辺を固定して縮む。
        // 中央と左右は動かない (Mozkey の drawFlickPreview と同じ)
        val top = FlickGuide.placeAtKey(
            cross(), 250f, 44f,
            viewW = 500f, viewH = 328f, overflowTop = 60f, overflowBottom = 0f, cellH = 74f,
        ).associateBy { it.label }
        assertEquals(44f, top.getValue("あ").cy, 0.01f)
        val up = top.getValue("う")
        assertEquals(-60f, up.cy - up.h / 2, 0.01f)          // 上辺は候補帯の上端まで
        assertEquals(44f - 80f + 37f, up.cy + up.h / 2, 0.01f) // 下辺は通常位置のまま
        assertTrue(up.h < 74f)
        // 最下段のキー: 下泡は下余白 (overflowBottom) の中へ、上辺を固定して縮む
        val bottom = FlickGuide.placeAtKey(
            cross(), 250f, 270f,
            viewW = 500f, viewH = 328f, overflowTop = 60f, overflowBottom = 20f, cellH = 74f,
        ).associateBy { it.label }
        assertEquals(270f, bottom.getValue("あ").cy, 0.01f)
        val down = bottom.getValue("お")
        assertEquals(348f, down.cy + down.h / 2, 0.01f)       // 下辺はビュー高さ+下余白まで
        assertEquals(270f + 80f - 37f, down.cy - down.h / 2, 0.01f)
        assertTrue(down.h < 74f)
        // はみ出し先が無くても下限 (キー高さの0.45倍) までは縮めて出す
        val noRoom = FlickGuide.placeAtKey(
            cross(), 250f, 44f,
            viewW = 500f, viewH = 328f, overflowTop = 0f, overflowBottom = 0f, cellH = 74f,
        ).associateBy { it.label }
        assertEquals(74f * 0.45f, noRoom.getValue("う").h, 0.01f)
    }

    @Test
    fun placeAtKeyClampsSideCellsAndMarksInsideKeyboard() {
        // 左端寄りのキーでも左泡はキーボード幅の中へ寄り、中央は動かない
        val placed = FlickGuide.placeAtKey(
            cross(), 110f, 200f,
            viewW = 500f, viewH = 328f, overflowTop = 80f, overflowBottom = 40f, cellH = 74f,
        ).associateBy { it.label }
        assertEquals(110f, placed.getValue("あ").cx, 0.01f)
        assertEquals(47f, placed.getValue("い").cx, 0.01f)   // 左辺が0に付く
        // ターンの印も描画可能域 (候補帯〜下余白) の中へ寄る
        val cells = FlickGuide.turn(naTree(), 94f, 74f, 100f, 80f, 6f)
        val turnPlaced = FlickGuide.placeAtKey(
            cells, 250f, 44f,
            viewW = 500f, viewH = 328f, overflowTop = 60f, overflowBottom = 0f, cellH = 74f,
        )
        assertTrue(turnPlaced.all { it.cx - it.w / 2 >= -0.01f && it.cx + it.w / 2 <= 500.01f })
        assertTrue(turnPlaced.filter { it.kind == FlickGuide.Kind.MARK }
            .all { it.cy - it.h / 2 >= -60.01f && it.cy + it.h / 2 <= 328.01f })
        // 中央 (な) は最上段でもキー中心のまま
        val center = turnPlaced.single { it.label == "な" }
        assertEquals(250f, center.cx, 0.01f)
        assertEquals(44f, center.cy, 0.01f)
    }

    @Test
    fun placeAboveTopRowKeyStaysAboveKey() {
        // 最上段のキー (cy=44) ではガイドが描ける範囲 (overflowTop=90) を
        // 超えるため上端で止まり、下端ラインは一つ上のキー位置まで届かないが、
        // 中心はキーより上に残る (キーと同じ位置にならない)
        val na = mapOf(0 to "な", 1 to "に", 2 to "ぬ", 3 to "ね", 4 to "の")
        val g = FlickGuide.gboardCross(na, 94f, 74f, 80f)
        val placed = FlickGuide.placeAbove(g.cells, 250f, 44f, g.offsetY, 500f, 90f)
        val disc = placed.single { it.kind == FlickGuide.Kind.PANEL }
        assertEquals(-90f, disc.cy - disc.h / 2, 0.01f)
        assertTrue(disc.cy < 44f)
        // 2段目のキー (cy=124) では選択表示の下端が一つ上のキーの下端
        // (124-80+37=81) に一致する
        val sel = FlickGuide.gboardSelected("の", emptyList(), 94f, 74f, 80f)
        val big = FlickGuide.placeAbove(sel.cells, 250f, 124f, sel.offsetY, 500f, 78f).single()
        assertEquals(81f, big.cy + big.h / 2, 0.01f)
        // はみ出し先が足りなければ上端で止まるが、中心はキーより上に残る
        val clamped = FlickGuide.placeAbove(sel.cells, 250f, 44f, sel.offsetY, 500f, 40f).single()
        assertEquals(-40f, clamped.cy - clamped.h / 2, 0.01f)
        assertTrue(clamped.cy < 44f)
    }

    /** な行のターン木を模した最小構成: 根な、左に (セル判定) に→にゅ、にの子に ゅ セルと う 印 */
    private fun naTree(): List<TurnNode> {
        val yu = TurnNode(
            "にゅ", mark = "ゆ", style = GuideStyle.CELL, guideAt = Dir8.N, cellMode = true,
            children = mapOf(
                Dir8.E to TurnNode("にゅう", mark = "う", style = GuideStyle.PLACE_MARK, guideAt = Dir8.E, cellMode = true),
            ),
        )
        val ni = TurnNode(
            "に", style = GuideStyle.BUBBLE, cellMode = true,
            children = mapOf(Dir8.N to yu),
        )
        val root = TurnNode(
            "な",
            children = mapOf(
                Dir8.W to ni,
                Dir8.N to TurnNode("ぬ"),
                Dir8.E to TurnNode("ね"),
                Dir8.S to TurnNode("の"),
            ),
        )
        return listOf(root, ni, yu)
    }

    @Test
    fun turnKeepsCrossAndShowsCurrentInSelectedBubble() {
        // Mozkey 画像2枚目: 十字は残り、左泡が「にゅ」選択表示、ゆセルが泡の上、う印が右泡の辺
        val cells = FlickGuide.turn(naTree(), 94f, 74f, 100f, 80f, 6f)
        val placed = FlickGuide.placeAbove(cells, 300f, 300f, 0f, 1000f, 1000f)
        val bubbles = placed.filter { it.kind == FlickGuide.Kind.BUBBLE }.associateBy { it.label }
        assertEquals(setOf("な", "にゅ", "ぬ", "ね", "の"), bubbles.keys)
        assertTrue(bubbles.getValue("にゅ").selected)
        assertTrue(!bubbles.getValue("な").selected)
        assertEquals(200f, bubbles.getValue("にゅ").cx, 0.01f)
        assertEquals(300f, bubbles.getValue("な").cx, 0.01f)
        assertEquals(300f, bubbles.getValue("ぬ").cx, 0.01f)
        assertEquals(220f, bubbles.getValue("ぬ").cy, 0.01f)
        assertEquals(400f, bubbles.getValue("ね").cx, 0.01f)
        assertEquals(380f, bubbles.getValue("の").cy, 0.01f)
        // ゆセル: 一辺はキー高さの0.6倍、左泡の上に間隔を空けて付く
        val yu = placed.single { it.label == "ゆ" }
        assertEquals(FlickGuide.Kind.CELL, yu.kind)
        assertEquals(74f * 0.6f, yu.w, 0.01f)
        assertTrue(yu.selected)
        assertEquals(200f, yu.cx, 0.01f)
        assertEquals(300f - 74f / 2 - 6f - yu.h / 2, yu.cy, 0.01f)
        // う印: 直径はキー高さの0.35倍、右泡の外側の辺に食い込む
        val u = placed.single { it.label == "う" }
        assertEquals(FlickGuide.Kind.MARK, u.kind)
        assertEquals(74f * 0.35f, u.w, 0.01f)
        assertTrue(!u.selected)
        assertEquals(400f + 94f / 2 - u.w / 2 * 0.35f, u.cx, 0.01f)
        assertEquals(300f, u.cy, 0.01f)
    }

    @Test
    fun turnAtRootSelectsCenter() {
        val root = naTree()[0]
        val cells = FlickGuide.turn(listOf(root), 94f, 74f, 100f, 80f, 6f)
        val center = cells.single { it.label == "な" }
        assertTrue(center.selected)
        assertTrue(cells.filter { it.label != "な" }.none { it.selected })
    }

    @Test
    fun turnCornerMarkBitesIntoBubbleCorner() {
        // 非セル判定: か→が の゛印は泡の角に食い込む丸い印
        val ga = TurnNode("が", mark = "゛", style = GuideStyle.CORNER_MARK, guideAt = Dir8.NE)
        val ka = TurnNode("か", children = mapOf(Dir8.NE to ga))
        val root = TurnNode("あ", children = mapOf(Dir8.E to ka))
        val cells = FlickGuide.turn(listOf(root, ka), 94f, 74f, 100f, 80f, 6f)
        val mark = cells.single { it.label == "゛" }
        assertEquals(FlickGuide.Kind.MARK, mark.kind)
        assertEquals(74f * 0.35f, mark.w, 0.01f)
        assertTrue(!mark.selected)
        // 右泡 (中心+100) の右上角の内側
        assertEquals(100f + 94f / 2 - mark.w / 2 * 0.35f, mark.dx, 0.01f)
        assertEquals(-(74f / 2 - mark.h / 2 * 0.35f), mark.dy, 0.01f)
        // 選択中の泡は現在の字 (か) を表示
        assertTrue(cells.single { it.label == "か" }.selected)
    }
}
