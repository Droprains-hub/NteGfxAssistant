package com.yunxi.ntegfx.ui.config

import androidx.compose.animation.AnimatedContent
import com.yunxi.ntegfx.BuildConfig
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.Image
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yunxi.ntegfx.core.root.AnfPatcher
import com.yunxi.ntegfx.data.AaMethod
import com.yunxi.ntegfx.data.ApplyStage
import com.yunxi.ntegfx.data.ChannelKind
import com.yunxi.ntegfx.data.ConfigState
import com.yunxi.ntegfx.data.ParamKey
import com.yunxi.ntegfx.data.ParamSpec
import com.yunxi.ntegfx.data.TonePreset
import com.yunxi.ntegfx.ui.AppViewModel
import com.yunxi.ntegfx.ui.LocalStrings
import com.yunxi.ntegfx.ui.components.AdaptiveColumns
import com.yunxi.ntegfx.ui.components.LocalTabletLayout
import com.yunxi.ntegfx.ui.components.DividerThin
import com.yunxi.ntegfx.ui.components.NteCard
import com.yunxi.ntegfx.ui.components.NteChoiceButton
import com.yunxi.ntegfx.ui.components.NteSwitch
import com.yunxi.ntegfx.ui.components.NteToast
import com.yunxi.ntegfx.ui.components.PageTitle
import com.yunxi.ntegfx.ui.components.PrimaryActionButton
import com.yunxi.ntegfx.ui.components.ProgressBarThin
import com.yunxi.ntegfx.ui.components.SectionHeader
import com.yunxi.ntegfx.ui.components.StatusPill
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import com.yunxi.ntegfx.ui.components.gameIconRes
import com.yunxi.ntegfx.ui.theme.LocalNteDimens
import com.yunxi.ntegfx.ui.theme.LocalNteExtra
import com.yunxi.ntegfx.ui.theme.LocalNteStyle
import com.yunxi.ntegfx.ui.theme.NumericStyle
import com.yunxi.ntegfx.ui.theme.Stagger
import com.yunxi.ntegfx.ui.theme.pressScale
import com.yunxi.ntegfx.ui.theme.rotationFor
import kotlinx.coroutines.delay

@Composable
fun ConfigScreen(vm: AppViewModel) {
    // 蓝色星原 / 星布谷地都没有 UE ini：前者走 LSPosed，后者走 PlayerPrefs，
    // 整页交给各自的专用实现，其余内容不组合、不加载。
    when (vm.channel.kind) {
        ChannelKind.UNITY_FPS -> {
            AzurConfigScreen(vm)
            return
        }
        ChannelKind.UNITY_PREFS -> {
            PetitConfigScreen(vm)
            return
        }
        ChannelKind.ENDFIELD -> {
            EndfieldConfigScreen(vm)
            return
        }
        ChannelKind.UE_INI -> Unit
    }
    val strings = LocalStrings.current
    // release 鍖呴噷杩欏洓椤逛粛鍦ㄦ祴璇曘€佺疆鐏帮紱debug 璋冭瘯鍖呭叏閮ㄦ斁寮€锛屾柟渚挎祴璇曘€?
    // 姝ｅ紡鐗堜笌娴嬭瘯鐗堣涓轰竴鑷达細鍥涗釜鍙傛暟鍏ㄩ儴鍙€夛紙涓嶅啀缃伆锛夈€?
    val testingLocked = false
    val extra = LocalNteExtra.current
    val tablet = LocalTabletLayout.current
    val dimens = LocalNteDimens.current
    val snapshot = vm.snapshot?.takeIf { it.channel == vm.channel }
    val canEdit = vm.canEdit
    val params = vm.editing
    val installed = snapshot?.installed == true
    val initialized = snapshot?.state == ConfigState.APPLIED

    val anfState = vm.anfState
    val anfPatched = anfState?.state == AnfPatcher.State.PATCHED
    val anfPatchUsable = anfState?.usable == true
    val anfPatchSuffix = when (anfState?.state) {
        AnfPatcher.State.MISSING -> " ${strings.anfPatchMissing}"
        AnfPatcher.State.UNSUPPORTED_BUILD -> " ${strings.anfPatchUnsupported}"
        AnfPatcher.State.UNKNOWN -> " ${strings.anfPatchUnknown}"
        else -> ""
    }

    var expanded by remember { mutableStateOf<ParamKey?>(null) }
    var helpKey by remember { mutableStateOf<ParamKey?>(null) }
    var showServerSheet by remember { mutableStateOf(false) }
    var showApplyDialog by remember { mutableStateOf(false) }
    var showResetDialog by remember { mutableStateOf(false) }
    var toast by remember { mutableStateOf<String?>(null) }

    val scroll = rememberScrollState()
    val collapse by remember { derivedStateOf { (scroll.value / 340f).coerceIn(0f, 1f) } }

    val configStateText = when {
        !installed -> strings.notInstalled
        snapshot?.state == ConfigState.APPLIED -> snapshot.renderScaleStatus?.let(strings::renderScaleStatus) ?: strings.stateApplied
        snapshot?.state == ConfigState.UNKNOWN -> strings.stateUnknown
        else -> strings.initTitle
    }

    LaunchedEffect(toast) {
        if (toast != null) {
            delay(1600)
            toast = null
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

            Column(if (tablet) Modifier.widthIn(max = 600.dp) else Modifier) {
                Stagger(0) {
                    NteCard(onClick = { showServerSheet = true }) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(if (LocalNteStyle.current == com.yunxi.ntegfx.core.prefs.ThemeStyle.AURORA) {
                                        RoundedCornerShape(12.dp)
                                    } else {
                                        CircleShape
                                    })
                                    .background(MaterialTheme.colorScheme.primaryContainer),
                                contentAlignment = Alignment.Center,
                            ) {
                                // 鍖烘湇鍗＄墖鍥炬爣锛氱洿鎺ユ樉绀哄搴旀父鎴忕殑搴旂敤鍥炬爣锛堝紓鐜?钃濊壊鏄熷師鍚勮嚜涓€寮狅級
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
                                Text(
                                    vm.channel.pkg,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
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
                                modifier = Modifier
                                    .size(20.dp)
                                    .graphicsLayer {
                                        rotationZ = if (showServerSheet) 180f else 0f
                                    },
                            )
                        }
                    }
                }

                if (!initialized && installed && vm.root.granted) {
                    Spacer(Modifier.height(dimens.cardGap))
                    Stagger(1) {
                        NteCard {
                            Text(
                                strings.initTitle,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                strings.initBody,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.height(12.dp))
                            Button(
                                onClick = { vm.initializeConfig() },
                                enabled = !vm.applying && vm.root.granted && vm.lspActive,
                                modifier = Modifier.fillMaxWidth(),
                            ) { Text(strings.initAction) }
                        }
                    }
                } else if (!canEdit) {
                    Spacer(Modifier.height(dimens.cardGap))
                    Stagger(1) {
                        NteCard(containerColor = MaterialTheme.colorScheme.surfaceVariant) {
                            Text(
                                text = when {
                                    !vm.root.granted -> strings.stateNoRoot
                                    !vm.lspActive -> strings.lspEnableHint
                                    !installed -> strings.emptyHint
                                    snapshot?.state == ConfigState.UNKNOWN -> strings.stateUnknown
                                    else -> strings.initRequired
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            if (initialized) {
                snapshot?.renderScaleStatus?.let {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            strings.renderScaleStatus(it),
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        TextButton(
                            onClick = vm::recheckRenderScale,
                            enabled = !vm.checking && !vm.applying,
                        ) { Text(strings.recheckRenderScale) }
                    }
                }
                Spacer(Modifier.height(20.dp))
                AdaptiveColumns(
                    leading = {
                        Stagger(2) { SectionHeader(strings.groupRenderPerf) }
                        Stagger(2) {
                            NteCard(contentPadding = 0.dp) {
                                ParamRow(
                                    title = strings.frameRate,
                                    value = "${params.frameRateLimit}",
                                    enabled = canEdit,
                                    expanded = expanded == ParamKey.FRAME_RATE,
                                    onToggle = { expanded = if (expanded == ParamKey.FRAME_RATE) null else ParamKey.FRAME_RATE },
                                    onHelp = { helpKey = ParamKey.FRAME_RATE },
                                ) {
                                    FrameRateEditor(
                                        current = params.frameRateLimit,
                                        enabled = canEdit,
                                        onPick = { value -> vm.updateParams { it.copy(frameRateLimit = value) } },
                                    )
                                }
                                DividerThin(startInset = 16.dp)
                                ParamRow(
                                    title = strings.renderResolution,
                                    value = ParamSpec.scaleLabel(params.renderScale),
                                    enabled = canEdit,
                                    expanded = expanded == ParamKey.RENDER_SCALE,
                                    onToggle = { expanded = if (expanded == ParamKey.RENDER_SCALE) null else ParamKey.RENDER_SCALE },
                                    onHelp = { helpKey = ParamKey.RENDER_SCALE },
                                ) {
                                    ScaleEditor(
                                        current = params.renderScale,
                                        enabled = canEdit,
                                        onChange = { value -> vm.updateParams { it.copy(renderScale = value) } },
                                    )
                                }
                                DividerThin(startInset = 16.dp)
                                SwitchRow(
                                    title = strings.frameGeneration,
                                    checked = params.frameGeneration,
                                    enabled = canEdit,
                                    onCheckedChange = { value -> vm.updateParams { it.copy(frameGeneration = value) } },
                                    onHelp = { helpKey = ParamKey.FRAME_GENERATION },
                                )
                                DividerThin(startInset = 16.dp)
                                // ANF 琛ヤ竵鎬诲紑鍏筹細琛ヤ竵娌℃墦锛屾父鎴忛噷杩?ANF 涓や釜閫夐」閮戒笉浼氬嚭鐜帮紝
                                // 鎵€浠ヨ鏀惧湪 ANF 璁剧疆涓婃柟銆?
                                SwitchRow(
                                    title = strings.anfPatch + anfPatchSuffix,
                                    checked = anfPatched,
                                    enabled = canEdit && anfPatchUsable && !vm.applying,
                                    onCheckedChange = { vm.setAnfPatch(it) },
                                    onHelp = null,
                                )
                                // 娴嬭瘯鍔熻兘鎻愮ず锛氱揣璐磋ˉ涓佸紑鍏充笅鏂圭殑灏忕孩瀛?
                                Text(
                                    text = strings.anfPatchNote,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = extra.danger,
                                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 10.dp),
                                )
                                // 鐑洿鎻愰啋锛氶攣浣?.so 浼氭尅浣忕儹鏇村櫒鏇挎崲鏂囦欢锛屾父鎴忎細鍥犳鍚姩鍗抽€€鍑?
                                Text(
                                    text = strings.anfPatchUpdateWarn,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 10.dp),
                                )
                                DividerThin(startInset = 16.dp)
                                SwitchRow(
                                    title = strings.anfSr,
                                    checked = params.anfSr,
                                    enabled = canEdit,
                                    onCheckedChange = { value ->
                                        if (value && !anfPatched) vm.showMessage(strings.anfPatchRequired)
                                        else vm.updateParams { it.copy(anfSr = value) }
                                    },
                                    onHelp = null,
                                )
                                DividerThin(startInset = 16.dp)
                                SwitchRow(
                                    title = strings.anfFrc,
                                    checked = params.anfFrc,
                                    enabled = canEdit,
                                    onCheckedChange = { value ->
                                        if (value && !anfPatched) vm.showMessage(strings.anfPatchRequired)
                                        else vm.updateParams { it.copy(anfFrc = value) }
                                    },
                                    onHelp = null,
                                )
                                DividerThin(startInset = 16.dp)
                                ParamRow(
                                    title = strings.antiAliasing,
                                    value = strings.aaMethodName(params.antiAliasing),
                                    enabled = canEdit,
                                    expanded = expanded == ParamKey.AA_METHOD,
                                    onToggle = { expanded = if (expanded == ParamKey.AA_METHOD) null else ParamKey.AA_METHOD },
                                    onHelp = { helpKey = ParamKey.AA_METHOD },
                                ) {
                                    OptionList(
                                        options = AaMethod.entries.map { strings.aaMethodName(it) },
                                        selected = params.antiAliasing.ordinal,
                                        enabled = canEdit,
                                        onSelect = { index ->
                                            vm.updateParams { it.copy(antiAliasing = AaMethod.entries[index]) }
                                        },
                                    )
                                }
                            }
                        }

                        Spacer(Modifier.height(20.dp))
                        Stagger(3) { SectionHeader(strings.groupPictureStyle) }
                        Stagger(3) {
                            NteCard(contentPadding = 0.dp) {
                                ParamRow(
                                    title = strings.sharpen,
                                    value = String.format(java.util.Locale.US, "%.2f", params.sharpen),
                                    enabled = canEdit,
                                    expanded = expanded == ParamKey.SHARPEN,
                                    onToggle = { expanded = if (expanded == ParamKey.SHARPEN) null else ParamKey.SHARPEN },
                                    onHelp = { helpKey = ParamKey.SHARPEN },
                                ) {
                                    FloatEditor(
                                        value = params.sharpen,
                                        range = ParamSpec.SHARPEN_MIN..ParamSpec.SHARPEN_MAX,
                                        steps = 15,
                                        enabled = canEdit,
                                        onChange = { value -> vm.updateParams { it.copy(sharpen = value) } },
                                    )
                                }
                                DividerThin(startInset = 16.dp)
                                ParamRow(
                                    title = strings.tonePreset,
                                    value = strings.tonePresetName(TonePreset.currentOf(params)),
                                    enabled = canEdit,
                                    expanded = expanded == ParamKey.TONE_PRESET,
                                    onToggle = { expanded = if (expanded == ParamKey.TONE_PRESET) null else ParamKey.TONE_PRESET },
                                    onHelp = { helpKey = ParamKey.TONE_PRESET },
                                ) {
                                    OptionList(
                                        options = TonePreset.entries.map { strings.tonePresetName(it) },
                                        selected = TonePreset.entries.indexOf(TonePreset.currentOf(params)),
                                        enabled = canEdit,
                                        onSelect = { index ->
                                            val preset = TonePreset.entries[index]
                                            vm.updateParams {
                                                it.copy(
                                                    colorMin = preset.colorMin,
                                                    colorMid = preset.colorMid,
                                                    colorMax = preset.colorMax,
                                                )
                                            }
                                        },
                                    )
                                }
                                DividerThin(startInset = 16.dp)
                                ParamRow(
                                    title = strings.colorMin,
                                    value = String.format(java.util.Locale.US, "%.2f", params.colorMin),
                                    enabled = canEdit,
                                    expanded = expanded == ParamKey.COLOR_MIN,
                                    onToggle = { expanded = if (expanded == ParamKey.COLOR_MIN) null else ParamKey.COLOR_MIN },
                                    onHelp = { helpKey = ParamKey.COLOR_MIN },
                                ) {
                                    FloatEditor(
                                        value = params.colorMin,
                                        range = ParamSpec.COLOR_MIN_MIN..ParamSpec.COLOR_MIN_MAX,
                                        steps = 39,
                                        enabled = canEdit,
                                        onChange = { value -> vm.updateParams { it.copy(colorMin = value) } },
                                    )
                                }
                                DividerThin(startInset = 16.dp)
                                ParamRow(
                                    title = strings.colorMid,
                                    value = String.format(java.util.Locale.US, "%.2f", params.colorMid),
                                    enabled = canEdit,
                                    expanded = expanded == ParamKey.COLOR_MID,
                                    onToggle = { expanded = if (expanded == ParamKey.COLOR_MID) null else ParamKey.COLOR_MID },
                                    onHelp = { helpKey = ParamKey.COLOR_MID },
                                ) {
                                    FloatEditor(
                                        value = params.colorMid,
                                        range = ParamSpec.COLOR_MID_MIN..ParamSpec.COLOR_MID_MAX,
                                        steps = 43,
                                        enabled = canEdit,
                                        onChange = { value -> vm.updateParams { it.copy(colorMid = value) } },
                                    )
                                }
                                DividerThin(startInset = 16.dp)
                                ParamRow(
                                    title = strings.colorHigh,
                                    value = String.format(java.util.Locale.US, "%.2f", params.colorMax),
                                    enabled = canEdit,
                                    expanded = expanded == ParamKey.COLOR_MAX,
                                    onToggle = { expanded = if (expanded == ParamKey.COLOR_MAX) null else ParamKey.COLOR_MAX },
                                    onHelp = { helpKey = ParamKey.COLOR_MAX },
                                ) {
                                    FloatEditor(
                                        value = params.colorMax,
                                        range = ParamSpec.COLOR_MAX_MIN..ParamSpec.COLOR_MAX_MAX,
                                        steps = 83,
                                        enabled = canEdit,
                                        onChange = { value -> vm.updateParams { it.copy(colorMax = value) } },
                                    )
                                }
                            }
                        }
                    },
                    trailing = {
                        Stagger(4) { SectionHeader(strings.groupAdvancedGraphics) }
                        Stagger(4) {
                            NteCard(contentPadding = 0.dp) {
                                ParamRow(
                                    title = strings.shadowQuality,
                                    value = strings.qualityTierName(params.shadowQuality),
                                    enabled = canEdit,
                                    expanded = if (testingLocked) false else expanded == ParamKey.SHADOW_QUALITY,
                                    onToggle = {
                                        if (testingLocked) {
                                            vm.showMessage(strings.testingLocked)
                                        } else {
                                            expanded =
                                                if (expanded == ParamKey.SHADOW_QUALITY) null else ParamKey.SHADOW_QUALITY
                                        }
                                    },
                                    onHelp = null,
                                    locked = testingLocked,
                                ) {
                                    OptionList(
                                        options = (0..ParamSpec.QUALITY_TIER_MAX).map { strings.qualityTierName(it) },
                                        selected = params.shadowQuality,
                                        enabled = canEdit,
                                        onSelect = { level -> vm.updateParams { it.copy(shadowQuality = level) } },
                                    )
                                }
                                DividerThin(startInset = 16.dp)
                                ParamRow(
                                    title = strings.reflectionQuality,
                                    value = strings.qualityTierName(params.reflectionQuality),
                                    enabled = canEdit,
                                    expanded = if (testingLocked) false else expanded == ParamKey.REFLECTION_QUALITY,
                                    onToggle = {
                                        if (testingLocked) {
                                            vm.showMessage(strings.testingLocked)
                                        } else {
                                            expanded = if (expanded == ParamKey.REFLECTION_QUALITY) {
                                                null
                                            } else {
                                                ParamKey.REFLECTION_QUALITY
                                            }
                                        }
                                    },
                                    onHelp = null,
                                    locked = testingLocked,
                                ) {
                                    OptionList(
                                        options = (0..ParamSpec.QUALITY_TIER_MAX).map { strings.qualityTierName(it) },
                                        selected = params.reflectionQuality,
                                        enabled = canEdit,
                                        onSelect = { level -> vm.updateParams { it.copy(reflectionQuality = level) } },
                                    )
                                }
                                DividerThin(startInset = 16.dp)
                                ParamRow(
                                    title = strings.lightingEffects,
                                    value = if (params.lightingEffects) strings.qualityTierName(2) else strings.off,
                                    enabled = canEdit,
                                    expanded = if (testingLocked) false else expanded == ParamKey.LIGHTING_EFFECTS,
                                    onToggle = {
                                        if (testingLocked) {
                                            vm.showMessage(strings.testingLocked)
                                        } else {
                                            expanded = if (expanded == ParamKey.LIGHTING_EFFECTS) {
                                                null
                                            } else {
                                                ParamKey.LIGHTING_EFFECTS
                                            }
                                        }
                                    },
                                    onHelp = null,
                                    locked = testingLocked,
                                ) {
                                    OptionList(
                                        options = listOf(strings.off, strings.qualityTierName(2)),
                                        selected = if (params.lightingEffects) 1 else 0,
                                        enabled = canEdit,
                                        onSelect = { index ->
                                            vm.updateParams { it.copy(lightingEffects = index == 1) }
                                        },
                                    )
                                }
                                DividerThin(startInset = 16.dp)
                                DistanceRow(
                                    key = ParamKey.DIST_VIEW,
                                    title = strings.distView,
                                    level = params.distView,
                                    enabled = canEdit,
                                    expanded = expanded,
                                    onToggle = {
                                        expanded = if (expanded == ParamKey.DIST_VIEW) null else ParamKey.DIST_VIEW
                                    },
                                    onSelect = { value -> vm.updateParams { it.copy(distView = value) } },
                                )
                                DividerThin(startInset = 16.dp)
                                DistanceRow(
                                    key = ParamKey.DIST_FOLIAGE,
                                    title = strings.distFoliage,
                                    level = params.distFoliage,
                                    enabled = canEdit,
                                    expanded = expanded,
                                    onToggle = {
                                        expanded = if (expanded == ParamKey.DIST_FOLIAGE) null else ParamKey.DIST_FOLIAGE
                                    },
                                    onSelect = { value -> vm.updateParams { it.copy(distFoliage = value) } },
                                )
                                DividerThin(startInset = 16.dp)
                                DistanceRow(
                                    key = ParamKey.DIST_MESH_LOD,
                                    title = strings.distMeshLod,
                                    level = params.distMeshLod,
                                    enabled = canEdit,
                                    expanded = expanded,
                                    onToggle = {
                                        expanded = if (expanded == ParamKey.DIST_MESH_LOD) null else ParamKey.DIST_MESH_LOD
                                    },
                                    onSelect = { value -> vm.updateParams { it.copy(distMeshLod = value) } },
                                )
                                DividerThin(startInset = 16.dp)
                                DistanceRow(
                                    key = ParamKey.DIST_STREAMING,
                                    title = strings.distStreaming,
                                    level = params.distStreaming,
                                    enabled = canEdit,
                                    expanded = expanded,
                                    onToggle = {
                                        expanded = if (expanded == ParamKey.DIST_STREAMING) null else ParamKey.DIST_STREAMING
                                    },
                                    onSelect = { value -> vm.updateParams { it.copy(distStreaming = value) } },
                                )
                                DividerThin(startInset = 16.dp)
                                DistanceRow(
                                    key = ParamKey.DIST_FOLIAGE_DENSITY,
                                    title = strings.distFoliageDensity,
                                    level = params.distFoliageDensity,
                                    enabled = canEdit,
                                    expanded = if (testingLocked) null else expanded,
                                    onToggle = {
                                        if (testingLocked) {
                                            vm.showMessage(strings.testingLocked)
                                        } else {
                                            expanded = if (expanded == ParamKey.DIST_FOLIAGE_DENSITY) {
                                                null
                                            } else {
                                                ParamKey.DIST_FOLIAGE_DENSITY
                                            }
                                        }
                                    },
                                    onSelect = { value -> vm.updateParams { it.copy(distFoliageDensity = value) } },
                                    locked = testingLocked,
                                )
                                DividerThin(startInset = 16.dp)
                                DistanceRow(
                                    key = ParamKey.DIST_SKEL_LOD_RADIUS,
                                    title = strings.distSkelLodRadius,
                                    level = params.distSkelLodRadius,
                                    enabled = canEdit,
                                    expanded = expanded,
                                    onToggle = {
                                        expanded = if (expanded == ParamKey.DIST_SKEL_LOD_RADIUS) {
                                            null
                                        } else {
                                            ParamKey.DIST_SKEL_LOD_RADIUS
                                        }
                                    },
                                    onSelect = { value -> vm.updateParams { it.copy(distSkelLodRadius = value) } },
                                )
                            }
                        }

                        Spacer(Modifier.height(20.dp))
                        Stagger(4) { SectionHeader(strings.groupMemory) }
                        NteCard {
                            val poolOptions = listOf(0, 1024, 1536, 2048, 3072, 4096, 6144)
                            ParamRow(
                                title = strings.streamingPool,
                                value = strings.streamingPoolName(params.streamingPoolMb),
                                enabled = canEdit,
                                expanded = expanded == ParamKey.STREAMING_POOL,
                                onToggle = {
                                    expanded = if (expanded == ParamKey.STREAMING_POOL) null else ParamKey.STREAMING_POOL
                                },
                                onHelp = { helpKey = ParamKey.STREAMING_POOL },
                            ) {
                                OptionList(
                                    options = poolOptions.map { strings.streamingPoolName(it) },
                                    selected = poolOptions.indexOf(params.streamingPoolMb).coerceAtLeast(0),
                                    enabled = canEdit,
                                    onSelect = { index ->
                                        vm.updateParams { it.copy(streamingPoolMb = poolOptions[index]) }
                                    },
                                )
                            }
                            DividerThin(startInset = 16.dp)
                            val biasOptions = listOf(0, 1, 2)
                            ParamRow(
                                title = strings.streamingMipBias,
                                value = strings.streamingMipBiasName(params.streamingMipBias),
                                enabled = canEdit,
                                expanded = expanded == ParamKey.STREAMING_MIP_BIAS,
                                onToggle = {
                                    expanded = if (expanded == ParamKey.STREAMING_MIP_BIAS) null else ParamKey.STREAMING_MIP_BIAS
                                },
                                onHelp = { helpKey = ParamKey.STREAMING_MIP_BIAS },
                            ) {
                                OptionList(
                                    options = biasOptions.map { strings.streamingMipBiasName(it) },
                                    selected = biasOptions.indexOf(params.streamingMipBias).coerceAtLeast(0),
                                    enabled = canEdit,
                                    onSelect = { index ->
                                        vm.updateParams { it.copy(streamingMipBias = biasOptions[index]) }
                                    },
                                )
                            }
                            DividerThin(startInset = 16.dp)
                            SwitchRow(
                                title = strings.streamingDropMips,
                                checked = params.streamingDropMips,
                                enabled = canEdit,
                                onCheckedChange = { v -> vm.updateParams { it.copy(streamingDropMips = v) } },
                                onHelp = { helpKey = ParamKey.STREAMING_DROP_MIPS },
                            )
                        }
                    },
                )

                Spacer(Modifier.height(12.dp))
                TextButton(
                    onClick = { vm.initializeConfig() },
                    enabled = canEdit && !vm.applying,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(strings.rewriteConfig, color = MaterialTheme.colorScheme.primary)
                }
                TextButton(
                    onClick = { showResetDialog = true },
                    enabled = canEdit && !vm.applying,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(strings.restoreDefaults, color = extra.danger)
                }
            }

            Spacer(Modifier.height(130.dp))
        }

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
            horizontalAlignment = Alignment.End,
        ) {
            // 鍒濆鍖栨寜閽笌搴旂敤/鍚姩鍙屾寜閽箣闂村钩婊戜氦鎺ワ紝涓嶅啀鐬垏
            AnimatedContent(
                targetState = initialized,
                modifier = if (tablet) Modifier.widthIn(max = 510.dp) else Modifier,
                transitionSpec = {
                    (fadeIn(tween(240)) + slideInVertically(tween(300)) { it / 3 })
                        .togetherWith(fadeOut(tween(150)) + slideOutVertically(tween(200)) { -it / 4 })
                },
                label = "bottomAction",
            ) { isInitialized ->
            if (!isInitialized) {
                PrimaryActionButton(
                    text = strings.initAction,
                    enabled = installed && vm.root.granted && vm.lspActive,
                    loading = vm.applying,
                    onClick = { vm.initializeConfig() },
                )
            } else {
                Column {
                AnimatedVisibility(
                    visible = vm.dirtyCount > 0,
                    enter = fadeIn(tween(200)) + expandVertically(tween(240)),
                    exit = fadeOut(tween(120)) + shrinkVertically(tween(160)),
                ) {
                    Text(
                        text = strings.undoChangesTitle.format(vm.dirtyCount),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Button(
                        onClick = {
                            if (vm.settings.skipCountdown) vm.applyConfig() else showApplyDialog = true
                        },
                        enabled = canEdit && vm.dirtyCount > 0 && !vm.applying,
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp),
                        shape = RoundedCornerShape(16.dp),
                    ) {
                        // 杞湀涓庢枃瀛椾氦鍙夋贰鎹紝瀹藉害绋冲畾涓嶈烦鍔?
                        AnimatedContent(
                            targetState = vm.applying,
                            transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(120)) },
                            label = "applyBtnContent",
                        ) { busy ->
                            if (busy) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary,
                                )
                            } else {
                                Text(strings.applyChanges, fontSize = 15.sp)
                            }
                        }
                    }
                    OutlinedButton(
                        onClick = { vm.launchGame() },
                        enabled = vm.canLaunchGame && !vm.applying,
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp),
                        shape = RoundedCornerShape(16.dp),
                    ) {
                        Text(
                            text = strings.launchGame,
                            fontSize = 15.sp,
                            color = if (vm.canLaunchGame) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                            },
                        )
                    }
                }
                }
            }
            }
        }

        NteToast(
            text = toast,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 96.dp),
        )
    }

    if (showServerSheet) {
        ServerPickerSheet(
            vm = vm,
            selectedStateLabel = configStateText,
            onDismiss = { showServerSheet = false },
        )
    }

    val currentHelp = helpKey
    if (currentHelp != null) {
        AlertDialog(
            onDismissRequest = { helpKey = null },
            title = { Text(strings.paramLabel(currentHelp)) },
            text = { Text(strings.paramHelp(currentHelp), style = MaterialTheme.typography.bodyMedium) },
            confirmButton = {
                TextButton(onClick = { helpKey = null }) { Text(strings.gotIt) }
            },
        )
    }

    if (showApplyDialog) {
        ApplyConfirmDialog(
            vm = vm,
            onDismiss = { showApplyDialog = false },
            onConfirm = {
                showApplyDialog = false
                vm.applyConfig()
            },
        )
    }

    if (showResetDialog) {
        ResetConfirmDialog(
            onDismiss = { showResetDialog = false },
            onConfirm = {
                showResetDialog = false
                vm.resetConfig()
            },
        )
    }

    if (vm.applying || vm.applyProgress.stage != ApplyStage.IDLE) {
        ApplyingDialog(vm)
    }
}

@Composable
internal fun HelpDot(onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .padding(start = 6.dp)
            .size(18.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .pressScale(scaleDown = 0.85f, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "?",
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
internal fun ParamRow(
    title: String,
    value: String,
    enabled: Boolean,
    expanded: Boolean,
    onToggle: () -> Unit,
    onHelp: (() -> Unit)?,
    locked: Boolean = false,
    editor: @Composable () -> Unit,
) {
    val dimens = LocalNteDimens.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val highlight by animateColorAsState(
        targetValue = if (pressed) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.05f) else Color.Transparent,
        animationSpec = tween(140),
        label = "paramHighlight",
    )
    val rotation = rotationFor(expanded)
    // 鎸変笅鏁磋杞诲井鍥炲脊锛屽拰 SwitchRow / 鍗＄墖淇濇寔鍚屼竴濂楁墜鎰?
    val rowScale by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.992f else 1f,
        animationSpec = spring(dampingRatio = 0.62f, stiffness = 820f),
        label = "paramRowScale",
    )

    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(highlight)
                .graphicsLayer {
                    scaleX = rowScale
                    scaleY = rowScale
                }
                .then(
                    if (enabled) {
                        Modifier.clickable(
                            interactionSource = interaction,
                            indication = androidx.compose.material3.ripple(),
                            onClick = onToggle,
                        )
                    } else {
                        Modifier
                    },
                )
                .padding(horizontal = 16.dp, vertical = dimens.rowVertical),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        title,
                        style = MaterialTheme.typography.bodyLarge,
                        color = if (locked) {
                            MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                    )
                }
            }
            // 鏁板€煎垏鎹㈡椂涓婁笅婊戝姩浜ゆ浛锛屽儚婊氳疆涓€鏍凤紝鏀瑰畬鑳界珛鍒荤湅鍒板弽棣?
            AnimatedContent(
                targetState = value,
                transitionSpec = {
                    (
                        slideInVertically(tween(200)) { it / 2 } + fadeIn(tween(200))
                        ).togetherWith(
                        slideOutVertically(tween(150)) { -it / 2 } + fadeOut(tween(110)),
                    )
                },
                label = "paramValue",
            ) { text ->
                Text(
                    text = text,
                    style = NumericStyle.copy(fontSize = MaterialTheme.typography.titleMedium.fontSize),
                    color = when {
                        locked -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                        enabled -> MaterialTheme.colorScheme.onSurface
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
            Spacer(Modifier.width(6.dp))
            Icon(
                imageVector = Icons.Filled.KeyboardArrowDown,
                contentDescription = null,
                tint = if (locked) {
                    MaterialTheme.colorScheme.onSurface.copy(alpha = 0.26f)
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier
                    .size(20.dp)
                    .graphicsLayer { rotationZ = rotation },
            )
        }
        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically(tween(320)) + fadeIn(tween(220)),
            exit = shrinkVertically(tween(220)) + fadeOut(tween(120)),
        ) {
            Box(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) { editor() }
        }
    }
}

/**
 * 璺濈澧炲己鐨勬。浣嶈锛氬洓妗ｄ笅鎷夛紝0 妗ｆ樉绀恒€屽叧銆嶃€?
 * 杩欎簺椤瑰拰娓告垙鍐呯敾璐ㄨ缃棤鍏筹紝鍗曠嫭鎴愮粍锛涗笉鎸傞棶鍙疯鏄庯紝閬垮厤鍜屾父鎴忚嚜宸辩殑閫夐」娣锋穯銆?
 */
@Composable
private fun DistanceRow(
    key: ParamKey,
    title: String,
    level: Int,
    enabled: Boolean,
    expanded: ParamKey?,
    onToggle: () -> Unit,
    onSelect: (Int) -> Unit,
    locked: Boolean = false,
) {
    val strings = LocalStrings.current
    ParamRow(
        title = title,
        value = strings.distanceLevelName(level),
        enabled = enabled,
        expanded = expanded == key,
        onToggle = onToggle,
        onHelp = null,
        locked = locked,
    ) {
        OptionList(
            options = (0..ParamSpec.DISTANCE_TIER_MAX).map { strings.distanceLevelName(it) },
            selected = level.coerceIn(0, ParamSpec.DISTANCE_TIER_MAX),
            enabled = enabled,
            onSelect = onSelect,
        )
    }
}

@Composable
internal fun SwitchRow(
    title: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    onHelp: (() -> Unit)?,
) {
    val dimens = LocalNteDimens.current
    // 鏁磋鍙偣锛堢偣鏂囧瓧涔熻兘鍒囷級锛屽苟鎸夊帇缂╂斁锛屽拰涓嬫媺琛屾墜鎰熶竴鑷?
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val highlight by animateColorAsState(
        targetValue = if (pressed) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.05f) else Color.Transparent,
        animationSpec = tween(140),
        label = "switchRowHighlight",
    )
    val rowScale by animateFloatAsState(
        targetValue = if (pressed) 0.985f else 1f,
        animationSpec = spring(dampingRatio = 0.6f, stiffness = 700f),
        label = "switchRowScale",
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(highlight)
            .graphicsLayer {
                scaleX = rowScale
                scaleY = rowScale
            }
            .then(
                if (enabled) {
                    Modifier.clickable(
                        interactionSource = interaction,
                        indication = null,
                        onClick = { onCheckedChange(!checked) },
                    )
                } else {
                    Modifier
                },
            )
            .padding(horizontal = 16.dp, vertical = dimens.rowVertical - 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    title,
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.weight(1f, fill = false),
                )
            }
        }
        NteSwitch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
    }
}

@Composable
internal fun OptionList(
    options: List<String>,
    selected: Int,
    enabled: Boolean,
    onSelect: (Int) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 2.dp),
    ) {
        options.forEachIndexed { index, label ->
            val isSelected = index == selected
            // 閫変腑搴曡壊娓愬彉鑰屼笉鏄灛闂村垏鎹?
            val rowBg by animateColorAsState(
                targetValue = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                else Color.Transparent,
                animationSpec = tween(200),
                label = "optionBg",
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(rowBg)
                    .pressScale(enabled = enabled, scaleDown = 0.985f) { onSelect(index) }
                    .padding(horizontal = 12.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (isSelected) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                // 閫変腑瀵瑰嬀寮瑰叆锛屽彇娑堟椂鏀跺洖锛涢伩鍏?if 鐩存帴澧炲噺閫犳垚鐨勮烦鍙?
                AnimatedVisibility(
                    visible = isSelected,
                    enter = fadeIn(tween(160)) + scaleIn(spring(dampingRatio = 0.52f, stiffness = 720f), initialScale = 0.4f),
                    exit = fadeOut(tween(110)) + scaleOut(tween(130), targetScale = 0.4f),
                ) {
                    Icon(
                        Icons.Filled.Check,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun FrameRateEditor(current: Int, enabled: Boolean, onPick: (Int) -> Unit) {
    var custom by remember { mutableStateOf("") }
    var customMode by remember { mutableStateOf(current !in ParamSpec.frameRateOptions) }

    Column(Modifier.padding(bottom = 12.dp)) {
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ParamSpec.frameRateOptions.forEach { option ->
                NteChoiceButton(
                    label = "$option",
                    selected = !customMode && current == option,
                    height = 38.dp,
                    onClick = {
                        customMode = false
                        onPick(option)
                    },
                )
            }
            NteChoiceButton(
                label = LocalStrings.current.custom,
                selected = customMode,
                height = 38.dp,
                onClick = {
                    customMode = true
                    custom.toIntOrNull()?.let { if (it in ParamSpec.frameRateRange) onPick(it) }
                },
            )
        }
        AnimatedVisibility(visible = customMode) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(top = 8.dp),
            ) {
                OutlinedTextField(
                    value = custom,
                    onValueChange = { input ->
                        custom = input.filter { it.isDigit() }.take(3)
                        custom.toIntOrNull()?.let { value ->
                            if (value in ParamSpec.frameRateRange) onPick(value)
                        }
                    },
                    enabled = enabled,
                    singleLine = true,
                    label = { Text("30鈥?40") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.width(140.dp),
                )
            }
        }
    }
}

@Composable
private fun SliderColors() = SliderDefaults.colors(
    thumbColor = MaterialTheme.colorScheme.primary,
    activeTrackColor = MaterialTheme.colorScheme.primary,
    inactiveTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
    activeTickColor = Color.Transparent,
    inactiveTickColor = Color.Transparent,
)

@Composable
private fun ScaleEditor(current: Float, enabled: Boolean, onChange: (Float) -> Unit) {
    val strings = LocalStrings.current
    val extra = LocalNteExtra.current
    Column(Modifier.padding(bottom = 12.dp)) {
        Slider(
            value = current,
            onValueChange = { onChange(ParamSpec.clampScale(it)) },
            valueRange = ParamSpec.RENDER_SCALE_MIN..ParamSpec.RENDER_SCALE_MAX,
            steps = 62,
            enabled = enabled,
            colors = SliderColors(),
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(strings.native, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(strings.hd, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(strings.supersampleDefault, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (current > 3.0f) {
            Text(
                text = strings.highScaleWarning,
                style = MaterialTheme.typography.bodySmall,
                color = extra.warning,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}

@Composable
private fun FloatEditor(
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int,
    enabled: Boolean,
    onChange: (Float) -> Unit,
) {
    Column(Modifier.padding(bottom = 12.dp)) {
        Slider(
            value = value,
            onValueChange = { onChange(((it * 100f).toInt() / 100f).coerceIn(range.start, range.endInclusive)) },
            valueRange = range,
            steps = steps,
            enabled = enabled,
            colors = SliderColors(),
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(
                String.format(java.util.Locale.US, "%.2f", range.start),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                String.format(java.util.Locale.US, "%.2f", range.endInclusive),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ApplyConfirmDialog(vm: AppViewModel, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    val strings = LocalStrings.current
    var countdown by remember { mutableIntStateOf(3) }
    var skipNext by remember { mutableStateOf(false) }
    val diffs = vm.editing.diffFrom(vm.baseline)

    LaunchedEffect(Unit) {
        while (countdown > 0) {
            delay(1000)
            countdown -= 1
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(strings.confirmApplyTitle) },
        text = {
            Column {
                diffs.forEach { diff ->
                    Text(
                        strings.diffLine(diff),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(vertical = 3.dp),
                    )
                }
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(
                        checked = skipNext,
                        onCheckedChange = { checked ->
                            skipNext = checked
                            vm.setSkipCountdown(checked)
                        },
                    )
                    Text(strings.doNotAskAgain, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm, enabled = countdown == 0) {
                Text(if (countdown > 0) strings.confirmApplyCountdown.format(countdown) else strings.confirm)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(strings.cancel) }
        },
    )
}

@Composable
private fun ResetConfirmDialog(onDismiss: () -> Unit, onConfirm: () -> Unit) {
    val strings = LocalStrings.current
    var countdown by remember { mutableIntStateOf(3) }

    LaunchedEffect(Unit) {
        while (countdown > 0) {
            delay(1000)
            countdown -= 1
        }
    }

    // 寮圭獥鍙暀鎸夐挳锛氭爣棰樺拰姝ｆ枃鍏ㄩ儴鍘绘帀
    AlertDialog(
        onDismissRequest = onDismiss,
        title = null,
        text = null,
        confirmButton = {
            TextButton(onClick = onConfirm, enabled = countdown == 0) {
                Text(
                    if (countdown > 0) {
                        strings.confirmApplyCountdown.format(countdown)
                    } else {
                        strings.restoreDefaults
                    },
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(strings.cancel) }
        },
    )
}

@Composable
private fun ApplyingDialog(vm: AppViewModel) {
    val strings = LocalStrings.current
    val progress = vm.applyProgress
    val failed = progress.stage == ApplyStage.FAILED

    AlertDialog(
        onDismissRequest = { },
        title = { Text(if (failed) strings.applyFailed else strings.applying) },
        text = {
            Column {
                ProgressBarThin(progress.percent / 100f)
                if (failed && !progress.detail.isNullOrBlank()) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        progress.detail,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            if (failed) {
                TextButton(onClick = { vm.clearApplyProgress() }) { Text(strings.close) }
            }
        },
    )
}
