package com.yunxi.ntegfx.ui.config

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import com.yunxi.ntegfx.ui.text.DisplayText as Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import android.widget.Toast
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.yunxi.ntegfx.data.PetitFpsOptions
import com.yunxi.ntegfx.data.PetitRegion
import com.yunxi.ntegfx.data.PetitResolutionOptions
import com.yunxi.ntegfx.ui.AppViewModel
import com.yunxi.ntegfx.ui.LocalStrings
import com.yunxi.ntegfx.ui.components.NteCard
import com.yunxi.ntegfx.ui.components.NteChoiceButton
import com.yunxi.ntegfx.ui.components.PrimaryActionButton
import com.yunxi.ntegfx.ui.components.StatusPill
import com.yunxi.ntegfx.ui.components.gameIconRes
import com.yunxi.ntegfx.ui.theme.LocalNteDimens
import com.yunxi.ntegfx.ui.theme.LocalNteExtra
import com.yunxi.ntegfx.ui.theme.LocalNteStyle
import com.yunxi.ntegfx.ui.theme.Stagger
import kotlinx.coroutines.delay

/**
 * 星布谷地的配置页。
 *
 * 只保留必要内容：区服卡 → 区服选择 → 帧率设置 → 一行 LSPosed 状态 → 启动游戏。
 * 60 帧静默写 PlayerPrefs；90/120/自定义走 LSPosed 注入。
 */
@Composable
fun PetitConfigScreen(vm: AppViewModel, onSwitchGame: () -> Unit) {
    val strings = LocalStrings.current
    val extra = LocalNteExtra.current
    val dimens = LocalNteDimens.current
    val context = LocalContext.current
    val snapshot = vm.snapshot
    val petit = vm.petit
    val installed = petit.installed || snapshot?.installed == true
    val supportedLoader = !vm.vectorDetected

    val scroll = rememberScrollState()
    val collapse by remember { derivedStateOf { (scroll.value / 340f).coerceIn(0f, 1f) } }

    var showServerSheet by remember { mutableStateOf(false) }
    var showCustom by remember(supportedLoader) { mutableStateOf(false) }

    LaunchedEffect(vm.channel, vm.petitRegion) {
        while (true) {
            vm.refreshPetit()
            delay(5_000)
        }
    }

    Box(Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scroll)
                .padding(horizontal = dimens.pagePadding),
        ) {
            Spacer(Modifier.height(26.dp))
            ConfigPageTitle(strings.configTitle, vm.canSwitchGame, onSwitchGame, collapse)
            Spacer(Modifier.height(16.dp))

            // ---------------------------------------------------------- 区服卡
            Stagger(0) {
                NteCard(onClick = { showServerSheet = true }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(
                                    if (LocalNteStyle.current == com.yunxi.ntegfx.core.prefs.ThemeStyle.AURORA) {
                                        RoundedCornerShape(12.dp)
                                    } else {
                                        CircleShape
                                    },
                                )
                                .background(MaterialTheme.colorScheme.primaryContainer),
                            contentAlignment = Alignment.Center,
                        ) {
                            Image(
                                painter = painterResource(vm.channel.gameIconRes()),
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(strings.channelName(vm.channel), style = MaterialTheme.typography.titleMedium)
                        }
                        StatusPill(
                            text = if (installed) strings.installed else strings.notInstalled,
                            color = if (installed) extra.success else extra.neutral,
                        )
                        Spacer(Modifier.width(4.dp))
                        Icon(
                            Icons.Filled.KeyboardArrowDown,
                            contentDescription = strings.display(strings.serverPicker),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = if (installed) strings.installed else strings.notInstalled,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Spacer(Modifier.height(dimens.cardGap))
            VersionGate {
                if (vm.vectorDetected) {
                    Text(strings.vectorUnsupported, style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(dimens.cardGap))
                }
                Stagger(0) {
                    NteCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                strings.petitFpsLabel,
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f),
                            )
                            PetitToggle(
                                checked = vm.petitFpsEnabled,
                                enabled = supportedLoader || vm.petitFpsEnabled || vm.petitFps == PetitFpsOptions.DEFAULT,
                                onCheckedChange = { vm.updatePetitFpsEnabled(it) },
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PetitFpsOptions.presets.forEach { fps ->
                                NteChoiceButton(
                                    label = "$fps",
                                    selected = vm.petitFps == fps,
                                    enabled = supportedLoader || fps == PetitFpsOptions.DEFAULT,
                                    modifier = Modifier.weight(1f),
                                    height = 42.dp,
                                    onClick = { vm.selectPetitFps(fps) },
                                )
                            }
                            NteChoiceButton(
                                label = strings.petitCustom,
                                selected = !PetitFpsOptions.isPreset(vm.petitFps),
                                enabled = supportedLoader,
                                modifier = Modifier.weight(1f),
                                height = 42.dp,
                                onClick = { showCustom = true },
                            )
                        }
                        UnityFrameRateHint(vm.petitFps)
                    }
                }

                Spacer(Modifier.height(dimens.cardGap))
                Stagger(0) {
                    NteCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = strings.petitResolutionBoost,
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f),
                            )
                            PetitToggle(
                                checked = vm.petitResolutionBoost,
                                enabled = supportedLoader || vm.petitResolutionBoost,
                                onCheckedChange = { vm.setResolutionBoost(it) },
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PetitResolutionOptions.values.forEach { target ->
                                NteChoiceButton(
                                    label = if (strings.english) {
                                        PetitResolutionOptions.labelEn(target)
                                    } else {
                                        PetitResolutionOptions.labelZh(target)
                                    },
                                    selected = vm.petitResolutionHeight == target,
                                    enabled = supportedLoader && vm.petitResolutionBoost,
                                    modifier = Modifier.weight(1f),
                                    height = 38.dp,
                                    onClick = { vm.selectPetitResolutionHeight(target) },
                                )
                            }
                        }
                    }
                }

            }
            Spacer(Modifier.height(130.dp))
        }

        // ---------------------------------------------------------- 底部操作
        VersionGate(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            Color.Transparent,
                            MaterialTheme.colorScheme.background.copy(alpha = 0.92f),
                            MaterialTheme.colorScheme.background,
                        ),
                    ),
                )
                .padding(horizontal = dimens.pagePadding, vertical = 12.dp),
        ) {
            PrimaryActionButton(
                text = strings.launchGame,
                enabled = installed,
                loading = false,
                onClick = { vm.launchGame() },
            )
        }
    }

    // ---------------------------------------------------------- 自定义帧率
    if (showCustom) {
        CustomFpsDialog(
            current = vm.petitFps,
            onDismiss = { showCustom = false },
            onConfirm = {
                showCustom = false
                vm.selectPetitFps(it)
            },
        )
    }

    if (showServerSheet) {
        ServerPickerSheet(
            vm = vm,
            selectedStateLabel = if (installed) strings.installed else strings.notInstalled,
            onDismiss = { showServerSheet = false },
        )
    }
}

/** 页面上自绘开关：Material3 的 Switch 在本主题白色卡片上关闭态不可见，这里显式画轨道和滑块。 */
@Composable
private fun PetitToggle(
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val track = if (checked) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
    }
    val border = if (checked) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    val thumbColor = Color.White
    Box(
        modifier = Modifier
            .size(width = 50.dp, height = 30.dp)
            .alpha(if (enabled) 1f else 0.38f)
            .clip(CircleShape)
            .background(track)
            .border(1.dp, border, CircleShape)
            .clickable(enabled = enabled) { onCheckedChange(!checked) }
            .padding(2.dp),
        contentAlignment = if (checked) Alignment.CenterEnd else Alignment.CenterStart,
    ) {
        Box(
            modifier = Modifier
                .size(24.dp)
                .clip(CircleShape)
                .background(thumbColor),
        )
    }
}

@Composable
internal fun CustomFpsDialog(
    current: Int,
    range: IntRange = PetitFpsOptions.MIN..PetitFpsOptions.MAX,
    fieldLabel: String = LocalStrings.current.petitFpsField,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit,
) {
    val strings = LocalStrings.current
    var text by remember(current) { mutableStateOf(if (current in range) current.toString() else "") }
    val value = text.toIntOrNull()
    val valid = value != null && value in range

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(strings.petitCustomTitle) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { input ->
                    if (input.length <= 3 && input.all(Char::isDigit)) text = input
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                label = { Text(fieldLabel) },
            )
        },
        confirmButton = {
            TextButton(enabled = valid, onClick = { value?.let(onConfirm) }) {
                Text(strings.confirm)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(strings.cancel) }
        },
    )
}
