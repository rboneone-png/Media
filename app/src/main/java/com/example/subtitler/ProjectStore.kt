package com.example.subtitler

import android.content.Context
import android.content.Intent
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** 單一專案自動存檔：影片位置 + 全部字幕，存在 App 內部 project.json。 */
object ProjectStore {
    private fun file(c: Context) = File(c.filesDir, "project.json")

    fun save(c: Context, video: Uri?, subs: List<Subtitle>) {
        val arr = JSONArray()
        subs.forEach {
            arr.put(JSONObject().put("id", it.id).put("start", it.startMs).put("end", it.endMs).put("text", it.text))
        }
        val json = JSONObject().put("video", video?.toString()).put("subs", arr)
        val tmp = File(c.filesDir, "project.json.tmp")
        tmp.writeText(json.toString())
        tmp.renameTo(file(c))
    }

    /** 回傳 (影片 Uri 或 null, 字幕)。影片無法再存取時 Uri 為 null，字幕仍保留。 */
    fun load(c: Context): Pair<Uri?, List<Subtitle>> = runCatching {
        val j = JSONObject(file(c).readText())
        val arr = j.getJSONArray("subs")
        val subs = (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            Subtitle(o.getLong("id"), o.getLong("start"), o.getLong("end"), o.getString("text"))
        }
        val uri = j.optString("video").takeIf { it.isNotEmpty() && it != "null" }?.let(Uri::parse)
            ?.takeIf { u -> runCatching { c.contentResolver.openAssetFileDescriptor(u, "r")?.close(); true }.getOrDefault(false) }
        uri to subs
    }.getOrDefault(null to emptyList())

    fun keepAccess(c: Context, uri: Uri) {
        runCatching { c.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
    }
}
