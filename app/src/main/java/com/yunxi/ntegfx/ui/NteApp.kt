package com.yunxi.ntegfx.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import android.widget.Toast
import androidx.annotation.DrawableRes
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.Image
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import androidx.core.view.WindowCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.yunxi.ntegfx.BuildConfig
import com.yunxi.ntegfx.core.diagnostics.DiagnosticCaptureService
import com.yunxi.ntegfx.core.prefs.Language
import com.yunxi.ntegfx.core.prefs.ThemeStyle
import com.yunxi.ntegfx.ui.config.ConfigScreen
import com.yunxi.ntegfx.ui.config.GameSettingsScreen
import com.yunxi.ntegfx.ui.components.LocalTabletLayout
import com.yunxi.ntegfx.ui.home.HomeScreen
import com.yunxi.ntegfx.ui.settings.SettingsScreen
import com.yunxi.ntegfx.ui.text.UiStrings
import com.yunxi.ntegfx.ui.theme.AuroraBackdrop
import com.yunxi.ntegfx.ui.theme.BackdropStyle
import com.yunxi.ntegfx.ui.theme.LocalNteDimens
import com.yunxi.ntegfx.ui.theme.LocalNteFeatures
import com.yunxi.ntegfx.ui.theme.LocalNteStyle
import com.yunxi.ntegfx.ui.theme.NteAnimatedDialog
import com.yunxi.ntegfx.ui.theme.NteTheme
import com.yunxi.ntegfx.ui.theme.resolveDarkMode
import kotlinx.coroutines.delay
import java.util.Locale
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import com.yunxi.ntegfx.core.net.UpdateCheck
import com.yunxi.ntegfx.ui.text.MarkdownText
import androidx.compose.material3.Button
import androidx.compose.material3.Surface
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Refresh

val LocalStrings = staticCompositionLocalOf { UiStrings(false) }

enum class Tab { HOME, CONFIG, GAME, SETTINGS }

private data class DiagnosticRequest(val targetPkg: String, val appState: String, val feedback: String)

private val diagnosticRequestSaver = listSaver<DiagnosticRequest?, String>(
    save = { request -> request?.let { listOf(it.targetPkg, it.appState, it.feedback) }.orEmpty() },
    restore = { values -> DiagnosticRequest(values[0], values[1], values[2]) },
)

@Composable
fun buildStrings(language: Language): UiStrings {
    val configuration = LocalConfiguration.current
    val english = when (language) {
        Language.EN -> true
        Language.ZH -> false
        Language.SYSTEM -> !Locale.getDefault().language.startsWith("zh")
    }
    return remember(language, configuration.locales) { UiStrings(english) }
}

@Composable
fun NteApp(vm: AppViewModel = viewModel()) {    val settings = vm.settings
    val dark = resolveDarkMode(settings.darkMode)
    val strings = buildStrings(settings.language)

    NteTheme(
        style = settings.themeStyle,
        dark = dark,
        dynamicColor = settings.dynamicColor,
        accent = settings.accentColor,
    ) {
        CompositionLocalProvider(LocalStrings provides strings) {
            val features = LocalNteFeatures.current
            val aurora = features.backdrop == BackdropStyle.AURORA
            SystemBarTone(lightIcons = dark)

            // 冷启动淡入 + 切换主题时的一次轻微回弹，让换肤动作有「落地感」
            var entered by remember { mutableStateOf(false) }
            LaunchedEffect(Unit) {
                delay(40)
                entered = true
            }
            var pulse by remember { mutableStateOf(false) }
            var lastStyle by remember { mutableStateOf(settings.themeStyle) }
            LaunchedEffect(settings.themeStyle) {
                if (settings.themeStyle != lastStyle) {
                    lastStyle = settings.themeStyle
                    pulse = true
                    delay(260)
                    pulse = false
                }
            }
            val enterAlpha by animateFloatAsState(
                targetValue = if (entered) 1f else 0f,
                animationSpec = tween(340),
                label = "appEnterAlpha",
            )
            val enterScale by animateFloatAsState(
                targetValue = if (entered) 1f else 0.985f,
                animationSpec = tween(460),
                label = "appEnterScale",
            )
            val pulseScale by animateFloatAsState(
                targetValue = if (pulse) 0.986f else 1f,
                animationSpec = spring(dampingRatio = 0.52f, stiffness = 540f),
                label = "themePulse",
            )

            Box(Modifier.fillMaxSize()) {
                if (aurora) {
                    AuroraBackdrop(dark = dark, modifier = Modifier.fillMaxSize())
                }
                Box(
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            alpha = enterAlpha
                            val s = enterScale * pulseScale
                            scaleX = s
                            scaleY = s
                        }
                        .background(if (aurora) Color.Transparent else MaterialTheme.colorScheme.background),
                ) {
                    MainScaffold(vm)
                }
                GlobalPrompts(vm)
            }
        }
    }
}

@Composable
private fun GlobalPrompts(vm: AppViewModel) {
    val strings = LocalStrings.current
    val context = LocalContext.current
    val update = vm.updateState

    // 更新优先于公告：两者同时到达只弹一个，避免叠层
    if (update is UpdateCheck.Available) {
        val info = update.info
        PromoDialog(
            icon = Icons.Filled.Refresh,
            title = strings.updateAvailable,
            subtitle = "v${info.versionName}",
            primaryText = strings.updateGoDownload,
            onPrimary = { launchUrl(context, info.url) },
            secondaryText = if (info.forced) null else strings.updateLater,
            onSecondary = if (info.forced) null else ({ vm.consumeUpdate() }),
            dismissible = !info.forced,
            onDismiss = { vm.consumeUpdate() },
        ) {
            MarkdownText(info.changelog)
        }
        return
    }

    val notice = vm.announcement
    val unseen = notice != null && notice.id != vm.seenAnnouncementId

    // 冷启动时首页还在铺首帧，公告立刻盖上来会显得很冲；
    // 稍等一拍再淡入，视觉上有先后顺序。
    var ready by remember(notice?.id, vm.seenAnnouncementId) { mutableStateOf(false) }
    LaunchedEffect(notice?.id, vm.seenAnnouncementId) {
        if (notice != null && notice.id != vm.seenAnnouncementId) {
            kotlinx.coroutines.delay(450)
            ready = true
        } else {
            ready = false
        }
    }

    if (unseen && ready && notice != null) {
        run {
            val close = { vm.markAnnouncementSeen(notice.id) }
            PromoDialog(
                icon = Icons.Filled.Info,
                title = notice.title,
                subtitle = null,
                primaryText = notice.buttonText ?: strings.gotIt,
                onPrimary = {
                    vm.markAnnouncementSeen(notice.id)
                    notice.url?.let { launchUrl(context, it) }
                },
                secondaryText = if (notice.forced) null else strings.gotIt,
                onSecondary = if (notice.forced) null else close,
                dismissible = !notice.forced,
                onDismiss = close,
            ) {
                MarkdownText(notice.body)
            }
        }
    }
}

/**
 * 推送类弹窗的统一样式：圆角卡片 + 圆形图标 + 标题区 + 可滚动正文 + 主次按钮。
 * 替代 Material 默认 AlertDialog，避免长标题挤压正文、按钮散落两角。
 * 入场/退场动画由 [NteAnimatedDialog] 统一驱动，所有关闭路径先播退场再执行动作。
 */
@Composable
private fun PromoDialog(
    icon: ImageVector,
    title: String,
    subtitle: String?,
    primaryText: String,
    onPrimary: () -> Unit,
    dismissible: Boolean,
    onDismiss: () -> Unit,
    secondaryText: String? = null,
    onSecondary: (() -> Unit)? = null,
    body: @Composable () -> Unit,
) {
    NteAnimatedDialog(onDismiss = onDismiss, dismissible = dismissible) { close ->
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(24.dp)) {
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .background(
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.13f),
                            CircleShape,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(26.dp),
                    )
                }
                Spacer(Modifier.height(16.dp))
                Text(
                    text = title,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                if (!subtitle.isNullOrBlank()) {
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = subtitle,
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.height(16.dp))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = 300.dp)
                        .verticalScroll(rememberScrollState()),
                ) { body() }
                Spacer(Modifier.height(22.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (secondaryText != null && onSecondary != null) {
                        TextButton(
                            onClick = { close(onSecondary) },
                            modifier = Modifier
                                .weight(1f)
                                .height(46.dp),
                            shape = RoundedCornerShape(14.dp),
                        ) { Text(secondaryText, fontSize = 14.sp) }
                    }
                    Button(
                        onClick = { close(onPrimary) },
                        modifier = Modifier
                            .weight(1.35f)
                            .height(46.dp),
                        shape = RoundedCornerShape(14.dp),
                    ) { Text(primaryText, fontSize = 14.sp) }
                }
            }
        }
    }
}

private fun launchUrl(context: Context, url: String) {
    if (url.isBlank()) return
    runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

@Composable
private fun MainScaffold(vm: AppViewModel) {
    val strings = LocalStrings.current
    val features = LocalNteFeatures.current
    val context = LocalContext.current
    var tab by rememberSaveable { mutableStateOf(Tab.HOME) }
    var pendingTab by rememberSaveable { mutableStateOf<Tab?>(null) }
    val snackbar = remember { SnackbarHostState() }

    // ---------------------------------------------------------- 隐藏诊断日志入口
    // 设置 Tab 在 5 秒内连点 7 次触发；普通单击设置页也会计数一次，正常使用不会误触。
    var diagTapCount by remember { mutableIntStateOf(0) }
    var diagTapFirstAt by remember { mutableLongStateOf(0L) }
    var showDiagnosticFeedback by rememberSaveable { mutableStateOf(false) }
    var diagnosticFeedback by rememberSaveable { mutableStateOf("") }
    var pendingDiagnostic by rememberSaveable(stateSaver = diagnosticRequestSaver) {
        mutableStateOf<DiagnosticRequest?>(null)
    }
    val diagnosticStatus by DiagnosticCaptureService.status.collectAsState()

    fun startDiagnosticCapture(request: DiagnosticRequest) {
        runCatching {
            DiagnosticCaptureService.start(context, request.targetPkg, request.appState, request.feedback)
        }.onFailure {
            Toast.makeText(context, strings.diagnosticStartFailed, Toast.LENGTH_LONG).show()
        }
    }

    val diagNotificationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) {
        val request = pendingDiagnostic
        pendingDiagnostic = null
        if (request != null) startDiagnosticCapture(request)
    }

    fun recordSettingsTap() {
        val now = SystemClock.elapsedRealtime()
        if (diagTapFirstAt == 0L || now - diagTapFirstAt > 5_000L) {
            diagTapFirstAt = now
            diagTapCount = 1
            return
        }
        diagTapCount += 1
        if (diagTapCount < 7) return
        diagTapCount = 0
        diagTapFirstAt = 0L
        if (DiagnosticCaptureService.status.value == DiagnosticCaptureService.Status.IDLE &&
            pendingDiagnostic == null
        ) {
            showDiagnosticFeedback = true
        }
    }

    fun switchTo(target: Tab) {
        if (target == tab) return
        if ((tab == Tab.CONFIG || tab == Tab.GAME) && vm.dirtyCount > 0) {
            pendingTab = target
        } else {
            tab = target
        }
    }

    BackHandler(enabled = tab != Tab.HOME) { switchTo(Tab.HOME) }

    // 「游戏设置」只属于异环；切到蓝色星原/星布谷地时自动离开并禁用入口。
    val gameTabEnabled = vm.channel.usesIni
    LaunchedEffect(vm.channel) {
        if (tab == Tab.GAME && !vm.channel.usesIni) tab = Tab.CONFIG
    }

    LaunchedEffect(vm.message) {
        val msg = vm.message
        if (!msg.isNullOrBlank()) {
            snackbar.showSnackbar(msg)
            vm.consumeMessage()
        }
    }

    fun selectTab(target: Tab) {
        if (target == Tab.SETTINGS) recordSettingsTap()
        if (target == Tab.GAME && !vm.channel.usesIni) {
            Toast.makeText(context, strings.gameTabUnsupported, Toast.LENGTH_SHORT).show()
        } else {
            switchTo(target)
        }
    }

    val dimens = LocalNteDimens.current
    BoxWithConstraints(
        Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
    ) {
        val tablet = maxWidth >= 600.dp
        val wideSidebar = maxWidth >= 1000.dp
        CompositionLocalProvider(
            LocalTabletLayout provides tablet,
            LocalNteDimens provides if (tablet) dimens.copy(pagePadding = 24.dp) else dimens,
        ) {
            Scaffold(
                snackbarHost = { SnackbarHost(snackbar) },
                containerColor = if (features.backdrop == BackdropStyle.AURORA) {
                    Color.Transparent
                } else {
                    MaterialTheme.colorScheme.background
                },
                bottomBar = {
                    if (!tablet) NteBottomBar(tab, gameTabEnabled, ::selectTab)
                },
            ) { padding ->
                Row(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding)) {
                    if (tablet) {
                        NteSidebar(tab, gameTabEnabled, wideSidebar, vm.launcherIcon.artwork, ::selectTab)
                    }

                    Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.TopCenter) {
                        AnimatedContent(
                            targetState = tab,
                            modifier = if (tablet) Modifier.widthIn(max = 1160.dp).fillMaxSize() else Modifier.fillMaxSize(),
                            transitionSpec = {
                                val direction = if (targetState.ordinal > initialState.ordinal) 1 else -1
                                (
                                    fadeIn(tween(260)) +
                                        slideInHorizontally(tween(340)) { it / 10 * direction } +
                                        scaleIn(tween(340), initialScale = 0.975f)
                                    ).togetherWith(
                                    fadeOut(tween(150)) +
                                        slideOutHorizontally(tween(220)) { -it / 14 * direction },
                                )
                            },
                            label = "tab",
                        ) { current ->
                            val narrowConfig = tablet && current == Tab.CONFIG && !vm.channel.usesIni
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                                Box(if (narrowConfig) Modifier.widthIn(max = 720.dp).fillMaxSize() else Modifier.fillMaxSize()) {
                                    when (current) {
                                        Tab.HOME -> HomeScreen(vm, onOpenConfig = { switchTo(Tab.CONFIG) })
                                        Tab.CONFIG -> ConfigScreen(vm)
                                        Tab.GAME -> GameSettingsScreen(vm)
                                        Tab.SETTINGS -> SettingsScreen(vm, diagnosticStatus)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    val pending = pendingTab
    if (pending != null) {
        AlertDialog(
            onDismissRequest = { pendingTab = null },
            title = { Text(strings.unsavedTitle) },
            text = { Text(strings.undoChangesTitle.format(vm.dirtyCount)) },
            confirmButton = {
                TextButton(onClick = {
                    vm.resetEditing()
                    tab = pending
                    pendingTab = null
                }) { Text(strings.discard) }
            },
            dismissButton = {
                TextButton(onClick = { pendingTab = null }) { Text(strings.keepEditing) }
            },
        )
    }

    if (showDiagnosticFeedback && pending == null) {
        fun dismissFeedback() {
            showDiagnosticFeedback = false
            diagnosticFeedback = ""
        }
        AlertDialog(
            onDismissRequest = {},
            properties = DialogProperties(
                dismissOnBackPress = false,
                dismissOnClickOutside = false,
            ),
            title = { Text(strings.diagnosticFeedbackTitle) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(strings.diagnosticFeedbackHint)
                    OutlinedTextField(
                        value = diagnosticFeedback,
                        onValueChange = { diagnosticFeedback = it.take(4_000) },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 3,
                        maxLines = 6,
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = diagnosticFeedback.isNotBlank(),
                    onClick = {
                        val request = DiagnosticRequest(vm.currentPkg, vm.deviceSummary(), diagnosticFeedback)
                        dismissFeedback()
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
                            PackageManager.PERMISSION_GRANTED
                        ) {
                            pendingDiagnostic = request
                            diagNotificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            startDiagnosticCapture(request)
                        }
                    },
                ) { Text(strings.next) }
            },
            dismissButton = { TextButton(onClick = { dismissFeedback() }) { Text(strings.close) } },
        )
    }
}

@Composable
private fun tabItems() = with(LocalStrings.current) {
    listOf(
        Triple(Tab.HOME, tabHome, Icons.Filled.Home),
        Triple(Tab.CONFIG, tabConfig, Icons.Filled.Build),
        Triple(Tab.GAME, tabGameSettings, Icons.Filled.PlayArrow),
        Triple(Tab.SETTINGS, tabSettings, Icons.Filled.Settings),
    )
}

@Composable
private fun NteSidebar(
    current: Tab,
    gameEnabled: Boolean,
    expanded: Boolean,
    @DrawableRes iconRes: Int,
    onSelect: (Tab) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val aurora = LocalNteFeatures.current.backdrop == BackdropStyle.AURORA
    Surface(
        modifier = Modifier
            .width(if (expanded) 192.dp else 82.dp)
            .fillMaxHeight()
            .padding(start = 12.dp, top = 12.dp, bottom = 12.dp),
        shape = RoundedCornerShape(26.dp),
        color = colors.surfaceContainer.copy(alpha = if (aurora) 0.86f else 1f),
        border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.65f)),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = if (expanded) 12.dp else 5.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Image(
                painter = painterResource(iconRes),
                contentDescription = null,
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(16.dp)),
            )
            Spacer(Modifier.height(20.dp))
            Column(
                modifier = Modifier.selectableGroup(),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                tabItems().forEach { (target, label, icon) ->
                    val selected = target == current
                    val tint = when {
                        target == Tab.GAME && !gameEnabled -> colors.onSurfaceVariant.copy(alpha = 0.38f)
                        selected -> colors.onPrimaryContainer
                        else -> colors.onSurfaceVariant
                    }
                    val itemModifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(17.dp))
                        .background(if (selected) colors.primaryContainer else Color.Transparent)
                        .selectable(selected = selected, role = Role.Tab, onClick = { onSelect(target) })
                    if (expanded) {
                        Row(
                            itemModifier.heightIn(min = 50.dp).padding(horizontal = 14.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
                            Text(label, color = tint, style = MaterialTheme.typography.labelLarge)
                        }
                    } else {
                        Column(
                            itemModifier.heightIn(min = 56.dp).padding(horizontal = 4.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(21.dp))
                            Text(
                                label,
                                color = tint,
                                style = MaterialTheme.typography.labelSmall,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NteBottomBar(
    current: Tab,
    gameEnabled: Boolean,
    onSelect: (Tab) -> Unit,
) {
    val style = LocalNteStyle.current
    val features = LocalNteFeatures.current
    val items = tabItems()

    if (style == ThemeStyle.MD3) {
        NavigationBar(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            tonalElevation = 0.dp,
        ) {
            items.forEach { (target, label, icon) ->
                val selected = current == target
                val enabled = target != Tab.GAME || gameEnabled
                val muted = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f)
                NavigationBarItem(
                    selected = selected,
                    onClick = { onSelect(target) },
                    icon = { Icon(icon, contentDescription = label) },
                    label = { Text(label) },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = if (enabled) MaterialTheme.colorScheme.onPrimaryContainer else muted,
                        selectedTextColor = if (enabled) MaterialTheme.colorScheme.primary else muted,
                        unselectedIconColor = if (enabled) MaterialTheme.colorScheme.onSurfaceVariant else muted,
                        unselectedTextColor = if (enabled) MaterialTheme.colorScheme.onSurfaceVariant else muted,
                        indicatorColor = if (enabled) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            Color.Transparent
                        },
                    ),
                )
            }
        }
        return
    }

    val aurora = style == ThemeStyle.AURORA
    val barShape = RoundedCornerShape(if (aurora) 26.dp else 0.dp)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(horizontal = if (aurora) 16.dp else 0.dp)
            .padding(bottom = if (aurora) 12.dp else 0.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(barShape)
                .background(
                    if (aurora) {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    } else {
                        MaterialTheme.colorScheme.background
                    },
                )
                .then(
                    if (aurora) {
                        Modifier.background(
                            Brush.verticalGradient(
                                listOf(Color.White.copy(alpha = 0.10f), Color.Transparent),
                            ),
                        )
                    } else {
                        Modifier
                    },
                ),
        ) {
            if (features.hairlineNav) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(0.6.dp)
                        .background(MaterialTheme.colorScheme.outlineVariant),
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(if (aurora) 62.dp else 58.dp)
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                items.forEach { (target, label, icon) ->
                    NteTabItem(
                        label = label,
                        icon = icon,
                        selected = current == target,
                        enabled = target != Tab.GAME || gameEnabled,
                        modifier = Modifier.weight(1f),
                        onClick = { onSelect(target) },
                    )
                }
            }
        }
    }
}

@Composable
private fun NteTabItem(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val style = LocalNteStyle.current
    val interaction = remember { MutableInteractionSource() }
    val tint by animateColorAsState(
        targetValue = when {
            !enabled -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f)
            selected -> MaterialTheme.colorScheme.primary
            else -> MaterialTheme.colorScheme.onSurfaceVariant
        },
        animationSpec = tween(220),
        label = "tabTint",
    )
    val indicator by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (selected && enabled) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.55f, stiffness = 620f),
        label = "tabIndicator",
    )
    val iconScale by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (selected) 1.06f else 1f,
        animationSpec = spring(dampingRatio = 0.42f, stiffness = 700f),
        label = "tabIconScale",
    )
    // 选中时图标先上跳一点再落回，切换 Tab 有回弹感
    val iconLift by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (selected) -1.5f else 0f,
        animationSpec = spring(dampingRatio = 0.34f, stiffness = 620f),
        label = "tabIconLift",
    )

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .clickable(interactionSource = interaction, indication = ripple(bounded = false), onClick = onClick)
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Box(
                modifier = Modifier
                    .size(width = 46.dp, height = 26.dp)
                    .graphicsLayer {
                        alpha = indicator
                        scaleX = 0.72f + 0.28f * indicator
                        scaleY = 0.72f + 0.28f * indicator
                    }
                    .then(
                        if (style == ThemeStyle.AURORA) {
                            Modifier.background(
                                Brush.horizontalGradient(
                                    listOf(
                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.30f),
                                        MaterialTheme.colorScheme.tertiary.copy(alpha = 0.26f),
                                    ),
                                ),
                                RoundedCornerShape(13.dp),
                            )
                        } else {
                            Modifier.background(
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                                RoundedCornerShape(13.dp),
                            )
                        },
                    ),
            )
            Icon(
                icon,
                contentDescription = label,
                tint = tint,
                modifier = Modifier
                    .size(21.dp)
                    .graphicsLayer {
                        scaleX = iconScale
                        scaleY = iconScale
                        translationY = iconLift
                    },
            )
        }
        Spacer(Modifier.height(5.dp))
        Text(text = label, fontSize = 10.sp, color = tint)
    }
}

@Composable
private fun SystemBarTone(lightIcons: Boolean) {
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = view.context.findActivity()?.window ?: return@SideEffect
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !lightIcons
            controller.isAppearanceLightNavigationBars = !lightIcons
        }
    }
}

private fun Context.findActivity(): Activity? {
    var context: Context? = this
    while (context is ContextWrapper) {
        if (context is Activity) return context
        context = context.baseContext
    }
    return null
}
