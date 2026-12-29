package com.shunti.japaneseime

import android.content.Context
import android.graphics.Typeface
import android.graphics.fonts.Font
import android.graphics.fonts.FontFamily
import android.os.Build
import java.io.File

/**
 * キーボード・候補の字のフォント。標準は同梱の 2 本 (HarmonyOS 版の JpFont.ets と同じ。
 * tools/build_ud_font.py で作る): 本体は BIZ UDP ゴシック (ユニバーサルデザインのフォント。
 * シ/ツ・ば/ぱ が見分けやすい)、BIZ UDP ゴシックに無いまれな漢字 (約 1,800 字) は
 * それだけを切り出した Noto Sans JP で補う。端末のフォントに任せると、中国語の端末では
 * 漢字が中国語の字形になる。絵文字・変体仮名など 2 本のどちらにも無い字は端末のフォントで出す。
 *
 * 設定「テーマとフォント」で明朝・セリフ / 等幅 / ファイルから選んだフォント (TTF・OTF) にも
 * 替えられる ([get] は設定どおり、[standard] は常に標準)。設定画面自体は、選んだフォントが
 * 読めなくても操作できるよう標準のままにし、見本文字だけ設定どおりに描く。
 * カスタムフォントで足りない字は、同梱フォント→端末フォントの順で補う (Android 10 以降)。
 */
object JpFont {
    private const val UD = "font/BIZUDPGothic-Regular.ttf"
    private const val FALLBACK = "font/NotoSansJP-Fallback.ttf"

    /** ファイルから選んだフォントの写し。元のファイルが消えても使えるようアプリ内へ写す */
    const val CUSTOM_FILE = "custom_font.bin"
    /** 受け付けるフォントファイルの上限 (巨大ファイルで保存領域を圧迫しないため) */
    const val CUSTOM_MAX_BYTES = 32L * 1024 * 1024

    @Volatile private var cachedStandard: Typeface? = null
    @Volatile private var cached: Pair<String, Typeface>? = null

    fun customFile(context: Context): File = File(context.filesDir, CUSTOM_FILE)

    /** いまの設定を表す印。フォント設定やファイルが変わったらキーボードを作り直す判定に使う */
    fun cacheKey(context: Context): String {
        val s = Settings(context)
        val f = customFile(context)
        return "${s.fontChoice}/${f.length()}/${f.lastModified()}"
    }

    /** 設定どおりのフォント (キーボード・候補・見本文字用)。読めなければ標準へ戻す */
    fun get(context: Context): Typeface {
        val key = cacheKey(context)
        cached?.let { if (it.first == key) return it.second }
        return synchronized(this) {
            cached?.let { if (it.first == key) return@synchronized it.second }
            val built = runCatching { buildSelected(context.applicationContext) }
                .getOrElse { e ->
                    android.util.Log.e("shuntiIME", "selected font load failed", e)
                    standard(context)
                }
            built.also { cached = key to it }
        }
    }

    /** 常に標準フォント (設定画面用) */
    fun standard(context: Context): Typeface = cachedStandard ?: synchronized(this) {
        cachedStandard ?: buildStandard(context.applicationContext).also { cachedStandard = it }
    }

    /** 選ばれたファイルがフォントとして読めるか (取り込む前の確認用) */
    fun isValidFontFile(file: File): Boolean = runCatching {
        if (!file.isFile || file.length() == 0L || file.length() > CUSTOM_MAX_BYTES) return false
        // Typeface.createFromFile は壊れたファイルでも例外でなく既定フォントを返すことがあるため、
        // Android 10 以降は Font.Builder の検証 (読めなければ例外) を正とする
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            Font.Builder(file).build()
            true
        } else {
            Typeface.createFromFile(file) != null
        }
    }.getOrDefault(false)

    private fun buildSelected(context: Context): Typeface = when (Settings(context).fontChoice) {
        // 明朝・セリフ / 等幅は端末内蔵の書体を使う (同梱追加なし)。
        // 日本語の字形・等幅の効き方は端末依存で、無い字は端末のフォールバックで出る
        1 -> Typeface.create("serif", Typeface.NORMAL)
        2 -> Typeface.create("monospace", Typeface.NORMAL)
        3 -> buildCustom(context)
        else -> standard(context)
    }

    private fun buildCustom(context: Context): Typeface {
        val file = customFile(context)
        if (!isValidFontFile(file)) return standard(context)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            // Android 9 まで: 補いのフォントを付けられない (無い字は端末のフォント。欠けた字は豆腐の可能性)
            return Typeface.createFromFile(file)
        }
        val assets = context.assets
        return Typeface.CustomFallbackBuilder(FontFamily.Builder(Font.Builder(file).build()).build())
            .addCustomFallback(FontFamily.Builder(Font.Builder(assets, UD).build()).build())
            .addCustomFallback(FontFamily.Builder(Font.Builder(assets, FALLBACK).build()).build())
            .setSystemFallback("sans-serif")
            .build()
    }

    private fun buildStandard(context: Context): Typeface = try {
        val assets = context.assets
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            Typeface.CustomFallbackBuilder(FontFamily.Builder(Font.Builder(assets, UD).build()).build())
                .addCustomFallback(FontFamily.Builder(Font.Builder(assets, FALLBACK).build()).build())
                .setSystemFallback("sans-serif")
                .build()
        } else {
            Typeface.createFromAsset(assets, UD)   // Android 9 まで: 補いの 1 本は付けられない (無い字は端末のフォント)
        }
    } catch (e: Exception) {
        android.util.Log.e("shuntiIME", "JP font load failed", e)
        Typeface.DEFAULT
    }
}
