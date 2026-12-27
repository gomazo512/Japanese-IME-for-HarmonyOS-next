package com.shunti.japaneseime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FlickGuideTest {

    private val labels = mapOf(0 to "あ", 1 to "い", 2 to "う", 3 to "え", 4 to "お")

    @Test
    fun crossPositionsAndSelection() {
        val cells = FlickGuide.cross(labels, selectedDir = 2)
        assertEquals(5, cells.size)
        val placed = FlickGuide.place(cells, 300f, 300f, 100f, 80f, 1000f, 1000f, 4f)
        val byLabel = placed.associateBy { it.label }
        assertEquals(300f, byLabel.getValue("あ").cx, 0.01f)
        assertEquals(200f, byLabel.getValue("い").cx, 0.01f)
        assertEquals(220f, byLabel.getValue("う").cy, 0.01f)
        assertEquals(400f, byLabel.getValue("え").cx, 0.01f)
        assertEquals(380f, byLabel.getValue("お").cy, 0.01f)
        assertTrue(byLabel.getValue("う").selected)
        assertTrue(!byLabel.getValue("あ").selected)
    }

    @Test
    fun missingDirectionFallsBackToCenterSelection() {
        val cells = FlickGuide.cross(mapOf(0 to "a", 1 to "b", 2 to "c", 4 to "2"), selectedDir = 3)
        assertEquals(4, cells.size)
        assertTrue(cells.single { it.label == "a" }.selected)
    }

    @Test
    fun clampedAtEdgesAndTop() {
        // 左上端のキー: 左セルと上セルが切れないよう全体が右下へずれる
        val placed = FlickGuide.place(FlickGuide.cross(labels, 0), 60f, 50f, 100f, 80f, 500f, 400f, 4f)
        assertTrue(placed.all { it.cx - it.w / 2 >= 4f - 0.01f })
        assertTrue(placed.all { it.cy - it.h / 2 >= 4f - 0.01f })
        assertTrue(placed.all { it.cx + it.w / 2 <= 500f - 4f + 0.01f })
        assertTrue(placed.all { it.cy + it.h / 2 <= 400f - 4f + 0.01f })
    }

    @Test
    fun clampedAtRightAndBottom() {
        val placed = FlickGuide.place(FlickGuide.cross(labels, 0), 450f, 360f, 100f, 80f, 500f, 400f, 4f)
        assertTrue(placed.all { it.cx + it.w / 2 <= 500f - 4f + 0.01f })
        assertTrue(placed.all { it.cy + it.h / 2 <= 400f - 4f + 0.01f })
        assertTrue(placed.all { it.cx - it.w / 2 >= 4f - 0.01f })
        assertTrue(placed.all { it.cy - it.h / 2 >= 4f - 0.01f })
    }

    @Test
    fun aboveOffsetLiftsWholeGuideByOneRow() {
        // 上へ1段 (セル高さ分) ずらすと、中央が押したキーの上の段、下セルが押したキーの位置に来る
        val placed = FlickGuide.place(FlickGuide.cross(labels, 0), 300f, 300f, 100f, 80f, 1000f, 1000f, 4f, offsetY = -80f)
        val byLabel = placed.associateBy { it.label }
        assertEquals(220f, byLabel.getValue("あ").cy, 0.01f)
        assertEquals(140f, byLabel.getValue("う").cy, 0.01f)
        assertEquals(300f, byLabel.getValue("お").cy, 0.01f)
        assertEquals(300f, byLabel.getValue("あ").cx, 0.01f)
    }

    @Test
    fun aboveOffsetStillClampedAtTop() {
        // 最上段で上へずらしても、上セルが切れない位置までクランプで戻る
        val placed = FlickGuide.place(FlickGuide.cross(labels, 0), 300f, 50f, 100f, 80f, 500f, 400f, 4f, offsetY = -80f)
        assertTrue(placed.all { it.cy - it.h / 2 >= 4f - 0.01f })
        assertTrue(placed.all { it.cy + it.h / 2 <= 400f - 4f + 0.01f })
        // クランプ後は通常配置 (ずらさない場合) と同じ位置になる
        val plain = FlickGuide.place(FlickGuide.cross(labels, 0), 300f, 50f, 100f, 80f, 500f, 400f, 4f)
        assertEquals(
            plain.associateBy { it.label }.getValue("あ").cy,
            placed.associateBy { it.label }.getValue("あ").cy,
            0.01f,
        )
    }

    @Test
    fun turnBadgesAreSmallAndDiagonal() {
        val cells = listOf(
            FlickGuide.Cell("が", 0f, 0f, selected = true),
            FlickGuide.Cell("゛", 0.72f, -0.72f, selected = false, small = true),
            FlickGuide.Cell("1", -0.72f, 0.72f, selected = false, small = true),
        )
        val placed = FlickGuide.place(cells, 300f, 300f, 100f, 80f, 1000f, 1000f, 4f)
        val badge = placed.single { it.label == "゛" }
        assertEquals(80f * 0.62f, badge.w, 0.01f)
        assertEquals(372f, badge.cx, 0.01f)
        assertEquals(300f - 0.72f * 80f, badge.cy, 0.01f)
    }
}
