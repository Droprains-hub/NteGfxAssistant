package com.yunxi.ntegfx.ui.config

import com.yunxi.ntegfx.data.GenshinRegion
import com.yunxi.ntegfx.data.StarRailRegion
import androidx.activity.compose.BackHandler
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import com.yunxi.ntegfx.wuwa.GameServer
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import com.yunxi.ntegfx.ui.text.DisplayText as Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.material3.CircularProgressIndicator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.yunxi.ntegfx.R
import com.yunxi.ntegfx.data.SilverRegion
import com.yunxi.ntegfx.data.AzurRegion
import com.yunxi.ntegfx.data.Channel
import com.yunxi.ntegfx.data.ChannelKind
import com.yunxi.ntegfx.data.EndfieldRegion
import com.yunxi.ntegfx.data.PetitRegion
import com.yunxi.ntegfx.ui.AppViewModel
import com.yunxi.ntegfx.ui.LocalStrings
import com.yunxi.ntegfx.ui.components.NteCard
import com.yunxi.ntegfx.ui.components.PageTitle
import com.yunxi.ntegfx.data.ZenlessClient
import com.yunxi.ntegfx.ui.components.gameIconRes
import com.yunxi.ntegfx.ui.text.UiStrings
import com.yunxi.ntegfx.ui.theme.LocalNteDimens

internal data class ServerOption(
    val pkg: String,
    val label: String,
    val supported: Boolean = true,
    val showDetails: Boolean = true,
    val unavailableMessage: String? = null,
) {
    fun selectable(packages: Set<String>) = supported && pkg in packages
}

private val games = listOf(Channel.OFFICIAL, Channel.AZUR, Channel.PETIT, Channel.ENDFIELD)
private val gameIconModifier = Modifier.size(42.dp).clip(RoundedCornerShape(11.dp))

private fun UiStrings.serverOption(pkg: String, zh: String, en: String, supported: Boolean) =
    ServerOption(
        pkg, if (english) en else zh, supported = supported,
        unavailableMessage = if (supported) null else if (english) "Not supported" else "未适配",
    )

private fun Channel.servers(strings: UiStrings): List<ServerOption> = when (kind) {
    ChannelKind.GENSHIN -> GenshinRegion.entries.map {
        strings.serverOption(it.pkg, it.labelZh, it.labelEn, it.supported)
    }
    ChannelKind.STAR_RAIL -> StarRailRegion.entries.map {
        ServerOption(it.pkg, if (strings.english) it.labelEn else it.labelZh, supported = it.supported)
    }
    ChannelKind.ZZZ -> ZenlessClient.entries.map {
        strings.serverOption(it.pkg, it.labelZh, it.labelEn, it.supported)
    }
    ChannelKind.UE_INI -> Channel.entries.filter { it.usesIni }
        .map { ServerOption(it.pkg, strings.channelName(it), supported = it.supportedNte) }
    ChannelKind.UNITY_FPS -> AzurRegion.entries.map { ServerOption(it.pkg, strings.regionName(it)) }
    ChannelKind.UNITY_PREFS -> PetitRegion.entries.map { ServerOption(it.pkg, strings.petitRegionName(it)) }
    ChannelKind.ENDFIELD -> EndfieldRegion.entries.map {
        ServerOption(it.pkg, if (strings.english) it.labelEn else it.labelZh)
    }
}

internal data class PickerGame(
    val title: String,
    val servers: List<ServerOption>,
    val icon: Int? = null,
    val unavailableMessage: String? = null,
) {
    val supported get() = servers.isNotEmpty()
    fun installed(packages: Set<String>) = servers.any { it.pkg in packages }
}

internal fun pickerGames(strings: UiStrings) = buildList {
    games.forEach { game ->
        val title = if (game.usesIni) strings.nteGame else strings.channelName(game)
        add(PickerGame(title, game.servers(strings), game.gameIconRes()))
    }
    add(PickerGame(
        if (strings.english) "Wuthering Waves" else "鸣潮",
        GameServer.values().map { ServerOption(it.packageName, it.regionLabel(strings.english)) },
    ))
    add(PickerGame(
        strings.silverGame,
        SilverRegion.entries.map { ServerOption(it.pkg, it.label(strings.english)) },
        R.drawable.game_silver_palace_icon,
    ))
    add(PickerGame(strings.channelName(Channel.GENSHIN), Channel.GENSHIN.servers(strings), Channel.GENSHIN.gameIconRes()))
    add(PickerGame(strings.channelName(Channel.STAR_RAIL), Channel.STAR_RAIL.servers(strings), Channel.STAR_RAIL.gameIconRes()))
    add(PickerGame(strings.channelName(Channel.ZZZ), Channel.ZZZ.servers(strings), Channel.ZZZ.gameIconRes()))
}

internal fun List<PickerGame>.installedFirst(packages: Set<String>) = sortedBy {
    when {
        !it.supported -> 2
        it.installed(packages) -> 0
        else -> 1
    }
}

@Composable
internal fun rememberInstalledServers(vm: AppViewModel, catalog: List<PickerGame>, reload: Int): Set<String>? {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var installed by remember(catalog) { mutableStateOf<Set<String>?>(null) }
    LaunchedEffect(lifecycle, catalog, reload) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            installed = withContext(Dispatchers.IO) {
                catalog.flatMap { it.servers }.map { it.pkg }.filter(vm::isServerInstalled).toSet()
            }
        }
    }
    return installed
}

@Composable
internal fun GameIcon(resource: Int?, pkg: String?, modifier: Modifier) {
    if (resource != null) {
        Image(painterResource(resource), null, modifier)
        return
    }
    val pm = LocalContext.current.packageManager
    val icon by produceState<ImageBitmap?>(null, pkg) {
        value = pkg?.let {
            withContext(Dispatchers.IO) {
                runCatching { pm.getApplicationIcon(it).toBitmap(144, 144).asImageBitmap() }.getOrNull()
            }
        }
    }
    val bitmap = icon
    if (bitmap != null) Image(bitmap, null, modifier)
    else Box(modifier, contentAlignment = Alignment.Center) {
        Text(if (LocalStrings.current.english) "WW" else "鸣", style = MaterialTheme.typography.titleLarge)
    }
}

@Composable
internal fun GameSelectionScreen(
    vm: AppViewModel,
    onSelect: (String) -> Boolean,
    onBack: (() -> Unit)?,
) {
    val strings = LocalStrings.current
    val dimensions = LocalNteDimens.current
    val catalog = remember(strings) { pickerGames(strings) }
    var reload by remember { mutableStateOf(0) }
    val installed = rememberInstalledServers(vm, catalog, reload)
    BackHandler(enabled = onBack != null) { onBack?.invoke() }
    if (installed == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        return
    }
    BoxWithConstraints(
        modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing),
        contentAlignment = Alignment.TopCenter,
    ) {
        val minColumn = 316.dp * LocalDensity.current.fontScale.coerceIn(1f, 1.35f)
        val wide = LocalConfiguration.current.smallestScreenWidthDp >= 600 && maxWidth > maxHeight &&
                maxWidth >= minColumn * 2 + dimensions.pagePadding * 2 + 20.dp
        Column(
            modifier = Modifier.widthIn(max = if (wide) 1160.dp else 560.dp).fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(horizontal = dimensions.pagePadding, vertical = 26.dp),
            verticalArrangement = Arrangement.spacedBy(dimensions.cardGap),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (onBack != null) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = strings.display(strings.cancel))
                    }
                }
                PageTitle(strings.gamePicker, Modifier.weight(1f))
            }
            val card: @Composable (PickerGame) -> Unit = { entry ->
                androidx.compose.runtime.key(entry.title) {
                    NteCard(contentPadding = 0.dp, animateSize = false) {
                        ServerGroup(
                            game = entry,
                            packages = installed,
                            active = vm.activePackage.takeIf { vm.hasSelectedGame },
                            selectedStateLabel = strings.inUse,
                            canSelect = vm.settingsReady && vm.canSwitchGame,
                            icon = {
                                val pkg = entry.servers.firstOrNull { it.pkg in installed }?.pkg
                                GameIcon(entry.icon, pkg, gameIconModifier)
                            },
                            onSelect = { pkg -> if (!onSelect(pkg)) reload++ },
                        )
                    }
                }
            }
            val ordered = catalog.installedFirst(installed)
            if (wide) {
                ordered.chunked(2).forEach { pair ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                        pair.forEach { entry -> Box(Modifier.weight(1f)) { card(entry) } }
                        if (pair.size == 1) Box(Modifier.weight(1f)) {}
                    }
                }
            } else {
                ordered.forEach { card(it) }
            }
        }
    }
}

@Composable
internal fun ConfigPageTitle(title: String, switchEnabled: Boolean, onSwitchGame: () -> Unit, collapse: Float = 0f) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        PageTitle(title, Modifier.weight(1f), collapse = collapse)
        TextButton(onClick = onSwitchGame, enabled = switchEnabled) {
            Text(LocalStrings.current.switchGame)
        }
    }
}
