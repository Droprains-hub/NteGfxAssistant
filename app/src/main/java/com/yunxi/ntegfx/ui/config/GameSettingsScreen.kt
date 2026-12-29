package com.yunxi.ntegfx.ui.config

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import com.yunxi.ntegfx.ui.text.DisplayText as Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yunxi.ntegfx.core.config.ConfigCodec
import com.yunxi.ntegfx.data.ParamKey
import com.yunxi.ntegfx.data.ScalabilityGroup
import com.yunxi.ntegfx.ui.AppViewModel
import com.yunxi.ntegfx.ui.LocalStrings
import com.yunxi.ntegfx.ui.components.ConfigColumns
import com.yunxi.ntegfx.ui.components.LocalTabletLayout
import com.yunxi.ntegfx.ui.components.DividerThin
import com.yunxi.ntegfx.ui.components.NteCard
import com.yunxi.ntegfx.ui.components.PageTitle
import com.yunxi.ntegfx.ui.components.PrimaryActionButton
import com.yunxi.ntegfx.ui.components.SectionHeader
import com.yunxi.ntegfx.ui.theme.LocalNteDimens
import com.yunxi.ntegfx.ui.theme.Stagger

/**
 * 「游戏设置」页：非画质设置，键名与取值全部来自 2026-12-01 真机实测映射表。
 *
 * 与配置页共用 [AppViewModel.editing]，点「应用修改」时和画质参数一起写进
 * GameUserSettings.ini 的 HTGameUserSettings 段。
 */
@Composable
fun GameSettingsScreen(vm: AppViewModel) {
    val strings = LocalStrings.current
    val dimens = LocalNteDimens.current
    val params = vm.editing
    val canEdit = vm.canEdit
    var expanded by remember { mutableStateOf<ParamKey?>(null) }
    var expandedSg by remember { mutableStateOf<ScalabilityGroup?>(null) }
    val scroll = rememberScrollState()
    val collapse by remember { derivedStateOf { (scroll.value / 340f).coerceIn(0f, 1f) } }

    Box(Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = if (LocalTabletLayout.current) 78.dp else 0.dp)
                .verticalScroll(scroll)
                .padding(horizontal = dimens.pagePadding),
        ) {
            Spacer(Modifier.height(26.dp))
            PageTitle(strings.gameSettingsTitle, collapse = collapse)
            Spacer(Modifier.height(24.dp))
            VersionGate() {
                Text(
                    text = strings.gameSettingsWarning,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                    lineHeight = 18.sp,
                )
                Spacer(Modifier.height(16.dp))

                ConfigColumns(gap = if (LocalTabletLayout.current) dimens.cardGap else 20.dp) { column, count ->
                    val wide = count == 3
                    val inset = if (wide) 0.dp else dimens.cardPadding
                    if (column == 0) {
                        Column {
                            Stagger(0) {
                                SectionHeader(strings.groupQualityTier)
                            }
                            NteCard(contentPadding = inset) {
                                ParamRow(
                                    title = strings.qualityPreset,
                                    value = strings.qualityPresetName(params.qualityPreset),
                                    enabled = canEdit,
                                    expanded = expanded == ParamKey.QUALITY_PRESET,
                                    onToggle = {
                                        expanded = if (expanded == ParamKey.QUALITY_PRESET) null else ParamKey.QUALITY_PRESET
                                    },
                                    onHelp = null,
                                ) {
                                    OptionList(
                                        options = listOf(strings.customQuality) +
                                            (0..4).map { strings.qualityPresetName(it) },
                                        selected = if (params.qualityPreset < 0) 0 else params.qualityPreset + 1,
                                        enabled = canEdit,
                                        onSelect = { index ->
                                            val level = if (index == 0) -1 else index - 1
                                            vm.updateParams { it.copy(qualityPreset = level) }
                                        },
                                    )
                                }
                                ScalabilityGroup.entries.filter { it.hasGameUi }.forEach { group ->
                                    DividerThin(startInset = 16.dp)
                                    ParamRow(
                                        title = strings.sgGroupName(group),
                                        value = strings.sgLevelName(group.of(params)),
                                        enabled = canEdit,
                                        expanded = expandedSg == group,
                                        onToggle = { expandedSg = if (expandedSg == group) null else group },
                                        onHelp = null,
                                    ) {
                                        OptionList(
                                            options = (0..4).map { strings.sgLevelName(it) },
                                            selected = group.of(params),
                                            enabled = canEdit,
                                            onSelect = { level ->
                                                vm.updateParams { current ->
                                                    group.apply(current.copy(qualityPreset = -1), level)
                                                }
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }
                    if (column == (if (wide) 1 else 0)) {
                        Column {
                            Stagger(1) {
                                SectionHeader(strings.controlSystemSection)
                            }
                            NteCard(contentPadding = inset) {
                                SwitchRow(
                                    title = strings.cameraShake,
                                    checked = params.cameraShake,
                                    enabled = canEdit,
                                    onCheckedChange = { v -> vm.updateParams { it.copy(cameraShake = v) } },
                                    onHelp = null,
                                )
                                DividerThin(startInset = 16.dp)
                                SwitchRow(
                                    title = strings.damageFloats,
                                    checked = params.damageFloats,
                                    enabled = canEdit,
                                    onCheckedChange = { v -> vm.updateParams { it.copy(damageFloats = v) } },
                                    onHelp = null,
                                )
                                DividerThin(startInset = 16.dp)
                                SwitchRow(
                                    title = strings.npcDialogMark,
                                    checked = params.npcDialogMark,
                                    enabled = canEdit,
                                    onCheckedChange = { v -> vm.updateParams { it.copy(npcDialogMark = v) } },
                                    onHelp = null,
                                )
                                DividerThin(startInset = 16.dp)
                                SwitchRow(
                                    title = strings.playerBufferList,
                                    checked = params.playerBufferList,
                                    enabled = canEdit,
                                    onCheckedChange = { v -> vm.updateParams { it.copy(playerBufferList = v) } },
                                    onHelp = null,
                                )
                                DividerThin(startInset = 16.dp)
                                SwitchRow(
                                    title = strings.monsterBufferList,
                                    checked = params.monsterBufferList,
                                    enabled = canEdit,
                                    onCheckedChange = { v -> vm.updateParams { it.copy(monsterBufferList = v) } },
                                    onHelp = null,
                                )
                            }
                        }
                    }
                    if (column == count - 1) {
                        Column {
                            Stagger(1) {
                                SectionHeader(strings.controlOperationSection)
                            }
                            NteCard(contentPadding = inset) {
                                ParamRow(
                                    title = strings.lockDirection,
                                    value = strings.lockDirectionName(params.lockDirection),
                                    enabled = canEdit,
                                    expanded = expanded == ParamKey.LOCK_DIRECTION,
                                    onToggle = {
                                        expanded = if (expanded == ParamKey.LOCK_DIRECTION) null else ParamKey.LOCK_DIRECTION
                                    },
                                    onHelp = null,
                                ) {
                                    OptionList(
                                        options = ConfigCodec.LOCK_DIRECTIONS.map { strings.lockDirectionName(it) },
                                        selected = ConfigCodec.LOCK_DIRECTIONS.indexOf(params.lockDirection).coerceAtLeast(0),
                                        enabled = canEdit,
                                        onSelect = { index ->
                                            vm.updateParams { it.copy(lockDirection = ConfigCodec.LOCK_DIRECTIONS[index]) }
                                        },
                                    )
                                }
                                DividerThin(startInset = 16.dp)
                                SwitchRow(
                                    title = strings.manualLockButton,
                                    checked = params.manualLockButton,
                                    enabled = canEdit,
                                    onCheckedChange = { v -> vm.updateParams { it.copy(manualLockButton = v) } },
                                    onHelp = null,
                                )
                                DividerThin(startInset = 16.dp)
                                SwitchRow(
                                    title = strings.aimAssist,
                                    checked = params.aimAssist,
                                    enabled = canEdit,
                                    onCheckedChange = { v -> vm.updateParams { it.copy(aimAssist = v) } },
                                    onHelp = null,
                                )
                                DividerThin(startInset = 16.dp)
                                SwitchRow(
                                    title = strings.climbOnlyWhenFalling,
                                    checked = params.climbOnlyWhenFalling,
                                    enabled = canEdit,
                                    onCheckedChange = { v -> vm.updateParams { it.copy(climbOnlyWhenFalling = v) } },
                                    onHelp = null,
                                )
                                DividerThin(startInset = 16.dp)
                                ParamRow(
                                    title = strings.joystickMode,
                                    value = strings.joystickModeName(params.joystickMode),
                                    enabled = canEdit,
                                    expanded = expanded == ParamKey.JOYSTICK_MODE,
                                    onToggle = {
                                        expanded = if (expanded == ParamKey.JOYSTICK_MODE) null else ParamKey.JOYSTICK_MODE
                                    },
                                    onHelp = null,
                                ) {
                                    val modes = listOf("Free", "Fixed")
                                    OptionList(
                                        options = modes.map { strings.joystickModeName(it) },
                                        selected = modes.indexOf(params.joystickMode).coerceAtLeast(0),
                                        enabled = canEdit,
                                        onSelect = { index -> vm.updateParams { it.copy(joystickMode = modes[index]) } },
                                    )
                                }
                            }
                        }
                    }
                    if (column == (if (wide) 1 else count - 1)) {
                        Column {
                            Stagger(2) {
                                SectionHeader(strings.controlCameraSection)
                            }
                            NteCard(contentPadding = inset) {
                                SwitchRow(
                                    title = strings.resetCameraOnLock,
                                    checked = params.resetCameraOnLock,
                                    enabled = canEdit,
                                    onCheckedChange = { v -> vm.updateParams { it.copy(resetCameraOnLock = v) } },
                                    onHelp = null,
                                )
                                DividerThin(startInset = 16.dp)
                                SwitchRow(
                                    title = strings.autoModifyCamera,
                                    checked = params.autoModifyCamera,
                                    enabled = canEdit,
                                    onCheckedChange = { v -> vm.updateParams { it.copy(autoModifyCamera = v) } },
                                    onHelp = null,
                                )
                                DividerThin(startInset = 16.dp)
                                SwitchRow(
                                    title = strings.semiAutoThrottle,
                                    checked = params.semiAutoThrottle,
                                    enabled = canEdit,
                                    onCheckedChange = { v -> vm.updateParams { it.copy(semiAutoThrottle = v) } },
                                    onHelp = null,
                                )
                                DividerThin(startInset = 16.dp)
                                SwitchRow(
                                    title = strings.autoDrivingCamera,
                                    checked = params.autoDrivingCamera,
                                    enabled = canEdit,
                                    onCheckedChange = { v -> vm.updateParams { it.copy(autoDrivingCamera = v) } },
                                    onHelp = null,
                                )
                            }
                        }
                    }
                    if (column == (if (wide) 0 else count - 1)) {
                        Column {
                            Stagger(3) {
                                SectionHeader(strings.soundSection)
                            }
                            NteCard(contentPadding = inset) {
                                ParamRow(
                                    title = strings.surroundSound,
                                    value = strings.surroundSoundName(params.surroundSound),
                                    enabled = canEdit,
                                    expanded = expanded == ParamKey.SURROUND_SOUND,
                                    onToggle = {
                                        expanded = if (expanded == ParamKey.SURROUND_SOUND) null else ParamKey.SURROUND_SOUND
                                    },
                                    onHelp = null,
                                ) {
                                    OptionList(
                                        options = listOf(strings.surroundSoundName(0), strings.surroundSoundName(1)),
                                        selected = params.surroundSound.coerceIn(0, 1),
                                        enabled = canEdit,
                                        onSelect = { index -> vm.updateParams { it.copy(surroundSound = index) } },
                                    )
                                }
                            }
                        }
                    }
                    if (column == count - 1) {
                        Column {
                            Stagger(4) {
                                SectionHeader(strings.otherSection)
                            }
                            NteCard(contentPadding = inset) {
                                ParamRow(
                                    title = strings.npcQuality,
                                    value = strings.npcQualityName(params.npcQuality),
                                    enabled = canEdit,
                                    expanded = expanded == ParamKey.NPC_QUALITY,
                                    onToggle = {
                                        expanded = if (expanded == ParamKey.NPC_QUALITY) null else ParamKey.NPC_QUALITY
                                    },
                                    onHelp = null,
                                ) {
                                    OptionList(
                                        options = (0..4).map { strings.npcQualityName(it) },
                                        selected = params.npcQuality,
                                        enabled = canEdit,
                                        onSelect = { level -> vm.updateParams { it.copy(npcQuality = level) } },
                                    )
                                }
                            }
                        }
                    }
                    if (column == count - 1) {
                        Column {
                            Stagger(5) {
                                SectionHeader(strings.accountSection)
                            }
                            NteCard(contentPadding = inset) {
                                ParamRow(
                                    title = strings.audioCulture,
                                    value = strings.audioCultureName(params.audioCulture),
                                    enabled = canEdit,
                                    expanded = expanded == ParamKey.AUDIO_CULTURE,
                                    onToggle = {
                                        expanded = if (expanded == ParamKey.AUDIO_CULTURE) null else ParamKey.AUDIO_CULTURE
                                    },
                                    onHelp = null,
                                ) {
                                    val cultures = listOf("zh", "ja", "en")
                                    OptionList(
                                        options = cultures.map { strings.audioCultureName(it) },
                                        selected = cultures.indexOf(params.audioCulture).coerceAtLeast(0),
                                        enabled = canEdit,
                                        onSelect = { index -> vm.updateParams { it.copy(audioCulture = cultures[index]) } },
                                    )
                                }
                            }
                        }
                    }
                }

            }
            Spacer(Modifier.height(if (LocalTabletLayout.current) 16.dp else 230.dp))
        }

        VersionGate(Modifier.align(Alignment.BottomCenter)) {
            Column(
                modifier = Modifier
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
                horizontalAlignment = Alignment.End,
            ) {
                PrimaryActionButton(
                    text = strings.applyChanges,
                    enabled = canEdit && vm.dirtyCount > 0 && !vm.applying,
                    loading = vm.applying,
                    modifier = if (LocalTabletLayout.current) Modifier.widthIn(max = 320.dp) else Modifier,
                    onClick = { vm.applyConfig() },
                )
            }
        }
    }
}
