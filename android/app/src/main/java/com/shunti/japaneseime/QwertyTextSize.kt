package com.shunti.japaneseime

/**
 * QWERTY キーの文字サイズ (px)。和之さん提示の Gboard スクリーンショット (2026-12-29) の実測比率に合わせる。
 *
 * Gboard 実測 (キー 138x101px、数字段は 138x93px):
 * - 数字の字形高さ 50.5px = キー高の 0.54 倍
 * - 英小文字の x-height (a・e・o 等) 38px = キー高の 0.38 倍
 * - アセンダ (d・h・l 等) 52px = キー高の 0.51 倍
 * - 下段の複数文字 (?123・日本語) の字形高さ 43〜48px = キー高 (110px) の 0.39〜0.44 倍
 *
 * shunti のフォント (BIZ UDP ゴシック) は字形が em に対して大きい
 * (数字 0.84em・x-height 0.61em・アセンダ 0.86em・漢字 0.95em) ため、
 * 字形高さの比率を合わせる textSize は単字でキー高の約 0.62 倍になる
 * (数字 0.54/0.84=0.65、x-height 0.38/0.61=0.62、アセンダ 0.51/0.86=0.60 の平均)。
 * 数字段と英字段で textSize は同じ (Gboard も段の高さが違っても字の大きさは同じ)。
 *
 * 幅の上限は、狭い画面・フローティングで最も幅の広い字 (m = 0.94em、M = 0.98em) が
 * キーからはみ出さないためのもの。複数文字は字数ぶんの送り幅 (1 字あたり約 0.95em) で
 * キー幅に収まる上限も掛ける (?123 は送り幅 2.92em なので 0.31 倍が上限になる)。
 */
object QwertyTextSize {

    /** [label] を描く textSize。[keyW]・[keyH] は描画するキー矩形の幅・高さ (px) */
    fun forLabel(label: String, keyW: Float, keyH: Float): Float = when {
        label.length <= 1 -> minOf(0.62f * keyH, 0.95f * keyW)
        label.length == 2 -> minOf(0.46f * keyH, 0.44f * keyW)
        else -> minOf(0.46f * keyH, 0.31f * keyW)
    }
}
