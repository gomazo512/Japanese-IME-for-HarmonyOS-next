package com.shunti.japaneseime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 取消キーで直前の確定を未確定 (読み) へ戻す判定 */
class UndoRestoreTest {

    @Test fun storedReadingConditions() {
        assertEquals("かんじ", UndoRestore.storedReading("かんじ", "漢字", privateField = false))
        // かなのまま確定しても読みは保持する (復元先は同じかな)
        assertEquals("かな", UndoRestore.storedReading("かな", "かな", privateField = false))
        assertNull(UndoRestore.storedReading(null, "漢字", privateField = false))      // 部分確定・記号など読み無し
        assertNull(UndoRestore.storedReading("", "漢字", privateField = false))
        assertNull(UndoRestore.storedReading("かんじ", "", privateField = false))
        assertNull(UndoRestore.storedReading("ぱす", "パス", privateField = true))      // private欄は保持しない
    }

    @Test fun untouchedRestored() {
        assertTrue(UndoRestore.isUntouchedRestored("かんじ", "かんじ"))
        assertFalse(UndoRestore.isUntouchedRestored("かんじa", "かんじ"))   // 追記した
        assertFalse(UndoRestore.isUntouchedRestored("かん", "かんじ"))       // 消した
        assertFalse(UndoRestore.isUntouchedRestored("かんじ", null))
        assertFalse(UndoRestore.isUntouchedRestored("", null))
    }

    @Test fun idleActions() {
        // 読みのある確定は未確定へ復元、読みの無い確定は削除のみ
        assertEquals(UndoRestore.Action.RESTORE_READING, UndoRestore.action(true, true, false, 0, "かんじ"))
        assertEquals(UndoRestore.Action.DELETE_COMMIT, UndoRestore.action(true, true, false, 0, null))
        assertEquals(UndoRestore.Action.DELETE_COMMIT, UndoRestore.action(true, true, false, 0, ""))
        // 削除・カーソル移動の取消は現行どおり
        assertEquals(UndoRestore.Action.RESTORE_DELETION, UndoRestore.action(true, true, false, 1, null))
        assertEquals(UndoRestore.Action.RESTORE_CURSOR, UndoRestore.action(true, true, false, 2, null))
        assertEquals(UndoRestore.Action.NONE, UndoRestore.action(true, true, false, null, null))
    }

    @Test fun composingActions() {
        // 入力中は消した文字の復元が優先
        assertEquals(UndoRestore.Action.RESTORE_DELETED_CHAR, UndoRestore.action(false, false, true, 0, "かんじ"))
        assertEquals(UndoRestore.Action.RESTORE_DELETED_CHAR, UndoRestore.action(false, false, false, null, null))
        // 復元直後の手付かずの未確定で再度取消: 捨てて前の確定へ遡る
        assertEquals(UndoRestore.Action.DISCARD_RESTORED_THEN_UNDO, UndoRestore.action(false, true, true, 0, "まえ"))
        assertEquals(UndoRestore.Action.DISCARD_RESTORED_THEN_UNDO, UndoRestore.action(false, true, true, 1, null))
        // 前の操作が無ければ捨てない (復元した読みを失わない)
        assertEquals(UndoRestore.Action.NONE, UndoRestore.action(false, true, true, null, null))
        // 編集済み・通常の入力中では何もしない
        assertEquals(UndoRestore.Action.NONE, UndoRestore.action(false, true, false, 0, "かんじ"))
    }
}
