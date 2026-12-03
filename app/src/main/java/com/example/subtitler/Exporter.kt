package com.example.subtitler

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.media3.common.MediaItem
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.Effect
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.TextureOverlay
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.OverlaySettings
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import java.io.File

/** 依播放時間回傳對應字幕點陣圖，由 Transformer 燒錄進影片。 */
@UnstableApi
private class SubtitleOverlay(
    private val subs: List<Subtitle>,
    private val videoW: Int,
    private val videoH: Int,
    private val subStyle: SubtitleStyle,
) : BitmapOverlay() {
    private val empty = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
    private var lastText: String? = null
    private var lastBitmap: Bitmap = empty
    private val settings = OverlaySettings.Builder()
        .setOverlayFrameAnchor(0f, -1f)       // 以字幕圖的底邊為錨點
        .setBackgroundFrameAnchor(0f, -0.92f) // 貼近畫面底部
        .build()

    override fun getBitmap(presentationTimeUs: Long): Bitmap {
        val ms = presentationTimeUs / 1000
        val text = subs.firstOrNull { ms >= it.startMs && ms < it.endMs }?.text ?: return empty
        if (text == lastText) return lastBitmap
        lastText = text
        lastBitmap = render(text)
        return lastBitmap
    }

    override fun getOverlaySettings(presentationTimeUs: Long) = settings

    private fun render(text: String): Bitmap {
        val textSize = videoH * subStyle.sizeFrac
        val tf = subStyle.typeface()
        val fill = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = subStyle.textColor; this.textSize = textSize; typeface = tf
        }
        val stroke = TextPaint(fill).apply {
            color = Color.BLACK; this.style = Paint.Style.STROKE; strokeWidth = textSize * 0.15f
        }
        val w = (videoW * 0.9f).toInt()
        fun layout(p: TextPaint) = StaticLayout.Builder.obtain(text, 0, text.length, p, w)
            .setAlignment(Layout.Alignment.ALIGN_CENTER).build()
        val l2 = layout(fill)
        val pad = (textSize * 0.3f).toInt()
        val bmp = Bitmap.createBitmap(videoW, minOf(videoH, l2.height + pad * 2), Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        if (subStyle.bgAlpha > 0f) {
            val maxLine = (0 until l2.lineCount).maxOf { l2.getLineWidth(it) }
            val bg = Paint().apply { color = subStyle.bgColor; alpha = (subStyle.bgAlpha * 255).toInt() }
            c.drawRoundRect(
                (videoW - maxLine) / 2f - pad, 0f, (videoW + maxLine) / 2f + pad, bmp.height.toFloat(),
                pad.toFloat(), pad.toFloat(), bg,
            )
        }
        c.translate((videoW - w) / 2f, pad.toFloat())
        if (subStyle.outline) layout(stroke).draw(c)
        l2.draw(c)
        return bmp
    }
}

@UnstableApi
class Exporter(private val context: Context) {
    private var transformer: Transformer? = null
    private val holder = ProgressHolder()

    /** 0..100，尚無法取得時回傳 -1。需在主執行緒呼叫。 */
    fun progress(): Int {
        val t = transformer ?: return -1
        return if (t.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) holder.progress else -1
    }

    fun cancel() { transformer?.cancel(); transformer = null }

    /** 需在主執行緒呼叫。 */
    fun start(uri: Uri, subs: List<Subtitle>, style: SubtitleStyle, onDone: (Result<Uri>) -> Unit) {
        val (w, h) = displaySize(uri)
        val overlay = SubtitleOverlay(subs, w, h, style)
        val item = EditedMediaItem.Builder(MediaItem.fromUri(uri))
            .setEffects(Effects(listOf<AudioProcessor>(), listOf<Effect>(OverlayEffect(listOf<TextureOverlay>(overlay)))))
            .build()
        val out = File(context.cacheDir, "subtitled_${System.currentTimeMillis()}.mp4")
        val t = Transformer.Builder(context)
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                    transformer = null
                    onDone(runCatching { saveToMovies(out) })
                }
                override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                    transformer = null
                    onDone(Result.failure(exportException))
                }
            })
            .build()
        transformer = t
        t.start(item, out.absolutePath)
    }

    private fun displaySize(uri: Uri): Pair<Int, Int> {
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(context, uri)
            val w = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toInt() ?: 1280
            val h = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toInt() ?: 720
            val rot = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toInt() ?: 0
            return if (rot == 90 || rot == 270) h to w else w to h
        } finally { r.release() }
    }

    private fun saveToMovies(file: File): Uri {
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, file.name)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/Subtitler")
        }
        val resolver = context.contentResolver
        val dest = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
            ?: error("無法建立輸出檔")
        resolver.openOutputStream(dest)!!.use { o -> file.inputStream().use { it.copyTo(o) } }
        file.delete()
        return dest
    }
}
