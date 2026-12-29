package com.yunxi.ntegfx.ui.config

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import com.yunxi.ntegfx.ui.text.DisplayText as Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.yunxi.ntegfx.core.lsp.EndfieldPreferences
import com.yunxi.ntegfx.core.lsp.EndfieldSettings
import com.yunxi.ntegfx.core.lsp.readModuleSettings
import com.yunxi.ntegfx.data.AzurFpsOptions
import com.yunxi.ntegfx.data.EndfieldGraphics
import com.yunxi.ntegfx.data.EndfieldDisplayOptions
import com.yunxi.ntegfx.data.EndfieldOverlayPalette
import com.yunxi.ntegfx.data.EndfieldResolution
import com.yunxi.ntegfx.data.EndfieldRegion
import com.yunxi.ntegfx.ui.AppViewModel
import com.yunxi.ntegfx.ui.DiscardChangesDialog
import com.yunxi.ntegfx.ui.LocalStrings
import com.yunxi.ntegfx.ui.components.NteCard
import com.yunxi.ntegfx.ui.components.NteChoiceButton
import com.yunxi.ntegfx.ui.components.NteSwitch
import com.yunxi.ntegfx.ui.theme.LocalNteDimens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun EndfieldConfigScreen(vm: AppViewModel, onSwitchGame: () -> Unit) {
    val strings = LocalStrings.current
    var showPicker by rememberSaveable { mutableStateOf(false) }
    val region = vm.endfieldRegion
    key(region) {
        EndfieldRegionSettings(vm, region, onSwitchGame, onPickRegion = { showPicker = true })
    }
    if (showPicker) {
        ServerPickerSheet(
            vm = vm,
            selectedStateLabel = strings.installed,
            onDismiss = { showPicker = false },
        )
    }
}

@Composable
private fun EndfieldRegionSettings(
    vm: AppViewModel,
    region: EndfieldRegion,
    onSwitchGame: () -> Unit,
    onPickRegion: () -> Unit,
) {
    val strings = LocalStrings.current
    fun label(zh: String, en: String) = if (strings.english) en else zh

    val scheme = MaterialTheme.colorScheme
    val canvas = scheme.surface.copy(alpha = 1f)
    val overlayPalette = EndfieldOverlayPalette(
        surface = canvas.toArgb(),
        input = scheme.primary.copy(alpha = 0.06f).compositeOver(canvas).toArgb(),
        border = scheme.primary.copy(alpha = 0.25f).compositeOver(canvas).toArgb(),
        text = scheme.onSurface.toArgb(),
        supportingText = scheme.onSurfaceVariant.toArgb(),
        accent = scheme.primary.toArgb(),
        onAccent = scheme.onPrimary.toArgb(),
    )
    val dimensions = LocalNteDimens.current
    val supportedLoader = !vm.vectorDetected
    val service = vm.lsp?.service?.takeIf { supportedLoader }
    val scope = rememberCoroutineScope()
    var fps by rememberSaveable { mutableStateOf(0) }
    var custom by rememberSaveable { mutableStateOf(false) }
    var customValue by rememberSaveable { mutableStateOf("") }
    var resolutionName by rememberSaveable { mutableStateOf(EndfieldResolution.ORIGINAL.name) }
    var antiDither by rememberSaveable { mutableStateOf(false) }
    var hideUid by rememberSaveable { mutableStateOf(false) }
    var desktopUi by rememberSaveable { mutableStateOf(false) }
    var saved by remember { mutableStateOf<EndfieldSettings?>(null) }
    var saving by remember { mutableStateOf(false) }
    var liveFps by remember { mutableStateOf(false) }
    var savingLiveFps by remember { mutableStateOf(false) }
    val scopeConfirmed = vm.lsp?.authorized
    val scopeChecked = vm.lsp != null
    var status by remember { mutableStateOf("") }
    var pendingNavigation by remember { mutableStateOf<(() -> Unit)?>(null) }

    fun restoreDraft(state: EndfieldSettings) {
        fps = state.fps
        custom = fps != 0 && fps !in EndfieldGraphics.fpsPresets
        customValue = if (custom) fps.toString() else ""
        resolutionName = state.display.resolution.name
        antiDither = state.display.antiDither
        hideUid = state.display.hideUid
        desktopUi = state.display.desktopUi
        status = ""
    }

    LaunchedEffect(service) {
        val connected = service
        saved = null
        if (connected == null) return@LaunchedEffect
        val state = withContext(Dispatchers.IO) {
            runCatching { readModuleSettings { EndfieldPreferences.read(connected, region) } }.getOrNull()
        }
        if (state == null) {
            status = label("读取模块设置失败", "Could not read module settings")
            return@LaunchedEffect
        }
        liveFps = state.liveFps
        restoreDraft(state)
        saved = state
    }

    val targetFps = if (custom) customValue.toIntOrNull()?.takeIf(AzurFpsOptions::isValid) else fps
    val display = EndfieldDisplayOptions(EndfieldResolution.read(resolutionName), antiDither, desktopUi, hideUid)
    val hasChanges = saved?.let { it.fps != targetFps || it.display != display } == true
    val installedVersion = vm.snapshot?.takeIf { it.channel == vm.channel }?.gameVersion
    val canNavigate = !saving && !savingLiveFps

    fun navigate(action: () -> Unit) {
        if (!canNavigate) return
        val hasDraft = saved == null && (targetFps != 0 || display != EndfieldDisplayOptions())
        if (hasChanges || hasDraft) pendingNavigation = action else action()
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = dimensions.pagePadding, vertical = 26.dp),
        verticalArrangement = Arrangement.spacedBy(dimensions.cardGap),
    ) {
        ConfigPageTitle(strings.channelName(vm.channel), canNavigate, { navigate(onSwitchGame) })
        NteCard(onClick = if (canNavigate) ({ navigate(onPickRegion) }) else null) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (strings.english) region.labelEn else region.labelZh,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleSmall,
                )
                Icon(Icons.Filled.KeyboardArrowDown, contentDescription = strings.display(strings.serverPicker))
            }
        }
        /* Only surface a problem; a healthy module needs no banner. */
        val hint = when {
            vm.vectorDetected -> strings.vectorUnsupported
            !scopeChecked -> null
            service == null && vm.lspActive -> strings.moduleServiceMissing
            service == null -> label("请在 LSPosed 中启用画质助手", "Enable the assistant in LSPosed")
            scopeConfirmed == false -> label("请在 LSPosed 作用域中勾选当前渠道", "Select this client in the LSPosed scope")
            scopeConfirmed == null -> label("作用域未确认，请在 LSPosed 检查当前渠道", "Check this client in the LSPosed scope")
            installedVersion != null && installedVersion != "1.7.2" ->
                label("当前适配终末地 1.7.2", "Supports Endfield 1.7.2")
            else -> null
        }
        if (hint != null) {
            NteCard {
                Text(hint, style = MaterialTheme.typography.bodyMedium)
            }
        }
        NteCard {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(strings.frameRate, style = MaterialTheme.typography.titleSmall)
                FrameRateChoices(
                    presets = EndfieldGraphics.fpsPresets,
                    current = fps,
                    custom = custom,
                    enabled = supportedLoader,
                    onPreset = { value ->
                        fps = value
                        custom = false
                        status = ""
                    },
                    onCustom = {
                        custom = true
                        status = ""
                    },
                )
                if (custom) {
                    OutlinedTextField(
                        value = customValue,
                        enabled = supportedLoader,
                        onValueChange = { value ->
                            customValue = value.filter { it in '0'..'9' }.take(3)
                            status = ""
                        },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(label("目标帧率", "Target FPS")) },
                        supportingText = { Text("${AzurFpsOptions.MIN}–${AzurFpsOptions.MAX} FPS") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        isError = customValue.isNotEmpty() && targetFps == null,
                    )
                }
            }
        }
        NteCard {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    label("实时帧率设置", "Live frame rate settings"),
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleSmall,
                )
                NteSwitch(
                    checked = liveFps,
                    enabled = supportedLoader && saved != null && scopeChecked && scopeConfirmed != false && !savingLiveFps,
                    onCheckedChange = { enabled ->
                        val connected = service ?: return@NteSwitch
                        savingLiveFps = true
                        scope.launch {
                            try {
                                val ok = withContext(Dispatchers.IO) {
                                    runCatching {
                                        EndfieldPreferences.setLiveFps(connected, region, enabled, overlayPalette)
                                    }.getOrDefault(false)
                                }
                                if (ok) liveFps = enabled
                                status = if (ok) "" else label("保存失败，请检查 LSPosed", "Save failed. Check LSPosed.")
                            } finally {
                                savingLiveFps = false
                            }
                        }
                    },
                )
            }
        }
        NteCard {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(label("渲染分辨率（实验）", "Render resolution (experimental)"), style = MaterialTheme.typography.titleSmall)
                listOf(
                    listOf(EndfieldResolution.ORIGINAL, EndfieldResolution.NATIVE),
                    listOf(EndfieldResolution.K1, EndfieldResolution.K2, EndfieldResolution.K3),
                ).forEach { presets ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        presets.forEach { value ->
                            val name = when (value) {
                                EndfieldResolution.ORIGINAL -> label("原版", "Game default")
                                EndfieldResolution.NATIVE -> label("设备原生", "Device native")
                                else -> value.label
                            }
                            NteChoiceButton(name, display.resolution == value, Modifier.weight(1f), enabled = supportedLoader) {
                                resolutionName = value.name
                                status = ""
                            }
                        }
                    }
                }
            }
        }
        EndfieldDisplaySwitch(
            title = label("反虚化", "Disable near-camera fade"),
            checked = antiDither,
            enabled = supportedLoader,
            onChange = {
                antiDither = it
                status = ""
            },
        )
        EndfieldDisplaySwitch(
            title = label("PC 端 UI", "PC layout"),
            description = label("开启后部分触屏按钮会隐藏，请准备键鼠", "Some touch buttons are hidden. Have a keyboard and mouse available."),
            checked = desktopUi,
            enabled = supportedLoader,
            onChange = {
                desktopUi = it
                status = ""
            },
        )
        EndfieldDisplaySwitch(
            title = label("隐藏 UID", "Hide UID"),
            checked = hideUid,
            enabled = supportedLoader,
            onChange = {
                hideUid = it
                status = ""
            },
        )
        Button(
            onClick = {
                val connected = service ?: return@Button
                val requestedFps = targetFps ?: return@Button
                saving = true
                scope.launch {
                    try {
                        val ok = withContext(Dispatchers.IO) {
                            runCatching {
                                EndfieldPreferences.save(
                                    connected,
                                    region,
                                    requestedFps,
                                    display,
                                )
                            }.getOrDefault(false)
                        }
                        if (ok) saved = EndfieldSettings(requestedFps, display, liveFps)
                        status = if (ok) label("已保存，游戏加载模块后应用", "Saved. The game applies it when the module is loaded.")
                            else label("保存失败，请检查 LSPosed", "Save failed. Check LSPosed.")
                    } finally {
                        saving = false
                    }
                }
            },
            modifier = Modifier.fillMaxWidth(),
            enabled = supportedLoader && scopeChecked && scopeConfirmed != false && saved != null && targetFps != null &&
                hasChanges && !saving,
        ) {
            Text(label("保存设置", "Save settings"))
        }
        if (fps != 0 || custom || display != EndfieldDisplayOptions()) {
            TextButton(
                onClick = {
                    fps = 0
                    custom = false
                    resolutionName = EndfieldResolution.ORIGINAL.name
                    antiDither = false
                    hideUid = false
                    desktopUi = false
                    status = ""
                },
                enabled = !saving,
            ) {
                Text(label("恢复默认", "Reset to default"))
            }
        }
        if (status.isNotEmpty()) Text(status, style = MaterialTheme.typography.bodySmall)
        if (vm.canLaunchGame) {
            NteChoiceButton(strings.launchGame, false, Modifier.fillMaxWidth()) { vm.launchGame() }
        }
    }

    pendingNavigation?.let { action ->
        DiscardChangesDialog(
            message = strings.discardEditsPrompt,
            onDismiss = { pendingNavigation = null },
            onDiscard = {
                restoreDraft(saved ?: EndfieldSettings(0, EndfieldDisplayOptions(), liveFps))
                pendingNavigation = null
                action()
            },
        )
    }
}

@Composable
private fun EndfieldDisplaySwitch(
    title: String, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit, description: String? = null,
) {
    NteCard {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                if (description != null) {
                    Text(description, style = MaterialTheme.typography.bodySmall)
                }
            }
            NteSwitch(checked = checked, enabled = enabled, onCheckedChange = onChange)
        }
    }
}
