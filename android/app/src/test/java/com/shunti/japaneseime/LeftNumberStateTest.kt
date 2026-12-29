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

    @Test fun toggleDisabledWhileComposing() {
        assertTrue(LeftNumberState.toggled(false, composing = false))
        assertFalse(LeftNumberState.toggled(true, composing = false))
        // 入力中は↔が゛になり押せない (状態は変わらない)
        assertFalse(LeftNumberState.toggled(false, composing = true))
        assertTrue(LeftNumberState.toggled(true, composing = true))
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
        // numericPad ON: かな→英字→数字パッド→かな
        assertEquals(LeftNumberState.CycleMode.ALPHA, LeftNumberState.cycleTarget(LeftNumberState.CycleMode.KANA, true, false))
        assertEquals(LeftNumberState.CycleMode.NUMERIC, LeftNumberState.cycleTarget(LeftNumberState.CycleMode.ALPHA, true, false))
        assertEquals(LeftNumberState.CycleMode.KANA, LeftNumberState.cycleTarget(LeftNumberState.CycleMode.NUMERIC, true, false))
        // numericPad OFF (既定): かな⇔英字の2循環
        assertEquals(LeftNumberState.CycleMode.ALPHA, LeftNumberState.cycleTarget(LeftNumberState.CycleMode.KANA, false, false))
        assertEquals(LeftNumberState.CycleMode.KANA, LeftNumberState.cycleTarget(LeftNumberState.CycleMode.ALPHA, false, false))
    }

    @Test fun cycleQwertyModeKeyIsTwoState() {
        // QWERTYの「あA/Aあ」は数字段を含まない (includeNumeric=false)。
        // numericPad ON・分割時でも英字からかなへ直接戻り、?123配列が出ない (2026-12-29不具合)
        for (numericPad in listOf(true, false)) {
            for (leftNumberActive in listOf(true, false)) {
                assertEquals(
                    LeftNumberState.CycleMode.ALPHA,
                    LeftNumberState.cycleTarget(LeftNumberState.CycleMode.KANA, numericPad, leftNumberActive, includeNumeric = false),
                )
                assertEquals(
                    LeftNumberState.CycleMode.KANA,
                    LeftNumberState.cycleTarget(LeftNumberState.CycleMode.ALPHA, numericPad, leftNumberActive, includeNumeric = false),
                )
                assertEquals(
                    LeftNumberState.CycleMode.KANA,
                    LeftNumberState.cycleTarget(LeftNumberState.CycleMode.NUMERIC, numericPad, leftNumberActive, includeNumeric = false),
                )
            }
        }
    }

    @Test fun cycleIncludesNumericOnlyWithAlphaFlick() {
        // かな側表示の「1」は、英字フリック「A1あ」から数字段へ進めるときだけ
        assertTrue(LeftNumberState.cycleIncludesNumeric(numericPad = true, alphaLayoutQwerty = false))
        assertFalse(LeftNumberState.cycleIncludesNumeric(numericPad = true, alphaLayoutQwerty = true))
        assertFalse(LeftNumberState.cycleIncludesNumeric(numericPad = false, alphaLayoutQwerty = false))
        assertFalse(LeftNumberState.cycleIncludesNumeric(numericPad = false, alphaLayoutQwerty = true))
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
