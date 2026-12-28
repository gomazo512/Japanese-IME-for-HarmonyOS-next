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
        val placed = FlickGuide.place(cells, 300f, 300f, 1000f, 1000f, 4f)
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
    fun clampedAtEdgesAndTop() {
        // 左上端のキー: 左セルと上セルが切れないよう全体が右下へずれる
        val placed = FlickGuide.place(cross(), 60f, 50f, 500f, 400f, 4f)
        assertTrue(placed.all { it.cx - it.w / 2 >= 4f - 0.01f })
        assertTrue(placed.all { it.cy - it.h / 2 >= 4f - 0.01f })
        assertTrue(placed.all { it.cx + it.w / 2 <= 500f - 4f + 0.01f })
        assertTrue(placed.all { it.cy + it.h / 2 <= 400f - 4f + 0.01f })
    }

    @Test
    fun clampedAtRightAndBottom() {
        val placed = FlickGuide.place(cross(), 450f, 360f, 500f, 400f, 4f)
        assertTrue(placed.all { it.cx + it.w / 2 <= 500f - 4f + 0.01f })
        assertTrue(placed.all { it.cy + it.h / 2 <= 400f - 4f + 0.01f })
        assertTrue(placed.all { it.cx - it.w / 2 >= 4f - 0.01f })
        assertTrue(placed.all { it.cy - it.h / 2 >= 4f - 0.01f })
    }

    @Test
    fun aboveOffsetLiftsWholeGuideByTwoRows() {
        // 上部表示オンでは2段分 (ピッチの2倍) ずらし、中央が押したキーの2段上、
        // 下セルも押したキーの1段上に来て、十字全体が指より上になる。オフではずらさない
        assertEquals(-160f, FlickGuide.aboveOffsetY(80f, enabled = true), 0.01f)
        assertEquals(0f, FlickGuide.aboveOffsetY(80f, enabled = false), 0.01f)
        val placed = FlickGuide.place(
            cross(), 300f, 300f, 1000f, 1000f, 4f,
            offsetY = FlickGuide.aboveOffsetY(80f, enabled = true),
        )
        val byLabel = placed.associateBy { it.label }
        assertEquals(140f, byLabel.getValue("あ").cy, 0.01f)
        assertEquals(60f, byLabel.getValue("う").cy, 0.01f)
        assertEquals(220f, byLabel.getValue("お").cy, 0.01f)
        assertEquals(300f, byLabel.getValue("あ").cx, 0.01f)
    }

    @Test
    fun aboveOffsetFollowsTurnGuide() {
        // ターン中も同じ2段ずらしで追従する (選択中の泡・セル・印すべて)
        val cells = FlickGuide.turn(naTree(), 94f, 74f, 100f, 80f, 6f)
        val plain = FlickGuide.place(cells, 300f, 380f, 1000f, 1000f, 4f)
        val lifted = FlickGuide.place(
            cells, 300f, 380f, 1000f, 1000f, 4f,
            offsetY = FlickGuide.aboveOffsetY(80f, enabled = true),
        )
        assertEquals(plain.size, lifted.size)
        for ((a, b) in plain.zip(lifted)) {
            assertEquals(a.label, b.label)
            assertEquals(a.cx, b.cx, 0.01f)
            assertEquals(a.cy - 160f, b.cy, 0.01f)
            assertEquals(a.selected, b.selected)
        }
    }

    @Test
    fun aboveOffsetPopupReachesExactlyTwoRowsUp() {
        // ポップアップ表示では配置の範囲は画面全体。キーボード上部 (画面座標 y=1700) のキーでも
        // 中央がちょうど2段上 (y=1540) になり、候補帯・アプリ側へはみ出して表示される
        val placed = FlickGuide.place(
            cross(), 300f, 1700f, 1080f, 2400f, 4f,
            offsetY = FlickGuide.aboveOffsetY(80f, enabled = true),
        )
        val byLabel = placed.associateBy { it.label }
        assertEquals(1540f, byLabel.getValue("あ").cy, 0.01f)
        assertEquals(1460f, byLabel.getValue("う").cy, 0.01f)
        assertEquals(1620f, byLabel.getValue("お").cy, 0.01f)
    }

    @Test
    fun screenPlacedGuideTranslatesToViewCoords() {
        // ビュー内描画はポップアップと同じ画面座標配置をビュー座標へ移す。
        // キーボード画面位置 y=1700、下から2段目のキー中心 (ビュー内 y=200) では
        // 中央が2段上 (ビュー内 y=40) でビュー内に入り、ポップアップと重なる
        val locY = 1700
        val placed = FlickGuide.place(
            cross(), 300f, locY + 200f, 1080f, 2400f, 4f,
            offsetY = FlickGuide.aboveOffsetY(80f, enabled = true),
        )
        val inView = placed.associateBy { it.label }.mapValues { it.value.cy - locY }
        assertEquals(40f, inView.getValue("あ"), 0.01f)
        assertEquals(-40f, inView.getValue("う"), 0.01f)   // 上セルはビュー外 (ポップアップ側)
        assertEquals(120f, inView.getValue("お"), 0.01f)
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
    fun popupOriginIsScreenCoordinates() {
        // showAtLocation の座標は画面座標そのもの。親ウィンドウの画面位置を引くと
        // その分だけ上へずれて、上部表示オン／オフとも画面の上の方に出た
        // (2026-12-28 実機報告)。配置原点をそのまま渡す
        assertEquals(120 to 1700, FlickGuide.popupOrigin(120f, 1700f))
        assertEquals(0 to 0, FlickGuide.popupOrigin(0f, 0f))
    }

    @Test
    fun signatureChangesWithSelection() {
        // 中央へ戻して別の向きへ変えたら署名が変わり、ポップアップの中身が
        // 作り直される (最初に選んだ文字のまま追従しない不具合の対策)
        val left = FlickGuide.place(cross(selectedDir = 1), 300f, 300f, 1000f, 1000f, 4f)
        val center = FlickGuide.place(cross(selectedDir = 0), 300f, 300f, 1000f, 1000f, 4f)
        val up = FlickGuide.place(cross(selectedDir = 2), 300f, 300f, 1000f, 1000f, 4f)
        assertTrue(FlickGuide.signature(left) != FlickGuide.signature(center))
        assertTrue(FlickGuide.signature(center) != FlickGuide.signature(up))
        assertTrue(FlickGuide.signature(left) != FlickGuide.signature(up))
        // 同じ配置なら署名は同じ (無駄な作り直しをしない)
        assertEquals(
            FlickGuide.signature(left),
            FlickGuide.signature(FlickGuide.place(cross(selectedDir = 1), 300f, 300f, 1000f, 1000f, 4f)),
        )
        // 上部表示のオン／オフでも署名が変わる (位置が変わる)
        val lifted = FlickGuide.place(
            cross(selectedDir = 1), 300f, 300f, 1000f, 1000f, 4f,
            offsetY = FlickGuide.aboveOffsetY(80f, enabled = true),
        )
        assertTrue(FlickGuide.signature(left) != FlickGuide.signature(lifted))
    }

    @Test
    fun aboveOffsetStillClampedAtTop() {
        // 最上段で2段上へずらしても、上セルが切れない位置までクランプで戻る
        val placed = FlickGuide.place(
            cross(), 300f, 50f, 500f, 400f, 4f,
            offsetY = FlickGuide.aboveOffsetY(80f, enabled = true),
        )
        assertTrue(placed.all { it.cy - it.h / 2 >= 4f - 0.01f })
        assertTrue(placed.all { it.cy + it.h / 2 <= 400f - 4f + 0.01f })
        // クランプ後は通常配置 (ずらさない場合) と同じ位置になる
        val plain = FlickGuide.place(cross(), 300f, 50f, 500f, 400f, 4f)
        assertEquals(
            plain.associateBy { it.label }.getValue("あ").cy,
            placed.associateBy { it.label }.getValue("あ").cy,
            0.01f,
        )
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
        val placed = FlickGuide.place(cells, 300f, 300f, 1000f, 1000f, 4f)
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
