package com.example.subtitler

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@OptIn(UnstableApi::class)
class ExportTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val ctx: Context = inst.targetContext

    /** 以純藍圖片產生 3 秒、640x360 的測試影片（不需要內建影片檔）。 */
    private fun makeBlueVideo(): File {
        val png = File(ctx.cacheDir, "blue.png")
        val bmp = Bitmap.createBitmap(640, 360, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLUE) }
        png.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val out = File(ctx.cacheDir, "blue.mp4").apply { delete() }
        val latch = CountDownLatch(1)
        var error: Throwable? = null
        inst.runOnMainSync {
            val item = EditedMediaItem.Builder(
                MediaItem.Builder().setUri(Uri.fromFile(png)).setMimeType(MimeTypes.IMAGE_PNG).build()
            ).setDurationUs(3_000_000).setFrameRate(30).build()
            Transformer.Builder(ctx).addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) = latch.countDown()
                override fun onError(composition: Composition, exportResult: ExportResult, e: ExportException) {
                    error = e; latch.countDown()
                }
            }).build().start(item, out.absolutePath)
        }
        assertTrue("產生測試影片逾時", latch.await(120, TimeUnit.SECONDS))
        error?.let { throw AssertionError("產生測試影片失敗", it) }
        return out
    }

    /** 影格底部區域中接近白色的像素數量。 */
    private fun whitePixelsAtBottom(r: MediaMetadataRetriever, timeMs: Long): Int {
        val f = r.getFrameAtTime(timeMs * 1000, MediaMetadataRetriever.OPTION_CLOSEST)
            ?: throw AssertionError("取不到 ${timeMs}ms 的影格")
        var n = 0
        for (y in f.height * 6 / 10 until f.height) for (x in 0 until f.width) {
            val p = f.getPixel(x, y)
            if (Color.red(p) > 200 && Color.green(p) > 200 && Color.blue(p) > 200) n++
        }
        return n
    }

    @Test
    fun exportBurnsSubtitleOnlyDuringItsTimeRange() {
        val src = makeBlueVideo()
        val subs = listOf(Subtitle(1, 0, 2000, "Test 字幕"))
        val style = SubtitleStyle(sizeFrac = 0.12f, textColor = Color.WHITE, bgAlpha = 0f, outline = true)

        val latch = CountDownLatch(1)
        var result: Result<Uri>? = null
        inst.runOnMainSync {
            Exporter(ctx).start(Uri.fromFile(src), subs, style) { result = it; latch.countDown() }
        }
        assertTrue("匯出逾時", latch.await(180, TimeUnit.SECONDS))
        val outUri = result!!.getOrElse { throw AssertionError("匯出失敗", it) }

        try {
            val r = MediaMetadataRetriever()
            r.setDataSource(ctx, outUri)
            val duration = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong()
            assertTrue("影片長度異常：$duration ms", duration in 2500..3500)

            val during = whitePixelsAtBottom(r, 1000)
            val after = whitePixelsAtBottom(r, 2600)
            r.release()
            assertTrue("字幕時段內應出現白色文字，實際白色像素 $during", during > 50)
            assertEquals("字幕結束後不應有白色文字", 0, after)
        } finally {
            ctx.contentResolver.delete(outUri, null, null)
        }
    }
}
