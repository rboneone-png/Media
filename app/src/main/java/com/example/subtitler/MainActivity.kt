package com.example.subtitler

import android.content.res.Configuration
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@UnstableApi
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme { Surface(Modifier.fillMaxSize()) { App() } } }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@UnstableApi
@Composable
fun App() {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val saved = remember { ProjectStore.load(ctx) }
    var videoUri by remember { mutableStateOf(saved.first) }
    val subs = remember { mutableStateListOf<Subtitle>().apply { addAll(saved.second) } }
    LaunchedEffect(Unit) {
        if (saved.first == null && saved.second.isNotEmpty())
            Toast.makeText(ctx, "已還原字幕；原影片無法存取，請重新選擇影片", Toast.LENGTH_LONG).show()
    }
    LaunchedEffect(videoUri, subs.toList()) { ProjectStore.save(ctx, videoUri, subs.toList()) }
    var editing by remember { mutableStateOf<Subtitle?>(null) }
    var posMs by remember { mutableLongStateOf(0L) }
    var exportProgress by remember { mutableIntStateOf(-2) } // -2 = 未匯出
    val exporter = remember { Exporter(ctx) }
    val asr = remember { Asr(ctx) }
    var style by remember { mutableStateOf(loadSubtitleStyle(ctx)) }
    LaunchedEffect(style) { style.save(ctx) }
    var showStyle by remember { mutableStateOf(false) }
    var confirmNew by remember { mutableStateOf(false) }
    val pickFont = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let {
            runCatching {
                val name = (ctx.contentResolver.query(it, null, null, null, null)?.use { c ->
                    if (c.moveToFirst()) c.getString(c.getColumnIndexOrThrow(android.provider.OpenableColumns.DISPLAY_NAME)) else null
                } ?: "font.ttf").replace('/', '_')
                val f = java.io.File(ctx.filesDir, "fonts/$name").apply { parentFile?.mkdirs() }
                ctx.contentResolver.openInputStream(it)!!.use { i -> f.outputStream().use { o -> i.copyTo(o) } }
                style = style.copy(customFontPath = f.absolutePath)
            }.onFailure { e -> Toast.makeText(ctx, "匯入字型失敗：${e.message}", Toast.LENGTH_LONG).show() }
        }
    }
    val scope = rememberCoroutineScope()
    var lang by remember { mutableStateOf(AsrLang.ZH) }
    var asrStatus by remember { mutableStateOf<String?>(null) }
    var asrProgress by remember { mutableIntStateOf(0) }

    val player = remember { ExoPlayer.Builder(ctx).build() }
    DisposableEffect(Unit) { onDispose { player.release(); exporter.cancel() } }
    LaunchedEffect(videoUri) {
        videoUri?.let { player.setMediaItem(MediaItem.fromUri(it)); player.prepare() }
    }
    LaunchedEffect(Unit) { while (true) { posMs = player.currentPosition; delay(100) } }
    LaunchedEffect(exportProgress >= -1) {
        while (exportProgress >= -1) { exportProgress = exporter.progress().takeIf { it >= 0 } ?: exportProgress.coerceAtLeast(0); delay(300) }
    }

    val pickVideo = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { it?.let { u -> ProjectStore.keepAccess(ctx, u); videoUri = u } }
    val saveSrt = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/x-subrip")) { uri ->
        uri?.let { ctx.contentResolver.openOutputStream(it)?.use { o -> o.write(subs.toSrt().toByteArray()) } }
    }
    val current = subs.firstOrNull { posMs >= it.startMs && posMs < it.endMs }

    if (confirmNew) AlertDialog(
        onDismissRequest = { confirmNew = false },
        title = { Text("開新專案？") },
        text = { Text("目前的影片與字幕會被清除。") },
        confirmButton = { TextButton(onClick = { subs.clear(); videoUri = null; player.clearMediaItems(); confirmNew = false }) { Text("清除") } },
        dismissButton = { TextButton(onClick = { confirmNew = false }) { Text("取消") } },
    )

    if (showStyle) StyleDialog(
        style, { style = it },
        onImportFont = { pickFont.launch(arrayOf("*/*")) },
        onClose = { showStyle = false },
    )

    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val playerBox: @Composable (Modifier) -> Unit = { mod ->
        BoxWithConstraints(mod) {
            AndroidView(factory = { PlayerView(it).apply { this.player = player } }, modifier = Modifier.fillMaxSize())
            if (current != null) SubtitleText(
                current.text, style, refHeight = maxHeight,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 36.dp, start = 16.dp, end = 16.dp),
            )
        }
    }
    val controls: @Composable ColumnScope.() -> Unit = {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { pickVideo.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)) }) { Text("選擇影片") }
            Button(enabled = videoUri != null, onClick = {
                player.pause()
                editing = Subtitle(System.nanoTime(), posMs, posMs + 2000, "")
            }) { Text("在此新增字幕") }
            OutlinedButton(onClick = { showStyle = true }) { Text("字幕樣式") }
            OutlinedButton(onClick = { confirmNew = true }) { Text("新專案") }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Button(enabled = videoUri != null && asrStatus == null, onClick = {
                player.pause()
                asrStatus = "準備中…"; asrProgress = 0
                scope.launch {
                    runCatching { asr.transcribe(videoUri!!, lang, { asrStatus = it }, { asrProgress = it }) }
                        .onSuccess {
                            subs.addAll(it)
                            Toast.makeText(ctx, if (it.isEmpty()) "沒有辨識到語音" else "已產生 ${it.size} 句字幕", Toast.LENGTH_SHORT).show()
                        }
                        .onFailure { Toast.makeText(ctx, "辨識失敗：${it.message}", Toast.LENGTH_LONG).show() }
                    asrStatus = null
                }
            }) { Text("自動產生字幕") }
            AsrLang.entries.forEach { l ->
                FilterChip(selected = lang == l, onClick = { lang = l }, label = { Text(l.label) }, enabled = asrStatus == null)
            }
        }
        asrStatus?.let {
            Text("$it $asrProgress%", style = MaterialTheme.typography.labelMedium)
            LinearProgressIndicator(progress = { asrProgress / 100f }, modifier = Modifier.fillMaxWidth())
        }
        Text("目前位置 ${formatTime(posMs)}", style = MaterialTheme.typography.labelMedium)

        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            items(subs.sortedBy { it.startMs }, key = { it.id }) { s ->
                Card(onClick = { player.seekTo(s.startMs); editing = s }, modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("${formatTime(s.startMs)} → ${formatTime(s.endMs)}", style = MaterialTheme.typography.labelSmall)
                            Text(s.text)
                        }
                        TextButton(onClick = { subs.remove(s) }) { Text("刪除") }
                    }
                }
            }
        }

        when {
            exportProgress >= -1 -> Column {
                Text("匯出中… ${exportProgress.coerceAtLeast(0)}%")
                LinearProgressIndicator(progress = { exportProgress.coerceAtLeast(0) / 100f }, modifier = Modifier.fillMaxWidth())
            }
            else -> FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(enabled = videoUri != null && subs.isNotEmpty(), onClick = {
                    exportProgress = 0
                    exporter.start(videoUri!!, subs.toList(), style) { r ->
                        exportProgress = -2
                        Toast.makeText(ctx, r.fold({ "已儲存到 Movies/Subtitler" }, { "匯出失敗：${it.message}" }), Toast.LENGTH_LONG).show()
                    }
                }) { Text("匯出影片（燒錄字幕）") }
                OutlinedButton(enabled = subs.isNotEmpty(), onClick = { saveSrt.launch("subtitles.srt") }) { Text("匯出 SRT") }
            }
        }
    }

    if (landscape) Row(
        Modifier.fillMaxSize().safeDrawingPadding().padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        playerBox(Modifier.weight(1f).fillMaxHeight())
        Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp), content = controls)
    } else Column(
        Modifier.fillMaxSize().safeDrawingPadding().padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        playerBox(Modifier.fillMaxWidth().aspectRatio(16f / 9f))
        controls()
    }

    editing?.let { s ->
        var text by remember(s.id) { mutableStateOf(s.text) }
        var start by remember(s.id) { mutableLongStateOf(s.startMs) }
        var end by remember(s.id) { mutableLongStateOf(s.endMs) }
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text("字幕") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(text, { text = it }, label = { Text("內容") })
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("開始 ${formatTime(start)}", Modifier.weight(1f))
                        TextButton(onClick = { start = posMs }) { Text("設為目前") }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("結束 ${formatTime(end)}", Modifier.weight(1f))
                        TextButton(onClick = { end = posMs }) { Text("設為目前") }
                    }
                }
            },
            confirmButton = {
                TextButton(enabled = text.isNotBlank() && end > start, onClick = {
                    val n = s.copy(text = text.trim(), startMs = start, endMs = end)
                    val i = subs.indexOfFirst { it.id == s.id }
                    if (i >= 0) subs[i] = n else subs.add(n)
                    editing = null
                }) { Text("儲存") }
            },
            dismissButton = { TextButton(onClick = { editing = null }) { Text("取消") } },
        )
    }
}
