package com.shunti.japaneseime

/**
 * 取消キーで直前の確定を未確定 (読み) へ戻す判定 (純粋関数)。
 * Mozkey の確定取り消しと同じ型: 確定文字を消すだけでなく、読みを未確定として復元する。
 * 削除・カーソル移動の取消は現行どおりで、読み復元の対象は「読みを保持した確定」だけ。
 */
object UndoRestore {

    /** 取消キー1回で何をするか */
    enum class Action {
        /** 入力中に消した1文字を戻す (現行) */
        RESTORE_DELETED_CHAR,
        /** 確定文字を消して読みを未確定へ復元する */
        RESTORE_READING,
        /** 確定文字を消すだけ (読みが無い確定: 記号・貼り付け・英字直接入力など) */
        DELETE_COMMIT,
        /** 消した文字を入れ直す (現行) */
        RESTORE_DELETION,
        /** カーソルを元の位置へ戻す (現行) */
        RESTORE_CURSOR,
        /** 復元した未確定を捨てて、さらに前の操作を取り消す (複数回取消の連鎖) */
        DISCARD_RESTORED_THEN_UNDO,
        /** 何もしない */
        NONE,
    }

    /**
     * 確定時に保持する読み。読みが空・確定文字が空なら保持しない。
     * パスワード等の private 欄では読みを保持しない (取消は削除のみ。学習もしない欄のため)。
     */
    fun storedReading(reading: String?, text: String, privateField: Boolean): String? =
        reading?.takeIf { it.isNotEmpty() && text.isNotEmpty() && !privateField }

    /** 復元した未確定が、復元直後から手付かずか (編集されたら連鎖取消の対象にしない) */
    fun isUntouchedRestored(composingText: String, restoredReading: String?): Boolean =
        restoredReading != null && composingText == restoredReading

    /**
     * 取消の動作を決める。
     * kind: 0 入れた・1 消した・2 カーソル移動 (HostOp と同じ)。nextKind が null なら取り消す操作が無い。
     * 入力中は、消した文字の復元を優先する。復元直後の未確定が手付かずで、消した文字も無ければ、
     * その未確定を捨てて前の操作へ進む (確定を何回も遡れる)。編集済みの未確定では何もしない。
     */
    fun action(
        idle: Boolean,
        composingUndoEmpty: Boolean,
        untouchedRestored: Boolean,
        nextKind: Int?,
        nextReading: String?,
    ): Action {
        if (!idle) {
            return when {
                !composingUndoEmpty -> Action.RESTORE_DELETED_CHAR
                untouchedRestored && nextKind != null -> Action.DISCARD_RESTORED_THEN_UNDO
                else -> Action.NONE
            }
        }
        return when (nextKind) {
            0 -> if (nextReading.isNullOrEmpty()) Action.DELETE_COMMIT else Action.RESTORE_READING
            1 -> Action.RESTORE_DELETION
            2 -> Action.RESTORE_CURSOR
            else -> Action.NONE
        }
    }
}
