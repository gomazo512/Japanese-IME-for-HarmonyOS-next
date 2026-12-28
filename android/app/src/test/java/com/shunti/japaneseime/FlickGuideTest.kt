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
        val g = FlickGuide.gboardSelected("あ", emptyList(), 94f, 74f, 80f)
        val placed = FlickGuide.placeAbove(g.cells, 60f, 44f, g.offsetY, 500f, 60f)
        assertTrue(placed.all { it.cx - it.w / 2 >= -0.01f })
        assertTrue(placed.all { it.cx + it.w / 2 <= 500.01f })
        assertTrue(placed.all { it.cy - it.h / 2 >= -60.01f })
        val disc = placed.single { it.kind == FlickGuide.Kind.BIG_PANEL }
        assertEquals(94f, disc.w, 0.01f)   // キーと同じ大きさ
        assertEquals(74f, disc.h, 0.01f)
        // クランプされてもガイドの中心は押したキー (cy=44) より上に残る
        assertTrue(disc.cy < 44f)
        // 右端のキーでも幅の中へ寄る
        val right = FlickGuide.placeAbove(g.cells, 450f, 200f, g.offsetY, 500f, 200f)
        assertTrue(right.all { it.cx + it.w / 2 <= 500.01f })
        assertTrue(right.all { it.cx - it.w / 2 >= -0.01f })
    }

    @Test
    fun gboardSelectedIsKeySizedPanelAboveKey() {
        // 統一表示: 押下直後の中央の字 (な) も選択後の字 (の) も、キーと同じ
        // 大きさの角丸四角だけがキーの上に出る。下端は一つ上のキーの下端
        // (300-80+37=257) に一致する
        for (label in listOf("な", "の")) {
            val g = FlickGuide.gboardSelected(label, emptyList(), 94f, 74f, 80f)
            assertEquals(-80f, g.offsetY, 0.01f)
            assertEquals(1, g.cells.size)
            val big = FlickGuide.placeAbove(g.cells, 300f, 300f, g.offsetY, 1000f, 1000f).single()
            assertEquals(FlickGuide.Kind.BIG_PANEL, big.kind)
            assertEquals(label, big.label)
            assertTrue(big.selected)
            assertEquals(300f, big.cx, 0.01f)
            assertEquals(94f, big.w, 0.01f)   // キーと同じ大きさ
            assertEquals(74f, big.h, 0.01f)
            assertEquals(257f, big.cy + big.h / 2, 0.01f)
            // 押したキーの上端 (300-37=263) とは被らない
            assertTrue(big.cy + big.h / 2 < 263f)
        }
    }

    @Test
    fun gboardSelectedShowsTurnCompositeWithMarks() {
        // ターン中は複合字 (にゃ・のう) をキー同寸の角丸四角に出し、曲げる先は
        // ガイド内に無理に収めず縁に掛けた印で出す (中央の字と重ならず見やすい)
        val nya = FlickGuide.gboardSelected(
            "にゃ", listOf("う" to Dir8.E, "う" to Dir8.E, "゛" to Dir8.NE), 94f, 74f, 80f,
        )
        val placed = FlickGuide.placeAbove(nya.cells, 300f, 300f, nya.offsetY, 1000f, 1000f)
        assertEquals("にゃ", placed.single { it.kind == FlickGuide.Kind.BIG_PANEL }.label)
        // 同じ印は重複しない
        val marks = placed.filter { it.kind == FlickGuide.Kind.MARK }
        assertEquals(2, marks.size)
        // 印の中心はガイドの縁 (辺・角) にあり、半分が外へ掛かる
        val big = placed.single { it.kind == FlickGuide.Kind.BIG_PANEL }
        val u = marks.single { it.label == "う" }
        assertEquals(74f * 0.42f, u.w, 0.01f)
        assertEquals(big.cx + big.w / 2, u.cx, 0.01f)
        assertEquals(big.cy, u.cy, 0.01f)
        assertTrue(u.cx + u.w / 2 > big.cx + big.w / 2)
        val dakuten = marks.single { it.label == "゛" }
        assertEquals(big.cx + big.w / 2, dakuten.cx, 0.01f)
        assertEquals(big.cy - big.h / 2, dakuten.cy, 0.01f)
        assertTrue(dakuten.cy - dakuten.h / 2 < big.cy - big.h / 2)
        val nou = FlickGuide.gboardSelected("のう", emptyList(), 94f, 74f, 80f)
        assertEquals("のう", nou.cells.single().label)
    }

    @Test
    fun placeAboveMarksDoNotShiftPanel() {
        // 縁に掛けた印は配置クランプの対象にしない。印のはみ出し分だけ
        // ガイド本体が下や内側へ寄ってキーと被ったり位置がずれたりしない
        val sel = FlickGuide.gboardSelected(
            "か", listOf("゛" to Dir8.NE, "゜" to Dir8.NW, "う" to Dir8.W), 94f, 74f, 80f,
        )
        // 最上段 (cy=44) で overflowTop がガイド本体分 (73) しか無くても、
        // 上の印のためにガイドは下へ寄らない
        val top = FlickGuide.placeAbove(sel.cells, 250f, 44f, sel.offsetY, 500f, 73f)
        val topBig = top.single { it.kind == FlickGuide.Kind.BIG_PANEL }
        assertEquals(1f, topBig.cy + topBig.h / 2, 0.01f)
        assertEquals(250f, topBig.cx, 0.01f)
        // 左端でも西の印のためにガイドは右へ寄らない (印は左へ掛けたまま)
        val left = FlickGuide.placeAbove(sel.cells, 47f, 300f, sel.offsetY, 500f, 1000f)
        val leftBig = left.single { it.kind == FlickGuide.Kind.BIG_PANEL }
        assertEquals(47f, leftBig.cx, 0.01f)
        val west = left.single { it.label == "う" }
        assertEquals(0f, west.cx, 0.01f)
        assertTrue(west.cx - west.w / 2 < 0f)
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
    fun placeAboveTopRowKeyDoesNotOverlapKeyWithReserve() {
        // 最上段のキー (段高80、cy=4+40=44、キー上端=44-37=7) でも他段と同様に
        // ガイドがキーと被らない。必要なはみ出し量は段高-7=73 に、縁に掛けた
        // 上の印の半径 (キー高さ74の0.42倍の半分=15.54) を足した88.54で、
        // 候補帯44だけでは44.54足りないため aboveReserve の余白で補う
        assertEquals(44.54f, FlickGuide.aboveReserve(80f, 1f, 44f), 0.01f)
        assertEquals(0f, FlickGuide.aboveReserve(80f, 1f, 88.54f), 0.01f)
        assertEquals(0f, FlickGuide.aboveReserve(80f, 1f, 100f), 0.01f)
        // 既定値の目安: 段高67dp、候補帯44dp なら余白は約28.8dp
        // (67-7+(67-6)*0.21-44=28.81)
        assertEquals(28.81f, FlickGuide.aboveReserve(67f, 1f, 44f), 0.01f)
        val overflowTop = 44f + FlickGuide.aboveReserve(80f, 1f, 44f)
        val sel = FlickGuide.gboardSelected(
            "か", listOf("゛" to Dir8.NE, "゜" to Dir8.NW), 94f, 74f, 80f,
        )
        val placed = FlickGuide.placeAbove(sel.cells, 250f, 44f, sel.offsetY, 500f, overflowTop)
        val big = placed.single { it.kind == FlickGuide.Kind.BIG_PANEL }
        // 下端は一つ上のキーの下端 (44-80+37=1) に一致し、キー上端7と被らない。
        // 上の印があってもガイドは下へ寄らず、印の上端も余白の中に収まって切れない
        assertEquals(1f, big.cy + big.h / 2, 0.01f)
        assertTrue(big.cy + big.h / 2 < 7f)
        assertEquals(-73f, big.cy - big.h / 2, 0.01f)
        assertTrue(placed.all { it.cy - it.h / 2 >= -overflowTop - 0.01f })
        // 2段目のキー (cy=124) でも下端が一つ上のキーの下端 (124-80+37=81) に一致する
        val second = FlickGuide.placeAbove(sel.cells, 250f, 124f, sel.offsetY, 500f, overflowTop)
            .single { it.kind == FlickGuide.Kind.BIG_PANEL }
        assertEquals(81f, second.cy + second.h / 2, 0.01f)
        // 余白を確保しない構成では上端で止まるが、中心はキーより上に残る
        val clamped = FlickGuide.placeAbove(sel.cells, 250f, 44f, sel.offsetY, 500f, 40f)
            .single { it.kind == FlickGuide.Kind.BIG_PANEL }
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
