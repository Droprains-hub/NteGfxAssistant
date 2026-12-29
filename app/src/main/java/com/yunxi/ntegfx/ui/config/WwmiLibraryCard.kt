package com.yunxi.ntegfx.ui.config

import android.app.Application
import android.content.ContentResolver
import android.graphics.Bitmap
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.yunxi.ntegfx.ui.LocalStrings
import com.yunxi.ntegfx.ui.components.NteCard
import com.yunxi.ntegfx.ui.text.DisplayText as Text
import com.yunxi.ntegfx.wuwa.DdsDecoder
import com.yunxi.ntegfx.wuwa.GameServer
import com.yunxi.ntegfx.wuwa.LoginTexture
import com.yunxi.ntegfx.wuwa.WuwaViewModel
import com.yunxi.ntegfx.wuwa.WwmiIndex
import com.yunxi.ntegfx.wuwa.WwmiLibrary
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val File.title get() = nameWithoutExtension.substringAfter('_')

@Composable
private fun LoginTextureDialog(
    status: List<String>,
    fromPreview: Boolean,
    english: Boolean,
    dismiss: () -> Unit,
    apply: (LoginTexture, Boolean) -> Unit,
) {
    fun t(zh: String, en: String) = if (english) en else zh
    val canAssign = fromPreview && "ready" in status
    var selection by remember { mutableStateOf<LoginTexture?>(null) }
    val slots = LoginTexture.values().filter { canAssign || it.name in status }
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(t("登录角色贴图", "Login textures")) },
        text = {
            Column {
                Text(when {
                    canAssign -> t("选择底色贴图对应的部位。替换会覆盖该部位的自定义贴图，重启游戏后生效。",
                        "Choose the matching base color slot. This replaces its custom texture on restart.")
                    fromPreview -> t("请先应用「［龙凤］心灵海登陆页面（测试）」。",
                        "Apply Jinhsi and Changli in login settings.")
                    slots.isEmpty() -> t("尚未设置登录贴图。可从 DDS 预览中选择。", "No login textures yet. Choose one in a DDS preview.")
                    else -> t("选择要恢复默认的部位，重启游戏后生效。", "Select a slot to reset on restart.")
                })
                LazyColumn(Modifier.heightIn(max = 320.dp)) {
                    items(slots) { slot ->
                        val label = if (english) slot.en else slot.zh
                        TextButton(onClick = { selection = slot }, modifier = Modifier.fillMaxWidth()) {
                            RadioButton(selected = selection == slot, onClick = null)
                            Spacer(Modifier.width(10.dp))
                            Text(label, Modifier.weight(1f))
                            if (slot.name in status) Text(t("自定义", "Custom"), style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (slots.isNotEmpty()) TextButton(
                enabled = selection != null,
                onClick = { selection?.let { apply(it, !canAssign) } }
            ) { Text(if (canAssign) t("应用贴图", "Apply texture") else t("恢复默认", "Reset")) }
        },
        dismissButton = { TextButton(onClick = dismiss) { Text(t("关闭", "Close")) } },
    )
}

internal class WwmiLibraryModel(app: Application, pkg: String) : AndroidViewModel(app) {
    private val library = WwmiLibrary(File(app.noBackupFilesDir, "wwmi/$pkg"))
    private val resolver: ContentResolver = app.contentResolver
    var files by mutableStateOf(emptyList<File>())
        private set
    var selected by mutableStateOf<File?>(null)
        private set
    var index by mutableStateOf<WwmiIndex?>(null)
        private set
    var preview by mutableStateOf<Bitmap?>(null)
        private set
    var textureName by mutableStateOf("")
        private set
    var format by mutableStateOf("")
        private set
    var busy by mutableStateOf(false)
        private set
    var message by mutableStateOf("")
        private set
    var loginSlots by mutableStateOf<List<String>?>(null)
        private set

    private fun <T> task(error: String, work: () -> T, done: (T) -> Unit) {
        if (busy) return
        busy = true
        message = ""
        viewModelScope.launch {
            try {
                done(withContext(Dispatchers.IO) { work() })
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                message = error
            } finally {
                busy = false
            }
        }
    }

    fun refresh(error: String) = task(error, library::archives) { files = it }

    fun inspectSlots(vm: WuwaViewModel, error: String) =
        task(error, vm::loginTextureStatus) { loginSlots = it }

    fun closeSlots() { loginSlots = null }

    fun updateSlot(vm: WuwaViewModel, slot: LoginTexture, restore: Boolean, error: String, success: String) {
        val image = if (restore) null else preview ?: return
        closeSlots()
        task(error, { vm.setLoginTexture(slot, image) }) { message = success }
    }

    fun open(file: File, error: String) = task(error, { library.inspect(file) }) {
        selected = file
        index = it
    }

    fun import(uri: Uri, error: String, duplicate: String) = task(error, {
        val column = OpenableColumns.DISPLAY_NAME
        val name = resolver.query(uri, arrayOf(column), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        } ?: "WWMI.zip"
        val file = requireNotNull(resolver.openInputStream(uri)).use { library.importZip(name, it) }
        Triple(file, library.inspect(file), library.archives())
    }) { (file, contents, list) ->
        if (file in files) message = duplicate
        files = list
        selected = file
        index = contents
    }

    fun remove(file: File, error: String) = task(error, {
        check(file.delete() || !file.exists())
        library.archives()
    }) {
        files = it
        back()
    }

    fun showTexture(file: File, name: String, error: String) = task(error, {
        val texture = library.texture(file, name)
        DdsDecoder.preview(texture) to texture.format
    }) { (bitmap, code) ->
        textureName = name
        format = code.name
        preview = bitmap
    }

    fun export(uri: Uri, error: String, success: String) {
        val bitmap = preview ?: return
        task(error, {
            requireNotNull(resolver.openOutputStream(uri, "wt")).use {
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
            }
        }) { message = success }
    }

    fun back() {
        message = ""
        if (preview != null) {
            preview = null
            textureName = ""
        } else {
            selected = null
            index = null
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WwmiLibraryCard(server: GameServer, enabled: Boolean, vm: WuwaViewModel) {
    val pkg = server.packageName
    val compatible = remember(server) { vm.supportsLoginTextures(server) }
    val strings = LocalStrings.current
    fun t(zh: String, en: String) = if (strings.english) en else zh
    var visible by rememberSaveable(pkg) { mutableStateOf(false) }
    val title = t("Mod 素材库", "Mod library")
    NteCard(onClick = if (enabled) ({ visible = true }) else null) {
        val muted = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
        Row(Modifier.fillMaxWidth().semantics { if (!enabled) disabled() },
            verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium,
                color = if (enabled) LocalContentColor.current else muted)
            Text("WWMI  ZIP  ›", color = if (enabled) MaterialTheme.colorScheme.primary else muted)
        }
    }
    if (!enabled || !visible) return
    val app = androidx.compose.ui.platform.LocalContext.current.applicationContext as Application
    val model = viewModel<WwmiLibraryModel>(key = "wwmi-$pkg") { WwmiLibraryModel(app, pkg) }
    val readError = t("无法读取素材包，请检查文件。", "Cannot read this archive.")
    LaunchedEffect(model) { model.refresh(readError) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) model.import(uri,
            t("导入失败，请选择含 WWMI INI 和贴图或模型的 ZIP（最大 512 MiB），并检查可用空间。",
                "Choose a WWMI ZIP with an INI and textures or meshes (max 512 MiB). Check free storage."),
            t("已打开库中相同的素材包", "Opened the existing copy"))
    }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { uri ->
        if (uri != null) model.export(uri, t("导出失败", "Export failed"), t("已导出 PNG", "PNG exported"))
    }
    val file = model.selected
    val contents = model.index
    val bitmap = model.preview
    var confirmRemove by remember { mutableStateOf(false) }
    var showModel by remember(file) { mutableStateOf(false) }
    val inspectSlots = {
        model.inspectSlots(vm, t("无法读取登录贴图，请检查 Root 权限。", "Cannot read login textures. Check root access."))
    }
    fun close() {
        if (model.busy) return
        if (file == null) visible = false else model.back()
    }
    ModalBottomSheet(
        onDismissRequest = { if (!model.busy) { model.back(); visible = false } },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true,
            confirmValueChange = { it != SheetValue.Hidden || !model.busy }),
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = ::close, enabled = !model.busy) {
                    Text(if (file == null) t("关闭", "Close") else t("返回", "Back"))
                }
                Text(file?.title ?: title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, maxLines = 2)
                when {
                    bitmap != null -> Button(onClick = {
                        save.launch(model.textureName.substringAfterLast('/').substringAfterLast('\\').substringBeforeLast('.') + ".png")
                    }, enabled = !model.busy) { Text(t("导出 PNG", "Save PNG")) }
                    file != null -> TextButton(onClick = { confirmRemove = true }, enabled = !model.busy) {
                        Text(t("移除", "Remove"), color = MaterialTheme.colorScheme.error)
                    }
                    else -> Button(onClick = { picker.launch(arrayOf("*/*")) }, enabled = !model.busy) {
                        Text(t("导入 ZIP", "Import ZIP"))
                    }
                }
            }
            if (model.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (model.message.isNotBlank()) Text(model.message, color = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(12.dp))
            when {
                bitmap != null -> {
                    Text(model.textureName, style = MaterialTheme.typography.bodyMedium, maxLines = 2,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("${bitmap.width} × ${bitmap.height}  ·  ${model.format}", Modifier.weight(1f))
                        if (compatible) {
                            TextButton(enabled = !model.busy && enabled && vm.access.isRootAvailable,
                                onClick = inspectSlots) {
                                Text(t("用于登录角色", "Use on login character"))
                            }
                        }
                    }
                    BoxWithConstraints(Modifier.padding(vertical = 12.dp).fillMaxWidth()) {
                        val height = (maxWidth * bitmap.height / bitmap.width).coerceAtMost(360.dp)
                        Image(bitmap.asImageBitmap(), model.textureName,
                            Modifier.fillMaxWidth().height(height).background(Color(0xFF646770)),
                            contentScale = ContentScale.Fit)
                    }
                }
                file != null && contents != null -> {
                    val textures = contents.textures.size
                    val buffers = contents.buffers
                    Text(t("$textures 张 DDS 贴图  ·  $buffers 个模型缓冲文件",
                        "$textures DDS textures  ·  $buffers mesh buffers"))
                    Text(if (compatible) t("在预览中选择与登录角色部位匹配的底色贴图。", "Preview a matching base color map to assign it to a login character.")
                        else strings.unsupportedGameVersion,
                        style = MaterialTheme.typography.bodySmall)
                    key(file) {
                        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 480.dp)) {
                            item {
                                if (buffers > 0) {
                                    OutlinedButton(onClick = { showModel = true }, enabled = !model.busy) {
                                        Text(t("3D 模型预览", "3D mesh preview"))
                                    }
                                    Text(t("仅支持部分 WWMI 网格，预览不会执行 PC 指令。", "Selected WWMI layouts only. No PC commands run."),
                                        style = MaterialTheme.typography.bodySmall)
                                }
                                Text(contents.configs.take(4).joinToString("\n"), Modifier.padding(vertical = 8.dp),
                                    style = MaterialTheme.typography.bodySmall)
                                if (contents.missing.isNotEmpty()) {
                                    Text(t("未找到以下引用文件", "Missing references") + "\n" +
                                        contents.missing.take(5).joinToString("\n"), color = MaterialTheme.colorScheme.error)
                                }
                            }
                            items(contents.textures, key = { it }) { name ->
                                HorizontalDivider()
                                TextButton(onClick = { model.showTexture(file, name,
                                    t("贴图损坏或格式不支持。支持 4096 × 4096 以内的 BC1–5、BC7 和常见 32 位二维贴图。",
                                        "Invalid texture. Supports 2D BC1–5, BC7 and common 32-bit formats up to 4096 × 4096.")) },
                                    enabled = !model.busy, modifier = Modifier.fillMaxWidth()) {
                                    Text(name, Modifier.weight(1f))
                                    Text(t("预览", "Preview"))
                                }
                            }
                        }
                    }
                }
                else -> {
                    Text(if (compatible) t("启用并应用「［龙凤］心灵海登陆页面（测试）」后，在 DDS 预览中选择登录角色部位。仅影响登录画面。",
                        "Apply Jinhsi and Changli in login settings, then assign DDS textures from the preview. Login scene only.")
                        else strings.unsupportedGameVersion,
                        style = MaterialTheme.typography.bodyMedium)
                    Text("ZIP ≤ 512 MiB  ·  BC1–5 / BC7 / RGBA8 / BGRA8", Modifier.padding(vertical = 10.dp),
                        style = MaterialTheme.typography.bodySmall)
                    if (compatible) {
                        TextButton(onClick = inspectSlots, enabled = !model.busy && enabled && vm.access.isRootAvailable) {
                            Text(if (vm.access.isRootAvailable) t("管理登录贴图", "Manage login textures")
                                else t("登录贴图需要 Root 授权", "Login textures require root"))
                        }
                    }
                    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 480.dp)) {
                        items(model.files, key = { it.name }) { item ->
                            HorizontalDivider()
                            TextButton(onClick = { model.open(item, readError) },
                                enabled = !model.busy, modifier = Modifier.fillMaxWidth()) {
                                Text(item.title, Modifier.weight(1f))
                                Text("›")
                            }
                        }
                    }
                }
            }
        }
    }
    if (showModel && file != null) OutfitDialog(file, contents?.textures.orEmpty()) { showModel = false }
    model.loginSlots?.let { status ->
        LoginTextureDialog(status, bitmap != null && compatible, strings.english, model::closeSlots) { slot, restore ->
            val label = if (strings.english) slot.en else slot.zh
            model.updateSlot(vm, slot, restore,
                t("操作失败，请检查资源版本、登录角色设置和存储空间。", "Check resource version, login character settings and free space."),
                if (restore) t("$label 已恢复默认，重启游戏后生效。", "$label reset. Restart the game to apply.")
                else t("$label 已保存，重启游戏后生效。", "$label saved. Restart the game to apply."))
        }
    }
    if (confirmRemove && file != null) {
        AlertDialog(onDismissRequest = { confirmRemove = false },
            title = { Text(t("从素材库移除？", "Remove from library?")) },
            text = { Text(file.title + if (compatible) t("\n已应用的登录贴图可在「管理登录贴图」中单独恢复。",
                "\nReset applied copies separately in Manage login textures.") else "") },
            confirmButton = {
                TextButton(onClick = {
                    confirmRemove = false
                    model.remove(file, t("移除失败", "Remove failed"))
                }) { Text(t("移除", "Remove")) }
            },
            dismissButton = { TextButton(onClick = { confirmRemove = false }) { Text(strings.cancel) } })
    }
}
