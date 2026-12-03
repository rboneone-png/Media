package com.example.subtitler

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import java.io.File
import java.net.URL
import java.nio.ByteOrder
import java.util.zip.ZipInputStream

enum class AsrLang(val label: String, val modelName: String, val spaced: Boolean) {
    ZH("中文", "vosk-model-small-cn-0.22", false),
    EN("English", "vosk-model-small-en-us-0.15", true),
}

private val hansToHant: android.icu.text.Transliterator? =
    runCatching { android.icu.text.Transliterator.getInstance("Hans-Hant") }.getOrNull()

/** 簡體轉繁體（逐字轉換；系統不支援時原樣回傳）。 */
fun String.toTraditional(): String = hansToHant?.transliterate(this) ?: this

/** 離線語音辨識（Vosk）。首次使用會下載約 40–50 MB 的模型。 */
class Asr(private val context: Context) {
    private val target = 16000

    private suspend fun ensureModel(lang: AsrLang, status: (String) -> Unit): File = withContext(Dispatchers.IO) {
        val dir = File(context.filesDir, "vosk/${lang.modelName}")
        if (File(dir, "am/final.mdl").exists()) return@withContext dir
        status("下載語音模型中…")
        val root = File(context.filesDir, "vosk").apply { mkdirs() }
        dir.deleteRecursively()
        val url = URL("https://alphacephei.com/vosk/models/${lang.modelName}.zip")
        ZipInputStream(url.openStream().buffered()).use { zip ->
            generateSequence { zip.nextEntry }.forEach { e ->
                val f = File(root, e.name)
                require(f.canonicalPath.startsWith(root.canonicalPath)) { "壓縮檔路徑不合法" }
                if (e.isDirectory) f.mkdirs() else { f.parentFile?.mkdirs(); f.outputStream().use { zip.copyTo(it) } }
            }
        }
        check(File(dir, "am/final.mdl").exists()) { "模型解壓失敗" }
        dir
    }

    suspend fun transcribe(
        uri: Uri, lang: AsrLang,
        status: (String) -> Unit, progress: (Int) -> Unit,
    ): List<Subtitle> {
        val modelDir = ensureModel(lang, status)
        return withContext(Dispatchers.IO) {
            status("辨識中…")
            val out = mutableListOf<Subtitle>()
            Model(modelDir.absolutePath).use { model ->
                Recognizer(model, target.toFloat()).use { rec ->
                    rec.setWords(true)
                    decode(uri, progress) { buf, n ->
                        if (rec.acceptWaveForm(buf, n)) out += parse(rec.result, lang)
                    }
                    out += parse(rec.finalResult, lang)
                }
            }
            out
        }
    }

    private fun parse(json: String, lang: AsrLang): List<Subtitle> {
        val words = JSONObject(json).optJSONArray("result") ?: return emptyList()
        val maxWords = if (lang.spaced) 8 else 14
        val res = mutableListOf<Subtitle>()
        var i = 0
        while (i < words.length()) {
            val end = minOf(i + maxWords, words.length())
            val chunk = (i until end).map { words.getJSONObject(it) }
            val raw = chunk.joinToString(if (lang.spaced) " " else "") { it.getString("word") }
            val text = if (lang == AsrLang.ZH) raw.toTraditional() else raw
            res += Subtitle(
                System.nanoTime() + res.size,
                (chunk.first().getDouble("start") * 1000).toLong(),
                (chunk.last().getDouble("end") * 1000).toLong(),
                text,
            )
            i = end
        }
        return res
    }

    /** 解碼影片音軌 → 16 kHz 單聲道 PCM16，分批回呼。 */
    private fun decode(uri: Uri, progress: (Int) -> Unit, onPcm: (ShortArray, Int) -> Unit) {
        val ex = MediaExtractor()
        ex.setDataSource(context, uri, null)
        val track = (0 until ex.trackCount).firstOrNull {
            ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
        } ?: error("影片沒有音軌")
        ex.selectTrack(track)
        val fmt = ex.getTrackFormat(track)
        val durationUs = if (fmt.containsKey(MediaFormat.KEY_DURATION)) fmt.getLong(MediaFormat.KEY_DURATION) else 0L
        val codec = MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME)!!)
        codec.configure(fmt, null, null, 0)
        codec.start()

        var rate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        var channels = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        val chunk = ShortArray(4000)
        var chunkLen = 0
        var nextPos = 0.0
        val info = MediaCodec.BufferInfo()
        var inputDone = false
        var done = false
        try {
            while (!done) {
                if (!inputDone) {
                    val i = codec.dequeueInputBuffer(10_000)
                    if (i >= 0) {
                        val n = ex.readSampleData(codec.getInputBuffer(i)!!, 0)
                        if (n < 0) {
                            codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(i, 0, n, ex.sampleTime, 0)
                            ex.advance()
                        }
                    }
                }
                val o = codec.dequeueOutputBuffer(info, 10_000)
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val f = codec.outputFormat
                    rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                } else if (o >= 0) {
                    val shorts = codec.getOutputBuffer(o)!!.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                    val frames = shorts.remaining() / channels
                    val step = rate.toDouble() / target
                    while (nextPos < frames) {
                        val base = nextPos.toInt() * channels
                        var sum = 0
                        for (c in 0 until channels) sum += shorts.get(base + c)
                        chunk[chunkLen++] = (sum / channels).toShort()
                        if (chunkLen == chunk.size) { onPcm(chunk, chunkLen); chunkLen = 0 }
                        nextPos += step
                    }
                    nextPos -= frames
                    if (durationUs > 0) progress((info.presentationTimeUs * 100 / durationUs).toInt().coerceIn(0, 100))
                    done = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                    codec.releaseOutputBuffer(o, false)
                }
            }
            if (chunkLen > 0) onPcm(chunk, chunkLen)
        } finally {
            codec.stop(); codec.release(); ex.release()
        }
    }
}
