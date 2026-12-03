package com.example.subtitler

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.io.File

/** 預覽與對話框共用的字幕文字，樣式與匯出時一致。refHeight 為影片顯示高度。 */
@Composable
fun SubtitleText(text: String, style: SubtitleStyle, refHeight: Dp, modifier: Modifier = Modifier) {
    val density = LocalDensity.current
    val family = remember(style.font, style.customFontPath) { style.composeFamily() }
    Text(
        text,
        modifier = modifier
            .background(Color(style.bgColor).copy(alpha = style.bgAlpha))
            .padding(horizontal = 6.dp, vertical = 2.dp),
        color = Color(style.textColor),
        fontSize = with(density) { (refHeight * style.sizeFrac).toSp() },
        fontFamily = family,
        fontWeight = if (style.bold) FontWeight.Bold else FontWeight.Normal,
        textAlign = TextAlign.Center,
        style = if (style.outline) TextStyle(shadow = Shadow(Color.Black, Offset.Zero, 8f)) else TextStyle.Default,
    )
}

private val swatches = listOf(
    0xFFFFFFFF, 0xFFFFEB3B, 0xFF000000, 0xFFF44336, 0xFFFF9800,
    0xFF4CAF50, 0xFF00BCD4, 0xFF2196F3, 0xFFE91E63, 0xFF9E9E9E,
).map { it.toInt() }

@Composable
private fun SwatchRow(selected: Int, onPick: (Int) -> Unit) {
    @OptIn(ExperimentalLayoutApi::class)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        swatches.forEach { c ->
            Box(
                Modifier.size(32.dp).clip(CircleShape).background(Color(c))
                    .border(if (c == selected) 3.dp else 1.dp, if (c == selected) MaterialTheme.colorScheme.primary else Color.Gray, CircleShape)
                    .clickable { onPick(c) }
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StyleDialog(
    style: SubtitleStyle,
    onChange: (SubtitleStyle) -> Unit,
    onImportFont: () -> Unit,
    onClose: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("字幕樣式") },
        confirmButton = { TextButton(onClick = onClose) { Text("完成") } },
        dismissButton = { TextButton(onClick = { onChange(SubtitleStyle()) }) { Text("還原預設") } },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.fillMaxWidth().height(90.dp).background(Color.DarkGray), contentAlignment = Alignment.Center) {
                    SubtitleText("字幕範例 Sample", style, refHeight = 200.dp)
                }

                Text("字體大小 ${(style.sizeFrac * 100).toInt()}%")
                Slider(style.sizeFrac, { onChange(style.copy(sizeFrac = it)) }, valueRange = 0.03f..0.10f)

                Text("字型")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SubFont.entries.forEach { f ->
                        FilterChip(
                            selected = style.customFontPath == null && style.font == f,
                            onClick = { onChange(style.copy(font = f, customFontPath = null)) },
                            label = { Text(f.label) },
                        )
                    }
                    style.customFontPath?.let {
                        FilterChip(selected = true, onClick = {}, label = { Text(File(it).name) })
                    }
                }
                OutlinedButton(onClick = onImportFont) { Text("匯入字型檔（.ttf / .otf）") }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("粗體", Modifier.weight(1f))
                    Switch(style.bold, { onChange(style.copy(bold = it)) })
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("文字外框", Modifier.weight(1f))
                    Switch(style.outline, { onChange(style.copy(outline = it)) })
                }

                Text("文字顏色")
                SwatchRow(style.textColor) { onChange(style.copy(textColor = it)) }

                Text("背景顏色")
                SwatchRow(style.bgColor) { onChange(style.copy(bgColor = it)) }
                Text("背景不透明度 ${(style.bgAlpha * 100).toInt()}%（0% = 透明）")
                Slider(style.bgAlpha, { onChange(style.copy(bgAlpha = it)) }, valueRange = 0f..1f)
            }
        },
    )
}
