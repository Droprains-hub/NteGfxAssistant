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
import com.yunxi.ntegfx.ui.text.DisplayText as Text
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
import com.yunxi.ntegfx.data.GameVersionRule
import com.yunxi.ntegfx.ui.AppViewModel
import com.yunxi.ntegfx.ui.DiscardChangesDialog
import com.yunxi.ntegfx.ui.LocalStrings
import com.yunxi.ntegfx.ui.components.StatusPill
import com.yunxi.ntegfx.ui.theme.LocalNteExtra
import com.yunxi.ntegfx.ui.theme.LocalNteMotion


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
    val catalog = remember(strings) { pickerGames(strings) }
    var reload by remember { mutableStateOf(0) }
    val packages = rememberInstalledServers(vm, catalog, reload)
    var showHelp by remember { mutableStateOf(false) }
    var unavailableSelected by remember { mutableStateOf(false) }
    var pendingServer by remember { mutableStateOf<String?>(null) }

    fun selectServer(pkg: String, discard: Boolean = false) {
        if (!vm.canSwitchGame) return
        if (!discard && pkg != vm.activePackage && vm.dirtyCount > 0) {
            pendingServer = pkg
            return
        }
        if (vm.selectGameServer(pkg)) {
            if (discard) vm.resetEditing()
            onDismiss()
        } else {
            unavailableSelected = true
            reload++
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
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

            if (packages == null) {
                androidx.compose.material3.CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally))
            } else {
                catalog.installedFirst(packages).forEach { game ->
                    androidx.compose.runtime.key(game.title) {
                        ServerGroup(
                            game, packages, vm.activePackage, selectedStateLabel,
                            canSelect = vm.settingsReady && vm.canSwitchGame,
                            onSelect = { selectServer(it) },
                        )
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    pendingServer?.let { pkg ->
        DiscardChangesDialog(
            message = strings.undoChangesTitle.format(vm.dirtyCount),
            onDismiss = { pendingServer = null },
            onDiscard = {
                pendingServer = null
                selectServer(pkg, discard = true)
            },
        )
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
internal fun ServerGroup(
    game: PickerGame,
    packages: Set<String>,
    active: String?,
    selectedStateLabel: String,
    canSelect: Boolean,
    icon: (@Composable () -> Unit)? = null,
    onSelect: (String) -> Unit,
) {
    val strings = LocalStrings.current
    val duration = LocalNteMotion.current.quick
    var expanded by remember(game.title) { mutableStateOf(false) }
    val context = LocalContext.current
    val installed = game.installed(packages)
    ServerRow(
        title = game.title,
        installed = installed,
        selected = game.servers.any { it.supported && it.pkg == active },
        stateLabel = when {
            game.unavailableMessage != null -> game.unavailableMessage
            !game.supported -> strings.notConfigured
            installed -> strings.installed
            else -> strings.notInstalled
        },
        enabled = game.supported,
        expanded = expanded.takeIf { game.supported },
        icon = icon,
        onSelect = {
            expanded = !expanded
            if (expanded) game.unavailableMessage?.let {
                Toast.makeText(context, it, Toast.LENGTH_SHORT).show()
            }
        },
    )
    if (!game.supported) return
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
        Column(Modifier.padding(start = 16.dp)) {
            game.servers.sortedByDescending { it.pkg in packages }.forEach { server ->
                val available = server.selectable(packages)
                val selected = server.pkg == active && available
                ServerRow(
                    title = server.label,
                    packageName = server.pkg,
                    showDetails = server.showDetails,
                    installed = available,
                    selected = selected,
                    stateLabel = when {
                        !server.supported -> server.unavailableMessage ?: game.unavailableMessage ?: strings.serverNotSupportedYet
                        !available -> strings.notInstalled
                        selected -> selectedStateLabel
                        else -> strings.installed
                    },
                    enabled = expanded && available && canSelect,
                    showHintOnClick = !server.supported,
                    onSelect = {
                        if (GameVersionRule.supportsInstalled(context.packageManager, server.pkg)) {
                            onSelect(server.pkg)
                        } else {
                            Toast.makeText(context, strings.unsupportedGameVersion, Toast.LENGTH_SHORT).show()
                        }
                    },
                )
            }
        }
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
    showHintOnClick: Boolean = false,
    showDetails: Boolean = true,
    packageName: String? = null,
    expanded: Boolean? = null,
    icon: (@Composable () -> Unit)? = null,
) {
    val extra = LocalNteExtra.current
    val context = LocalContext.current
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
            .clickable(enabled = enabled || showHintOnClick, role = Role.Button) {
                if (showHintOnClick) Toast.makeText(context, stateLabel, Toast.LENGTH_SHORT).show()
                else onSelect()
            }
            .alpha(if (enabled || installed) 1f else 0.62f)
            .padding(horizontal = 12.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            icon()
            Spacer(Modifier.width(12.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            )
            if (showDetails && packageName != null) {
                Text(
                    packageName,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (showDetails && showHintOnClick) {
                Text(stateLabel, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (!showHintOnClick) StatusPill(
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
