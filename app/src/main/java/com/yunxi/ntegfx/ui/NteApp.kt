package com.yunxi.ntegfx.ui

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.yunxi.ntegfx.ui.config.WuwaScreen
import com.yunxi.ntegfx.ui.config.GameVersionScope
import android.app.Activity
import com.yunxi.ntegfx.R
import android.content.Context
import android.content.ContextWrapper
import androidx.activity.compose.BackHandler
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
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import com.yunxi.ntegfx.ui.text.DisplayText as Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.yunxi.ntegfx.BuildConfig
import com.yunxi.ntegfx.core.lsp.XposedServices
import com.yunxi.ntegfx.core.prefs.Language
import com.yunxi.ntegfx.core.prefs.ThemeStyle
import com.yunxi.ntegfx.ui.config.ConfigScreen
import com.yunxi.ntegfx.ui.config.GameSelectionScreen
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Surface
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.material.icons.filled.Info

val LocalStrings = staticCompositionLocalOf { UiStrings(false) }

enum class Tab { HOME, CONFIG, GAME, SETTINGS }

private enum class GameTab {
    HIDDEN, DISABLED, ENABLED;

    fun allows(target: Tab) = target != Tab.GAME || this == ENABLED
}

@Composable
fun buildStrings(language: Language): UiStrings {
    val configuration = LocalConfiguration.current
    val english = when (language) {
        Language.EN -> true
        Language.ZH, Language.KAOMOJI -> false
        Language.SYSTEM -> !Locale.getDefault().language.startsWith("zh")
    }
    return remember(language, configuration.locales) { UiStrings(english, kaomoji = language == Language.KAOMOJI) }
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
            }
        }
    }
}

@Composable
private fun GlobalPrompts(vm: AppViewModel, showingGamePicker: Boolean) {
    val strings = LocalStrings.current
    var loaderNoticeDismissed by rememberSaveable { mutableStateOf(false) }
    if (showingGamePicker && vm.releaseNotesPending) {
        PromoDialog(
            icon = Icons.Filled.Info,
            title = BuildConfig.RELEASE_NOTES.substringBefore('\n'),
            subtitle = null,
            primaryText = strings.gotIt,
            onPrimary = vm::markReleaseRead,
            dismissible = true,
            onDismiss = vm::markReleaseRead,
        ) {
            Text(BuildConfig.RELEASE_NOTES.substringAfter('\n'), style = MaterialTheme.typography.bodyMedium)
        }
        return
    }
    if (vm.vectorDetected && !loaderNoticeDismissed) {
        PromoDialog(
            icon = Icons.Filled.Info,
            title = strings.unsupportedLoader,
            subtitle = null,
            primaryText = strings.gotIt,
            onPrimary = { loaderNoticeDismissed = true },
            dismissible = true,
            onDismiss = { loaderNoticeDismissed = true },
        ) {
            androidx.compose.material3.Text(strings.vectorUnsupported, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/**
 * 本地版本说明与框架兼容性提示。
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
                        .weight(1f, fill = false)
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

@Composable
private fun MainScaffold(vm: AppViewModel) {
    val strings = LocalStrings.current
    val features = LocalNteFeatures.current
    var tab by rememberSaveable { mutableStateOf(Tab.CONFIG) }
    var switchingGame by rememberSaveable { mutableStateOf(false) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val showingGamePicker = !vm.hasSelectedGame || switchingGame
    GlobalPrompts(vm, showingGamePicker)
    LaunchedEffect(lifecycle, vm.activePackage, vm.hasSelectedGame) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            XposedServices.bound.collect { vm.refreshLsp() }
        }
    }
    if (vm.isSilver) {
        com.yunxi.ntegfx.silver.SilverMenuRootSync(vm.root.granted, vm.checking, vm.lsp?.service)
    }
    if (vm.isWuwa || vm.isSilver) {
        LaunchedEffect(lifecycle, vm.activePackage) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { vm.refresh() }
        }
    }
    if (showingGamePicker) {
        GameSelectionScreen(
            vm = vm,
            onSelect = { pkg ->
                if (vm.selectGameServer(pkg)) {
                    tab = Tab.CONFIG
                    switchingGame = false
                    true
                } else false
            },
            onBack = if (vm.hasSelectedGame) ({ switchingGame = false }) else null,
        )
        return
    }

    var pendingTab by rememberSaveable { mutableStateOf<Tab?>(null) }
    var pendingGameSwitch by rememberSaveable { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }

    val gameTab = when {
        vm.isSilver -> GameTab.DISABLED
        !vm.isWuwa && vm.channel.usesIni -> GameTab.ENABLED
        else -> GameTab.HIDDEN
    }

    fun switchTo(target: Tab) {
        if (target == tab || !gameTab.allows(target)) return
        if ((tab == Tab.CONFIG || tab == Tab.GAME) && vm.dirtyCount > 0) {
            pendingTab = target
        } else {
            tab = target
        }
    }

    BackHandler(enabled = tab != Tab.HOME) { switchTo(Tab.HOME) }

    LaunchedEffect(gameTab, tab) {
        if (!gameTab.allows(tab)) tab = Tab.CONFIG
        if (pendingTab == Tab.GAME && !gameTab.allows(Tab.GAME)) pendingTab = null
    }

    LaunchedEffect(vm.message) {
        val msg = vm.message
        if (!msg.isNullOrBlank()) {
            snackbar.showSnackbar(strings.display(msg))
            vm.consumeMessage()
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
                contentColor = MaterialTheme.colorScheme.onBackground,
                containerColor = if (features.backdrop == BackdropStyle.AURORA) {
                    Color.Transparent
                } else {
                    MaterialTheme.colorScheme.background
                },
                bottomBar = {
                    if (!tablet) NteBottomBar(tab, gameTab, ::switchTo)
                },
            ) { padding ->
                Row(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding)) {
                    if (tablet) {
                        NteSidebar(tab, gameTab, wideSidebar, ::switchTo)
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
                            val narrowConfig = tablet && current == Tab.CONFIG && gameTab == GameTab.HIDDEN && !vm.isWuwa
                            val page = when {
                                narrowConfig -> Modifier.widthIn(max = 720.dp).fillMaxSize()
                                else -> Modifier.fillMaxSize()
                            }
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                                GameVersionScope(vm, page) {
                                    when (current) {
                                        Tab.HOME -> HomeScreen(vm, onOpenConfig = { switchTo(Tab.CONFIG) })
                                        Tab.CONFIG -> if (vm.isSilver) {
                                            com.yunxi.ntegfx.silver.SilverScreen(vm, gamePage = false) {
                                                if (vm.dirtyCount > 0) pendingGameSwitch = true
                                                else switchingGame = true
                                            }
                                        } else if (vm.isWuwa) {
                                            WuwaScreen(vm) { switchingGame = true }
                                        } else ConfigScreen(vm, onSwitchGame = {
                                            if (vm.canSwitchGame) {
                                                if (vm.dirtyCount > 0) pendingGameSwitch = true
                                                else switchingGame = true
                                            }
                                        })
                                        Tab.GAME -> if (gameTab.allows(Tab.GAME)) GameSettingsScreen(vm)
                                        Tab.SETTINGS -> SettingsScreen(vm)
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
    if (pending != null || pendingGameSwitch) {
        DiscardChangesDialog(
            message = strings.undoChangesTitle.format(vm.dirtyCount),
            onDismiss = {
                pendingTab = null
                pendingGameSwitch = false
            },
            onDiscard = {
                vm.resetEditing()
                if (pending != null && gameTab.allows(pending)) tab = pending
                if (pendingGameSwitch) switchingGame = true
                pendingTab = null
                pendingGameSwitch = false
            },
        )
    }
}

@Composable
internal fun DiscardChangesDialog(message: String, onDismiss: () -> Unit, onDiscard: () -> Unit) {
    val strings = LocalStrings.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(strings.unsavedTitle) },
        text = { Text(message) },
        confirmButton = { TextButton(onClick = onDiscard) { Text(strings.discard) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(strings.keepEditing) } },
    )
}

@Composable
private fun tabItems(gameTab: GameTab) = with(LocalStrings.current) {
    listOf(
        Triple(Tab.HOME, tabHome, Icons.Filled.Home),
        Triple(Tab.CONFIG, tabConfig, Icons.Filled.Build),
        Triple(Tab.GAME, tabGameSettings, Icons.Filled.PlayArrow),
        Triple(Tab.SETTINGS, tabSettings, Icons.Filled.Settings),
    ).filter { gameTab != GameTab.HIDDEN || it.first != Tab.GAME }
}

@Composable
private fun NteSidebar(
    current: Tab,
    gameTab: GameTab,
    expanded: Boolean,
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
                painter = painterResource(R.drawable.app_icon_cat),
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
                tabItems(gameTab).forEach { (target, label, icon) ->
                    val enabled = gameTab.allows(target)
                    val selected = enabled && target == current
                    val tint = when {
                        !enabled -> colors.onSurface.copy(alpha = 0.38f)
                        selected -> colors.onPrimaryContainer
                        else -> colors.onSurfaceVariant
                    }
                    val itemModifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(17.dp))
                        .background(if (selected) colors.primaryContainer else Color.Transparent)
                        .selectable(selected = selected, enabled = enabled, role = Role.Tab, onClick = { onSelect(target) })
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
    gameTab: GameTab,
    onSelect: (Tab) -> Unit,
) {
    val style = LocalNteStyle.current
    val features = LocalNteFeatures.current
    val items = tabItems(gameTab)

    if (style == ThemeStyle.MD3) {
        NavigationBar(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            tonalElevation = 0.dp,
        ) {
            items.forEach { (target, label, icon) ->
                val enabled = gameTab.allows(target)
                NavigationBarItem(
                    enabled = enabled,
                    selected = enabled && current == target,
                    onClick = { onSelect(target) },
                    icon = { Icon(icon, contentDescription = LocalStrings.current.display(label)) },
                    label = { Text(label) },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        selectedTextColor = MaterialTheme.colorScheme.primary,
                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        indicatorColor = MaterialTheme.colorScheme.primaryContainer,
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
                        enabled = gameTab.allows(target),
                        selected = gameTab.allows(target) && current == target,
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
    enabled: Boolean,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val style = LocalNteStyle.current
    val interaction = remember { MutableInteractionSource() }
    val tint by animateColorAsState(
        targetValue = when {
            !enabled -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
            selected -> MaterialTheme.colorScheme.primary
            else -> MaterialTheme.colorScheme.onSurfaceVariant
        },
        animationSpec = tween(220),
        label = "tabTint",
    )
    val indicator by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (selected) 1f else 0f,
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
            .clickable(enabled = enabled, interactionSource = interaction, indication = ripple(bounded = false), onClick = onClick)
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
                contentDescription = LocalStrings.current.display(label),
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
