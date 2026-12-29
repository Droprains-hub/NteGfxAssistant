package com.yunxi.ntegfx.ui.config

import android.content.SharedPreferences
import com.yunxi.ntegfx.data.GenshinRegion
import com.yunxi.ntegfx.data.Channel
import com.yunxi.ntegfx.data.UnityGraphicsRegion
import com.yunxi.ntegfx.data.ZenlessRegion
import com.yunxi.ntegfx.data.ZenlessSettings
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.yunxi.ntegfx.core.lsp.readModuleSettings
import com.yunxi.ntegfx.core.lsp.StarRailFrameReceiver
import com.yunxi.ntegfx.core.root.GenshinGraphics
import com.yunxi.ntegfx.core.root.GenshinResources
import com.yunxi.ntegfx.core.root.GenshinSettings
import com.yunxi.ntegfx.data.EndfieldResolution
import com.yunxi.ntegfx.ui.AppViewModel
import com.yunxi.ntegfx.ui.DiscardChangesDialog
import com.yunxi.ntegfx.ui.LocalStrings
import com.yunxi.ntegfx.ui.components.NteCard
import com.yunxi.ntegfx.ui.components.NteChoiceButton
import com.yunxi.ntegfx.ui.components.NteSwitch
import com.yunxi.ntegfx.ui.components.gameIconRes
import com.yunxi.ntegfx.ui.text.DisplayText as Text
import com.yunxi.ntegfx.ui.theme.LocalNteDimens
import com.yunxi.ntegfx.data.GenshinCaption
import com.yunxi.ntegfx.data.GenshinEngine
import com.yunxi.ntegfx.data.GenshinLevel
import com.yunxi.ntegfx.data.GenshinDistances
import com.yunxi.ntegfx.data.GenshinRenderSettings
import com.yunxi.ntegfx.data.GenshinResolution
import com.yunxi.ntegfx.data.StarRailEngine
import com.yunxi.ntegfx.data.StarRailRegion
import com.yunxi.ntegfx.data.StarRailFrameMenu
import io.github.libxposed.service.XposedService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class GenshinRemote(
    val fps: Int,
    val railResolution: EndfieldResolution,
    val render: GenshinRenderSettings,
    val uid: Boolean,
    val pcUi: Boolean,
    val antiFade: Boolean,
    val frameMenu: Boolean,
) {
    fun save(prefs: SharedPreferences, server: UnityGraphicsRegion, requestedFps: Int?): Int {
        val edit = prefs.edit()
            .putBoolean(GenshinCaption.ENABLED, uid)
            .remove(GenshinCaption.TEXT)
            .putBoolean(GenshinEngine.ANTI_FADE, antiFade)
        if (server != ZenlessRegion) edit.remove("hide_uid").putBoolean(GenshinEngine.PC_UI, pcUi)
        if (server is StarRailRegion) {
            edit.putString(GenshinEngine.RES, railResolution.name)
            return StarRailFrameReceiver.saveSettings(prefs, edit, frameMenu, requestedFps)
        }
        edit.remove(GenshinEngine.FPS)
            .putString(GenshinEngine.RES, render.resolution.stored)
            .putBoolean(GenshinEngine.FRAME_MENU, frameMenu)
        if (server is GenshinRegion) {
            val distances = render.distances
            edit.remove(GenshinEngine.LEGACY_RESOURCE_MODE)
                .putBoolean(GenshinEngine.EFFECTS, render.effects)
                .remove("scene_distance")
                .putBoolean(GenshinEngine.DISTANCE_ENABLED, render.distanceEnabled)
                .putInt(GenshinEngine.VEGETATION, distances.vegetation.multiplier)
                .putInt(GenshinEngine.CHARACTERS, distances.characters.multiplier)
                .putInt(GenshinEngine.BUILDINGS, distances.distantScene.multiplier)
                .putInt(GenshinEngine.TERRAIN, distances.distantScene.index)
                .putInt(GenshinEngine.LIGHT, distances.distantScene.index)
                .putInt(GenshinEngine.TEXTURE, distances.distantScene.index)
        }
        check(edit.commit())
        return 0
    }
}

@Composable
internal fun GenshinConfigScreen(vm: AppViewModel, onSwitchGame: () -> Unit) {
    val strings = LocalStrings.current
    fun label(zh: String, en: String) = if (strings.english) en else zh
    val context = LocalContext.current
    val rail = vm.channel == Channel.STAR_RAIL
    val zenless = vm.channel == Channel.ZZZ
    val server: UnityGraphicsRegion = when {
        zenless -> ZenlessRegion
        rail -> vm.starRailRegion
        else -> vm.genshinRegion
    }
    val resources = remember(context, server) { (server as? GenshinRegion)?.takeIf { GenshinResources.AVAILABLE }?.let { GenshinResources(context, it) } }
    var custom by rememberSaveable { mutableStateOf(false) }
    val blocked = LocalVersionBlocked.current
    val graphics = remember(context, server, blocked) {
        if (!blocked && server is GenshinRegion) {
            GenshinGraphics(context, server).takeIf { it.hasLegacyPreferences }
        } else null
    }
    val scope = rememberCoroutineScope()
    val service = vm.lsp?.service?.takeUnless { vm.vectorDetected }
    var pendingAction by remember(service, server) { mutableStateOf<(() -> Unit)?>(null) }
    val pendingScope = pendingAction != null
    var scopeAttempt by remember { mutableIntStateOf(0) }
    var saved by remember { mutableStateOf<GenshinSettings?>(null) }
    var draft by remember { mutableStateOf(GenshinSettings()) }
    var uid by remember { mutableStateOf(false) }
    var savedUid by remember { mutableStateOf<Boolean?>(null) }
    var engineFps by remember { mutableStateOf(0) }
    var savedFps by remember { mutableStateOf(0) }
    var frameMenu by remember { mutableStateOf(false) }
    var savedFrameMenu by remember { mutableStateOf(false) }
    var railResolution by remember { mutableStateOf(EndfieldResolution.ORIGINAL) }
    var savedRailResolution by remember { mutableStateOf(EndfieldResolution.ORIGINAL) }
    var render by remember { mutableStateOf(GenshinRenderSettings()) }
    var savedRender by remember { mutableStateOf(GenshinRenderSettings()) }
    var pcUi by remember { mutableStateOf(false) }
    var savedPcUi by remember { mutableStateOf(false) }
    var antiFade by remember { mutableStateOf(false) }
    var savedAntiFade by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val frames = resources?.let { rememberGenshinFrameOption(vm, it, busy) }
    val uidChanged = savedUid != null && savedUid != uid
    val engineChanged = savedUid != null && (engineFps != savedFps || railResolution != savedRailResolution || render != savedRender ||
        pcUi != savedPcUi || antiFade != savedAntiFade || frameMenu != savedFrameMenu)
    val legacyChanged = saved != null && saved != draft
    val moduleChanged = uidChanged || engineChanged
    val changed = legacyChanged || moduleChanged || frames?.changed == true
    val writable = saved != null && !busy && vm.root.granted
    val remoteWritable = service != null && savedUid != null && !busy && !pendingScope && vm.root.granted
    LaunchedEffect(vm.root.granted, graphics) {
        if (!vm.root.granted || graphics == null) return@LaunchedEffect
        val state = withContext(Dispatchers.IO) { runCatching { graphics.read() }.getOrNull() }
        if (state != null) {
            saved = state
            draft = state
        } // Only a recognized legacy installation needs the resource restore card.
    }
    LaunchedEffect(service, server, blocked) {
        if (blocked) return@LaunchedEffect
        savedUid = null
        val current = service ?: return@LaunchedEffect
        val state = withContext(Dispatchers.IO) {
            runCatching {
                readModuleSettings {
                    val prefs = current.getRemotePreferences(server.prefs)
                    if (zenless) {
                        val settings = ZenlessSettings.read(prefs.all)
                        return@readModuleSettings GenshinRemote(
                            fps = 0,
                            railResolution = EndfieldResolution.ORIGINAL,
                            render = GenshinRenderSettings(resolution = settings.resolution),
                            uid = settings.hideUid, pcUi = false,
                            antiFade = settings.antiFade, frameMenu = settings.frameMenu,
                        )
                    }
                    val values = prefs.all
                    GenshinRemote(
                        fps = if (rail) StarRailFrameReceiver.readRate(prefs) else 0,
                        railResolution = if (rail) GenshinEngine.resolution(values[GenshinEngine.RES] as? String)
                            else EndfieldResolution.ORIGINAL,
                        render = if (rail) GenshinRenderSettings() else GenshinRenderSettings.read(values),
                        uid = values[GenshinCaption.ENABLED] == true,
                        pcUi = values[GenshinEngine.PC_UI] == true,
                        antiFade = values[GenshinEngine.ANTI_FADE] == true,
                        frameMenu = if (server is GenshinRegion) GenshinEngine.frameMenuEnabled(server, values)
                            else values[StarRailFrameMenu.ENABLED] == true,
                    )
                }
            }.getOrNull()
        }
        if (state == null) {
            error = label("读取模块设置失败，请稍后重试", "Could not read module settings. Try again later.")
            return@LaunchedEffect
        }
        savedFps = state.fps
        engineFps = savedFps
        savedFrameMenu = state.frameMenu
        frameMenu = savedFrameMenu
        savedRailResolution = state.railResolution
        railResolution = savedRailResolution
        savedRender = state.render
        render = savedRender
        savedUid = state.uid
        uid = state.uid
        savedPcUi = state.pcUi
        pcUi = savedPcUi
        savedAntiFade = state.antiFade
        antiFade = savedAntiFade
    }
    if (rail && savedUid != null && !busy) {
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        LaunchedEffect(lifecycle, service, server) {
            val current = service ?: return@LaunchedEffect
            lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                StarRailFrameReceiver.changes.collect {
                    val fromGame = withContext(Dispatchers.IO) {
                        runCatching { StarRailFrameReceiver.readRate(current.getRemotePreferences(server.prefs)) }
                            .getOrNull()
                    } ?: return@collect
                    if (!busy) {
                        if (engineFps == savedFps) engineFps = fromGame
                        savedFps = fromGame
                    }
                }
            }
        }
    }
    // A user can also grant scope in the manager without the request callback arriving.
    LaunchedEffect(vm.lspActive, server, service, pendingScope) {
        if (vm.lspActive && pendingScope) {
            val action = pendingAction
            pendingAction = null
            action?.invoke()
        }
    }
    fun setWithScope(enabled: Boolean, apply: (Boolean) -> Unit) {
        error = ""
        if (!enabled || vm.lspActive) {
            apply(enabled)
            return
        }
        val failed = label("请在 LSPosed 勾选${strings.channelName(vm.channel)}",
            "Select ${strings.channelName(vm.channel)} in LSPosed")
        val current = service
        if (current == null) {
            error = failed
            return
        }
        val attempt = ++scopeAttempt
        pendingAction = { apply(true) }
        fun waiting() = attempt == scopeAttempt && vm.lsp?.service === current &&
            vm.activePackage == server.pkg && pendingAction != null
        fun finish(approved: Boolean) {
            scope.launch {
                if (!waiting()) return@launch
                val granted = approved || withContext(Dispatchers.IO) {
                    runCatching { readModuleSettings { server.pkg in current.scope } }.getOrDefault(false)
                }
                if (!waiting()) return@launch
                pendingAction = null
                if (granted) apply(true) else error = failed
                vm.refreshLsp()
            }
        }
        scope.launch {
            kotlinx.coroutines.delay(30000L)
            if (waiting()) finish(false)
        }
        runCatching {
            current.requestScope(listOf(server.pkg), object : XposedService.OnScopeEventListener {
                override fun onScopeRequestApproved(packages: List<String>) = finish(server.pkg in packages)
                override fun onScopeRequestFailed(message: String) = finish(false)
            })
        }.onFailure { finish(false) }
    }
    UnityConfigLayout(vm, server, busy || pendingScope, changed, onSwitchGame) {
        if (frames != null) GenshinFrameCard(frames, busy || pendingScope) { error = "" }
        @Composable fun rootStatus() {
            if (!vm.root.granted) Text(label("需要 Root 权限", "Root required"))
            if (vm.vectorDetected) {
                Text(strings.vectorUnsupported)
            } else if (vm.lsp != null && service == null) {
                Text(if (vm.lspActive) strings.moduleServiceMissing else strings.lspEnableHint)
            }
        }
        if (frames == null) rootStatus()
        if (zenless) {
            GenshinSwitchCard(
                label("渲染分辨率增强", "Enhance render resolution"),
                render.resolution == GenshinResolution.NATIVE, remoteWritable,
            ) { enabled ->
                setWithScope(enabled) { render = render.copy(resolution = ZenlessSettings(it).resolution) }
            }
            GenshinSwitchCard(
                label("拓展游戏帧率选项", "Expand in-game frame rate options"),
                frameMenu, remoteWritable,
            ) { enabled -> setWithScope(enabled) { frameMenu = it } }
            GenshinSwitchCard(label("反虚化", "Anti-fade"), antiFade, remoteWritable) { enabled ->
                setWithScope(enabled) { antiFade = it }
            }
        } else if (rail) NteCard {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(strings.frameRate, style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    val rates = StarRailEngine.rates
                    for (fps in listOf(0) + rates) {
                        NteChoiceButton(if (fps == 0) label("原版", "Auto") else fps.toString(), engineFps == fps, Modifier.weight(1f),
                            height = 42.dp, compact = true, enabled = remoteWritable) {
                            setWithScope(fps != 0) { engineFps = fps }
                        }
                    }
                    val manual = engineFps != 0 && engineFps !in rates
                    NteChoiceButton(if (manual) engineFps.toString() else label("自定义", "Custom"),
                        manual, Modifier.weight(1f), height = 42.dp, compact = true, enabled = remoteWritable) {
                        custom = true
                    }
                }
            }
        }
        if (rail) {
            GenshinSwitchCard(
                label("拓展游戏帧率选项", "Expand in-game frame rate options"),
                frameMenu, remoteWritable,
                description = label(
                    "开启此功能后，将会在游戏内的帧率选项拓展 90 和 120 帧选项，开启后将自动切换刷新率为对应选项，和上方的帧率设置冲突。此功能仅供测试使用，请勿跳脸官方",
                    "Adds 90 and 120 FPS in the game and requests the corresponding display refresh rate. Conflicts with the frame rate setting above. For testing only. Please keep a low profile.",
                ),
            ) { enabled -> setWithScope(enabled) { frameMenu = it } }
        } else if (server is GenshinRegion && server.hasGraphicsExtras) {
            GenshinSwitchCard(
                label("拓展游戏帧率选项", "Expand in-game frame rate options"),
                frameMenu, remoteWritable,
                warning = remember(strings.english) { genshinFrameWarning(strings.english) },
            ) { enabled -> setWithScope(enabled) { frameMenu = it } }
        }
        if (frames != null) rootStatus()
        if (rail) NteCard {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(label("渲染分辨率", "Render resolution"), style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (tier in listOf(EndfieldResolution.ORIGINAL, EndfieldResolution.NATIVE)) {
                        val title = if (tier == EndfieldResolution.ORIGINAL) label("原版", "Game default")
                            else label("设备原生", "Device native")
                        NteChoiceButton(title, railResolution == tier, Modifier.weight(1f), enabled = remoteWritable) {
                            setWithScope(tier != EndfieldResolution.ORIGINAL) { railResolution = tier }
                        }
                    }
                }
            }
        } else if (!zenless) GenshinRenderCards(render, remoteWritable) { requiresScope, next ->
            setWithScope(requiresScope) { render = next }
        }
        if (!zenless) {
            GenshinSwitchCard("PC UI", pcUi, remoteWritable) { enabled ->
                setWithScope(enabled) { pcUi = it }
            }
            GenshinSwitchCard(label("近景反虚化", "Near-camera anti-fade"), antiFade, remoteWritable) { enabled ->
                setWithScope(enabled) { antiFade = it }
            }
        }
        if (graphics?.hasLegacyPreferences == true && saved != null && saved != GenshinSettings()) NteCard {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(label("旧版资源设置", "Legacy resource settings"), style = MaterialTheme.typography.titleSmall)
                // Older releases modified AndroidPerf for resolution and the fifth FPS option.
                NteChoiceButton(label("恢复原版", "Restore original"),
                    draft == GenshinSettings(),
                    Modifier.fillMaxWidth(), enabled = writable) {
                    draft = GenshinSettings()
                    error = ""
                }
            }
        }
        GenshinSwitchCard(label("隐藏UID", "Hide UID"), uid, remoteWritable) { enabled ->
            setWithScope(enabled) { uid = it }
        }
        if (pendingScope) Text(label("请在通知栏确认作用域申请，授权后保存设置。",
            "Approve the scope request in notifications, then save settings."), style = MaterialTheme.typography.bodySmall)
        if (rail && custom && remoteWritable) {
            CustomFpsDialog(
                current = engineFps,
                range = GenshinEngine.range,
                fieldLabel = label("目标帧率", "Target FPS"),
                onDismiss = { custom = false },
                onConfirm = { value ->
                    custom = false
                    setWithScope(true) { engineFps = value }
                },
            )
        }
        Button(onClick = {
            val request = draft
            val original = saved
            val current = service
            val requestedFps = engineFps.takeIf { it != savedFps }
            val module = if (moduleChanged) GenshinRemote(
                engineFps, railResolution, render, uid, pcUi, antiFade, frameMenu,
            ) else null
            fun commitModule(): Int {
                if (module == null) return 0
                return module.save(checkNotNull(current).getRemotePreferences(server.prefs), server, requestedFps)
            }
            busy = true
            scope.launch {
                try {
                    if (graphics != null && original != null && request != original) {
                        // Re-read the resource after restoring the old PlayerPrefs backup.
                        val requested120 = frames?.takeIf { it.changed }?.checked
                        val restore = request.copy(legacyMenu120 = original.legacyMenu120 && requested120 != false)
                        val result = withContext(Dispatchers.IO) {
                            graphics.apply(original, restore)
                            if (graphics.hasLegacyPreferences) graphics.read() else GenshinSettings()
                        }
                        saved = result
                        draft = result
                        if (frames != null) {
                            frames.read()
                            if (requested120 != null) {
                                check(frames.writable)
                                frames.checked = requested120
                            }
                        }
                    }
                    val committedFps = if (frames?.changed == true) {
                        // Commit both edits together, rolling the resource file back if the module write fails.
                        frames.save { commitModule() }
                        if (original != null && !legacyChanged) {
                            // A separate legacy restore must compare against the new fifth-entry state.
                            val updated = original.copy(legacyMenu120 = frames.checked)
                            saved = updated
                            draft = updated
                        }
                        0
                    } else if (module != null) withContext(Dispatchers.IO) { commitModule() } else 0
                    if (module != null) {
                        savedRailResolution = module.railResolution
                        savedRender = module.render
                        engineFps = committedFps
                        savedFps = committedFps
                        savedFrameMenu = module.frameMenu
                        savedUid = module.uid
                        savedPcUi = module.pcUi
                        savedAntiFade = module.antiFade
                    }
                    error = ""
                } catch (e: Exception) {
                    if (e.message == "changed" && frames?.changed == true) frames.invalidate()
                    error = when (e.message) {
                        "running" -> label("请先退出${strings.channelName(vm.channel)}", "Close ${strings.channelName(vm.channel)} first")
                        "changed" -> label("设置已变化，请重新进入", "Reopen to refresh settings")
                        else -> label("保存失败，请检查权限和游戏资源", "Check permissions and game resources")
                    }
                } finally { busy = false }
            }
        }, enabled = changed && !busy && !pendingScope && !blocked &&
            (!moduleChanged || remoteWritable) && (!legacyChanged || writable) &&
            (frames?.changed != true || frames.writable), modifier = Modifier.fillMaxWidth()) {
            Text(label("保存设置", "Save settings"))
        }
        val resetModule = remoteWritable && (engineFps != 0 || railResolution != EndfieldResolution.ORIGINAL ||
            render != GenshinRenderSettings() || uid || pcUi || antiFade || frameMenu)
        if (frames?.canReset == true || resetModule || (writable && draft != GenshinSettings())) {
            TextButton(onClick = {
                frames?.reset()
                if (writable) draft = GenshinSettings()
                if (resetModule) {
                    railResolution = EndfieldResolution.ORIGINAL
                    render = GenshinRenderSettings()
                    engineFps = 0
                    frameMenu = false
                    uid = false
                    pcUi = false
                    antiFade = false
                }
                error = ""
            }, enabled = !busy && !pendingScope && frames?.reading != true) {
                Text(label("恢复默认", "Reset to default"))
            }
        }
        if (error.isNotEmpty()) Text(error, style = MaterialTheme.typography.bodySmall)
        if (vm.canLaunchGame) {
            NteChoiceButton(strings.launchGame, false, Modifier.fillMaxWidth(), enabled = !busy && !changed) { vm.launchGame() }
        }
    }
}

@Composable
private fun UnityConfigLayout(
    vm: AppViewModel,
    server: UnityGraphicsRegion,
    busy: Boolean,
    changed: Boolean,
    onSwitchGame: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val d = LocalNteDimens.current
    val strings = LocalStrings.current
    val zenless = server == ZenlessRegion
    var picker by rememberSaveable { mutableStateOf(false) }
    var pending by remember { mutableStateOf<(() -> Unit)?>(null) }
    fun leave(action: () -> Unit) {
        if (changed) pending = action else action()
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())
        .padding(horizontal = d.pagePadding, vertical = 26.dp),
        verticalArrangement = Arrangement.spacedBy(d.cardGap)) {
        ConfigPageTitle(strings.channelName(vm.channel), !busy, { leave(onSwitchGame) })
        if (zenless) {
            CurrentServerCard(
                title = if (strings.english) server.labelEn else server.labelZh,
                pkg = server.pkg,
                icon = vm.channel.gameIconRes(),
                installed = vm.snapshot?.installed == true,
                enabled = !busy && vm.canSwitchGame,
                expanded = picker,
            ) { picker = true }
        } else NteCard(onClick = if (!busy) ({ leave { picker = true } }) else null) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(if (strings.english) server.labelEn else server.labelZh, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                Icon(Icons.Filled.KeyboardArrowDown, strings.display(strings.serverPicker))
            }
        }
        VersionGate(gap = d.cardGap, content = content)
    }
    if (picker) ServerPickerSheet(vm, if (zenless) strings.inUse else strings.installed) { picker = false }
    pending?.let { action ->
        DiscardChangesDialog(message = strings.discardEditsPrompt, onDismiss = { pending = null },
            onDiscard = { pending = null; action() })
    }
}

@Composable
private fun GenshinResolutionCard(
    resolution: GenshinResolution,
    enabled: Boolean,
    onChange: (GenshinResolution) -> Unit,
) {
    val english = LocalStrings.current.english
    fun label(zh: String, en: String) = if (english) en else zh
    NteCard {
        Text(label("渲染分辨率增强", "Enhance render resolution"), style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(8.dp))
        GenshinChoices(GenshinResolution.entries, resolution, enabled, name = {
            when (it) {
                GenshinResolution.ORIGINAL -> label("原版", "Default")
                GenshinResolution.K1 -> "1K"
                GenshinResolution.K2 -> "2K"
                GenshinResolution.NATIVE -> label("原生", "Native")
            }
        }, onSelect = onChange)
    }
}

@Composable
private fun GenshinRenderCards(
    settings: GenshinRenderSettings,
    enabled: Boolean,
    onChange: (Boolean, GenshinRenderSettings) -> Unit,
) {
    val english = LocalStrings.current.english
    fun label(zh: String, en: String) = if (english) en else zh
    GenshinResolutionCard(settings.resolution, enabled) {
        onChange(it != GenshinResolution.ORIGINAL, settings.copy(resolution = it))
    }
    GenshinSwitchCard(
        label("特效分辨率增强", "Boost effect resolution"), settings.effects, enabled,
    ) { onChange(it, settings.copy(effects = it)) }

    val distances = settings.distances
    fun updateDistances(next: GenshinDistances) {
        onChange(next != GenshinDistances(), settings.copy(distances = next))
    }
    NteCard {
        GenshinSwitchRow(label("渲染距离增强", "Enhance render distance"), settings.distanceEnabled, enabled) {
            onChange(it, settings.copy(distanceEnabled = it))
        }
        if (settings.distanceEnabled) {
            Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                GenshinLevelRow(label("植被渲染距离增强", "Vegetation render distance"), distances.vegetation, enabled) {
                    updateDistances(distances.copy(vegetation = it))
                }
                GenshinLevelRow(label("人物渲染距离增强", "Character render distance"), distances.characters, enabled) {
                    updateDistances(distances.copy(characters = it))
                }
                GenshinLevelRow(label("远景渲染增强", "Distant scenery"), distances.distantScene, enabled) {
                    updateDistances(distances.copy(distantScene = it))
                }
            }
        }
    }
}

@Composable
private fun GenshinLevelRow(title: String, level: GenshinLevel, enabled: Boolean, onSelect: (GenshinLevel) -> Unit) {
    val english = LocalStrings.current.english
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, style = MaterialTheme.typography.labelLarge)
        GenshinChoices(GenshinLevel.entries, level, enabled, name = {
            when (it) {
                GenshinLevel.ORIGINAL -> if (english) "Default" else "默认"
                GenshinLevel.LOW -> if (english) "Low" else "低"
                GenshinLevel.MEDIUM -> if (english) "Medium" else "中"
                GenshinLevel.HIGH -> if (english) "High" else "高"
            }
        }, onSelect = onSelect)
    }
}

@Composable
private fun <T> GenshinChoices(
    options: List<T>, selected: T?, enabled: Boolean, name: (T) -> String, onSelect: (T) -> Unit,
) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (option in options) {
            NteChoiceButton(name(option), selected == option, Modifier.weight(1f),
                height = 42.dp, enabled = enabled, compact = true) { onSelect(option) }
        }
    }
}

internal fun genshinFrameWarning(english: Boolean): AnnotatedString {
    val warning = if (english)
        "Do not use this feature in **Spiral Abyss**, **Imaginarium Theater**, or **Stygian Onslaught**."
    else "禁止使用本功能挑战**深境螺旋**、**幻想真境剧诗**和**幽境危战**"
    return buildAnnotatedString {
        warning.split("**").forEachIndexed { i, text ->
            if (i % 2 == 0) append(text)
            else withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(text) }
        }
    }
}

@Composable
private fun GenshinSwitchRow(title: String, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
        NteSwitch(checked = checked, enabled = enabled, onCheckedChange = onChange)
    }
}

@Composable
internal fun GenshinSwitchCard(
    title: String,
    checked: Boolean,
    enabled: Boolean,
    description: String? = null,
    warning: AnnotatedString? = null,
    onChange: (Boolean) -> Unit,
) {
    NteCard {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            GenshinSwitchRow(title, checked, enabled, onChange)
            if (description != null) Text(description, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (warning != null) androidx.compose.material3.Text(
                warning, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
            )
        }
    }
}
