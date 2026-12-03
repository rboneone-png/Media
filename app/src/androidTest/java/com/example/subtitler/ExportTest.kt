package com.example.subtitler

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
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
import java.nio.ByteBuffer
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

    /** 把影片重新封裝並加上轉向標記，模擬手機拍的直式影片（橫向存檔 + rotation=90）。 */
    private fun withRotation(src: File, degrees: Int): File {
        val out = File(ctx.cacheDir, "rot.mp4").apply { delete() }
        val ex = MediaExtractor().apply { setDataSource(src.absolutePath) }
        val muxer = MediaMuxer(out.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        val idx = HashMap<Int, Int>()
        for (i in 0 until ex.trackCount) { ex.selectTrack(i); idx[i] = muxer.addTrack(ex.getTrackFormat(i)) }
        muxer.setOrientationHint(degrees)
        muxer.start()
        val buf = ByteBuffer.allocate(1 shl 20)
        val info = MediaCodec.BufferInfo()
        while (true) {
            val n = ex.readSampleData(buf, 0)
            if (n < 0) break
            val key = if (ex.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0
            info.set(0, n, ex.sampleTime, key)
            muxer.writeSampleData(idx[ex.sampleTrackIndex]!!, buf, info)
            ex.advance()
        }
        muxer.stop(); muxer.release(); ex.release()
        return out
    }

    @Test
    fun exportOnRotatedPortraitVideoPutsSubtitleAtBottom() {
        val src = withRotation(makeBlueVideo(), 90)
        val subs = listOf(Subtitle(1, 0, 2000, "Test"))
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
            val f = r.getFrameAtTime(1_000_000, MediaMetadataRetriever.OPTION_CLOSEST)!!
            val rot = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)
            r.release()
            var n = 0; var minX = f.width; var maxX = -1; var minY = f.height; var maxY = -1
            for (y in 0 until f.height) for (x in 0 until f.width) {
                val p = f.getPixel(x, y)
                if (Color.red(p) > 200 && Color.green(p) > 200 && Color.blue(p) > 200) {
                    n++; minX = minOf(minX, x); maxX = maxOf(maxX, x); minY = minOf(minY, y); maxY = maxOf(maxY, y)
                }
            }
            val info = "影格 ${f.width}x${f.height} rotation=$rot 白色像素=$n 範圍 x[$minX..$maxX] y[$minY..$maxY]"
            assertTrue("應為直式影格。$info", f.height > f.width)
            assertTrue("直式影片沒有出現字幕。$info", n > 50)
            assertTrue("字幕應在畫面下方。$info", minY > f.height * 6 / 10)
        } finally {
            ctx.contentResolver.delete(outUri, null, null)
        }
    }
}
