package com.yunxi.ntegfx.ui.home

import com.yunxi.ntegfx.ui.config.regionLabel
import androidx.core.graphics.drawable.toBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import com.yunxi.ntegfx.ui.text.DisplayText as Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.yunxi.ntegfx.core.device.DeviceInfo
import com.yunxi.ntegfx.core.root.RootManager
import com.yunxi.ntegfx.data.ChannelKind
import com.yunxi.ntegfx.data.ZenlessRegion
import com.yunxi.ntegfx.data.ConfigState
import com.yunxi.ntegfx.ui.AppViewModel
import com.yunxi.ntegfx.ui.LocalStrings
import com.yunxi.ntegfx.ui.components.AdaptiveColumns
import com.yunxi.ntegfx.ui.components.DividerThin
import com.yunxi.ntegfx.ui.components.KeyValueRow
import com.yunxi.ntegfx.ui.components.LocalTabletLayout
import com.yunxi.ntegfx.ui.components.NteCard
import com.yunxi.ntegfx.ui.components.PageTitle
import com.yunxi.ntegfx.ui.components.SectionHeader
import com.yunxi.ntegfx.ui.components.gameIconRes
import com.yunxi.ntegfx.ui.theme.LocalNteDimens
import com.yunxi.ntegfx.ui.theme.LocalNteExtra
import com.yunxi.ntegfx.ui.theme.Stagger

@Composable
fun HomeScreen(vm: AppViewModel, onOpenConfig: () -> Unit) {
    val strings = LocalStrings.current
    val dimens = LocalNteDimens.current
    val tablet = LocalTabletLayout.current
    val scroll = rememberScrollState()
    val collapse by remember {
        derivedStateOf { (scroll.value / 340f).coerceIn(0f, 1f) }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scroll)
            .padding(horizontal = dimens.pagePadding),
    ) {
        Spacer(Modifier.height(26.dp))
        PageTitle(strings.appName, collapse = collapse)
        Spacer(Modifier.height(if (tablet) 24.dp else 18.dp))

        if (tablet) {
            AdaptiveColumns(
                leading = {
                    SectionHeader(strings.authorizationStatus)
                    Stagger(0) { AuthorizationCard(vm) }
                    Spacer(Modifier.height(20.dp))
                    SectionHeader(strings.gameInfo)
                    Stagger(2) {
                        NteCard {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (vm.isWuwa || vm.isSilver) {
                                    val pm = LocalContext.current.packageManager
                                    val pkg = vm.activePackage
                                    remember(pkg) {
                                        runCatching { pm.getApplicationIcon(pkg).toBitmap(144, 144).asImageBitmap() }.getOrNull()
                                    }?.let { Image(it, null, Modifier.size(40.dp).clip(RoundedCornerShape(11.dp))) }
                                } else Image(
                                    painter = painterResource(vm.channel.gameIconRes()),
                                    contentDescription = null,
                                    modifier = Modifier.size(40.dp).clip(RoundedCornerShape(11.dp)),
                                )
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) { GameDetails(vm) }
                            }
                        }
                    }
                    InitializationCard(vm, onOpenConfig)
                },
                trailing = {
                    SectionHeader(strings.deviceInfo)
                    Stagger(1) { NteCard { DeviceDetails() } }
                },
            )
        } else {
            Stagger(0) { AuthorizationCard(vm) }
            Spacer(Modifier.height(20.dp))
            Stagger(2) { SectionHeader(strings.deviceAndGame) }
            Stagger(2) {
                NteCard(contentPadding = 4.dp) {
                    Column(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
                        DeviceDetails()
                        DividerThin(Modifier.padding(vertical = 4.dp))
                        GameDetails(vm)
                    }
                }
            }
            InitializationCard(vm, onOpenConfig)
        }

        Spacer(Modifier.height(28.dp))
    }
}

@Composable
private fun AuthorizationCard(vm: AppViewModel) {
    val strings = LocalStrings.current
    val extra = LocalNteExtra.current
    val root = vm.root

    NteCard(onClick = { vm.refresh(requestRoot = true) }) {
        val rootOk = root.granted
        val module = vm.lsp
        val lspOk = vm.lspActive
        // 星布谷地选 60 帧时只静默写 PlayerPrefs，不需要 LSPosed；
        // 其他帧率以及异环/蓝色星原都需要模块。
        val needsLsp = vm.isSilver || vm.isWuwa || vm.channel.kind != ChannelKind.UNITY_PREFS ||
            com.yunxi.ntegfx.data.PetitFpsOptions.needsNative(vm.petitFps.takeIf { vm.petitFpsEnabled }, vm.petitResolutionBoost)
        val authOk = rootOk && (!needsLsp || lspOk)
        val managerName = if (root.manager == RootManager.NONE) "Root" else root.manager.displayName
        val title = when {
            !needsLsp -> if (rootOk) strings.rootGrantedWith(managerName) else strings.rootNotGranted
            vm.vectorDetected -> strings.unsupportedLoader
            module == null -> strings.loading
            else -> strings.moduleStatus(managerName, rootOk, module.authorized)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            StatusMark(
                granted = authOk,
                accent = if (authOk) extra.success else extra.danger,
            )
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                AnimatedContent(
                    targetState = title,
                    transitionSpec = {
                        (fadeIn(tween(220)) + scaleIn(tween(260), initialScale = 0.94f))
                            .togetherWith(fadeOut(tween(120)) + scaleOut(tween(160), targetScale = 0.98f))
                    },
                    label = "authState",
                ) { status ->
                    Text(
                        text = status,
                        style = MaterialTheme.typography.titleLarge,
                    )
                }
                Spacer(Modifier.height(3.dp))
                Text(
                    text = when {
                        authOk -> strings.tapToRecheck
                        !needsLsp -> strings.rootGrantHint
                        vm.vectorDetected -> strings.vectorUnsupported
                        rootOk -> strings.lspEnableHint
                        lspOk -> strings.rootGrantHint
                        else -> strings.rootAndLspHint
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Spacer(Modifier.height(14.dp))
        KeyValueRow(strings.rootManagerLabel, "${root.manager.displayName} ${root.version.orEmpty()}".trim())
        KeyValueRow(strings.selinuxLabel, root.selinux ?: "-")
        KeyValueRow(strings.kernelLabel, DeviceInfo.kernel())
        KeyValueRow(strings.abiLabel, DeviceInfo.abi())
    }
}

@Composable
private fun DeviceDetails() {
    val strings = LocalStrings.current
    val context = LocalContext.current
    val memory = remember(context) { DeviceInfo.memory(context) }

    KeyValueRow(strings.processorLabel, DeviceInfo.processor())
    KeyValueRow(
        strings.memoryLabel,
        "${DeviceInfo.formatBytes(memory.first)} / ${DeviceInfo.formatBytes(memory.second)}",
    )
    KeyValueRow(strings.screenLabel, DeviceInfo.display(context))
    KeyValueRow(strings.androidVersion, DeviceInfo.androidVersion())
    KeyValueRow(strings.deviceModel, DeviceInfo.manufacturerModel())
}

@Composable
private fun GameDetails(vm: AppViewModel) {
    val strings = LocalStrings.current
    if (vm.isWuwa || vm.isSilver) {
        val pkg = vm.activePackage
        val pm = LocalContext.current.packageManager
        val version = remember(pkg) { runCatching { pm.getPackageInfo(pkg, 0).versionName }.getOrNull() }
        val silver = vm.silverRegion
        if (silver != null) {
            KeyValueRow(strings.currentChannel, strings.silverServer(silver))
            KeyValueRow(strings.gameVersion, version ?: "-")
            return
        }
        val server = vm.wuwaServer ?: return
        KeyValueRow(strings.currentChannel, (if (strings.english) "Wuthering Waves · " else "鸣潮 · ") + server.regionLabel(strings.english))
        KeyValueRow(strings.gameVersion, version ?: "-")
        return
    }
    val channel = strings.channelName(vm.channel)
    val region = when (vm.channel.kind) {
        ChannelKind.UNITY_FPS -> strings.regionName(vm.region)
        ChannelKind.UNITY_PREFS -> strings.petitRegionName(vm.petitRegion)
        ChannelKind.GENSHIN -> if (strings.english) vm.genshinRegion.labelEn else vm.genshinRegion.labelZh
        ChannelKind.STAR_RAIL -> if (strings.english) vm.starRailRegion.labelEn else vm.starRailRegion.labelZh
        ChannelKind.ENDFIELD -> if (strings.english) vm.endfieldRegion.labelEn else vm.endfieldRegion.labelZh
        ChannelKind.ZZZ -> if (strings.english) ZenlessRegion.labelEn else ZenlessRegion.labelZh
        ChannelKind.UE_INI -> null
    }

    KeyValueRow(strings.currentChannel, if (region == null) channel else "$channel · $region")
    KeyValueRow(strings.gameVersion, vm.snapshot?.gameVersion ?: "-")
}

@Composable
private fun InitializationCard(vm: AppViewModel, onOpenConfig: () -> Unit) {
    val strings = LocalStrings.current
    val extra = LocalNteExtra.current

    if (vm.root.granted && vm.snapshot?.state == ConfigState.NOT_INITIALIZED) {
        Spacer(Modifier.height(LocalNteDimens.current.cardGap))
        Stagger(3) {
            NteCard(onClick = onOpenConfig) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Filled.Warning,
                        contentDescription = null,
                        tint = extra.warning,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text(strings.initTitle, style = MaterialTheme.typography.titleSmall)
                        Text(
                            strings.initHintHome,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

/** 授权状态圆标：未授权时外圈持续呼吸，授权后对勾弹入。 */
@Composable
private fun StatusMark(granted: Boolean, accent: Color) {
    val transition = rememberInfiniteTransition(label = "statusPulse")
    val pulse by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(2200), RepeatMode.Reverse),
        label = "pulse",
    )
    Box(contentAlignment = Alignment.Center) {
        if (!granted) {
            Canvas(Modifier.size(46.dp)) {
                val stroke = 2.dp.toPx()
                drawArc(
                    color = accent.copy(alpha = 0.35f - 0.2f * pulse),
                    startAngle = 0f,
                    sweepAngle = 360f,
                    useCenter = false,
                    style = Stroke(width = stroke),
                )
                drawCircle(
                    color = accent.copy(alpha = 0.12f + 0.10f * pulse),
                    radius = size.minDimension / 2f - 6.dp.toPx(),
                )
            }
        }
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(accent.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center,
        ) {
            AnimatedContent(
                targetState = granted,
                transitionSpec = {
                    (fadeIn(tween(200)) + scaleIn(tween(320), initialScale = 0.5f))
                        .togetherWith(fadeOut(tween(120)) + scaleOut(tween(180), targetScale = 0.5f))
                },
                label = "statusIcon",
            ) { ok ->
                Icon(
                    imageVector = if (ok) Icons.Filled.CheckCircle else Icons.Filled.Warning,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(21.dp),
                )
            }
        }
    }
}
