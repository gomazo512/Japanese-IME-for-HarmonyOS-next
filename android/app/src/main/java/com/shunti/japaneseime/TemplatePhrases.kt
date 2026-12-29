package com.shunti.japaneseime

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * 定型文 (和之さん指示 2026-12-29、A案)。
 * 単語登録 (読み→変換候補) とは別で、候補・学習・予測・クリップボードには一切出さない。
 * 枠は最大10件で固定し、初回は全て未設定。削除は枠を消さず未設定 (空欄) に戻す。
 * 貼り付け一覧には設定済みだけを名前で出し、未確定文字がある間は開かない。
 * パスワード欄でも使える (和之さん指示)。
 */
object TemplatePhrases {
    const val MAX = 10
    const val NAME_MAX = 20
    const val BODY_MAX = 1000

    data class Entry(val name: String = "", val body: String = "") {
        /** 設定済みか。名前と本文の両方があって初めて貼り付け一覧に出る */
        val isSet: Boolean get() = name.isNotBlank() && body.isNotBlank()
    }

    val EMPTY = Entry()

    /** 常に10枠へそろえる (足りなければ未設定で埋め、多ければ先頭10件) */
    fun normalize(entries: List<Entry>): List<Entry> =
        (entries.take(MAX) + List(MAX) { EMPTY }).take(MAX)

    /** 貼り付け一覧に出す分 (未設定は出さない。枠の順のまま) */
    fun pasteList(entries: List<Entry>): List<Entry> = normalize(entries).filter { it.isSet }

    /** 保存できる形か。できなければ理由 (できたら null)。名前は前後の空白を落として数える */
    fun validate(name: String, body: String): String? = when {
        name.isBlank() -> "名前を入れてください"
        name.trim().length > NAME_MAX -> "名前は${NAME_MAX}文字までです"
        body.isBlank() -> "本文を入れてください"
        body.length > BODY_MAX -> "本文は${BODY_MAX}文字までです"
        else -> null
    }

    /** 保存する形 (名前だけ前後の空白を落とす。本文の改行・空白はそのまま) */
    fun cleaned(name: String, body: String) = Entry(name.trim(), body)

    /** 枠 index を置き換えた10枠 (範囲外はそのまま) */
    fun replaced(entries: List<Entry>, index: Int, entry: Entry): List<Entry> {
        val slots = normalize(entries).toMutableList()
        if (index in slots.indices) slots[index] = entry
        return slots
    }

    /** 枠 index を未設定に戻した10枠 (削除。枠自体は残る) */
    fun cleared(entries: List<Entry>, index: Int): List<Entry> = replaced(entries, index, EMPTY)

    /**
     * 並び替え: 枠 index を delta 方向 (上は -1、下は +1) の隣の枠と入れ替えた10枠。
     * 未設定の枠とも入れ替えられる (設定済みを未設定の向こうへ動かせる)。
     * 端で動けないとき・範囲外はそのまま。貼り付け一覧の順は枠の順なのでそのまま反映される。
     */
    fun moved(entries: List<Entry>, index: Int, delta: Int): List<Entry> {
        val slots = normalize(entries).toMutableList()
        val to = index + delta
        if (index !in slots.indices || to !in slots.indices) return slots
        val tmp = slots[index]
        slots[index] = slots[to]
        slots[to] = tmp
        return slots
    }

    /**
     * 長押しスライドでの並び替え: 枠 from を枠 to の位置へ移し、間の枠をずらした10枠。
     * 未設定の枠も移せる。範囲外・同じ位置はそのまま。
     */
    fun reordered(entries: List<Entry>, from: Int, to: Int): List<Entry> {
        val slots = normalize(entries).toMutableList()
        if (from !in slots.indices || to !in slots.indices || from == to) return slots
        val entry = slots.removeAt(from)
        slots.add(to, entry)
        return slots
    }

    /** 一覧を開いてよいか (未確定文字がないときだけ。パスワード欄かどうかは問わない) */
    fun canOpen(hasUnconfirmed: Boolean): Boolean = !hasUnconfirmed
}

/**
 * 定型文の保存 (filesDir/templates.json)。編集画面 (MainActivity) とキーボード (KkcIme) の
 * 両方から読むため、開くたびにファイルから読み直す (控えを持たない)。
 */
object TemplateStore {
    private fun file(context: Context) = File(context.filesDir, "templates.json")

    @Synchronized
    fun load(context: Context): List<TemplatePhrases.Entry> {
        val f = file(context)
        if (!f.exists()) return TemplatePhrases.normalize(emptyList())
        val entries = runCatching {
            val a = JSONArray(f.readText())
            (0 until a.length()).map { i ->
                val o = a.optJSONObject(i)
                TemplatePhrases.Entry(o?.optString("name").orEmpty(), o?.optString("body").orEmpty())
            }
        }.onFailure {
            // 読めないファイルは上書きで消さず、控えを残して未設定として扱う
            runCatching { f.copyTo(File(f.parentFile, f.name + ".broken"), overwrite = false) }
        }.getOrDefault(emptyList())
        return TemplatePhrases.normalize(entries)
    }

    @Synchronized
    fun save(context: Context, entries: List<TemplatePhrases.Entry>) {
        val a = JSONArray()
        for (e in TemplatePhrases.normalize(entries)) {
            a.put(JSONObject().put("name", e.name).put("body", e.body))
        }
        val f = file(context)
        val tmp = File(f.parentFile, f.name + ".tmp")
        tmp.writeText(a.toString())
        if (!tmp.renameTo(f)) {
            // 置き換えに失敗したら直接書く (古い中身を残さない)
            f.writeText(a.toString())
            tmp.delete()
        }
    }
}
