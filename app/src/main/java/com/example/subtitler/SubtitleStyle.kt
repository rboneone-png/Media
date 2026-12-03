package com.example.subtitler

import android.graphics.Color as AColor
import android.graphics.Typeface
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import java.io.File

enum class SubFont(val label: String, val family: String, val compose: FontFamily) {
    DEFAULT("預設", "sans-serif", FontFamily.Default),
    SERIF("襯線", "serif", FontFamily.Serif),
    MONO("等寬", "monospace", FontFamily.Monospace),
    CURSIVE("手寫", "cursive", FontFamily.Cursive),
}

data class SubtitleStyle(
    val sizeFrac: Float = 0.05f,          // 字高 = 影片高度 × sizeFrac
    val font: SubFont = SubFont.DEFAULT,
    val customFontPath: String? = null,   // 使用者匯入的字型檔，優先於 font
    val bold: Boolean = true,
    val textColor: Int = AColor.WHITE,
    val bgColor: Int = AColor.BLACK,
    val bgAlpha: Float = 0f,              // 0 = 完全透明
    val outline: Boolean = true,
) {
    fun typeface(): Typeface {
        val base = customFontPath?.let { runCatching { Typeface.createFromFile(it) }.getOrNull() }
            ?: Typeface.create(font.family, Typeface.NORMAL)
        return Typeface.create(base, if (bold) Typeface.BOLD else Typeface.NORMAL)
    }

    fun composeFamily(): FontFamily =
        customFontPath?.let { runCatching { FontFamily(Font(File(it))) }.getOrNull() } ?: font.compose
}

private const val PREFS = "subtitle_style"

fun SubtitleStyle.save(context: android.content.Context) {
    context.getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE).edit()
        .putFloat("sizeFrac", sizeFrac)
        .putString("font", font.name)
        .putString("customFontPath", customFontPath)
        .putBoolean("bold", bold)
        .putInt("textColor", textColor)
        .putInt("bgColor", bgColor)
        .putFloat("bgAlpha", bgAlpha)
        .putBoolean("outline", outline)
        .apply()
}

fun loadSubtitleStyle(context: android.content.Context): SubtitleStyle {
    val p = context.getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE)
    val d = SubtitleStyle()
    val fontPath = p.getString("customFontPath", null)?.takeIf { File(it).exists() }
    return SubtitleStyle(
        sizeFrac = p.getFloat("sizeFrac", d.sizeFrac),
        font = SubFont.entries.firstOrNull { it.name == p.getString("font", null) } ?: d.font,
        customFontPath = fontPath,
        bold = p.getBoolean("bold", d.bold),
        textColor = p.getInt("textColor", d.textColor),
        bgColor = p.getInt("bgColor", d.bgColor),
        bgAlpha = p.getFloat("bgAlpha", d.bgAlpha),
        outline = p.getBoolean("outline", d.outline),
    )
}
