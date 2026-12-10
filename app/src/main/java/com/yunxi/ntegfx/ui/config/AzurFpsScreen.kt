package com.yunxi.ntegfx.ui.config

import androidx.compose.foundation.background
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
import androidx.compose.foundation.Image
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.yunxi.ntegfx.data.AzurFpsOptions
import com.yunxi.ntegfx.data.AzurRegion
import com.yunxi.ntegfx.data.AzurResolutionOptions
import com.yunxi.ntegfx.ui.AppViewModel
import com.yunxi.ntegfx.ui.LocalStrings
import com.yunxi.ntegfx.ui.components.NteCard
import com.yunxi.ntegfx.ui.components.NteChoiceButton
import com.yunxi.ntegfx.ui.components.NteSwitch
import com.yunxi.ntegfx.ui.components.PageTitle
import com.yunxi.ntegfx.ui.components.PrimaryActionButton
import com.yunxi.ntegfx.ui.components.StatusPill
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import com.yunxi.ntegfx.ui.components.gameIconRes
import com.yunxi.ntegfx.ui.theme.LocalNteDimens
import com.yunxi.ntegfx.ui.theme.LocalNteExtra
import com.yunxi.ntegfx.ui.theme.LocalNteStyle
import com.yunxi.ntegfx.ui.theme.Stagger
import kotlinx.coroutines.delay

/**
 * 蓝色星原的配置页。
 *
 * 只保留三项：区服、帧率上限（含自定义）、渲染分辨率增强开关。
 * 帧率与分辨率的注入状态都在后台自愈，不再提供 LSPosed 注入开关。
 */
@Composable
fun AzurConfigScreen(vm: AppViewModel) {
    val strings = LocalStrings.current
    val extra = LocalNteExtra.current
    val dimens = LocalNteDimens.current
    val snapshot = vm.snapshot
    val azur = vm.azur
    val installed = snapshot?.installed == true

    val scroll = rememberScrollState()
    val collapse by remember { derivedStateOf { (scroll.value / 340f).coerceIn(0f, 1f) } }

    var showServerSheet by remember { mutableStateOf(false) }
    var showCustomFps by remember { mutableStateOf(false) }

    // 进页面先拉一次，之后每 5 秒刷新游戏进程 / 注入心跳。
    LaunchedEffect(vm.channel) {
        while (true) {
            vm.refreshAzur()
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
            PageTitle(strings.configTitle, collapse = collapse)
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
                            contentDescription = strings.serverPicker,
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
            Stagger(0) {
                NteCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = strings.azurFpsLabel,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        NteSwitch(
                            checked = vm.azurFpsEnabled,
                            onCheckedChange = { vm.applyAzurFpsEnabled(it) },
                            enabled = installed && azur.rootGranted,
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AzurFpsOptions.values.forEach { fps ->
                            NteChoiceButton(
                                label = "$fps",
                                selected = vm.azurFps == fps,
                                modifier = Modifier.weight(1f),
                                height = 42.dp,
                                onClick = { vm.selectAzurFps(fps) },
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    val custom = !AzurFpsOptions.isPreset(vm.azurFps)
                    NteChoiceButton(
                        label = if (custom) {
                            strings.azurFpsCustomValue(vm.azurFps)
                        } else {
                            strings.azurFpsCustom
                        },
                        selected = custom,
                        modifier = Modifier.fillMaxWidth(),
                        height = 42.dp,
                        onClick = { showCustomFps = true },
                    )
                }
            }

            Spacer(Modifier.height(dimens.cardGap))
            Stagger(0) {
                NteCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = strings.azurResolutionBoost,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        NteSwitch(
                            checked = vm.azurResolutionBoost,
                            onCheckedChange = { vm.setAzurResolutionEnabled(it) },
                            enabled = installed && azur.rootGranted,
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AzurResolutionOptions.values.forEach { height ->
                            NteChoiceButton(
                                label = if (height == AzurResolutionOptions.DEVICE) {
                                    strings.azurResolutionDevice
                                } else {
                                    strings.azurResolutionTier(height)
                                },
                                selected = vm.azurResolutionHeight == height,
                                modifier = Modifier.weight(1f),
                                height = 42.dp,
                                onClick = { vm.selectAzurResolutionHeight(height) },
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(130.dp))
        }

        // ---------------------------------------------------------- 底部操作
        Column(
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

    if (showCustomFps) {
        AzurCustomFpsDialog(
            current = vm.azurFps,
            onDismiss = { showCustomFps = false },
            onConfirm = {
                showCustomFps = false
                vm.selectAzurFps(it)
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

@Composable
private fun AzurCustomFpsDialog(
    current: Int,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit,
) {
    val strings = LocalStrings.current
    var text by remember(current) { mutableStateOf(current.toString()) }
    val value = text.toIntOrNull()
    val valid = value != null && value in AzurFpsOptions.MIN..AzurFpsOptions.MAX

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(strings.azurFpsCustomTitle) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { input ->
                    if (input.length <= 3 && input.all(Char::isDigit)) text = input
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                label = { Text(strings.azurFpsField) },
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
