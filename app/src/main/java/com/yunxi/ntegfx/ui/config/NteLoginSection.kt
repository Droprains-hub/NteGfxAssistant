package com.yunxi.ntegfx.ui.config

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.yunxi.ntegfx.core.*
import com.yunxi.ntegfx.ui.text.DisplayText as Text
import kotlinx.coroutines.*

@Composable
internal fun NteLoginSection(pkg: String) {
    val context = LocalContext.current
    val store = remember(pkg) { NteLoginMedia(context.applicationContext, pkg) }
    val scope = rememberCoroutineScope()
    var entries by remember { mutableStateOf(emptyList<LoginItem>()) }
    var saved by remember { mutableStateOf<LoginSelection?>(null) }
    var audio by rememberSaveable { mutableStateOf<String?>(null) }
    var video by rememberSaveable { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var choosingVideo by rememberSaveable { mutableStateOf(false) }
    val draft = LoginSelection(audio ?: "-", video ?: "-")
    val idle = !busy && saved != null

    fun operation(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val message = if (e is IllegalArgumentException || e is IllegalStateException)
                    e.message?.takeIf { it.any { c -> c.code > 127 } } ?: "文件不受支持，请换一个文件"
                else "操作失败，请检查格式、文件权限和存储空间"
                Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
            } finally { busy = false }
        }
    }
    fun load() = operation {
        val (items, selection) = withContext(Dispatchers.IO) { store.items() to store.read() }
        entries = items
        saved = selection
        if (audio == null) audio = selection.audio
        if (video == null) video = selection.video
    }
    LaunchedEffect(Unit) { load() }

    fun importFile(kind: LoginKind, uri: Uri?) {
        if (uri == null) return
        operation {
            val (item, all) = withContext(Dispatchers.IO) { store.add(kind, uri) to store.items() }
            entries = all
            if (kind == LoginKind.AUDIO) audio = item.id else {
                video = item.id
                choosingVideo = false
            }
        }
    }
    val musicPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        importFile(LoginKind.AUDIO, it)
    }
    val videoPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        importFile(LoginKind.VIDEO, it)
    }
    fun apply(selection: LoginSelection) = operation {
        withContext(Dispatchers.IO) { store.apply(selection) }
        audio = selection.audio
        video = selection.video
        saved = selection
        choosingVideo = false
    }

    Column {
        val tracks = entries.filter { it.kind == LoginKind.AUDIO }.map { it.id to it.title }
        val clips = entries.filter { it.kind == LoginKind.VIDEO }.map { it.id to it.title }
        SwitchRow("自定义登录音乐", draft.audio != "-", idle, {
            val first = saved?.audio?.takeUnless { it == "-" } ?: tracks.firstOrNull()?.first
            if (it && first == null) musicPicker.launch(arrayOf("audio/*"))
            else audio = if (it) first else "-"
        }, null)
        if (draft.audio != "-") LoginChoiceRow(tracks, draft.audio, idle, {
            audio = it
        }) { musicPicker.launch(arrayOf("audio/*")) }
        SwitchRow("自定义登录视频", choosingVideo || draft.video != "-", idle, {
            video = if (it) saved?.video ?: "-" else "-"
            choosingVideo = it && video == "-"
        }, null)
        if (choosingVideo || draft.video != "-") {
            LoginChoiceRow(clips, draft.video, idle, { video = it; choosingVideo = false }) {
                videoPicker.launch(arrayOf("video/*"))
            }
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (saved == null) TextButton(onClick = { load() }, enabled = !busy) { Text("重新读取") }
            else TextButton(onClick = { apply(LoginSelection()) },
                enabled = idle && (choosingVideo || !draft.original || saved?.original == false)) { Text("恢复原版") }
            Spacer(Modifier.weight(1f))
            FilledTonalButton(onClick = { apply(draft) }, enabled = idle && draft != saved) {
                Text("应用")
            }
        }
    }
}

@Composable
private fun LoginChoiceRow(choices: List<Pair<String, String>>, selected: String, idle: Boolean,
                           select: (String) -> Unit, pick: () -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) {
            Row(Modifier.fillMaxWidth().clickable(enabled = idle && choices.isNotEmpty()) { expanded = true }
                .heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(if (selected == "-") "空" else choices.find { it.first == selected }?.second ?: "文件缺失，请重新导入",
                    Modifier.weight(1f, fill = false), color = MaterialTheme.colorScheme.primary,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (choices.isNotEmpty()) Icon(Icons.Filled.KeyboardArrowDown, null, tint = MaterialTheme.colorScheme.primary)
            }
            DropdownMenu(expanded = expanded && idle, onDismissRequest = { expanded = false }) {
                choices.forEach { (id, title) ->
                    DropdownMenuItem(text = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        trailingIcon = { if (selected == id) Icon(Icons.Filled.Check, null) },
                        onClick = { expanded = false; select(id) })
                }
            }
        }
        TextButton(onClick = pick, enabled = idle) {
            Icon(Icons.Filled.Add, contentDescription = null)
            Spacer(Modifier.width(4.dp))
            Text("导入")
        }
    }
}
