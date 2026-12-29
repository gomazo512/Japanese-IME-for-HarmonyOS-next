package com.shunti.japaneseime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 左数字モードの状態遷移・表示条件・循環・直接確定条件 (設計 shunti-left-number-design-20261227 の7節) */
class LeftNumberStateTest {

    @Test fun visibleMatrix() {
        // 分割有効 × かな × subMode KANA × フリック のときだけ表示
        assertTrue(LeftNumberState.visible(true, true, true, true))
        assertFalse(LeftNumberState.visible(false, true, true, true))   // 分割OFF・カバー画面・片手・フローティング
        assertFalse(LeftNumberState.visible(true, false, true, true))   // 英字表示中
        assertFalse(LeftNumberState.visible(true, true, false, true))   // 数字パッド・パレット・メニュー
        assertFalse(LeftNumberState.visible(true, true, true, false))   // kanaLayout QWERTY/GODAN
    }

    @Test fun toggleWhileComposingOnlyFromLeftNumber() {
        assertTrue(LeftNumberState.toggled(false, composing = false))
        assertFalse(LeftNumberState.toggled(true, composing = false))
        // 両側かな入力 (左数字OFF) の未確定時は従来どおり↔が゛に戻り押せない
        assertFalse(LeftNumberState.toggled(false, composing = true))
        // 分割の右かな・左数字キー (左数字ON) のときだけ未確定時も↔で反転できる
        assertFalse(LeftNumberState.toggled(true, composing = true))
        assertFalse(LeftNumberState.canToggle(composing = true, leftNumberOn = false))
        assertTrue(LeftNumberState.canToggle(composing = true, leftNumberOn = true))
        assertTrue(LeftNumberState.canToggle(composing = false, leftNumberOn = false))
    }

    @Test fun kanaLayoutChangeResets() {
        assertTrue(LeftNumberState.afterKanaLayoutChange(true, kanaLayoutFlick = true))
        assertFalse(LeftNumberState.afterKanaLayoutChange(true, kanaLayoutFlick = false))
        assertFalse(LeftNumberState.afterKanaLayoutChange(false, kanaLayoutFlick = true))
    }

    @Test fun cycleTwoStateWhileLeftNumberActive() {
        for (numericPad in listOf(true, false)) {
            assertEquals(
                LeftNumberState.CycleMode.ALPHA,
                LeftNumberState.cycleTarget(LeftNumberState.CycleMode.KANA, numericPad, leftNumberActive = true),
            )
            // 英字から数字パッドを経由せず、かな (左数字) へ直接戻る
            assertEquals(
                LeftNumberState.CycleMode.KANA,
                LeftNumberState.cycleTarget(LeftNumberState.CycleMode.ALPHA, numericPad, leftNumberActive = true),
            )
            assertEquals(
                LeftNumberState.CycleMode.KANA,
                LeftNumberState.cycleTarget(LeftNumberState.CycleMode.NUMERIC, numericPad, leftNumberActive = true),
            )
        }
    }

    @Test fun cycleNormalWhenInactive() {
        // numericPad ON: かな→英字→数字段 (分割時は?123配列、非分割時は数字パッド) →かな
        assertEquals(LeftNumberState.CycleMode.ALPHA, LeftNumberState.cycleTarget(LeftNumberState.CycleMode.KANA, true, false))
        assertEquals(LeftNumberState.CycleMode.NUMERIC, LeftNumberState.cycleTarget(LeftNumberState.CycleMode.ALPHA, true, false))
        assertEquals(LeftNumberState.CycleMode.KANA, LeftNumberState.cycleTarget(LeftNumberState.CycleMode.NUMERIC, true, false))
        // numericPad OFF (既定): かな⇔英字の2循環
        assertEquals(LeftNumberState.CycleMode.ALPHA, LeftNumberState.cycleTarget(LeftNumberState.CycleMode.KANA, false, false))
        assertEquals(LeftNumberState.CycleMode.KANA, LeftNumberState.cycleTarget(LeftNumberState.CycleMode.ALPHA, false, false))
    }

    @Test fun modeKeyLabelShowsOneOnlyWhenSettingOn() {
        // 設定ON: あA1/A1あ 表示で、トグルで数字段 (分割時は?123配列) へ進む (和之さん指示 2026-12-29)。
        // 英字の配列 (QWERTY/フリック) によらず同じ表示・同じ循環
        assertEquals("あA1", LeftNumberState.modeKeyLabel(kana = true, numericPad = true))
        assertEquals("A1あ", LeftNumberState.modeKeyLabel(kana = false, numericPad = true))
        // 設定OFF: 1を書かず、かな⇔英字の2状態
        assertEquals("あA", LeftNumberState.modeKeyLabel(kana = true, numericPad = false))
        assertEquals("Aあ", LeftNumberState.modeKeyLabel(kana = false, numericPad = false))
        // GODANは英字が小文字
        assertEquals("あa1", LeftNumberState.modeKeyLabel(kana = true, numericPad = true, alpha = "a"))
        assertEquals("あa", LeftNumberState.modeKeyLabel(kana = true, numericPad = false, alpha = "a"))
        // 分割モードで右かな・左数字キーのときは除く: 設定ONでも 1 を書かず2状態
        // (英字へ切り替えた後も左数字の状態が残る間は同じ。和之さん追加指示 2026-12-29)
        assertEquals("あA", LeftNumberState.modeKeyLabel(kana = true, numericPad = true, leftNumberActive = true))
        assertEquals("Aあ", LeftNumberState.modeKeyLabel(kana = false, numericPad = true, leftNumberActive = true))
    }

    @Test fun numericPadReplacedOnlyWhenSplit() {
        // 分割が効く画面では数字パッドを出さず?123配列へ (和之さん指示 2026-12-29)
        assertTrue(LeftNumberState.numericPadReplacedByNumSymbol(splitEligible = true))
        // 非分割 (カバー画面・片手・フローティング・分割OFF) は従来の数字パッド
        assertFalse(LeftNumberState.numericPadReplacedByNumSymbol(splitEligible = false))
    }

    @Test fun directCommitConditions() {
        assertFalse(LeftNumberState.directCommit(numericField = false, passwordField = false, typeNullField = false))
        assertTrue(LeftNumberState.directCommit(numericField = true, passwordField = false, typeNullField = false))
        assertTrue(LeftNumberState.directCommit(numericField = false, passwordField = true, typeNullField = false))
        assertTrue(LeftNumberState.directCommit(numericField = false, passwordField = false, typeNullField = true))
    }
}
