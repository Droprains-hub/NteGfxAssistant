package com.yunxi.ntegfx.ui.config

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.yunxi.ntegfx.data.AzurRegion
import com.yunxi.ntegfx.data.Channel
import com.yunxi.ntegfx.data.EndfieldRegion
import com.yunxi.ntegfx.data.PetitRegion
import com.yunxi.ntegfx.ui.AppViewModel
import com.yunxi.ntegfx.ui.LocalStrings
import com.yunxi.ntegfx.ui.components.StatusPill
import com.yunxi.ntegfx.ui.theme.LocalNteExtra
import com.yunxi.ntegfx.ui.theme.LocalNteMotion

private val nteServers = Channel.entries.filter { it.usesIni }

/** Placeholder entries for clients that are not supported yet. */
private data class PendingRegion(val labelZh: String, val labelEn: String, val pkg: String)

private data class PendingGame(val labelZh: String, val labelEn: String, val regions: List<PendingRegion>)

private val pendingGames = listOf(
    PendingGame(
        "原神", "Genshin Impact",
        listOf(
            PendingRegion("官服", "Official", "com.miHoYo.Yuanshen"),
            PendingRegion("B服", "bilibili", "com.miHoYo.ys.bilibili"),
            PendingRegion("国际服", "Global", "com.miHoYo.GenshinImpact"),
        ),
    ),
    PendingGame(
        "崩坏：星穹铁道", "Honkai: Star Rail",
        listOf(
            PendingRegion("官服", "Official", "com.miHoYo.hkrpg"),
            PendingRegion("B服", "bilibili", "com.miHoYo.hkrpg.bilibili"),
            PendingRegion("国际服", "Global", "com.HoYoverse.hkrpgoversea"),
        ),
    ),
    PendingGame(
        "白银之城", "Silver Palace",
        listOf(
            PendingRegion("国际服", "Global", "com.elementagames.silverpalace.google"),
        ),
    ),
)

private fun isPackageInstalled(context: android.content.Context, pkg: String): Boolean =
    runCatching { context.packageManager.getPackageInfo(pkg, 0) }.isSuccess

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ServerPickerSheet(
    vm: AppViewModel,
    selectedStateLabel: String,
    onDismiss: () -> Unit,
) {
    val strings = LocalStrings.current
    val extra = LocalNteExtra.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val installation = remember { Channel.entries.associateWith { vm.isInstalled(it) } }
    val endfieldInstallation = remember { EndfieldRegion.entries.associateWith(vm::isEndfieldInstalled) }
    val context = LocalContext.current
    val pendingInstallation = remember(context) {
        pendingGames.associateWith { game ->
            game.regions.associateWith { isPackageInstalled(context, it.pkg) }
        }
    }
    var showHelp by remember { mutableStateOf(false) }
    var unavailableSelected by remember { mutableStateOf(false) }
    val nteInstalled = nteServers.any { installation.getValue(it) }
    val onSelectChannel: (Channel) -> Unit = { channel ->
        if (installation.getValue(channel)) {
            vm.selectChannel(channel)
            onDismiss()
        } else {
            unavailableSelected = true
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(
            Modifier
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    strings.serverPicker,
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f),
                )
                HelpDot { showHelp = true }
            }
            Spacer(Modifier.height(12.dp))
            if (unavailableSelected) {
                Text(
                    text = strings.notInstalledCannotSelect,
                    style = MaterialTheme.typography.bodySmall,
                    color = extra.danger,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
            }

            ServerGroup(
                title = strings.nteGame,
                installed = nteInstalled,
                selected = vm.channel.usesIni,
                onToggle = { unavailableSelected = false },
            ) { expanded ->
                ChannelRows(
                    channels = nteServers,
                    installation = installation,
                    selectedChannel = vm.channel,
                    selectedStateLabel = selectedStateLabel,
                    onSelect = onSelectChannel,
                    enabled = expanded,
                )
            }

            ServerGroup(
                title = strings.channelName(Channel.ENDFIELD) +
                    if (strings.english) " (Testing)" else "（测试）",
                installed = endfieldInstallation.values.any { it },
                selected = vm.channel == Channel.ENDFIELD,
                onToggle = { unavailableSelected = false },
            ) { expanded ->
                EndfieldRegion.entries.forEach { region ->
                    val installed = endfieldInstallation.getValue(region)
                    val selected = vm.channel == Channel.ENDFIELD && vm.endfieldRegion == region
                    ServerRow(
                        title = if (strings.english) region.labelEn else region.labelZh,
                        packageName = region.pkg,
                        installed = installed,
                        selected = selected,
                        stateLabel = when {
                            !installed -> strings.notInstalled
                            selected -> selectedStateLabel
                            else -> strings.installed
                        },
                        enabled = expanded,
                        onSelect = {
                            if (installed) {
                                vm.selectEndfieldRegion(region)
                                Toast.makeText(
                                    context,
                                    if (strings.english) {
                                        "Endfield support is in testing"
                                    } else {
                                        "终末地功能正在测试中"
                                    },
                                    Toast.LENGTH_SHORT,
                                ).show()
                                onDismiss()
                            } else {
                                unavailableSelected = true
                            }
                        },
                    )
                }
            }

            /* Same collapsed pattern as the Endfield group: pick a region inline. */
            ServerGroup(
                title = strings.channelName(Channel.AZUR),
                installed = AzurRegion.entries.any(vm::isAzurInstalled),
                selected = vm.channel == Channel.AZUR,
                onToggle = { unavailableSelected = false },
            ) { expanded ->
                AzurRegion.entries.forEach { region ->
                    val installed = vm.isAzurInstalled(region)
                    val selected = vm.channel == Channel.AZUR && vm.region == region
                    ServerRow(
                        title = strings.regionName(region),
                        packageName = region.pkg,
                        installed = installed,
                        selected = selected,
                        stateLabel = when {
                            !installed -> strings.notInstalled
                            selected -> selectedStateLabel
                            else -> strings.installed
                        },
                        enabled = expanded,
                        onSelect = {
                            if (installed) {
                                vm.selectRegion(region)
                                onDismiss()
                            } else {
                                unavailableSelected = true
                            }
                        },
                    )
                }
            }

            ServerGroup(
                title = strings.channelName(Channel.PETIT),
                installed = PetitRegion.entries.any(vm::isPetitInstalled),
                selected = vm.channel == Channel.PETIT,
                onToggle = { unavailableSelected = false },
            ) { expanded ->
                PetitRegion.entries.forEach { region ->
                    val installed = vm.isPetitInstalled(region)
                    val selected = vm.channel == Channel.PETIT && vm.petitRegion == region
                    ServerRow(
                        title = strings.petitRegionName(region),
                        packageName = region.pkg,
                        installed = installed,
                        selected = selected,
                        stateLabel = when {
                            !installed -> strings.notInstalled
                            selected -> selectedStateLabel
                            else -> strings.installed
                        },
                        enabled = expanded,
                        onSelect = {
                            if (installed) {
                                vm.selectPetitRegion(region)
                                onDismiss()
                            } else {
                                unavailableSelected = true
                            }
                        },
                    )
                }
            }

            /*
             * Clients that are wired up in the static scope but not supported
             * yet: they expand like the others, but selecting only explains
             * that the feature is still under testing.
             */
            pendingGames.forEach { game ->
                val regionState = pendingInstallation[game].orEmpty()
                ServerGroup(
                    title = if (strings.english) game.labelEn else game.labelZh,
                    installed = regionState.values.any { it },
                    selected = false,
                    onToggle = { unavailableSelected = false },
                ) { expanded ->
                    game.regions.forEach { region ->
                        val installed = regionState[region] == true
                        ServerRow(
                            title = if (strings.english) region.labelEn else region.labelZh,
                            packageName = region.pkg,
                            installed = installed,
                            selected = false,
                            stateLabel = if (installed) strings.installed else strings.notInstalled,
                            enabled = expanded,
                            onSelect = {
                                Toast.makeText(
                                    context,
                                    if (strings.english) {
                                        "Under testing, not yet available"
                                    } else {
                                        "正在测试中，尚未开放"
                                    },
                                    Toast.LENGTH_SHORT,
                                ).show()
                            },
                        )
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    if (showHelp) {
        AlertDialog(
            onDismissRequest = { showHelp = false },
            title = { Text(strings.serverPicker) },
            text = { Text(strings.serverHelp, style = MaterialTheme.typography.bodyMedium) },
            confirmButton = {
                TextButton(onClick = { showHelp = false }) { Text(strings.gotIt) }
            },
        )
    }
}

@Composable
private fun ServerGroup(
    title: String,
    installed: Boolean,
    selected: Boolean,
    onToggle: () -> Unit,
    rows: @Composable (expanded: Boolean) -> Unit,
) {
    val strings = LocalStrings.current
    val duration = LocalNteMotion.current.quick
    var expanded by remember { mutableStateOf(false) }
    ServerRow(
        title = title,
        installed = installed,
        selected = selected,
        stateLabel = if (installed) strings.installed else strings.notInstalled,
        expanded = expanded,
        onSelect = {
            onToggle()
            expanded = !expanded
        },
    )
    AnimatedVisibility(
        visible = expanded,
        enter = expandVertically(
            animationSpec = tween(duration),
            expandFrom = Alignment.Top,
        ),
        exit = shrinkVertically(
            animationSpec = tween(duration),
            shrinkTowards = Alignment.Top,
        ),
    ) {
        Column(Modifier.padding(start = 16.dp)) { rows(expanded) }
    }
}

@Composable
private fun ChannelRows(
    channels: List<Channel>,
    installation: Map<Channel, Boolean>,
    selectedChannel: Channel,
    selectedStateLabel: String,
    onSelect: (Channel) -> Unit,
    enabled: Boolean = true,
) {
    val strings = LocalStrings.current
    channels.forEach { channel ->
        val installed = installation.getValue(channel)
        val selected = selectedChannel == channel
        ServerRow(
            title = strings.channelName(channel),
            packageName = channel.pkg.takeIf { channel.usesIni },
            installed = installed,
            selected = selected,
            stateLabel = when {
                !installed -> strings.notInstalled
                selected -> selectedStateLabel
                else -> strings.installed
            },
            enabled = enabled,
            onSelect = { onSelect(channel) },
        )
    }
}

@Composable
private fun ServerRow(
    title: String,
    installed: Boolean,
    selected: Boolean,
    stateLabel: String,
    onSelect: () -> Unit,
    enabled: Boolean = true,
    packageName: String? = null,
    expanded: Boolean? = null,
) {
    val extra = LocalNteExtra.current
    val background = when {
        selected -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
        !installed -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
        else -> Color.Transparent
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.small)
            .background(background)
            .clickable(enabled = enabled, role = Role.Button, onClick = onSelect)
            .alpha(if (installed) 1f else 0.55f)
            .padding(horizontal = 12.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            )
            if (packageName != null) {
                Text(
                    packageName,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        StatusPill(
            text = stateLabel,
            color = when {
                !installed -> extra.neutral
                selected -> extra.accent
                else -> extra.success
            },
        )
        if (selected && expanded == null) {
            Spacer(Modifier.width(6.dp))
            Icon(
                Icons.Filled.Check,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp),
            )
        }
        if (expanded != null) {
            Spacer(Modifier.width(6.dp))
            Icon(
                if (expanded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}
