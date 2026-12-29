package com.shunti.japaneseime

/**
 * 左数字モードの状態遷移と判定 (純粋関数。設計: shunti-left-number-design-20261227)。
 * 分割かなフリックの左3列を数字表に差し替える。状態はセッション内のみで永続化しない。
 */
object LeftNumberState {

    /** あA1循環の現在位置 */
    enum class CycleMode { KANA, ALPHA, NUMERIC }

    /**
     * 左数字を表示するか。分割が有効で、かなフリック表示中のときだけ。
     * 分割を切る・カバー画面・片手・フローティングでは表示だけ通常に戻り、状態は保持する。
     */
    fun visible(splitEligible: Boolean, hiragana: Boolean, subKana: Boolean, kanaLayoutFlick: Boolean): Boolean =
        splitEligible && hiragana && subKana && kanaLayoutFlick

    /** ↔で反転できるか。入力中 (未確定・候補選択・文節) は↔が゛表示になり押せない */
    fun canToggle(composing: Boolean): Boolean = !composing

    /** ↔タップ後の状態。入力中は無効化して現状維持 */
    fun toggled(current: Boolean, composing: Boolean): Boolean =
        if (canToggle(composing)) !current else current

    /** kanaLayout変更後の状態。フリック以外では↔の置き場所が無いためリセット */
    fun afterKanaLayoutChange(current: Boolean, kanaLayoutFlick: Boolean): Boolean =
        if (kanaLayoutFlick) current else false

    /**
     * あA1循環の遷移先。左数字が有効な間 (状態ONかつ分割可能) は かな⇔英字 の2状態だけで、
     * 数字パッドへ行かない。英字からもかな (左数字) へ直接戻る。
     * QWERTYの「あA/Aあ」キーも2状態だけ (includeNumeric=false。数字・記号は専用の?123キーで開くため、
     * Aあで数字段へ進むと表示と食い違う。分割時は数字段の実体が?123配列になり不具合として見えた 2026-12-29)。
     * それ以外は現行循環 (かな→英字→数字パッドは設定ONのときだけ→かな)。
     */
    fun cycleTarget(
        current: CycleMode, numericPad: Boolean, leftNumberActive: Boolean, includeNumeric: Boolean = true,
    ): CycleMode =
        if (leftNumberActive || !includeNumeric) {
            when (current) {
                CycleMode.KANA -> CycleMode.ALPHA
                CycleMode.ALPHA, CycleMode.NUMERIC -> CycleMode.KANA
            }
        } else {
            when (current) {
                CycleMode.KANA -> CycleMode.ALPHA
                CycleMode.ALPHA -> if (numericPad) CycleMode.NUMERIC else CycleMode.KANA
                CycleMode.NUMERIC -> CycleMode.KANA
            }
        }

    /**
     * かな側のモードキー表示に「1」を含めるか (あA1/あa1)。数字段へ進むのは英字フリック画面の
     * 「A1あ」からだけなので、英字がQWERTY (「Aあ」でかなへ直接戻る) のときは循環に数字段が無く、
     * 表示も「あA/あa」にする (表示と遷移の一致、2026-12-29)。
     */
    fun cycleIncludesNumeric(numericPad: Boolean, alphaLayoutQwerty: Boolean): Boolean =
        numericPad && !alphaLayoutQwerty

    /**
     * 数字パッドを ?123 の数字・記号配列に置き換えるか。分割が効く画面では数字パッド
     * (左右に同じ数字が重複する形) を出さず ?123 配列に切り替える (和之さん指示 2026-12-29)。
     * 非分割 (カバー画面・片手・フローティング・分割OFF) では従来の数字パッド。
     */
    fun numericPadReplacedByNumSymbol(splitEligible: Boolean): Boolean = splitEligible

    /**
     * 左ブロック入力を直接確定へ落とすか。通常欄では未確定化し、右ブロックのかなと
     * 同じ1つの未確定としてたまる。数値・電話・日時欄、パスワード欄、TYPE_NULL欄では直接確定。
     */
    fun directCommit(numericField: Boolean, passwordField: Boolean, typeNullField: Boolean): Boolean =
        numericField || passwordField || typeNullField
}
