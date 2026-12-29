package com.yunxi.ntegfx.ui.config

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.yunxi.ntegfx.ui.LocalStrings
import com.yunxi.ntegfx.ui.text.DisplayText as Text
import com.yunxi.ntegfx.wuwa.*
import java.io.File
import kotlinx.coroutines.*

@Composable
internal fun OutfitDialog(file: File, names: List<String>, dismiss: () -> Unit) {
    val en = LocalStrings.current.english
    fun t(zh: String, other: String) = if (en) other else zh
    var mesh by remember { mutableStateOf<OutfitMesh?>(null) }
    var error by remember { mutableStateOf("") }
    var view by remember { mutableStateOf(OutfitView()) }
    var choose by remember { mutableStateOf(false) }
    var tex by remember { mutableStateOf<String?>(null) }
    var texError by remember { mutableStateOf(false) }
    var loadingTexture by remember { mutableStateOf(false) }
    LaunchedEffect(file) {
        mesh = null
        error = ""
        try {
            mesh = withContext(Dispatchers.IO) {
                OutfitMesh.read(file)
            }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) {
            error = t("此模型暂不支持",
                "Cannot display this mesh. Requires one INI, six standard WWMI buffers and contiguous draw ranges. DDS previews are still available.")
        }
    }
    LaunchedEffect(tex) {
        val path = tex
        texError = false
        view = view.copy(image = null)
        if (path == null) return@LaunchedEffect
        loadingTexture = true
        try {
            val bitmap = withContext(Dispatchers.IO) {
                val dds = WwmiLibrary(file.parentFile!!).texture(file, path)
                DdsDecoder.preview(dds)
            }
            view = view.copy(image = bitmap)
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { texError = true }
        finally { loadingTexture = false }
    }
    val ready = mesh != null && error.isBlank()
    Dialog(onDismissRequest = dismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxWidth(.96f).widthIn(max=940.dp).fillMaxHeight(.94f),
            shape = MaterialTheme.shapes.extraLarge) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(t("模型预览", "Mesh preview"),
                        Modifier.weight(1f),style=MaterialTheme.typography.titleLarge)
                    TextButton(onClick = { view = view.copy(reset = view.reset + 1) }) { Text(t("复位","Reset")) }
                    TextButton(onClick = dismiss) { Text(t("关闭","Close")) }
                }
                Box(Modifier.fillMaxWidth().weight(1f),contentAlignment=Alignment.Center) {
                    val current = mesh
                    if (error.isNotBlank()) Text(error)
                    else if (current == null) CircularProgressIndicator()
                    else key(current) {
                        AndroidView(
                            factory = { ctx -> OutfitSurface(ctx, current) {
                                error = t("此模型暂不支持","Rendering failed. Try a smaller model.")
                            } },
                            modifier = Modifier.fillMaxSize(),
                            update = { it.bind(view) },
                        )
                    }
                }
                val cur = mesh
                if (ready && cur != null) {
                    Row(Modifier.horizontalScroll(rememberScrollState()),verticalAlignment=Alignment.CenterVertically,
                        horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                        TextButton(onClick={choose=true},enabled=names.isNotEmpty() && !loadingTexture) {
                            Text(if (loadingTexture) t("加载中","Loading") else t("试贴 DDS","Try DDS"))
                        }
                        FilterChip(view.zUp,onClick={view=view.copy(zUp=!view.zUp)},label={Text("Z ↑")})
                        Text(t("${cur.vertices} 顶点 · ${cur.triangles} 三角形 · ${cur.partCount} 区段",
                            "${cur.vertices} vertices · ${cur.triangles} triangles · ${cur.partCount} parts"))
                    }
                    Text(when {
                        texError -> t("无法解码该 DDS，可选择其他贴图。","Cannot decode this DDS. Try another.")
                        tex != null -> t("整张模型试贴 · ","Whole-mesh preview · ")+tex!!.substringAfterLast('/')
                        else -> t("仅静态预览 · 拖动旋转，双指缩放。不会应用到游戏。","Static only · Drag to rotate, pinch to zoom. Not applied to the game.")
                    },style=MaterialTheme.typography.bodySmall,maxLines=2)
                }
            }
        }
    }
    if (choose) AlertDialog(
        onDismissRequest={ choose=false },
        title={Text(t("整张模型试贴","Whole-mesh texture"))},
        text={LazyColumn { items(names) { path ->
            TextButton(onClick={tex=path;choose=false}) { Text(path) }
        } }},
        confirmButton={TextButton(onClick={tex=null;choose=false}) {Text(t("取消贴图","Clear texture"))}},
        dismissButton={TextButton(onClick={choose=false}) { Text(t("关闭","Close")) }}
    )
}
