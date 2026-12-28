package com.shunti.japaneseime

/**
 * 候補帯の貼り付けチップの見せ方 (純粋関数)。
 * Gboard のようにピル型チップで出し、「貼り付け」の字は付けない。
 * スクリーンショット等の画像・動画は見本 (サムネイル) と名前、
 * 文はクリップボードのアイコンと冒頭の文、見本の無いものもアイコンと名前。
 */
object ClipChip {
    /** 見本付きで出すか。kind: 1 画像・2 動画で、見本があるときだけ */
    fun showsThumbnail(kind: Int, hasThumb: Boolean): Boolean =
        (kind == 1 || kind == 2) && hasThumb

    /** クリップボードのアイコン付きで出すか (見本付き以外すべて) */
    fun showsIcon(kind: Int, hasThumb: Boolean): Boolean = !showsThumbnail(kind, hasThumb)

    /** チップの字。見本・アイコンが付くので「貼り付け」の前置きは付けず、中身だけ */
    fun label(preview: String): String = preview

    /** 見本の一辺 (dp)。候補帯の行高に収め、行が高くても大きくしすぎない */
    fun thumbDp(rowDp: Int): Int = (rowDp - 16).coerceIn(18, 32)
}
