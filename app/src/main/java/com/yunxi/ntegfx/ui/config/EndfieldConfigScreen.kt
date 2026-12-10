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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.yunxi.ntegfx.core.lsp.EndfieldPreferences
import com.yunxi.ntegfx.core.lsp.LspActivation
import com.yunxi.ntegfx.data.AzurFpsOptions
import com.yunxi.ntegfx.data.EndfieldGraphics
import com.yunxi.ntegfx.data.EndfieldOverlayPalette
import com.yunxi.ntegfx.data.EndfieldResolution
import com.yunxi.ntegfx.data.EndfieldRegion
import com.yunxi.ntegfx.ui.AppViewModel
import com.yunxi.ntegfx.ui.LocalStrings
import com.yunxi.ntegfx.ui.components.NteCard
import com.yunxi.ntegfx.ui.components.NteChoiceButton
import com.yunxi.ntegfx.ui.components.NteSwitch
import com.yunxi.ntegfx.ui.components.PageTitle
import com.yunxi.ntegfx.ui.theme.LocalNteDimens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun EndfieldConfigScreen(vm: AppViewModel) {
    val strings = LocalStrings.current
    var showPicker by rememberSaveable { mutableStateOf(false) }
    val region = vm.endfieldRegion
    key(region) {
        EndfieldRegionSettings(vm, region, onPickRegion = { showPicker = true })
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
private fun EndfieldRegionSettings(vm: AppViewModel, region: EndfieldRegion, onPickRegion: () -> Unit) {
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
    val context = LocalContext.current
    val service by EndfieldPreferences.service.collectAsState()
    val scope = rememberCoroutineScope()
    var fps by rememberSaveable { mutableStateOf(0) }
    var custom by rememberSaveable { mutableStateOf(false) }
    var customValue by rememberSaveable { mutableStateOf("") }
    var saved by remember { mutableStateOf<Int?>(null) }
    var saving by remember { mutableStateOf(false) }
    var liveFps by remember { mutableStateOf(false) }
    var savingLiveFps by remember { mutableStateOf(false) }
    var scopeConfirmed by remember { mutableStateOf<Boolean?>(null) }
    var scopeChecked by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var scopeRefresh by remember { mutableIntStateOf(0) }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) scopeRefresh++
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(service, scopeRefresh, vm.root.granted) {
        val connected = service
        scopeConfirmed = null
        scopeChecked = false
        if (connected == null) return@LaunchedEffect
        scopeConfirmed = withContext(Dispatchers.IO) {
            val configured = runCatching { connected.scope }.getOrNull()
            if (configured?.contains(region.pkg) == true) {
                true
            } else {
                val db = if (vm.root.granted) runCatching { LspActivation.detect(context, region.pkg) }.getOrNull()
                    else null
                when {
                    db?.viaDb == true -> db.enabled && db.scoped
                    !configured.isNullOrEmpty() -> false
                    else -> null
                }
            }
        }
        scopeChecked = true
    }

    LaunchedEffect(service) {
        val connected = service
        saved = null
        if (connected == null) return@LaunchedEffect
        val state = withContext(Dispatchers.IO) {
            runCatching { EndfieldPreferences.read(connected, region) }.getOrNull()
        }
        if (state == null) {
            status = label("读取模块设置失败", "Could not read module settings")
            return@LaunchedEffect
        }
        val savedFps = state.fps
        liveFps = state.liveFps
        fps = savedFps
        custom = fps != 0 && fps !in EndfieldGraphics.fpsPresets
        customValue = if (custom) fps.toString() else ""
        saved = savedFps
        status = ""
    }

    val targetFps = if (custom) customValue.toIntOrNull()?.takeIf(AzurFpsOptions::isValid) else fps
    val installedVersion = vm.snapshot?.takeIf { it.channel == vm.channel }?.gameVersion

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = dimensions.pagePadding, vertical = 26.dp),
        verticalArrangement = Arrangement.spacedBy(dimensions.cardGap),
    ) {
        PageTitle(strings.channelName(vm.channel))
        NteCard(onClick = onPickRegion) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (strings.english) region.labelEn else region.labelZh,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleSmall,
                )
                Icon(Icons.Filled.KeyboardArrowDown, contentDescription = strings.serverPicker)
            }
        }
        /* Only surface a problem; a healthy module needs no banner. */
        val hint = when {
            service == null -> label("请在 LSPosed 中启用画质助手", "Enable the assistant in LSPosed")
            !scopeChecked -> null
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
                Text(label("帧率上限", "Frame rate limit"), style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    EndfieldGraphics.fpsPresets.forEach { value ->
                        NteChoiceButton(value.toString(), !custom && fps == value, Modifier.weight(1f)) {
                            fps = value
                            custom = false
                            status = ""
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NteChoiceButton(label("自定义", "Custom"), custom, Modifier.fillMaxWidth()) {
                        custom = true
                        status = ""
                    }
                }
                if (custom) {
                    OutlinedTextField(
                        value = customValue,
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
                UnityFrameRateHint(targetFps)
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
                    enabled = saved != null && scopeChecked && scopeConfirmed != false && !savingLiveFps,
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
                                    EndfieldResolution.ORIGINAL,
                                )
                            }.getOrDefault(false)
                        }
                        if (ok) saved = requestedFps
                        status = if (ok) label("已保存，游戏加载模块后应用", "Saved. The game applies it when the module is loaded.")
                            else label("保存失败，请检查 LSPosed", "Save failed. Check LSPosed.")
                    } finally {
                        saving = false
                    }
                }
            },
            modifier = Modifier.fillMaxWidth(),
            enabled = scopeChecked && scopeConfirmed != false && saved != null && targetFps != null &&
                saved != targetFps && !saving,
        ) {
            Text(label("保存设置", "Save settings"))
        }
        if (fps != 0 || custom) {
            TextButton(
                onClick = {
                    fps = 0
                    custom = false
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
}
