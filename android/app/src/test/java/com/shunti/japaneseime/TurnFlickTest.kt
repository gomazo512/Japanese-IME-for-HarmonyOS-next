package com.shunti.japaneseime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.ceil
import kotlin.math.hypot

/** 1px = 1dp、フリック感度は既定20dpで合成パスを流す */
class TurnFlickTest {

    private val thresholds = TurnEngine.Thresholds(
        flick = 20f,
        turn = TurnEngine.turnThresholdDp(20f),
        noise = TurnEngine.NOISE_DP,
        keyHeight = 56f,
    )

    private fun root(labels: String, numbers: Boolean = true) = TurnTables.build(labels, numbers = numbers)

    private inner class Stroke(labels: String, numbers: Boolean = true) {
        val engine = TurnEngine(root(labels, numbers)!!, thresholds)
        var x = 0f
        var y = 0f
        var time = 1000L

        init { engine.down(0f, 0f, time) }

        fun to(tx: Float, ty: Float): Stroke {
            val steps = ceil(hypot(tx - x, ty - y) / 2f).toInt().coerceAtLeast(1)
            val sx = x
            val sy = y
            for (i in 1..steps) {
                time += 8
                engine.move(sx + (tx - sx) * i / steps, sy + (ty - sy) * i / steps, time)
            }
            x = tx
            y = ty
            return this
        }

        /** 速い動き (8px/8ms)。中央を素早く通り抜ける ゃ の経路用 */
        fun toFast(tx: Float, ty: Float): Stroke {
            val steps = ceil(hypot(tx - x, ty - y) / 8f).toInt().coerceAtLeast(1)
            val sx = x
            val sy = y
            for (i in 1..steps) {
                time += 8
                engine.move(sx + (tx - sx) * i / steps, sy + (ty - sy) * i / steps, time)
            }
            x = tx
            y = ty
            return this
        }

        fun label(): String = engine.node.label

        fun up(afterMs: Long = 100): String = engine.release(time + afterMs).output
    }

    @Test fun treesBuildForKanaKeys() {
        for (labels in listOf("あいうえお", "かきくけこ", "さしすせそ", "たちつてと", "なにぬねの",
            "はひふへほ", "まみむめも", "や ゆ よ", "らりるれろ", "わをんー〜")) {
            assertNotNull(labels, root(labels))
        }
        // 数字なしでも わ 以外は木がある (わ は数字だけが理由)
        assertNotNull(root("かきくけこ", numbers = false))
    }

    @Test fun tapAndPlainFlicks() {
        assertEquals("か", Stroke("かきくけこ").to(5f, -4f).up())
        assertEquals("き", Stroke("かきくけこ").to(-32f, 0f).up())
        assertEquals("く", Stroke("かきくけこ").to(0f, -32f).up())
        assertEquals("け", Stroke("かきくけこ").to(32f, 0f).up())
        assertEquals("こ", Stroke("かきくけこ").to(0f, 32f).up())
    }

    @Test fun dakutenAndHandakutenTurns() {
        assertEquals("が", Stroke("かきくけこ").to(28f, -28f).up())                    // あ段は右上斜め
        assertEquals("ぎ", Stroke("かきくけこ").to(-32f, 0f).to(-48f, 16f).up())       // い段は左→左下
        assertEquals("ぐ", Stroke("かきくけこ").to(0f, -32f).to(-22f, -32f).up())      // う段は上→左
        assertEquals("げ", Stroke("かきくけこ").to(32f, 0f).to(32f, 22f).up())         // え段は右→下
        assertEquals("ご", Stroke("かきくけこ").to(0f, 32f).to(22f, 54f).up())         // お段は下→右下
        assertEquals("ぱ", Stroke("はひふへほ").to(-28f, -28f).up())                   // 半濁音は左上斜め
        assertEquals("ぁ", Stroke("あいうえお").to(28f, -28f).up())                    // 小書きは濁音の角
    }

    @Test fun youonAndLongVowel() {
        // き の右セル = ゃ、下セル = ょ、上セル = ゅ、その先で「う」。
        // ゃ は中央を素早く通り抜けて右へ抜ける (中央に留まると通常フリック先へ再照準)
        assertEquals("きゃ", Stroke("かきくけこ").to(-32f, 0f).toFast(32f, 0f).up())
        assertEquals("にゃ", Stroke("なにぬねの").to(-32f, 0f).toFast(32f, 0f).up())
        // 中央へ戻らずに曲げれば拗音に届く (に から斜め上)
        assertEquals("にゅ", Stroke("なにぬねの").to(-32f, 0f).to(-16f, -40f).up())
        assertEquals("にょ", Stroke("なにぬねの").to(-32f, 0f).to(-16f, 40f).up())
    }

    @Test fun returnToCenterThenReaims() {
        // な→に→な→ぬ: 中央へ戻ってから上へ出たら拗音セルではなく通常フリック先の ぬ
        assertEquals("ぬ", Stroke("なにぬねの").to(-32f, 0f).to(0f, 0f).to(0f, -32f).up())
        assertEquals("の", Stroke("なにぬねの").to(-32f, 0f).to(0f, 0f).to(0f, 32f).up())
        assertEquals("く", Stroke("かきくけこ").to(-32f, 0f).to(0f, 0f).to(0f, -32f).up())
        assertEquals("こ", Stroke("かきくけこ").to(-32f, 0f).to(0f, 0f).to(0f, 32f).up())
        // 反対向き (水平) も中央に留まってから出れば通常フリック先へ再照準する
        // (な→に→な→ね で にゃ にならない。2026-12-28 実機報告: 水平だけ追従しない。
        //  この Stroke は遅い動きなので中央の滞在が判定時間を超える)
        assertEquals("ね", Stroke("なにぬねの").to(-32f, 0f).to(0f, 0f).to(32f, 0f).up())
        assertEquals("に", Stroke("なにぬねの").to(32f, 0f).to(0f, 0f).to(-32f, 0f).up())
        assertEquals("の", Stroke("なにぬねの").to(0f, -32f).to(0f, 0f).to(0f, 32f).up())
        assertEquals("ぬ", Stroke("なにぬねの").to(0f, 32f).to(0f, 0f).to(0f, -32f).up())
        // 場所で選ぶ印 (連母音「う」・数字) も中央へ戻ったら通常フリック先へ再照準する
        // (な→の→な→ね で のう にならない。2026-12-28 実機報告)
        assertEquals("ね", Stroke("なにぬねの").to(0f, 56f).to(0f, 0f).to(60f, 0f).up())
        assertEquals("ね", Stroke("なにぬねの", numbers = false).to(0f, 56f).to(0f, 0f).to(60f, 0f).up())
        assertEquals("に", Stroke("なにぬねの").to(0f, 56f).to(0f, 0f).to(-60f, 0f).up())   // 数字5にならない
        assertEquals("ね", Stroke("なにぬねの").to(0f, -56f).to(0f, 0f).to(60f, 0f).up())   // ぬうにならない
        assertEquals("け", Stroke("かきくけこ").to(0f, 32f).to(22f, 54f).to(0f, 0f).to(60f, 0f).up())   // ごうにならない
        // 中央へ戻らずに斜めへ曲げれば連母音・数字に届く (従来どおり)
        assertEquals("のう", Stroke("なにぬねの").to(0f, 56f).to(78f, 0f).up())
        assertEquals("5", Stroke("なにぬねの").to(0f, 56f).to(-78f, 0f).up())
        // 途中の選択も水平方向に追従する
        val s3 = Stroke("なにぬねの").to(-60f, 0f)
        assertEquals("に", s3.label())
        s3.to(0f, 0f)
        assertEquals("な", s3.label())
        s3.to(60f, 0f)
        assertEquals("ね", s3.label())
        assertEquals("ね", s3.up())
        // 中央で離せばタップ、第一方向へ戻ればその字
        assertEquals("な", Stroke("なにぬねの").to(-32f, 0f).to(0f, 0f).up())
        assertEquals("に", Stroke("なにぬねの").to(-32f, 0f).to(0f, 0f).to(-32f, 0f).up())
        // 遠くまでフリックしてから中央へ戻し、別の向きへ変える場合も途中の選択が
        // 指に追従する (最初に選んだ文字のままにならない。2026-12-28 実機報告)
        val s = Stroke("なにぬねの").to(-60f, 0f)
        assertEquals("に", s.label())
        s.to(0f, 0f)
        assertEquals("な", s.label())
        s.to(0f, -60f)
        assertEquals("ぬ", s.label())
        assertEquals("ぬ", s.up())
        val s2 = Stroke("なにぬねの").to(60f, 0f).to(0f, 0f).to(0f, -60f)
        assertEquals("ぬ", s2.label())
        assertEquals("ぬ", s2.up())
    }

    @Test fun cellPivotCapKeepsSwitchPoint() {
        // 案2試作 (2026-12-28): にゅ へ行き過ぎても、に へ戻る位置が動かない。
        // 上限なしでは振幅40で y=-24、54で y=-38、80で y=-64 まで戻らないと
        // に へ戻らなかった (ピボットが行き過ぎた分だけ境界がずれていた)
        for (amp in listOf(40f, 54f, 80f)) {
            val s = Stroke("なにぬねの").to(-60f, 0f).to(-60f, -amp)
            assertEquals("amp=$amp", "にゅ", s.label())
            s.to(-60f, -20f)
            assertEquals("amp=$amp", "にゅ", s.label())
            s.to(-60f, -14f)
            assertEquals("amp=$amp", "に", s.label())
            s.to(-60f, 2f)
            assertEquals("amp=$amp", "にょ", s.label())
            // 下側も同じ: 行き過ぎても戻る位置は同じ
            s.to(-60f, amp)
            assertEquals("amp=$amp", "にょ", s.label())
            s.to(-60f, 20f)
            assertEquals("amp=$amp", "にょ", s.label())
            s.to(-60f, 2f)
            assertEquals("amp=$amp", "にょ", s.label())
            s.to(-60f, -2f)
            assertEquals("amp=$amp", "に", s.label())
            s.to(-60f, -18f)
            assertEquals("amp=$amp", "にゅ", s.label())
        }
        // にゅう (ゅ の先の う) は場所で入った ゅ から行き過ぎた後でも届く
        assertEquals("にゅう", Stroke("なにぬねの").to(-32f, 0f).to(-16f, -40f).to(-56f, -56f).up())
        assertEquals("にゅう", Stroke("なにぬねの").to(-32f, 0f).to(-16f, -80f).to(-56f, -96f).up())
        // 濁音角 (ぎ) の区間は上限の対象外: ぎゅ・ぎょ は従来どおり届く
        assertEquals("ぎゅ", Stroke("かきくけこ").to(-32f, 0f).to(-48f, 16f).to(-32f, -40f).up())
        assertEquals("ぎょ", Stroke("かきくけこ").to(-32f, 0f).to(-48f, 16f).to(0f, 56f).up())
        assertEquals("ぐう", Stroke("かきくけこ").to(0f, -32f).to(-22f, -32f).to(40f, 0f).up())
        assertEquals("ごう", Stroke("かきくけこ").to(0f, 32f).to(22f, 54f).to(40f, 0f).up())
    }

    @Test fun turnNumber() {
        // こ の左の場所 = 2 (かキー)。数字オフでは出ない
        val withNum = Stroke("かきくけこ").to(0f, 56f).to(-78f, 0f).up()
        assertEquals("2", withNum)
        val without = Stroke("かきくけこ", numbers = false).to(0f, 56f).to(-78f, 0f).up()
        assertEquals("き", without)   // 数字が無ければ左フリックへの再照準
    }

    @Test fun trimTracker() {
        // 文字キー領域 x=100..300, y=0..200。左の機能キー (x=50) から入る
        val area = TrimTracker.Area(100f, 0f, 300f, 200f)
        val t = TrimTracker(area, TrimTracker.Thresholds(flick = 20f, depth = TrimTracker.depthDp(20f)), 50f, 100f)
        assertFalse(t.armed)
        t.move(105f, 100f)   // 領域に入ったが深さ不足
        assertFalse(t.armed)
        t.move(130f, 100f)   // 深さ・移動量とも足りる
        assertTrue(t.armed)
        t.move(102f, 100f)   // 戻ると解除 (ヒステリシス込み)
        assertFalse(t.armed)
        assertEquals(10f, TrimTracker.depthDp(20f), 0.001f)
        assertEquals(6f, TrimTracker.depthDp(6f), 0.001f)
        assertEquals(14f, TrimTracker.depthDp(40f), 0.001f)
    }

    @Test fun noTreeForPunct() {
        assertNull(root("、。？！…", numbers = false))
    }
}
