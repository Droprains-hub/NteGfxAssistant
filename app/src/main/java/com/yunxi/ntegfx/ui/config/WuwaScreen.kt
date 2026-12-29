package com.yunxi.ntegfx.ui.config

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.ui.draw.alpha
import com.yunxi.ntegfx.ui.components.ConfigColumns
import com.yunxi.ntegfx.ui.components.LocalTabletLayout
import com.yunxi.ntegfx.ui.components.SectionHeader
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import com.yunxi.ntegfx.ui.text.DisplayText as Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.yunxi.ntegfx.ui.LocalStrings
import com.yunxi.ntegfx.ui.components.NteCard
import com.yunxi.ntegfx.ui.components.StatusPill
import com.yunxi.ntegfx.ui.theme.LocalNteDimens
import com.yunxi.ntegfx.ui.theme.LocalNteExtra
import com.yunxi.ntegfx.wuwa.*
import kotlin.math.roundToInt

@Composable
internal fun WuwaScreen(app: com.yunxi.ntegfx.ui.AppViewModel, back: () -> Unit) {
    val blocked = LocalVersionBlocked.current
    val vm: WuwaViewModel = viewModel()
    val context = LocalContext.current
    val strings = LocalStrings.current
    val dim = LocalNteDimens.current
    SideEffect { vm.english = strings.english }
    LaunchedEffect(vm, blocked) { if (!blocked) vm.refresh() }
    LaunchedEffect(vm.message) {
        val error = vm.message
        if (error.isNotBlank()) {
            Toast.makeText(context, error, Toast.LENGTH_SHORT).show()
            vm.message = ""
        }
    }
    fun t(zh: String, en: String) = if (strings.english) en else zh
    val prefs = remember { context.getSharedPreferences("wuwa_presets", Context.MODE_PRIVATE) }
    val server = app.wuwaServer ?: return
    var showServers by remember { mutableStateOf(false) }
    if (showServers) {
        ServerPickerSheet(app, strings.inUse) { showServers = false }
    }
    val pkg = server.packageName
    var showClearDialog by remember(pkg) { mutableStateOf(false) }
    val supported = remember(pkg) { vm.compatible(server) }
    val advancedSupported = remember(pkg) { vm.supportsAdvanced(server) }
    val supportsDistance = remember(pkg) { vm.supportsRenderDistance(server) }
    var preset by remember(pkg) { mutableStateOf(QualityPreset.fromId(prefs.getString(pkg, null))) }
    val resolutionKey = "resolution_$pkg"
    var resolution by remember(pkg) {
        mutableStateOf(PresetResolution.fromScale(prefs.getString(resolutionKey, null)))
    }
    val modeKey = if (server == GameServer.CHINA_OFFICIAL) "advanced" else "advanced_$pkg"
    var advancedSelected by remember(pkg, supported, advancedSupported) {
        mutableStateOf(supported && advancedSupported && prefs.getBoolean(modeKey, true))
    }
    // Keep the saved choice for when LSPosed is available again.
    val advanced = advancedSelected && !app.vectorDetected
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scoped = app.lsp?.authorized
    val advancedReady = advanced && app.lspActive
    val tiers = QualityPreset.availableValues()
    val levels = tiers.map { t(it.displayName, listOf("Low", "Medium", "High")[it.ordinal]) }
    val access = vm.access
    LaunchedEffect(server, vm.busy, advancedReady, access.isRootAvailable, blocked) {
        vm.select(server)
        if (!blocked && advancedReady) vm.syncSpecialFeatures(server)
    }
    // Read again on return from the game, including a focus change in split screen.
    val focused = LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(server, lifecycle, focused, advancedReady, supportsDistance, access.isRootAvailable, blocked, vm.busy) {
        if (focused && advancedReady && supportsDistance && access.isRootAvailable && !blocked && !vm.busy) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { vm.syncGameChoices(server) }
        }
    }
    val idle = !vm.busy && !vm.refreshing
    val ready = com.yunxi.ntegfx.wuwa.ConfigRepository.PRESETS_AVAILABLE
    val enabled = idle && if (advanced) advancedReady && access.isRootAvailable && supported else ready && access.isReady
    val canClear = idle && access.isReady
    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            text = { Text(t("是否确认清除？", "Clear changes?")) },
            confirmButton = {
                TextButton(onClick = {
                    showClearDialog = false
                    vm.clearChanges(server)
                }, enabled = canClear) { Text(t("确定", "OK")) }
            },
            dismissButton = {
                TextButton(onClick = { showClearDialog = false }) { Text(strings.cancel) }
            },
        )
    }
    Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing),
        contentAlignment = Alignment.TopCenter) {
        val tablet = LocalTabletLayout.current
        val padding = if (tablet) 24.dp else dim.pagePadding
        val gap = Arrangement.spacedBy(dim.cardGap)
        Column(Modifier.widthIn(max = 1160.dp).fillMaxSize().padding(horizontal = padding),
            verticalArrangement = gap) {
            Spacer(Modifier.height(if (tablet) 14.dp else 4.dp))
            ConfigPageTitle(t("鸣潮", "Wuthering Waves"), idle, back)
            val serverCard: @Composable () -> Unit = {
                CurrentServerCard(
                    server.regionLabel(strings.english), pkg, null, true, idle, showServers,
                ) { showServers = true }
            }
            val controls: @Composable () -> Unit = {
                NteCard(contentPadding = 0.dp, animateSize = false) {
                    if (supported && advancedSupported) {
                        ConfigurationChoice(advanced, idle && !app.vectorDetected, access.isRootAvailable, scoped,
                            ready && access.isReady) {
                            advancedSelected = it
                            prefs.edit().putBoolean(modeKey, it).apply()
                            vm.message = ""
                        }
                        if (app.vectorDetected) {
                            Text(strings.vectorUnsupported, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                                style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    if (!advanced) {
                        WuwaChoice(t("画质预设", "Graphics preset"), levels, preset.ordinal, idle && ready) {
                            preset = tiers[it]
                            prefs.edit().putString(pkg, preset.id).apply()
                            vm.message = ""
                        }
                        WuwaChoice(
                            t("分辨率设置", "Resolution"),
                            PresetResolution.entries.map { strings.qualityTierName(it.ordinal + 1) },
                            resolution.ordinal, idle && ready,
                        ) {
                            resolution = PresetResolution.entries[it]
                            prefs.edit().putString(resolutionKey, resolution.scale).apply()
                            vm.message = ""
                        }
                    }
                }
                // 高级方案不再挂"请在 LSPosed 中启用…"的说明卡：激活状态已经由配置方案行的
                // 徽标表达。只有检测不到 Root 时才留一个重新申请授权的按钮；预设分支仍提示先启动一次。
                if (advanced) {
                    if (!access.isRootAvailable) {
                        NteCard {
                            TextButton(onClick = vm::authorize, enabled = idle && !access.isCheckingRoot) {
                                Text(t("重新检测并申请授权", "Check and request access"))
                            }
                        }
                    }
                } else if (!ready || !access.isReady) {
                    NteCard {
                        if (!access.isReady) {
                            TextButton(onClick = vm::authorize, enabled = idle && !access.isCheckingRoot) {
                                Text(t("重新检测并申请授权", "Check and request access"))
                            }
                        }
                        if (!ready) Text(t("此构建未包含鸣潮预设。", "No preset bundle installed."),
                            style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
                key(pkg, advanced) {
                    val expanded = rememberSaveable { mutableStateOf("") }
                    ConfigColumns(maxColumns = if (advanced) 3 else 2, gap = dim.cardGap) { column, count ->
                        if (column == 0) serverCard()
                        VersionGate(gap = dim.cardGap) {
                            if (column == (if (advanced) 0 else count - 1)) controls()
                            if (column == 0) {
                                if (advanced) WuwaSpecialFeatures(vm, idle && advancedReady, server)
                                LockedWuwaControl(t("Mod 素材库", "Mod library"), strings.unsupportedGameVersion) {
                                    WwmiLibraryCard(server, enabled = false, vm = vm)
                                }
                            }
                            if (advanced) {
                                WuwaParameters(vm, idle && advancedReady, column, count, expanded, supportsDistance)
                            }
                        }
                    }
                }
            }
            if (vm.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            val actionPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
            VersionGate(Modifier.align(if (tablet) Alignment.End else Alignment.CenterHorizontally)) {
                Row(Modifier.widthIn(max = if (tablet) 510.dp else 620.dp).fillMaxWidth()
                    .align(if (tablet) Alignment.End else Alignment.CenterHorizontally).padding(bottom = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    TextButton(
                        onClick = { showClearDialog = true },
                        enabled = canClear,
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.textButtonColors(contentColor = LocalNteExtra.current.danger),
                        contentPadding = actionPadding,
                    ) {
                        Text(strings.restoreDefaults)
                    }
                    // 去掉二次确认弹窗：点「应用修改」直接写入，按钮本身就是确认动作。
                    Button(onClick = {
                        if (advanced) vm.applyAdvanced() else vm.preset(server, preset, resolution, launch = false)
                    }, enabled = enabled && (!advanced || vm.pcConflict == null), modifier = Modifier.weight(1f), contentPadding = actionPadding) {
                        Text(strings.applyChanges)
                    }
                    OutlinedButton(onClick = {
                        if (advanced) vm.launchAdvanced() else vm.preset(server, preset, resolution, launch = true)
                    }, enabled = enabled && (!advanced || (vm.applied && !vm.dirty)),
                        modifier = Modifier.weight(1f), contentPadding = actionPadding) {
                        Text(strings.launchGame)
                    }
                }
            }
        }
    }
}

@Composable
internal fun ConfigurationChoice(
    advanced: Boolean,
    enabled: Boolean,
    root: Boolean,
    scoped: Boolean?,
    basicReady: Boolean,
    select: (Boolean) -> Unit,
) {
    val english = LocalStrings.current.english
    fun t(zh: String, en: String) = if (english) en else zh
    val extra = LocalNteExtra.current
    val active = if (advanced) root && scoped == true else basicReady
    WuwaChoice(t("配置方案", "Configuration"),
        listOf(t("Shizuku 或 Root", "Shizuku or Root"), "Root + LSPosed"),
        if (advanced) 1 else 0, enabled,
        leading = {
            StatusPill(
                text = when {
                    active -> t("已激活", "Active")
                    advanced && root && scoped == null -> t("待确认", "Unverified")
                    else -> t("未激活", "Inactive")
                },
                color = if (active) extra.success else extra.danger,
            )
        }) { select(it == 1) }
}

@Composable
private fun WuwaChoice(title: String, labels: List<String>, index: Int, enabled: Boolean,
    leading: (@Composable () -> Unit)? = null, select: (Int) -> Unit) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    ParamRow(title, labels[index], enabled, expanded && enabled, { expanded = !expanded }, null,
        locked = !enabled, valueLeading = leading) {
        OptionList(labels, index, enabled) { select(it); expanded = false }
    }
}

@Composable
private fun ColumnScope.WuwaLoginMedia(vm: WuwaViewModel, idle: Boolean) {
    val en = LocalStrings.current.english
    val o = vm.options
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importMusic(uri)
    }
    val backgroundPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importBackground(uri)
    }
    fun chooseBackground() = backgroundPicker.launch(arrayOf("image/*"))
    SwitchRow(if (en) "Custom login music" else "自定义登录音乐", o.loginMusicEnabled, idle,
        { vm.options = vm.options.copy(loginMusicEnabled = it) }, null)
    if (o.loginMusicEnabled) {
        val includeVersion4 = remember(vm) { vm.supportsVersion4Music() }
        val choices = remember(vm.songs, includeVersion4) { LoginChoice.list(vm.songs, includeVersion4) }
        val selected = choices.firstOrNull { it.matches(o) }
        fun title(choice: LoginChoice?) =
            if (en && choice?.track == LoginMusic.Track.VERSION_4) "4.0 login theme"
            else choice?.title ?: o.loginTrack.title
        var expanded by remember { mutableStateOf(false) }
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                Row(Modifier.fillMaxWidth().clickable(enabled = idle) { expanded = true }
                    .heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(title(selected), Modifier.weight(1f, fill = false),
                        color = MaterialTheme.colorScheme.primary, maxLines = 1,
                        overflow = TextOverflow.Ellipsis)
                    Icon(Icons.Filled.KeyboardArrowDown, null, tint = MaterialTheme.colorScheme.primary)
                }
                DropdownMenu(expanded = expanded && idle, onDismissRequest = { expanded = false }) {
                    choices.forEach { choice ->
                        DropdownMenuItem(text = {
                            Text(title(choice), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }, trailingIcon = {
                            if (choice == selected) Icon(Icons.Filled.Check, null)
                        }, onClick = {
                            expanded = false
                            vm.options = choice.select(vm.options)
                        })
                    }
                }
            }
            TextButton(onClick = { picker.launch(arrayOf("audio/*")) }, enabled = idle) {
                Icon(Icons.Filled.Add, contentDescription = null)
                Spacer(Modifier.width(4.dp))
                Text(if (LocalStrings.current.english) "Import" else "导入")
            }
        }
    }
    SwitchRow(if (en) "Custom background" else "自定义背景图片", o.loadingBackground != null, idle, { enabled ->
        if (enabled) chooseBackground() else vm.options = vm.options.copy(loadingBackground = null)
    }, null)
    o.loadingBackground?.let { id ->
        key(id) {
            val preview by produceState<android.graphics.Bitmap?>(null, id) {
                value = vm.backgroundPreview(id)
            }
            Box(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                .widthIn(max = 320.dp).fillMaxWidth().aspectRatio(16f / 9f)
                .align(Alignment.CenterHorizontally).clip(MaterialTheme.shapes.medium)
                .clickable(enabled = idle, onClick = ::chooseBackground)) {
                preview?.let {
                    Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                }
                Surface(Modifier.align(Alignment.BottomEnd).padding(8.dp),
                    shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surface) {
                    Icon(Icons.Filled.Add, "自定义背景图片", Modifier.padding(6.dp))
                }
            }
        }
    }
}

@Composable
private fun PcGarmentPicker(vm: WuwaViewModel, idle: Boolean) {
    val picker = if (PcMods.IMPORT_ENABLED) {
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) vm.importPc(uri)
        }
    } else null
    OutlinedButton(
        onClick = {
            if (picker == null) vm.message = vm.pcImportNotice
            else picker.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream"))
        },
        enabled = idle && vm.pcSource == null,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
    ) {
        Icon(Icons.Filled.Add, contentDescription = null)
        Spacer(Modifier.width(8.dp))
        Text(if (LocalStrings.current.english) "Import PC MOD (ZIP)" else "导入 PC MOD（ZIP）")
    }
    PcModChecklist(vm, idle)
    if (PcMods.IMPORT_ENABLED) PcImportDialog(vm)
}

@Composable
private fun PcModChecklist(vm: WuwaViewModel, idle: Boolean) {
    val en = LocalStrings.current.english
    fun t(c: String,e: String) = if (en) e else c
    val selected = vm.options.pc.takeIf { vm.options.iunoMod }.orEmpty()
    val saved = vm.pcSaved
    val pending = vm.pcDirty
    val conflict = vm.pcConflict
    val colors = MaterialTheme.colorScheme
    val library = remember(vm.pcLibrary) {
        vm.pcLibrary.filter { PcMods.legacyPair(it, vm.pcLibrary) == null }
    }
    val inset = Modifier.padding(horizontal = 16.dp)
    Row(Modifier.fillMaxWidth().then(inset), verticalAlignment = Alignment.CenterVertically) {
        Text(t("MOD 管理", "MODs"), Modifier.weight(1f), color = colors.primary)
        val count = selected.size
        Text(if (pending) t("已选 $count 项 · 待保存", "$count selected · Unsaved")
             else t("已保存 $count 项", "$count saved"),
            style = MaterialTheme.typography.labelMedium, color = if (pending) colors.primary else colors.onSurfaceVariant)
    }
    @Composable
    fun modRow(item: PcSelection, title: String, removable: Boolean = false) {
        val checked = item in selected
        val wasChecked = item in saved
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).heightIn(min = 46.dp)
                .toggleable(value = checked, enabled = idle, role = Role.Checkbox) { vm.togglePc(item) }
                .padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = checked, onCheckedChange = null, enabled = idle)
                Text(title, Modifier.weight(1f).padding(start = 9.dp, end = 4.dp),
                    color = if (checked) colors.primary else colors.onSurface)
                if (wasChecked) {
                    Surface(shape = MaterialTheme.shapes.small, color = colors.primaryContainer,
                        contentColor = colors.onPrimaryContainer) {
                        Text(t("已启用", "Enabled"), Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                            style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
            if (removable && !vm.pcInUse(item))
                TextButton(enabled = idle, onClick = { vm.removePc(item) }) { Text(t("移除", "Remove")) }
        }
    }
    if (library.isNotEmpty() || vm.originals.isNotEmpty()) {
        Text(t("已导入 MOD", "Imported MODs"), inset.padding(vertical = 8.dp), color = colors.primary)
    }
    vm.originals.forEach { item ->
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                Text(if (en) item.english else item.label)
            }
            if (item != PcPgr.Edition.LUCIA || !vm.pcInUse(PcMods.lucia))
                TextButton(enabled = idle, onClick = { vm.removeOriginal(item) }) { Text(t("移除", "Remove")) }
        }
        if (item == PcPgr.Edition.LUCIA && library.none { vm.pcCheck(it) == PcCheck.LUCIA_TRIAL }) {
            modRow(PcMods.lucia, t(PcMods.lucia.title, "Iuno · Lucia outfit (Test)"))
        }
    }
    library.forEach { item -> modRow(item, item.title, removable = true) }
    if (conflict != null) {
        Text(t(conflict.zh, conflict.en), inset, style = MaterialTheme.typography.bodySmall, color = colors.error)
    } else if (selected.isEmpty() && pending) {
        Text(t("保存后将停用全部 MOD", "Saving will disable all MODs."), inset,
            style = MaterialTheme.typography.bodySmall, color = colors.primary)
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        TextButton(enabled = idle && selected.isNotEmpty(), onClick = vm::clearPcSelection) { Text(t("清空", "Clear")) }
        if (pending) TextButton(enabled = idle, onClick = vm::discardPc) { Text(t("撤销", "Undo")) }
        Spacer(Modifier.weight(1f))
        Button(enabled = idle && pending && conflict == null, onClick = vm::savePc) {
            Text(t("保存所选", "Save selection"))
        }
    }
}

@Composable
private fun PcImportDialog(vm: WuwaViewModel) {
    val en = LocalStrings.current.english
    fun t(c: String,e: String) = if (en) e else c
    val fxPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        if (it != null) vm.choosePcEffect(it)
    }
    val source = vm.pcSource ?: return
    val roles=remember(vm.characters) { PcTarget.roles(vm.characters) }
    val guessed=remember(source,roles) {
        if (source.identity?.conflict==true) null
        else source.identity?.role ?: PcTarget.suggest(source.title+" "+source.ini.orEmpty(),roles)
    }
    var target by remember(source) { mutableStateOf(guessed.orEmpty()) }
    val other=target!="Younuo"
    var slot by remember(source,target) { mutableIntStateOf(if (other || source.iuno || source.clothing.isNotEmpty()) PcSlot.OUTFIT.ordinal else 0) }
    var part by remember(source) { mutableIntStateOf(if (source.parts.isEmpty()) 1 else 0) }
    var model by remember(source) { mutableIntStateOf(0) }
    val choosing=source.choice && source.models.isNotEmpty()
    val textureMode=part!=0
    val partLabels=if (en) listOf("Mesh","Bangs","Hair","Face","Top","Bottom","Accessories","Eyes","Shoes","Cloth")
        else listOf("模型","刘海","头发","面部","上装","下装","饰片","眼睛","鞋子","布料")
    var axis by remember(source,target) { mutableIntStateOf(if (source.iuno || source.clothing.isNotEmpty()) PcAxes.IUNO_CM.ordinal else 0) }
    val perPart=remember(source) { mutableStateMapOf<Int,Int>().apply { putAll(source.suggested) } }
    var separate by remember(source) { mutableStateOf(source.suggested.values.distinct().size>1) }
    val colors=listOf(t("平均顶点色","Average vertex color")) +
        source.textures.mapIndexed { i,s -> "#" + (i+1) + " " + s.substringAfterLast('/') }
    var draws by remember(source) { mutableStateOf(source.clothing.ifEmpty { source.parts.indices.toSet() }) }
    var texture by remember(source) { mutableIntStateOf(if (source.textures.size==1) 1 else 0) }
    val ready = !vm.busy
    AlertDialog(onDismissRequest=vm::dismissPc,
        title={ Text(source.title,maxLines=1,overflow=TextOverflow.Ellipsis) },
        text={
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(PcCheck.inspect(source).label(en),color=MaterialTheme.colorScheme.primary)
                if (choosing) {
                    val choices=source.models + if (source.textures.isEmpty()) emptyList() else listOf(t("仅贴图","Textures only"))
                    WuwaChoice(t("模型配置","Model INI"),choices,model,ready) { model=it }
                    if (model<source.models.size) return@Column
                }
                val keys=listOf("")+roles
                if (source.identity?.role!=null) Text(PcTarget.label(source.identity.role))
                else WuwaChoice(t("未识别角色","Unknown character"),listOf(t("请选择","Choose"))+roles.map { PcTarget.label(it) },
                    keys.indexOf(target).coerceAtLeast(0),ready) { target=keys[it] }
                if (source.textures.isNotEmpty()) {
                    val offset=if (source.parts.isEmpty()) 1 else 0
                    WuwaChoice(t("导入内容","Content"),partLabels.drop(offset),part-offset,ready) { part=it+offset }
                }
                if (textureMode) {
                    WuwaChoice(t("颜色贴图","Diffuse"),listOf(t("请选择","Choose"))+source.textures,texture,ready) { texture=it }
                    return@Column
                }
                if (other) Text(t("整套衣装为实验适配，保留原头部。","Experimental outfit fit. Original head retained."))
                else WuwaChoice(t("替换部位","Replace"),if (en) listOf("Skirt","Wings","Outfit","Floating petals")
                    else listOf("裙摆","双翼","整套衣装","飘花挂件"),slot,ready) {
                    slot=it
                    if (it!=PcSlot.OUTFIT.ordinal && axis==PcAxes.IUNO_CM.ordinal) axis=PcAxes.Z_UP_REVERSE.ordinal
                }
                if (slot==PcSlot.PARTICLES.ordinal) {
                    val fx=vm.pcEffect
                    TextButton(enabled=ready,onClick={
                        if (fx==null) fxPicker.launch(arrayOf("application/zip","application/x-zip-compressed","application/octet-stream"))
                        else vm.choosePcEffect(null)
                    }) {
                        Text(if (fx==null) t("导入飘花特效配色 ZIP","Import petal effect ZIP")
                             else t("移除配色","Remove tint")+"  HSV "+fx.hue+"° ×"+fx.saturation+" ×"+fx.value)
                    }
                }
                val outfit=slot==PcSlot.OUTFIT.ordinal
                val axes=listOf("Y ↑","Z ↑",t("Z ↑ 反向","Z ↑ reversed"),t("Y ↑ 反向","Y ↑ reversed")) +
                    if (outfit) listOf(t("人形参考姿势（厘米）","Humanoid reference (cm)")) else emptyList()
                WuwaChoice(t("坐标系","Coordinates"),axes,axis,ready) { axis=it }
                if (!separate) WuwaChoice(t("颜色贴图","Diffuse"),colors,texture,ready) { texture=it }
                if (source.textures.isNotEmpty() && source.parts.size>1)
                    SwitchRow(t("分部件贴图","Per-part textures"),separate,ready,{ separate=it },null)
                if (outfit) Text(t("仅选肩至脚的衣装部件，缺少骨名时按位置估算。",
                    "Select shoulder-to-foot clothing only. Missing bone names are estimated."))
                if (source.customShader) Text(t("自定义着色器不会导入。","Custom shaders are skipped."))
                TextButton(enabled=ready,onClick={
                    draws=if (draws.size==source.parts.size) emptySet() else source.parts.indices.toSet()
                }) { Text(if (draws.size==source.parts.size) t("清空选择","Clear") else t("全选","Select all")) }
                source.parts.forEachIndexed { i,label ->
                    Row(Modifier.fillMaxWidth().clickable(enabled=ready) {
                        draws=if (i in draws) draws-i else draws+i
                    }.padding(vertical=8.dp),verticalAlignment=Alignment.CenterVertically) {
                        Checkbox(i in draws,null,enabled=ready)
                        Text(label,Modifier.padding(start=8.dp))
                    }
                    if (separate && i in draws) WuwaChoice(t("颜色贴图","Diffuse"),colors,
                        perPart[i] ?: texture,ready) { perPart[i]=it }
                }
            }
        },
        confirmButton={
            Column {
                if (choosing && model<source.models.size) {
                    TextButton(enabled=ready,onClick={ vm.selectPcModel(source.models[model]) }) { Text(t("读取模型","Read model")) }
                } else if (textureMode) {
                    TextButton(enabled=ready && target in roles && texture>0,onClick={
                        vm.convertTexture(target,PcTarget.parts[part],source.textures[texture-1])
                    }) { Text(t("转换","Convert")) }
                } else TextButton(enabled=ready && target in roles && draws.isNotEmpty(),onClick={
                    vm.convertPc(PcSlot.entries[slot],PcAxes.entries[axis],draws.associateWith { i ->
                        val choice=if (separate) perPart[i] ?: texture else texture
                        source.textures.getOrNull(choice-1)
                    },target)
                }) { Text(if (ready) t("转换","Convert") else t("转换中…","Converting…")) }
            }
        },
        dismissButton={ TextButton(onClick=vm::dismissPc,enabled=ready) { Text(t("取消","Cancel")) } })
}

@Composable
private fun WuwaSpecialFeatures(vm: WuwaViewModel, idle: Boolean, server: GameServer) {
    val english = LocalStrings.current.english
    fun t(zh: String, en: String) = if (english) en else zh
    val o by remember(vm) { derivedStateOf { vm.options.copy(values = emptyMap()) } }
    SectionHeader(t("特殊功能", "Special features"), Modifier)
    NteCard(contentPadding = 0.dp, animateSize = false) {
        if (GameServer.supportsLoginCustomization(server.packageName)) {
            WuwaLoginMedia(vm, idle)
            SwitchRow(t("第一人称视角", "First-person view"), o.firstPerson, idle,
                { vm.options = vm.options.copy(firstPerson = it) }, null)
        }
        SwitchRow(t("反虚化", "Anti-fade"), o.effectiveAntiFade, idle && !o.firstPerson,
            { vm.options = vm.options.copy(antiFade = it) }, null)
        SwitchRow(t("隐藏UID", "Hide UID"), o.hideUid, idle,
            { vm.options = vm.options.copy(hideUid = it) }, null)
        if (GameServer.supportsLoginCustomization(server.packageName)) {
            SwitchRow(t("［龙凤］心灵海登陆页面（测试）", "[Dragon & Phoenix] Login screen (Test)"), o.loginRoles, idle,
                { vm.options = vm.options.copy(loginRoles = it) }, null)
        }
        val modTitle = t("MOD（测试）", "MOD (Test)")
        if (GameServer.MODS_AVAILABLE) {
            SwitchRow(modTitle, vm.modsOpen, idle && !vm.pcDirty, vm::setMods, null)
            if (vm.modsOpen) PcGarmentPicker(vm, idle)
        } else {
            LockedWuwaSwitch(modTitle, LocalStrings.current.unsupportedGameVersion)
        }
    }
    if (vm.otherDirty) TextButton(onClick = vm::discard, enabled = idle) { Text(t("撤销未应用的修改", "Discard pending changes")) }
}

// The switch itself is disabled. Cover the thumb too, so a tap anywhere explains the lock.
@Composable
private fun LockedWuwaControl(title: String, reason: String, content: @Composable () -> Unit) {
    val context = LocalContext.current
    Box(Modifier.fillMaxWidth()) {
        Box(Modifier.clearAndSetSemantics {}) { content() }
        Box(Modifier.matchParentSize().clickable(role = Role.Button, onClickLabel = reason) {
            Toast.makeText(context, reason, Toast.LENGTH_SHORT).show()
        }.semantics { contentDescription = title })
    }
}

@Composable
private fun LockedWuwaSwitch(title: String, reason: String) {
    LockedWuwaControl(title, reason) {
        Box(Modifier.alpha(0.42f)) { SwitchRow(title, false, false, {}, null) }
    }
}

@Composable
private fun WuwaFrameOverride(vm: WuwaViewModel, idle: Boolean, expanded: MutableState<String>) {
    val english = LocalStrings.current.english
    fun t(zh: String, en: String) = if (english) en else zh
    val o by remember(vm) { derivedStateOf { vm.options.copy(values = emptyMap()) } }
    val menuTitle = t("拓展游戏帧率选项", "Expand in-game frame rate options")
    val overrideTitle = t("突破游戏帧率上限", "Override game frame rate limit")
    fun closeFirst(name: String) = t("请先关闭「$name」", "Turn off “$name” first")
    if (vm.supportsFrameMenu()) {
        if (o.frameOverride) LockedWuwaSwitch(menuTitle, closeFirst(overrideTitle))
        else SwitchRow(menuTitle, o.menu120, idle, { vm.options = vm.options.withFrameMenu(it) }, null)
    }
    if (vm.supportsQualityMenu()) {
        SwitchRow(t("强制开启更高级别画质预设（测试）", "Enable higher graphics presets (Test)"), o.qualityMenu, idle,
            { vm.options = vm.options.copy(qualityMenu = it) }, null)
    }
    if (o.menu120) LockedWuwaSwitch(overrideTitle, closeFirst(menuTitle))
    else SwitchRow(overrideTitle, o.frameOverride, idle, { vm.options = vm.options.withFrameOverride(it) }, null)
    if (o.frameOverride) {
        // 档位化：90 / 120 / 144 / 165 / 自定义。自定义用数字输入而不是滑块，
        // 避免细调时手指反复摩擦导致取值落在非整数档位上。
        val presets = listOf(90, 120, 144, 165)
        val customIndex = presets.size
        var custom by rememberSaveable { mutableStateOf(o.fps !in presets) }
        val labels = presets.map { "$it FPS" } + t("自定义", "Custom")
        val index = if (custom) customIndex else presets.indexOf(o.fps).coerceAtLeast(0)
        WuwaChoice(t("目标帧率", "Frame rate"), labels, index, idle) { picked ->
            if (picked == customIndex) {
                custom = true
            } else {
                custom = false
                vm.options = vm.options.copy(fps = presets[picked])
            }
        }
        if (custom) {
            var text by remember(o.fps) { mutableStateOf(o.fps.toString()) }
            OutlinedTextField(
                value = text,
                onValueChange = { raw ->
                    val digits = raw.filter { it.isDigit() }.take(3)
                    text = digits
                    digits.toIntOrNull()?.let { if (it in 30..360) vm.options = vm.options.copy(fps = it) }
                },
                label = { Text(t("自定义帧率（30–360）", "Custom FPS (30–360)")) },
                singleLine = true,
                enabled = idle,
                isError = text.toIntOrNull()?.let { it !in 30..360 } ?: true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
    if (vm.supportsPlotFrameRate()) {
        WuwaFrameRateChoice("plot_fps", t("解除剧情帧率限制（测试）", "Unlock cutscene frame rate (Test)"),
            o.plotFps, idle, expanded, vm::selectPlotFps)
    }
    if (vm.supportsEffectFrameRate()) {
        WuwaFrameRateChoice("effect_fps", t("解除游戏特效锁帧", "Unlock effect frame rate"),
            o.effectFps, idle, expanded, vm::selectEffectFps)
    }
}

@Composable
private fun WuwaFrameRateChoice(
    id: String, title: String, fps: Int?, idle: Boolean, expanded: MutableState<String>, select: (Int?) -> Unit,
) {
    val labels = if (LocalStrings.current.english) listOf("Off", "60 FPS", "Unlimited")
        else listOf("关", "60 帧", "不限制")
    val rates = listOf(null, 60, 0)
    val index = rates.indexOf(fps)
    val open = expanded.value == id
    ParamRow(title, labels[index], idle, open, { expanded.value = if (open) "" else id }, null) {
        OptionList(labels, index, idle && open) { choice ->
            expanded.value = ""
            select(rates[choice])
        }
    }
}

private val QualityParameter.Entry.isAdvancedTest get() = key == "render_distance" || isTierSwitch

private fun wuwaTestLabel(title: String, english: Boolean) =
    if (english) "$title (Test)" else "$title（测试）"

@Composable
private fun WuwaParameters(
    vm: WuwaViewModel,
    idle: Boolean,
    column: Int,
    count: Int,
    expanded: MutableState<String>,
    supportsDistance: Boolean,
) {
    val english = LocalStrings.current.english
    fun t(zh: String, en: String) = if (english) en else zh
    val default = if (english) "Default" else "默认"
    val force by remember(vm) { derivedStateOf { vm.options.force } }
    val groups = remember(supportsDistance) {
        QualityParameter.ENTRIES.filterNot {
            it.isExperimental || (it.isAdvancedTest && !supportsDistance) ||
                (it.key == "view_distance" && supportsDistance)
        }.groupBy { it.group }
    }
    // 宽屏下渲染与性能在中栏，画面风格和可折叠的高级设置在右栏。
    val renderColumn = if (count == 3) 1 else 0
    groups.forEach { (group, entries) ->
        val destination = when (group) {
            QualityParameter.Group.PERFORMANCE -> renderColumn
            else -> count - 1
        }
        if (column != destination) return@forEach
        if (group == QualityParameter.Group.ADVANCED) {
            NteCard(contentPadding = 0.dp, animateSize = false) {
                SwitchRow(t("启用高级画质参数", "Enable advanced graphics"), force, idle, { on ->
                    if (!on && (expanded.value.startsWith("distance_") || entries.any { it.key == expanded.value })) {
                        expanded.value = ""
                    }
                    vm.options = vm.options.copy(force = on)
                }, null)
            }
            if (!force) return@forEach
        }
        Column {
            SectionHeader(wuwaLabel(stringResource(group.labelRes), english), Modifier)
            NteCard(contentPadding = 0.dp, animateSize = false) {
                entries.forEach { entry ->
                    key(entry.key) {
                        val label = wuwaLabel(stringResource(entry.labelRes), english)
                        val title = if (entry.isAdvancedTest) wuwaTestLabel(label, english) else label
                        val spec = entry.slider
                        val selected = expanded.value == entry.key
                        val toggle = { expanded.value = if (selected) "" else entry.key }
                        val precision = entry.key == "perf_render_precision"
                        if (precision) {
                            val hasRoot = vm.access.isRootAvailable
                            key(hasRoot) {
                                WuwaChoice(
                                    t("渲染分辨率增强（测试）", "Render resolution boost (Test)"),
                                    listOf(t("默认", "Default"), t("低", "Low"), t("中", "Medium"), t("高", "High")),
                                    vm.options.resolutionBoost, idle && hasRoot,
                                ) { level ->
                                    if (level == 0 && selected) expanded.value = ""
                                    vm.setResolutionBoost(level)
                                }
                            }
                        }
                        if (entry.key == "render_distance") {
                            val gray = remember { ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) }) }
                            Box(if (idle) Modifier else Modifier.graphicsLayer {
                                alpha = 0.38f
                                colorFilter = gray
                            }) {
                                SwitchRow(title, vm.options.distanceSelected, idle, { on ->
                                    expanded.value = ""
                                    vm.options = vm.options.update(entry, entry.valuesOf(if (on) 1 else 0))
                                }, null)
                            }
                            WuwaDistanceRows(vm, idle, expanded, english)
                        } else if (spec != null) {
                            val available = !precision || vm.options.precisionAvailable
                            val editable = idle && available
                            val lockedHint = if (precision && !available && idle) {
                                val message = t("请先开启「渲染分辨率增强」", "Turn on render resolution boost first")
                                val context = LocalContext.current
                                { Toast.makeText(context, message, Toast.LENGTH_SHORT).show() }
                            } else null
                            val raw by remember(vm, entry) { derivedStateOf { vm.options.values[entry.cvarKeys[0]] } }
                            val value = remember(raw) { entry.sliderValue(vm.options.values).coerceIn(spec.min, spec.max) }
                            ParamRow(title, if (raw != null) spec.label(value) else default,
                                editable, selected && available, toggle, null, locked = !available, onLockedClick = lockedHint) {
                                Column(horizontalAlignment = Alignment.End) {
                                    FloatEditor(value, spec.min..spec.max,
                                        ((spec.max - spec.min) / spec.step).roundToInt() - 1, editable, format = spec::label) {
                                        val tick = ((it - spec.min) / spec.step).roundToInt()
                                        vm.options = vm.options.update(entry, entry.valuesOfSlider((spec.min + tick * spec.step).coerceIn(spec.min, spec.max)))
                                    }
                                    TextButton(onClick = { vm.options = vm.options.update(entry, emptyMap()) }, enabled = editable) {
                                        Text(if (english) "Reset" else "恢复默认")
                                    }
                                }
                            }
                        } else {
                            val indices = remember(entry) { entry.tiers.indices.filter { entry.valuesOf(it).isNotEmpty() } }
                            val reset = if (entry.isTierSwitch) wuwaLabel(entry.labelOf(0), english) else default
                            val labels = listOf(reset) + indices.map { wuwaLabel(entry.labelOf(it), english) }
                            val index by remember(vm, entry) { derivedStateOf {
                                if (entry.isTierSwitch) vm.options.tierFor(entry.cvarKeys.single())
                                else indices.indexOf(entry.tierOf(vm.options.values)) + 1
                            } }
                            val grouped = supportsDistance && vm.options.reflectionTier > 0 &&
                                (entry.key == "reflection_quality" || entry.key == "terrain_reflection")
                            val detail = entry.isDetailChoice
                            val available = !grouped && (!detail || vm.access.isRootAvailable)
                            ParamRow(title, labels[index], idle && available, selected && available, toggle, null, locked = !available) {
                                OptionList(labels, index, idle && available && selected) { choice ->
                                    expanded.value = ""
                                    if (detail) vm.setDetail(entry, choice)
                                    else vm.options = vm.options.update(entry,
                                        if (choice == 0) emptyMap() else entry.valuesOf(indices[choice - 1]))
                                }
                            }
                        }
                        if (precision) WuwaFrameOverride(vm, idle, expanded)
                    }
                }
            }
        }
    }
}

@Composable
private fun WuwaDistanceRows(vm: WuwaViewModel, idle: Boolean, expanded: MutableState<String>, english: Boolean) {
    val titles = remember(english) {
        if (english) listOf("View distance", "Grass distance", "Distant vegetation", "Vegetation detail distance", "World partition loading")
        else listOf("视野距离", "草地距离", "远景植被距离", "植被细节距离", "世界分区加载距离")
    }
    val labels = remember(english) {
        if (english) listOf("Very far", "Extremely far", "Farthest") else listOf("很远", "极远", "最远")
    }
    val available = vm.options.distanceEnabled && vm.access.isRootAvailable
    val editable = idle && available
    LaunchedEffect(available) {
        if (!available && expanded.value.startsWith("distance_")) expanded.value = ""
    }
    titles.forEachIndexed { slot, title ->
        val id = "distance_$slot"
        key(id) {
            val selected = vm.distanceLevels[slot] - '1'
            val open = expanded.value == id
            ParamRow(wuwaTestLabel(title, english), labels[selected], editable, open && available,
                { expanded.value = if (open) "" else id }, null, locked = !available) {
                OptionList(labels, selected, editable) { choice ->
                    expanded.value = ""
                    vm.setDistance(slot, choice + 1)
                }
            }
        }
    }
}

private fun wuwaLabel(label: String, english: Boolean): String = if (!english) label else when (label) {
    "渲染与性能" -> "Rendering and performance"
    "画面风格" -> "Picture"
    "高级设置参数" -> "Advanced settings"
    "渲染精度" -> "Render scale"
    "强制启用插帧（实验）" -> "Force frame generation (experimental)"
    "强制启用Vulkan（实验）" -> "Force Vulkan (experimental)"
    "锐化" -> "Sharpening"
    "暗部" -> "Shadows"
    "高光" -> "Highlights"
    "反射质量" -> "Reflection quality"
    "地形反射" -> "Terrain reflections"
    "综合反射质量" -> "Combined reflection quality"
    "静态模型精度增强" -> "Static mesh detail boost"
    "远景贴图质量增强" -> "Distant texture quality boost"
    "植被模型精度增强" -> "Vegetation detail boost"
    "模型缓存容量增强" -> "Mesh streaming pool boost"
    "纹理缓存容量增强" -> "Texture streaming pool boost"
    "视野距离" -> "View distance"
    "渲染距离增强" -> "Render distance boost"
    "低" -> "Low"
    "中" -> "Medium"
    "高" -> "High"
    "极致（谨慎）" -> "Extreme (caution)"
    "极限（谨慎）" -> "Limit (caution)"
    "开", "开启" -> "On"
    "关" -> "Off"
    else -> label
}

internal fun GameServer.regionLabel(english: Boolean) = if (!english) displayName else when (this) {
    GameServer.CHINA_OFFICIAL -> "China"
    GameServer.CHINA_BILIBILI -> "Bilibili"
    GameServer.GLOBAL -> "Global (TW/HK/MO)"
}

