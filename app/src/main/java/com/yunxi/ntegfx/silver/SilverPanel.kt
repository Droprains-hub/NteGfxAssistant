package com.yunxi.ntegfx.silver

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import com.yunxi.ntegfx.ui.text.DisplayText as Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.Alignment
import com.yunxi.ntegfx.R
import com.yunxi.ntegfx.ui.components.*
import com.yunxi.ntegfx.ui.config.*
import com.yunxi.ntegfx.ui.theme.LocalNteDimens
import com.yunxi.ntegfx.ui.LocalStrings
import com.yunxi.ntegfx.core.lsp.LspActivation
import java.io.File
import kotlinx.coroutines.*
import org.json.JSONArray

// Keep the previous editor, file checks and drafts available without exposing test controls.
private const val SHOW_ADVANCED_GRAPHICS = false

private fun SilverRoot.shell(cmd: String, input: String? = null): String {
    val r = execute(cmd, input)
    check(r.ok) { r.stderr.ifBlank { "命令失败，请检查 Root 授权并关闭游戏" } }
    return r.stdout
}

private fun SilverRoot.readSettings(path: String): String {
    val data = shell("cat $path")
    val hash = java.security.MessageDigest.getInstance("SHA-256").digest(data.toByteArray())
        .joinToString("") { "%02x".format(it) }
    check(shell("sha256sum $path").trim().substringBefore(" ") == hash) { "配置读取不完整，请重读" }
    return data
}

internal fun SilverPaths.fpsConfig(): String? {
    val present = SilverRoot.shell("test -d $saved && test ! -L $consoleFile && { if test -e $consoleFile; then test -f $consoleFile && echo yes; else echo no; fi; }")
    if (present.trim() == "no") return null
    return SilverRoot.readSettings(consoleFile).also { SilverFps.current(it) }
}

internal fun SilverPaths.writeFps(before: String?, fps: Int): String? {
    check(fpsConfig() == before) { "配置有变化，请重新读取" }
    val after = SilverFps.update(before.orEmpty(), fps)
    if (after == before.orEmpty()) return before
    val requireStopped = if (fps == 0) {
        "if pidof $pkg >/dev/null; then echo '恢复默认前，请先退出白银之城' >&2; exit 1; fi"
    } else {
        ""
    }
    val guard = if (before == null) "test ! -e $consoleFile" else {
        val digest = java.security.MessageDigest.getInstance("SHA-256").digest(before.toByteArray())
            .joinToString("") { "%02x".format(it) }
        """test "$(sha256sum $consoleFile | cut -d ' ' -f1)" = "$digest""""
    }
    SilverRoot.shell("""
        set -eu
        $requireStopped
        tmp=$(mktemp $filesDir/.silver-fps.XXXXXX)
        trap 'rm -f "${'$'}tmp"' EXIT
        cat > "${'$'}tmp"
        chmod 660 "${'$'}tmp"
        chown "$(stat -c '%u:%g' $filesDir)" "${'$'}tmp"
        test ! -L $consoleFile
        $guard
        mv -f "${'$'}tmp" $consoleFile
    """.trimIndent(), after)
    check(fpsConfig() == after) { "帧率设置校验失败" }
    return after
}
private data class Choice(val name: String, val options: List<String>)
private val menu = linkedMapOf(
    "100001" to Choice("画质预设", listOf("极致画质","画质优先","均衡模式","性能优先","极致性能","自定义")),
    "100102" to Choice("帧率", listOf("30","45","60")),
    "100007" to Choice("分辨率", listOf("高","中","低")),
    "100115" to Choice("场景质量", listOf("极高","高","中","低")),
    "100123" to Choice("贴图质量", listOf("高","中","低")),
    "100126" to Choice("植被密度", listOf("极高","高","中","低")),
    "100106" to Choice("阴影质量", listOf("极高","高","中","低")),
    "100124" to Choice("全局光照", listOf("极高","高","中","低")),
    "100105" to Choice("特效质量", listOf("极高","高","中","低")),
    "100108" to Choice("后处理", listOf("高","中","低")),
    "100112" to Choice("泛光", listOf("开","关")),
    "100125" to Choice("景深", listOf("开","关"))
)
private fun gameSettings(raw: String): Map<String,String> {
    val values = ids(raw).filterKeys { it in menu }
    require(values.keys.containsAll(listOf("100001","100102")))
    for ((k,v) in values) require(v.toInt() in 1..menu.getValue(k).options.size)
    return values
}
private fun patchSettings(raw: String, changes: Map<String,String>): String {
    val old = gameSettings(raw)
    var result = raw
    for ((key,value) in changes) {
        require(value.toInt() in 1..menu.getValue(key).options.size)
        if (old[key] == value) continue
        val match = Regex(""""$key"\s*:\s*\{\s*"value"\s*:\s*(\d+)\s*\}""")
            .findAll(result).singleOrNull()?.groups?.get(1) ?: error("设置失败")
        check(old[key] == match.value)
        result = result.replaceRange(match.range, value)
    }
    check(gameSettings(result) == old + changes)
    return result
}
private fun SilverPaths.setSettings(raw: String, changes: Map<String,String>, backup: File, restore: Boolean): String {
    val result = patchSettings(raw,changes)
    if (raw == result && restore) { backup.delete(); return raw }
    require(raw != result) { "已经是该档位" }
    check(SilverRoot.shell("pidof $pkg || true").isBlank()) { "请先完全退出游戏" }
    SilverRoot.shell("test -f $common && test -w $common && test ! -L $common")
    check(SilverRoot.readSettings(common) == raw) { "游戏配置已变化，请重新读取" }
    if (!restore && !backup.exists()) {
        backup.parentFile?.mkdirs()
        val tmp = File(backup.parentFile, "frame.tmp")
        tmp.outputStream().use { it.write(raw.toByteArray()); it.fd.sync() }
        check(tmp.readText() == raw && tmp.renameTo(backup)) { "缓存备份失败" }
    }
    try {
        SilverRoot.shell("cat > $common",result)
        check(SilverRoot.readSettings(common) == result)
    } catch (e: Exception) {
        val ok = runCatching {
            val current = SilverRoot.readSettings(common)
            if (current != raw && result.startsWith(current)) SilverRoot.shell("cat > $common",raw)
            SilverRoot.readSettings(common) == raw
        }.getOrDefault(false)
        error(if (ok) "写入失败，已确认保留原设置" else "校验失败，请重试")
    }
    if (restore) backup.delete()
    return result
}

private fun ids(json: String) = buildMap<String,String> {
    val systems = JSONArray(json)
    for (i in 0 until systems.length()) {
        val sys = systems.getJSONObject(i)
        if (sys.optString("system") != "GameSetting") continue
        val versions = sys.getJSONArray("versions")
        for (v in 0 until versions.length()) {
            val params = versions.getJSONObject(v).getJSONArray("params")
            for (p in 0 until params.length()) {
                val item = params.getJSONObject(p)
                if (item.optString("param") != "LocalCommonSetting") continue
                val groups = item.getJSONArray("paramValue")
                for (g in 0 until groups.length()) {
                    val group = groups.getJSONObject(g).optJSONObject("setting_list") ?: continue
                    for (k in group.keys()) if (k.matches(Regex("[0-9]{6}")))
                        put(k, group.getJSONObject(k).getString("value"))
                }
            }
        }
    }
}

@Composable
fun SilverScreen(vm: com.yunxi.ntegfx.ui.AppViewModel, gamePage: Boolean, onSwitchGame: () -> Unit) {
    val region = vm.silverRegion ?: return
    key(region) {
        SilverServerScreen(vm, SilverPaths(region), gamePage, onSwitchGame)
    }
}

@Composable
private fun SilverServerScreen(
    vm: com.yunxi.ntegfx.ui.AppViewModel,
    paths: SilverPaths,
    gamePage: Boolean,
    onSwitchGame: () -> Unit,
) {
    val ctx = LocalContext.current
    val pkg = paths.pkg
    val folder = remember { File(ctx.noBackupFilesDir, paths.backupDir) }
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var cacheText by remember { mutableStateOf("") }
    var menuRequest by remember { mutableStateOf<Map<String,String>?>(null) }
    val strings = LocalStrings.current
    val dimens = LocalNteDimens.current
    val scroll = rememberScrollState()
    val tablet = LocalTabletLayout.current
    var expanded by remember { mutableStateOf("") }
    val ready = !vm.checking && vm.root.granted
    var showServers by remember { mutableStateOf(false) }
    val draft = vm.silverDraft
    val frameBackup = remember { File(folder,"frame-original.json") }

    var fileAccess by remember { mutableStateOf<DisplayAccess?>(null) }
    var authorize by remember { mutableStateOf<() -> Unit>({}) }
    val store = remember(fileAccess, paths) { fileAccess?.let { SilverGraphicsStore(paths, it::run) } }
    var reloadId by remember { mutableIntStateOf(0) }
    var issue by remember { mutableStateOf<String?>(null) }
    var snapshot by remember { mutableStateOf<SilverGraphics?>(null) }
    LaunchedEffect(store, reloadId) {
        snapshot = null
        issue = null
        if (store != null) {
            val result = withContext(Dispatchers.IO) { runCatching { store.load() } }
            snapshot = result.getOrNull()
            issue = result.exceptionOrNull()?.let { it.message ?: "读取失败" }
        }
    }
    val baseline = snapshot?.selected.orEmpty()
    val graphics = (vm.silverGraphicsDraft ?: baseline).withSilverAccess(baseline, ready)
    val hasEditableSettings = graphics.keys.any { ready || !it.needsRoot }
    LaunchedEffect(ready, snapshot, vm.checking) {
        if (!ready && !vm.checking && snapshot != null) {
            if (SilverOption.entries.any { it.needsRoot && expanded == it.name }) expanded = ""
            if (vm.silverGraphicsDraft != null && vm.silverGraphicsSource == snapshot?.raw) {
                vm.silverGraphicsDraft = graphics.takeIf { it != baseline }
            }
        }
    }
    val dirty = SHOW_ADVANCED_GRAPHICS && vm.silverGraphicsDraft != null
    val migrate = (snapshot?.needsWidth == true || snapshot?.needsAccessRepair == true) && !dirty
    var confirmGraphics by remember { mutableStateOf(false) }
    val conflict = dirty && snapshot != null && vm.silverGraphicsSource != snapshot?.raw
    val canEdit = !busy && !vm.checking && !conflict && snapshot != null && store != null
    fun editGraphics(next: Map<SilverOption, Int>) {
        vm.silverGraphicsSource = snapshot?.raw
        vm.silverGraphicsDraft = next.withSilverAccess(baseline, ready).takeIf { it != baseline }
    }

    if (showServers) {
        ServerPickerSheet(vm, strings.inUse) { showServers = false }
    }
    fun work(action: () -> String) {
        if (busy) return
        busy = true
        scope.launch {
            try { status = withContext(Dispatchers.IO) { action() } }
            catch (e: Exception) { status = e.message ?: "操作失败" }
            finally { busy = false }
        }
    }
    fun reload() = work {
        if (gamePage) {
            val raw = SilverRoot.readSettings(paths.common)
            gameSettings(raw)
            cacheText = raw
        }
        ""
    }
    LaunchedEffect(ready, gamePage) { if (ready && gamePage) reload() }
    val current = remember(cacheText) { if (cacheText.isEmpty()) emptyMap() else gameSettings(cacheText) }
    val changed = draft.filter { current[it.key] != it.value }
    val editable = ready && !busy && current.isNotEmpty()

    @Composable fun group(title: String, keys: List<String>) {
        SectionHeader(title)
        NteCard(contentPadding = 0.dp) {
            keys.forEachIndexed { i,key ->
                if (i > 0) DividerThin()
                val choice = menu.getValue(key)
                val selected = (draft[key] ?: current[key])?.toInt()?.minus(1) ?: -1
                val value = choice.options.getOrNull(selected) ?: "—"
                ParamRow(choice.name, value + (if (key == "100102" && selected >= 0) " FPS" else "") +
                    (if (key in changed) " ·" else ""), editable && key in current, expanded == key,
                    { expanded = if (expanded == key) "" else key }, null) {
                    OptionList(choice.options, selected, editable) { index ->
                        vm.silverDraft = if (current[key] == (index+1).toString()) draft - key else draft + (key to (index+1).toString())
                        expanded = ""
                    }
                }
            }
        }
    }
    @Composable fun currentServer() {
        CurrentServerCard(
            strings.silverServer(paths.region),
            pkg, R.drawable.game_silver_palace_icon, true, !busy, showServers,
        ) { showServers = true }
        if (status.isNotBlank()) Text(status, Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.error)
    }
    Column(Modifier.fillMaxSize().padding(horizontal = dimens.pagePadding)) {
        Column(Modifier.weight(1f).verticalScroll(scroll)) {
            Spacer(Modifier.height(26.dp))
            ConfigPageTitle(if (gamePage) strings.tabGameSettings else strings.configTitle, !busy, onSwitchGame, (scroll.value/340f).coerceIn(0f,1f))
            Spacer(Modifier.height(16.dp))
            if (!gamePage) {
                currentServer()
                Spacer(Modifier.height(16.dp))
                SilverMenuControls(paths, vm.lsp, vm.vectorDetected, ready, vm.checking, busy, ::work) { access, request ->
                    if (SHOW_ADVANCED_GRAPHICS) {
                        fileAccess = access
                        authorize = request
                    }
                }
            }
            if (gamePage || SHOW_ADVANCED_GRAPHICS) ConfigColumns(maxColumns = 2, gap = 0.dp) { column, count ->
                if (gamePage) {
                    if (column == 0) {
                        currentServer()
                        if (tablet) Spacer(Modifier.height(16.dp))
                        group("帧率与分辨率",listOf("100102","100007"))
                        if (tablet) Spacer(Modifier.height(16.dp))
                        group("画质细节",listOf("100115","100123","100126"))
                    }
                    if (column == count - 1) {
                        if (count == 1) Spacer(Modifier.height(20.dp))
                        group("光照与特效",listOf("100106","100124","100105","100108"))
                        if (tablet) Spacer(Modifier.height(16.dp))
                        group("画面风格",listOf("100112","100125"))
                    }
                } else {
                    if (column == 0) {
                        BasicText(
                            text = "以下参数仅供测试使用，您的设备可能会无效",
                            modifier = Modifier.fillMaxWidth().padding(top = 20.dp),
                            style = MaterialTheme.typography.headlineLarge.copy(
                                color = Color.Red,
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.Center,
                                letterSpacing = 0.sp,
                            ),
                            autoSize = TextAutoSize.StepBased(minFontSize = 6.sp, maxFontSize = 36.sp, stepSize = 0.25.sp),
                            maxLines = 1,
                        )
                        val warning = if (conflict) "配置已被外部修改，请先撤销修改后重新编辑" else issue
                        warning?.let { Text(it, Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.error) }
                        SilverGraphicsPanel(false, canEdit, ready, baseline, graphics, expanded, { expanded = it }, ::editGraphics)
                    }
                    if (column == count - 1) {
                        SilverGraphicsPanel(true, canEdit, ready, baseline, graphics, expanded, { expanded = it }, ::editGraphics)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            TextButton(enabled = canEdit && !dirty, onClick = { status = ""; reloadId++ }) { Text("重载") }
                            TextButton(enabled = canEdit && hasEditableSettings, onClick = {
                                editGraphics(emptyMap())
                                expanded = ""
                            }) { Text("清除修改") }
                        }
                    }
                }
            }
            if (gamePage) {
                Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.End) {
                    TextButton(enabled = ready && !busy && draft.isEmpty(),onClick = { reload() }) { Text("重载") }
                    if (frameBackup.exists()) TextButton(enabled = editable && draft.isEmpty(),onClick = {menuRequest = emptyMap()}) { Text("恢复档位") }
                }
            }
            Spacer(Modifier.height(12.dp))
        }
        Row(Modifier.align(Alignment.Start).widthIn(max = if (tablet) 510.dp else 720.dp)
            .fillMaxWidth().padding(vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            if (gamePage) {
                TextButton(enabled = !busy && draft.isNotEmpty(), onClick = { vm.silverDraft = emptyMap() }) { Text("撤销修改") }
                PrimaryActionButton(if (!ready) "授权并读取" else if (changed.isEmpty()) "保存设置" else "保存设置（${changed.size}）",
                    !busy && !vm.checking && (!ready || changed.isNotEmpty()), busy, Modifier.weight(1f)) {
                    if (!ready) vm.refresh(requestRoot = true) else menuRequest = changed + ("100001" to "6")
                }
            } else if (SHOW_ADVANCED_GRAPHICS) {
                if (dirty) TextButton(enabled = !busy, onClick = {
                    vm.silverGraphicsSource = null
                    vm.silverGraphicsDraft = null
                    status = ""
                    if (conflict) reloadId++
                }) { Text("撤销修改") }
                val before = snapshot
                val label = when {
                    store == null -> "授权并读取"
                    issue != null -> "重载"
                    before == null -> "读取中…"
                    migrate && before.needsAccessRepair -> "修复画质文件权限"
                    migrate -> "重新应用渲染精度"
                    else -> strings.applyChanges
                }
                fun saveGraphics() {
                    if (before == null || store == null || !canEdit) return
                    work {
                        val rootChanges = SilverOption.entries.filter { it.needsRoot && graphics[it] != baseline[it] }
                        if (rootChanges.isNotEmpty()) {
                            check(ready && SilverRoot.authorized()) { "请先授予 Root 权限" }
                            if (rootChanges.any { it in graphics }) {
                                check(LspActivation.active(ctx, paths.pkg)) { "请先在 LSPosed 中启用模块并勾选白银之城" }
                            }
                        }
                        val saved = store.save(before, graphics)
                        scope.launch {
                            snapshot = saved
                            vm.silverGraphicsSource = null
                            vm.silverGraphicsDraft = null
                        }
                        ""
                    }
                }
                val warnings = listOfNotNull(
                    if (ready && (graphics[SilverOption.SCALE] ?: 0) >= 150 &&
                        (migrate || graphics[SilverOption.SCALE] != baseline[SilverOption.SCALE]))
                        "过高的渲染精度会显著增加设备负担，非必要情况不建议使用过高值" else null
                )
                if (confirmGraphics && canEdit) {
                    AlertDialog(onDismissRequest = { confirmGraphics = false },
                        title = { Text("确认应用画质") }, text = { Text(warnings.joinToString("\n\n")) },
                        confirmButton = { TextButton(onClick = { confirmGraphics = false; saveGraphics() }) { Text("继续应用") } },
                        dismissButton = { TextButton(onClick = { confirmGraphics = false }) { Text("取消") } })
                }
                PrimaryActionButton(label, !busy && !vm.checking &&
                    (store == null || issue != null || ((dirty || migrate) && canEdit)), busy, Modifier.weight(1f)) {
                    when {
                        store == null -> authorize()
                        issue != null -> reloadId++
                        warnings.isNotEmpty() -> confirmGraphics = true
                        else -> saveGraphics()
                    }
                }
            }
            val canLaunch = !busy && changed.isEmpty() && !dirty
            fun launchGame() {
                val intent = ctx.packageManager.getLaunchIntentForPackage(pkg)
                if (intent == null) status = strings.notInstalledCannotSelect else ctx.startActivity(intent)
            }
            if (!gamePage && !SHOW_ADVANCED_GRAPHICS) {
                PrimaryActionButton("启动游戏", canLaunch, modifier = Modifier.weight(1f), onClick = ::launchGame)
            } else {
                OutlinedButton(enabled = canLaunch, onClick = ::launchGame) { Text("启动游戏") }
            }
        }
    }
    menuRequest?.let { changes ->
        val restore = changes.isEmpty()
        val title = if (restore) "恢复首次切换前的游戏档位" else {
            "应用 ${changes.size-1} 项修改"
        }
        AlertDialog(onDismissRequest = { menuRequest = null },
            title = { Text(title) },
            text = { Text(if (restore) "恢复备份中的预设、帧率和画质选项。请先退出游戏。" else "保存后，游戏内画质预设将变为自定义。请先退出游戏。\n" + changes.filterKeys { it != "100001" }.map { (k,v) -> "${menu.getValue(k).name} · ${menu.getValue(k).options[v.toInt()-1]}" }.joinToString("\n"),Modifier.verticalScroll(rememberScrollState())) },
            confirmButton = { TextButton(onClick = {
                menuRequest = null
                work {
                    val target = if (restore) gameSettings(frameBackup.readText()) else changes
                    cacheText = paths.setSettings(cacheText,target,frameBackup,restore)
                    vm.silverDraft = emptyMap()
                    ""
                }
            }) { Text("确认") } },
            dismissButton = { TextButton(onClick = { menuRequest = null }) { Text("取消") } })
    }
}

@Composable
internal fun SilverFrameLimit(
    root: Boolean, busy: Boolean, controls: SilverControls?, storedFps: Int?, issue: String?,
    restoreOnly: Boolean, selectManual: (Int) -> Unit,
) {
    val strings = LocalStrings.current
    val locked = !root || controls?.frameOptionsEnabled == true || (restoreOnly && (storedFps ?: 0) == 0)
    var custom by remember(locked, restoreOnly) { mutableStateOf(false) }
    var expanded by remember(locked) { mutableStateOf(false) }
    var help by remember { mutableStateOf(false) }
    val fps = controls?.activeFps(storedFps ?: 0) ?: 0
    val enabled = !locked && storedFps != null && controls != null && !busy
    val default = if (strings.english) "Default" else "默认"
    val label = when {
        !root -> if (strings.english) "Root required" else "需 Root 授权"
        storedFps == null || controls == null -> "—"
        fps == 0 -> default
        else -> "$fps FPS"
    }
    fun applyFps(next: Int) {
        if (enabled && next != fps) selectManual(next)
    }

    Spacer(Modifier.height(12.dp))
    NteCard(contentPadding = 0.dp) {
        ParamRow(if (strings.english) "Frame rate (Root)" else "帧率设置（Root）", label, enabled,
            expanded && enabled, { expanded = !expanded }, if (root) ({ help = true }) else null, locked = locked) {
            val options = SilverFps.options
            val labels = if (restoreOnly) listOf(default) else
                options.map { if (it == 0) default else "$it FPS" } + (if (strings.english) "Custom" else "自定义")
            val selected = if (fps in SilverFps.customRange && fps !in options) options.size else options.indexOf(fps)
            OptionList(labels, selected, enabled) { index ->
                expanded = false
                if (index == options.size) custom = true else applyFps(options[index])
            }
        }
        issue?.let { Text(it, Modifier.padding(16.dp, 8.dp), color = MaterialTheme.colorScheme.error) }
    }
    if (help) {
        AlertDialog(
            onDismissRequest = { help = false },
            title = { Text(if (strings.english) "Frame rate cap" else "帧率上限") },
            text = {
                Text(if (strings.english) {
                    "Select a cap, then return to the game. The change can take a few seconds. Actual FPS depends on the scene and device performance. To restore the default cap, exit the game first."
                } else {
                    "选好上限后切回游戏，等待几秒即可。实际帧率取决于场景和设备性能。恢复默认前，请先退出游戏。"
                })
            },
            confirmButton = { TextButton(onClick = { help = false }) { Text(strings.gotIt) } },
        )
    }
    if (custom && enabled) {
        CustomFpsDialog(
            current = fps,
            range = SilverFps.customRange,
            fieldLabel = "FPS (61–240)",
            onDismiss = { custom = false },
            onConfirm = { custom = false; applyFps(it) },
        )
    }
}
