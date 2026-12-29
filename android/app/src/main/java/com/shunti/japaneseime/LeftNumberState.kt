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

    /**
     * ↔で反転できるか。分割の右かな・左数字キー (左数字ON) のときは未確定時も
     * ↔表示のまま反転できる。両側かな入力 (左数字OFF) のときは従来どおり、
     * 未確定時は↔が゛表示に戻り押せない (和之さん指示 2026-12-29)。
     */
    fun canToggle(composing: Boolean, leftNumberOn: Boolean): Boolean =
        leftNumberOn || !composing

    /** ↔タップ後の状態。両側かな入力の未確定時は無効化して現状維持 */
    fun toggled(current: Boolean, composing: Boolean): Boolean =
        if (canToggle(composing, leftNumberOn = current)) !current else current

    /** kanaLayout変更後の状態。フリック以外では↔の置き場所が無いためリセット */
    fun afterKanaLayoutChange(current: Boolean, kanaLayoutFlick: Boolean): Boolean =
        if (kanaLayoutFlick) current else false

    /**
     * あA1循環の遷移先。設定「あAキーで数字パッドにも切り替える」がONのときは
     * かな→英字→数字段→かな の3状態で、英字の配列 (QWERTY/フリック) によらない。
     * 数字段の実体は分割時は?123配列、非分割時は数字パッド (numericPadReplacedByNumSymbol)。
     * 設定OFFのときは かな⇔英字 の2状態だけ。
     * 左数字が有効な間 (状態ONかつ分割可能) も2状態だけで、数字段へ行かない
     * (左に数字があるため。英字からもかな (左数字) へ直接戻る)。
     */
    fun cycleTarget(current: CycleMode, numericPad: Boolean, leftNumberActive: Boolean): CycleMode =
        if (leftNumberActive) {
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
     * モードキーの表示。設定ONのときは循環に数字段が入るので「1」を書く
     * (かな側 あA1/あa1、英字側 A1あ/a1あ。和之さん指示 2026-12-29)。
     * 設定OFFのときは「1」を書かない (あA/Aあ、GODANは あa)。
     * 分割モードで右かな・左数字キーのとき (左数字が有効な間) は除く:
     * 循環が2状態だけになるので、英字側も含め「1」を書かない (和之さん追加指示 2026-12-29)。
     * [alpha] は英字の字 (フリック・QWERTYは "A"、GODANは "a")。
     */
    fun modeKeyLabel(
        kana: Boolean, numericPad: Boolean, alpha: String = "A", leftNumberActive: Boolean = false,
    ): String {
        val includeNumeric = numericPad && !leftNumberActive
        return when {
            kana && includeNumeric -> "あ${alpha}1"
            kana -> "あ$alpha"
            includeNumeric -> "${alpha}1あ"
            else -> "${alpha}あ"
        }
    }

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
