package com.example.subtitler

data class Subtitle(
    val id: Long,
    val startMs: Long,
    val endMs: Long,
    val text: String,
)

fun formatTime(ms: Long): String {
    val m = ms / 60000
    val s = (ms / 1000) % 60
    val t = (ms % 1000) / 100
    return "%02d:%02d.%d".format(m, s, t)
}

private fun srtTime(ms: Long): String =
    "%02d:%02d:%02d,%03d".format(ms / 3600000, (ms / 60000) % 60, (ms / 1000) % 60, ms % 1000)

fun List<Subtitle>.toSrt(): String =
    sortedBy { it.startMs }.withIndex().joinToString("\n") { (i, s) ->
        "${i + 1}\n${srtTime(s.startMs)} --> ${srtTime(s.endMs)}\n${s.text}\n"
    }
