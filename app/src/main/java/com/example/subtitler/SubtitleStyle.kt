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
