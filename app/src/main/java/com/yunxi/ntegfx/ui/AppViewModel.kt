package com.yunxi.ntegfx.ui

import android.app.Application
import android.content.Intent
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.yunxi.ntegfx.BuildConfig
import com.yunxi.ntegfx.NteGfxApp
import com.yunxi.ntegfx.core.AppScope
import com.yunxi.ntegfx.core.LauncherIcon
import com.yunxi.ntegfx.core.log.Logx
import com.yunxi.ntegfx.core.lsp.AzurProbe
import com.yunxi.ntegfx.core.lsp.LspActivation
import com.yunxi.ntegfx.core.lsp.LspControl
import com.yunxi.ntegfx.core.lsp.LspStatus
import com.yunxi.ntegfx.core.net.Announcement
import com.yunxi.ntegfx.core.net.AnnouncementResult
import com.yunxi.ntegfx.core.net.RemoteApi
import com.yunxi.ntegfx.core.net.TelemetryEvent
import com.yunxi.ntegfx.core.net.UpdateCheck
import com.yunxi.ntegfx.core.prefs.AppPrefs
import com.yunxi.ntegfx.core.prefs.AccentColor
import com.yunxi.ntegfx.core.prefs.AppSettings
import com.yunxi.ntegfx.core.prefs.DarkMode
import com.yunxi.ntegfx.core.prefs.Language
import com.yunxi.ntegfx.core.prefs.PetitPrefs
import com.yunxi.ntegfx.core.prefs.PetitPrefsState
import com.yunxi.ntegfx.core.prefs.ThemeStyle
import com.yunxi.ntegfx.core.root.RootDetector
import com.yunxi.ntegfx.core.root.RootStatus
import com.yunxi.ntegfx.data.ApplyProgress
import com.yunxi.ntegfx.data.ApplyStage
import com.yunxi.ntegfx.data.AzurFpsOptions
import com.yunxi.ntegfx.data.AzurRegion
import com.yunxi.ntegfx.data.AzurResolutionOptions
import com.yunxi.ntegfx.data.Channel
import com.yunxi.ntegfx.data.ChannelKind
import com.yunxi.ntegfx.data.EndfieldRegion
import com.yunxi.ntegfx.data.ConfigSnapshot
import com.yunxi.ntegfx.data.GfxParams
import com.yunxi.ntegfx.data.PetitFpsOptions
import com.yunxi.ntegfx.data.PetitRegion
import com.yunxi.ntegfx.data.PetitResolutionOptions
import com.yunxi.ntegfx.domain.GfxRepository
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 蓝色星原 120 帧页面的现场状态（只剩 LSPosed 注入）。 */
data class AzurUiState(
    val loading: Boolean = true,
    val installed: Boolean = false,
    val version: String? = null,
    val rootGranted: Boolean = false,
    val gameRunning: Boolean = false,
    val gamePid: Int? = null,
    val busy: Boolean = false,
    val lsp: LspStatus.Snapshot? = null,
    val lspEnabled: Boolean = true,
    val detail: String? = null,
)

/** 星布谷地运行状态。60 帧也可通过 PlayerPrefs 在下次启动时读取。 */
data class PetitUiState(
    val loading: Boolean = true,
    val installed: Boolean = false,
    val version: String? = null,
    val rootGranted: Boolean = false,
    val gameRunning: Boolean = false,
    val gamePid: Int? = null,
    val busy: Boolean = false,
    /** LSPosed 模块是否已启用并勾选了当前游戏。 */
    val lspActive: Boolean = false,
    val lsp: LspStatus.Snapshot? = null,
    /** 已安装的星布谷地区服；未安装的按钮置灰且不可选中。 */
    val installedRegions: Set<PetitRegion> = emptySet(),
    /** 60 帧走 PlayerPrefs 时的现场。 */
    val prefs: PetitPrefsState? = null,
)

class AppViewModel(application: Application) : AndroidViewModel(application) {

    private val prefs = AppPrefs(application)
    private val repo = GfxRepository(application)
    private val petitPrefs = PetitPrefs(application)
    private val api = RemoteApi()

    /** 60 帧选了但游戏还在运行时，等它退出后自动补写一次 PlayerPrefs。 */
    private var pendingPrefs60 = false

    private fun setPending60(pending: Boolean) {
        if (pendingPrefs60 == pending) return
        pendingPrefs60 = pending
        viewModelScope.launch { runCatching { prefs.setPetitPending60(pending) } }
    }

    /** 记录最近一次成功同步的 (包名, 帧率, 帧率总开关)。 */
    private var lastControlSync: Triple<String, Int, Boolean>? = null
    /** 记录最近一次成功同步的 (包名, 分辨率总开关, 目标高度)。 */
    private var lastResolutionSync: Triple<String, Boolean, Int>? = null
    /** 记录最近一次成功同步的 (包名, 蓝色星原分辨率增强开关, 目标高度)。 */
    private var lastAzurResolutionSync: Triple<String, Boolean, Int>? = null
    /** 记录最近一次成功同步的 (包名, 帧率, 帧率总开关)。 */
    private var lastAzurFpsSync: Triple<String, Int, Boolean>? = null

    /** 防止 5 秒轮询在上一次还没跑完时叠加，导致界面一直停在「正在检测」。 */
    @Volatile
    private var petitRefreshing = false

    var settings by mutableStateOf(AppSettings())
        private set
    var launcherIcon by mutableStateOf(LauncherIcon.current(application))
        private set
    var root by mutableStateOf(RootStatus())
        private set

    /** LSPosed 已启用本模块且作用域包含当前游戏包。 */
    var lspActive by mutableStateOf(false)
        private set
    var channel by mutableStateOf(Channel.AZUR)
        private set

    /** 蓝色星原区服：官服 / B服 / 台服。 */
    var region by mutableStateOf(AzurRegion.OFFICIAL)
        private set

    /** 目标帧率：90 / 120 / 144 / 165。 */
    var azurFps by mutableStateOf(AzurFpsOptions.DEFAULT)
        private set

    /** 帧率总开关：关闭时模块完全不碰帧率。 */
    var azurFpsEnabled by mutableStateOf(false)
        private set

    /** 蓝色星原渲染分辨率增强开关。 */
    var azurResolutionBoost by mutableStateOf(false)
        private set

    /** 渲染分辨率目标高度：1080 / 1440 / 2160。 */
    var azurResolutionHeight by mutableStateOf(AzurResolutionOptions.DEFAULT)
        private set

    /** 星布谷地区服：官服 / B服 / 国际服。 */
    var petitRegion by mutableStateOf(PetitRegion.OFFICIAL)
        private set

    /** 星布谷地目标帧率：30 / 60 / 120。 */
    var petitFps by mutableStateOf(PetitFpsOptions.DEFAULT)
        private set

    /** 星布谷地帧率总开关；关闭时模块恢复原帧率。 */
    var petitFpsEnabled by mutableStateOf(false)
        private set

    /** 渲染分辨率增强开关（总闸门）。 */
    var petitResolutionBoost by mutableStateOf(false)
        private set

    /** 渲染分辨率目标高度：1080 / 1440 / 2160 / 0=设备原生。 */
    var petitResolutionHeight by mutableStateOf(PetitResolutionOptions.DEFAULT)
        private set

    var endfieldRegion by mutableStateOf(EndfieldRegion.OFFICIAL)
        private set

    /** 当前实际使用的游戏包名。 */
    val currentPkg: String
        get() = when (channel.kind) {
            ChannelKind.UNITY_FPS -> region.pkg
            ChannelKind.UNITY_PREFS -> petitRegion.pkg
            ChannelKind.ENDFIELD -> endfieldRegion.pkg
            ChannelKind.UE_INI -> channel.pkg
        }
    var snapshot by mutableStateOf<ConfigSnapshot?>(null)
        private set
    var baseline by mutableStateOf(GfxParams())
        private set
    var editing by mutableStateOf(GfxParams())
        private set
    var checking by mutableStateOf(true)
        private set
    var applying by mutableStateOf(false)

    /** ANF 补丁状态，配置页顶部的补丁开关据此显示。 */
    var anfState by mutableStateOf<com.yunxi.ntegfx.core.root.AnfPatcher.Status?>(null)
        private set

    /**
     * 本次会话内是否已成功应用过配置。
     * 「启动游戏」以此为解锁条件：先应用、再启动，避免用户带着未写入的参数进游戏。
     */
    var appliedInSession by mutableStateOf(false)
        private set
    var resetting by mutableStateOf(false)
        private set
    var applyProgress by mutableStateOf(ApplyProgress())
        private set
    var message by mutableStateOf<String?>(null)
        private set
    var announcement by mutableStateOf<Announcement?>(null)
        private set
    var announcementFailed by mutableStateOf(false)
        private set
    var announcementLoading by mutableStateOf(false)
        private set
    /** 已读公告 ID，持久化到 DataStore，同一条只在第一次未读时弹窗。 */
    var seenAnnouncementId by mutableStateOf<String?>(null)
        private set
    var updateUpToDate by mutableStateOf(false)
        private set
    var updateState by mutableStateOf<UpdateCheck>(UpdateCheck.NotConfigured)
        private set
    var updateChecking by mutableStateOf(false)
        private set

    /** 蓝色星原 120 帧页面的状态；只有选中 [Channel.AZUR] 时才会刷新。 */
    var azur by mutableStateOf(AzurUiState())
        private set

    /** 星布谷地帧率页面的状态；只有选中 [Channel.PETIT] 时才会刷新。 */
    var petit by mutableStateOf(PetitUiState())
        private set

    val dirtyCount: Int get() = editing.diffFrom(baseline).size

    /**
     * 「启动游戏」的解锁条件：
     * 没有未应用的改动即可启动——改过参数则必须先点「应用修改」，
     * 否则用户会带着只存在于内存里的参数进游戏，看到的还是旧画面。
     * appliedInSession 作为兜底：写入成功但 refresh 没跟上时也能解锁。
     */
    val canLaunchGame: Boolean
        get() = snapshot?.installed == true &&
            !applying &&
            (dirtyCount == 0 || appliedInSession)

    /** 启动游戏，先同步所选帧率。 */
    fun launchGame() {
        val pkg = currentPkg
        val kind = channel.kind
        val fps = if (kind == ChannelKind.UNITY_PREFS) petitFps else azurFps
        val app = getApplication<Application>()
        val intent = runCatching { app.packageManager.getLaunchIntentForPackage(pkg) }.getOrNull()
        if (intent == null) {
            message = "未找到游戏启动入口"
            return
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (kind == ChannelKind.UE_INI || kind == ChannelKind.ENDFIELD) {
            runCatching { app.startActivity(intent) }
                .onFailure { message = "启动游戏失败：${it.message}" }
            return
        }

        // 帧率总开关关闭时直接启动，不写帧率控制文件，也不碰 PlayerPrefs。
        if (kind == ChannelKind.UNITY_PREFS && !petitFpsEnabled) {
            runCatching { app.startActivity(intent) }
                .onFailure { message = "启动游戏失败：${it.message}" }
            return
        }

        if (!root.granted) {
            message = "帧率设置尚未下发，请先给画质助手 Root 授权"
            return
        }
        viewModelScope.launch {
            val synced = syncUnityFps(kind, pkg, fps)
            val prefsApplied = if (kind == ChannelKind.UNITY_PREFS && fps == 60) {
                withContext(Dispatchers.IO) {
                    runCatching {
                        if (petitPrefs.isGameRunning(pkg)) petitPrefs.state(pkg).fps == 60
                        else petitPrefs.write(pkg, 60).success
                    }.getOrDefault(false)
                }
            } else false
            val currentFps = if (kind == ChannelKind.UNITY_PREFS) petitFps else azurFps
            if (channel.kind != kind || currentPkg != pkg || currentFps != fps) return@launch
            if (prefsApplied) setPending60(false)
            if (!synced && !prefsApplied) {
                message = "帧率设置下发失败，请检查 Root 授权和当前区服后重试"
                return@launch
            }
            runCatching { app.startActivity(intent) }
                .onFailure { message = "启动游戏失败：${it.message}" }
        }
    }

    private suspend fun syncUnityFps(kind: ChannelKind, pkg: String, fps: Int): Boolean =
        runCatching {
            when (kind) {
                ChannelKind.UNITY_FPS -> LspControl.syncAzur(pkg, fps, true)
                ChannelKind.UNITY_PREFS -> LspControl.syncPetitFps(pkg, fps, petitFpsEnabled)
                else -> false
            }
        }.getOrDefault(false)

    private fun publishSelectedUnityFps(kind: ChannelKind, pkg: String, fps: Int) {
        AppScope.launch(start = CoroutineStart.UNDISPATCHED) {
            if (syncUnityFps(kind, pkg, fps)) return@launch
            withContext(Dispatchers.Main.immediate) {
                val selectedFps = if (kind == ChannelKind.UNITY_PREFS) petitFps else azurFps
                if (channel.kind == kind && currentPkg == pkg && selectedFps == fps &&
                    (kind != ChannelKind.UNITY_PREFS || fps != 60)
                ) message = "帧率已记录，下发失败。请检查 Root 授权后重试"
            }
        }
    }

    val canEdit: Boolean
        get() = root.granted && lspActive &&
            snapshot?.state == com.yunxi.ntegfx.data.ConfigState.APPLIED

    init {
        viewModelScope.launch {
            settings = prefs.settings.first()
            channel = settings.selectedChannel
            endfieldRegion = settings.endfieldRegion
            region = settings.azurRegion
            azurFps = settings.azurFps
            azurFpsEnabled = settings.azurFpsEnabled
            azurResolutionBoost = settings.azurResolutionBoost
            azurResolutionHeight = settings.azurResolutionHeight
            petitRegion = settings.petitRegion
            petitFps = settings.petitFps
            petitFpsEnabled = settings.petitFpsEnabled
            petitResolutionBoost = settings.petitResolutionBoost
            petitResolutionHeight = settings.petitResolutionHeight
            pendingPrefs60 = settings.petitPending60
            // 旧版本可能把 selectedChannel 存成了异环渠道；如果那个异环包没装，而蓝色星原/
            // 星布谷地装了，自动切到装了的那个，避免升级后停在异环页面看不到对应功能。
            if (channel.kind == ChannelKind.UE_INI && !repo.isInstalled(channel, channel.pkg)) {
                when {
                    AzurRegion.entries.any { repo.isInstalled(Channel.AZUR, it.pkg) } -> {
                        channel = Channel.AZUR
                        prefs.setChannel(Channel.AZUR)
                    }
                    PetitRegion.entries.any { repo.isInstalled(Channel.PETIT, it.pkg) } -> {
                        channel = Channel.PETIT
                        prefs.setChannel(Channel.PETIT)
                    }
                    EndfieldRegion.entries.any(::isEndfieldInstalled) -> {
                        endfieldRegion = EndfieldRegion.entries.first(::isEndfieldInstalled)
                        channel = Channel.ENDFIELD
                        prefs.selectEndfield(endfieldRegion)
                    }
                }
            }
            if (channel == Channel.ENDFIELD && !isEndfieldInstalled(endfieldRegion)) {
                EndfieldRegion.entries.firstOrNull(::isEndfieldInstalled)?.let {
                    endfieldRegion = it
                    prefs.selectEndfield(it)
                }
            }
            // 蓝色星原：如果上次选的区服没装，但另一个区服装了，自动切到已安装的那个。
            if (channel.kind == ChannelKind.UNITY_FPS && !repo.isInstalled(channel, region.pkg)) {
                AzurRegion.entries.firstOrNull { repo.isInstalled(channel, it.pkg) }?.let {
                    region = it
                    prefs.setAzurRegion(it)
                }
            }
            // 星布谷地：同上。
            if (channel.kind == ChannelKind.UNITY_PREFS && !repo.isInstalled(channel, petitRegion.pkg)) {
                PetitRegion.entries.firstOrNull { repo.isInstalled(channel, it.pkg) }?.let {
                    petitRegion = it
                    prefs.setPetitRegion(it)
                }
            }
            api.baseUrl = settings.apiBaseUrl
            refresh().join()
            writeSessionSnapshot()
            seenAnnouncementId = runCatching { prefs.seenAnnouncementId() }.getOrNull()
            loadAnnouncement()
            checkUpdate()
            reportTelemetry(
                event = "app_launch",
                result = if (root.granted) "root_ok" else "no_root",
            )
            reportPendingCrash()
            prefs.settings.collect { updated ->
                settings = updated
                api.baseUrl = updated.apiBaseUrl
            }
        }
    }

    fun refresh(requestRoot: Boolean = false): kotlinx.coroutines.Job {
        return viewModelScope.launch {
            checking = true
            val status = withContext(Dispatchers.IO) {
                if (requestRoot) RootDetector.requestAccess()
                RootDetector.detect()
            }
            root = status
            val app = getApplication<Application>()
            val target = channel
            val targetPackage = currentPkg
            val active = withContext(Dispatchers.IO) {
                runCatching { LspActivation.active(app, targetPackage) }.getOrDefault(false)
            }
            val snap = repo.detect(target, status.granted, targetPackage)
            if (channel != target || currentPkg != targetPackage) return@launch
            lspActive = active
            snapshot = snap
            baseline = snap.params ?: GfxParams()
            editing = baseline
            checking = false
            anfState = if (channel.usesIni) {
                withContext(Dispatchers.IO) { repo.anfStatus(channel) }
            } else {
                null
            }
            // 热更后补丁必然失效，且旧锁会挡住热更器；提示用户重新注入。
            if (channel.usesIni && repo.consumeAnfInvalidated()) {
                message = "游戏已更新，ANF 补丁已失效"
            }
            if (channel.kind == ChannelKind.UNITY_FPS) {
                refreshAzur()
            }
            if (channel.kind == ChannelKind.UNITY_PREFS) {
                refreshPetit()
            }
            if (snap.state == com.yunxi.ntegfx.data.ConfigState.UNKNOWN) {
                message = "配置文件格式异常，建议先执行一键恢复"
            }
        }
    }

    fun selectChannel(target: Channel) {
        if (channel == target) return
        channel = target
        viewModelScope.launch { prefs.setChannel(target) }
        if (target.kind == ChannelKind.UNITY_FPS && !repo.isInstalled(target, region.pkg)) {
            AzurRegion.entries.firstOrNull { repo.isInstalled(target, it.pkg) }?.let {
                region = it
                viewModelScope.launch { prefs.setAzurRegion(it) }
            }
        }
        if (target.kind == ChannelKind.UNITY_PREFS && !repo.isInstalled(target, petitRegion.pkg)) {
            PetitRegion.entries.firstOrNull { repo.isInstalled(target, it.pkg) }?.let {
                petitRegion = it
                viewModelScope.launch { prefs.setPetitRegion(it) }
            }
        }
        azur = AzurUiState(loading = target.kind == ChannelKind.UNITY_FPS)
        petit = PetitUiState(loading = target.kind == ChannelKind.UNITY_PREFS)
        refresh()
    }

    fun isEndfieldInstalled(region: EndfieldRegion): Boolean =
        repo.isInstalled(Channel.ENDFIELD, region.pkg)

    fun isAzurInstalled(region: AzurRegion): Boolean =
        repo.isInstalled(Channel.AZUR, region.pkg)

    fun isPetitInstalled(region: PetitRegion): Boolean =
        repo.isInstalled(Channel.PETIT, region.pkg)

    fun selectEndfieldRegion(target: EndfieldRegion) {
        if (channel == Channel.ENDFIELD && endfieldRegion == target) return
        endfieldRegion = target
        channel = Channel.ENDFIELD
        snapshot = null
        viewModelScope.launch { prefs.selectEndfield(target) }
        refresh()
    }

    /** 切换蓝色星原区服（官服 / B服 / 台服），包名一起变。 */
    fun selectRegion(target: AzurRegion) {
        if (channel == Channel.AZUR && region == target) return
        region = target
        channel = Channel.AZUR
        viewModelScope.launch {
            prefs.setChannel(Channel.AZUR)
            prefs.setAzurRegion(target)
            if (root.granted) {
                runCatching { LspControl.syncAzurFps(target.pkg, azurFps, azurFpsEnabled) }
                runCatching {
                    LspControl.syncResolutionSerialized(
                        target.pkg, azurResolutionBoost, azurResolutionHeight,
                    )
                }
            }
        }
        azur = AzurUiState()
        refresh()
    }

    /** 切换目标帧率：90 / 120 / 144 / 165。总开关关闭时只记录，不下发。 */
    fun selectAzurFps(fps: Int) {
        if (!AzurFpsOptions.isValid(fps)) return
        val changed = azurFps != fps
        azurFps = fps
        val pkg = currentPkg
        if (!root.granted) {
            message = "帧率已记录，Root 授权后才能下发"
        } else if (repo.isInstalled(channel, pkg)) {
            if (!azurFpsEnabled) {
                message = "帧率已记录，打开帧率开关后生效"
            }
            AppScope.launch {
                val ok = runCatching {
                    LspControl.syncAzurFps(pkg, fps, azurFpsEnabled)
                }.getOrDefault(false)
                if (ok) lastAzurFpsSync = Triple(pkg, fps, azurFpsEnabled)
            }
        }
        viewModelScope.launch {
            prefs.setAzurFps(fps)
            if (changed || azur.lspEnabled) refreshAzur()
        }
    }

    /** 帧率总开关：关掉后模块完全停止写帧率，保持当前运行值。 */
    fun applyAzurFpsEnabled(enabled: Boolean) {
        if (channel.kind != ChannelKind.UNITY_FPS || azurFpsEnabled == enabled) return
        azurFpsEnabled = enabled
        viewModelScope.launch { prefs.setAzurFpsEnabled(enabled) }
        val pkg = currentPkg
        if (!root.granted) {
            message = "已记录开关，Root 授权后才能下发"
            return
        }
        if (!repo.isInstalled(channel, pkg)) return
        AppScope.launch {
            val ok = runCatching {
                LspControl.syncAzurFps(pkg, azurFps, enabled)
            }.getOrDefault(false)
            if (ok) {
                lastAzurFpsSync = Triple(pkg, azurFps, enabled)
            } else {
                withContext(Dispatchers.Main.immediate) {
                    if (channel.kind == ChannelKind.UNITY_FPS && currentPkg == pkg) {
                        message = "写入帧率开关失败，请确认 Root 权限"
                    }
                }
            }
        }
    }

    // ------------------------------------------------------------ 蓝色星原 120 帧（LSPosed）

    /** 重新读取游戏进程 pid 与 LSPosed 注入心跳。 */
    fun refreshAzur() {
        if (channel.kind != ChannelKind.UNITY_FPS) return
        viewModelScope.launch {
            azur = azur.copy(loading = true)
            val app = getApplication<Application>()
            val pkg = currentPkg
            val installed = repo.isInstalled(channel, pkg)
            val version = repo.gameVersion(channel, pkg)
            // 没有 root 时读不到 pid/心跳，避免每次刷新都去拉 su。
            val gamePid = if (root.granted) {
                withContext(Dispatchers.IO) { runCatching { AzurProbe.pid(pkg) }.getOrNull() }
            } else {
                null
            }
            val lsp = if (root.granted) {
                withContext(Dispatchers.IO) {
                    runCatching { LspStatus.probe(app, pkg, gamePid) }.getOrNull()
                }
            } else {
                null
            }
            var control = if (root.granted) {
                withContext(Dispatchers.IO) { runCatching { LspControl.read(pkg) }.getOrNull() }
            } else {
                null
            }
            // 注入开关已从界面移除：历史版本留下的 enabled=0 在这里自动恢复。
            if (installed && root.granted && control == false) {
                val synced = runCatching { LspControl.syncAzur(pkg, azurFps, true) }.getOrDefault(false)
                if (synced) control = true
            }
            // 帧率总开关 / 目标帧率与 App 选择对齐；App 被提前杀掉时这里会自愈。
            if (channel.kind != ChannelKind.UNITY_FPS || currentPkg != pkg) return@launch
            if (installed && root.granted && control != false &&
                lastAzurFpsSync != Triple(pkg, azurFps, azurFpsEnabled)
            ) {
                val synced = runCatching {
                    LspControl.syncAzurFps(pkg, azurFps, azurFpsEnabled)
                }.getOrDefault(false)
                if (synced) lastAzurFpsSync = Triple(pkg, azurFps, azurFpsEnabled)
            }
            // 分辨率开关与当前选择对齐；App 被提前杀掉时这里会自愈。
            if (channel.kind != ChannelKind.UNITY_FPS || currentPkg != pkg) return@launch
            if (installed && root.granted &&
                lastAzurResolutionSync != Triple(pkg, azurResolutionBoost, azurResolutionHeight)
            ) {
                val synced = runCatching {
                    LspControl.syncResolutionSerialized(
                        pkg, azurResolutionBoost, azurResolutionHeight,
                    )
                }.getOrDefault(false)
                if (synced) {
                    lastAzurResolutionSync = Triple(pkg, azurResolutionBoost, azurResolutionHeight)
                }
            }
            if (channel.kind != ChannelKind.UNITY_FPS || currentPkg != pkg) return@launch
            azur = AzurUiState(
                loading = false,
                installed = installed,
                version = version,
                rootGranted = root.granted,
                gameRunning = gamePid != null,
                gamePid = gamePid,
                busy = false,
                lsp = lsp,
                lspEnabled = control ?: true,
            )
        }
    }

    /** 开关 LSPosed 方案：写控制文件，游戏内模块 2 秒内响应（关闭时还原 60 帧）。 */
    fun setLspEnabled(enabled: Boolean) {
        if (channel.kind != ChannelKind.UNITY_FPS || azur.busy) return
        val pkg = currentPkg
        val fps = azurFps
        viewModelScope.launch {
            azur = azur.copy(busy = true)
            val ok = runCatching { LspControl.syncAzur(pkg, fps, enabled) }.getOrDefault(false)
            if (channel.kind != ChannelKind.UNITY_FPS || currentPkg != pkg) return@launch
            azur = azur.copy(busy = false, lspEnabled = if (ok) enabled else azur.lspEnabled)
            if (!ok) message = "写入 LSPosed 开关失败，请确认 Root 权限"
            refreshAzur()
        }
    }

    /** 打开 LSPosed 管理器；LSPosed 2.x 可能没有独立启动入口，失败时给文字指引。 */
    fun openLsposed() {
        val app = getApplication<Application>()
        val candidates = listOfNotNull(
            runCatching { app.packageManager.getLaunchIntentForPackage("org.lsposed.manager") }.getOrNull(),
            Intent("org.lsposed.manager.LAUNCH_MANAGER").setPackage("org.lsposed.manager"),
        )
        for (intent in candidates) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (runCatching { app.startActivity(intent) }.isSuccess) return
        }
        message = "未找到 LSPosed 管理器，请从系统通知或模块管理入口打开，勾选本模块与当前游戏"
    }

    // ------------------------------------------------------------ 星布谷地帧率（LSPosed 注入）

    /** 切换星布谷地区服（官服 / B服 / 国际服）。 */
    fun selectPetitRegion(target: PetitRegion) {
        if (channel == Channel.PETIT && petitRegion == target) return
        // 未安装的区服不允许选中；界面会先给 Toast，这里再兜一层。
        if (!repo.isInstalled(Channel.PETIT, target.pkg)) return
        petitRegion = target
        channel = Channel.PETIT
        lastControlSync = null
        lastResolutionSync = null
        viewModelScope.launch {
            prefs.setChannel(Channel.PETIT)
            prefs.setPetitRegion(target)
        }
        petit = PetitUiState()
        refresh()
    }

    /**
     * 选择帧率并同步到 LSPosed；60 帧额外写入 PlayerPrefs。
     *
     * 总开关关闭时只记录选择，不写 PlayerPrefs，也不改注入控制文件。
     */
    fun selectPetitFps(fps: Int) {
        if (!PetitFpsOptions.isValid(fps)) return
        val pkg = currentPkg
        if (!repo.isInstalled(channel, pkg)) return
        petitFps = fps
        viewModelScope.launch { prefs.setPetitFps(fps) }

        if (!petitFpsEnabled) {
            setPending60(false)
            refreshPetit()
            return
        }

        lastControlSync = null
        // 关键写操作放到应用级作用域：用户点完立刻退出 App，也不会被 ViewModel 取消。
        // syncPetitFps 单线程串行，快速连点也保证最后一次选择覆盖前面的。
        if (root.granted) {
            publishSelectedUnityFps(ChannelKind.UNITY_PREFS, pkg, fps)
        } else {
            message = "帧率已记录，Root 授权后才能下发"
        }
        viewModelScope.launch {
            if (fps == 60) {
                if (root.granted && petit.installed && !petit.gameRunning) {
                    val ok = withContext(Dispatchers.IO) {
                        runCatching { petitPrefs.write(pkg, 60) }.getOrNull()?.success == true
                    }
                    setPending60(!ok)
                } else {
                    setPending60(true)
                }
            } else {
                setPending60(false)
                // 注入前把 PlayerPrefs 还原成游戏默认，避免退出注入后仍停在 60。
                if (root.granted && petit.installed && !petit.gameRunning) {
                    withContext(Dispatchers.IO) { runCatching { petitPrefs.restore(pkg) } }
                }
            }
            refreshPetit()
        }
    }

    /** 帧率总开关：打开才应用所选帧率；关闭时模块恢复启动时的原帧率。 */
    fun updatePetitFpsEnabled(enabled: Boolean) {
        if (petitFpsEnabled == enabled) return
        petitFpsEnabled = enabled
        lastControlSync = null
        val pkg = currentPkg
        viewModelScope.launch { prefs.setPetitFpsEnabled(enabled) }
        if (!repo.isInstalled(channel, pkg)) return
        if (!root.granted) {
            message = "帧率开关已记录，Root 授权后才能下发"
            return
        }
        val fps = petitFps
        AppScope.launch {
            runCatching { LspControl.syncPetitFps(pkg, fps, enabled) }
            if (enabled) {
                if (fps == 60) {
                    val running = runCatching { petitPrefs.isGameRunning(pkg) }.getOrDefault(false)
                    if (running) {
                        setPending60(true)
                    } else {
                        val ok = runCatching { petitPrefs.write(pkg, 60) }.getOrNull()?.success == true
                        setPending60(!ok)
                    }
                } else {
                    setPending60(false)
                    if (!runCatching { petitPrefs.isGameRunning(pkg) }.getOrDefault(false)) {
                        runCatching { petitPrefs.restore(pkg) }
                    }
                }
            } else {
                setPending60(false)
                if (!runCatching { petitPrefs.isGameRunning(pkg) }.getOrDefault(false)) {
                    runCatching { petitPrefs.restore(pkg) }
                }
            }
        }
        refreshPetit()
    }

    /** 渲染分辨率增强总闸门：关闭时模块恢复原分辨率。 */
    fun setResolutionBoost(enabled: Boolean) {
        if (petitResolutionBoost == enabled) return
        petitResolutionBoost = enabled
        lastResolutionSync = null
        val pkg = currentPkg
        viewModelScope.launch { prefs.setPetitResolutionBoost(enabled) }
        if (!repo.isInstalled(channel, pkg)) return
        AppScope.launch {
            runCatching {
                LspControl.syncPetitResolution(pkg, enabled, petitResolutionHeight)
            }
        }
    }

    /** 选择分辨率档位：1K=1080p / 2K=1440p / 3K=2160p；总闸门关闭时只记录。 */
    fun selectPetitResolutionHeight(height: Int) {
        if (petitResolutionHeight == height) return
        if (!PetitResolutionOptions.isValid(height)) return
        petitResolutionHeight = height
        lastResolutionSync = null
        val pkg = currentPkg
        viewModelScope.launch { prefs.setPetitResolutionHeight(height) }
        if (!repo.isInstalled(channel, pkg) || !petitResolutionBoost) return
        AppScope.launch {
            runCatching { LspControl.syncPetitResolution(pkg, true, height) }
        }
    }

    /** 蓝色星原渲染分辨率增强：写控制文件，模块下一轮读取后强制设备原生分辨率。 */
    fun setAzurResolutionEnabled(enabled: Boolean) {
        if (channel.kind != ChannelKind.UNITY_FPS || azurResolutionBoost == enabled) return
        azurResolutionBoost = enabled
        lastAzurResolutionSync = null
        val pkg = currentPkg
        viewModelScope.launch { prefs.setAzurResolutionBoost(enabled) }
        if (!repo.isInstalled(channel, pkg)) return
        AppScope.launch {
            // 注入开关已移除；改分辨率时顺便确保模块处于启用状态。
            runCatching { LspControl.syncAzurFps(pkg, azurFps, azurFpsEnabled) }
            val ok = runCatching {
                LspControl.syncResolutionSerialized(pkg, enabled, azurResolutionHeight)
            }.getOrDefault(false)
            if (ok) {
                lastAzurResolutionSync = Triple(pkg, enabled, azurResolutionHeight)
            }
        }
    }

    /** 切换渲染分辨率档位：1K=1080p / 2K=1440p / 3K=2160p。 */
    fun selectAzurResolutionHeight(height: Int) {
        if (channel.kind != ChannelKind.UNITY_FPS || azurResolutionHeight == height) return
        if (!AzurResolutionOptions.isValid(height)) return
        azurResolutionHeight = height
        lastAzurResolutionSync = null
        val pkg = currentPkg
        viewModelScope.launch { prefs.setAzurResolutionHeight(height) }
        if (!repo.isInstalled(channel, pkg)) return
        AppScope.launch {
            val ok = runCatching {
                LspControl.syncResolutionSerialized(pkg, azurResolutionBoost, height)
            }.getOrDefault(false)
            if (ok) {
                lastAzurResolutionSync = Triple(pkg, azurResolutionBoost, height)
            }
        }
    }

    /** 重新读取游戏进程、PlayerPrefs 和 LSPosed 激活状态。 */
    fun refreshPetit() {
        if (channel.kind != ChannelKind.UNITY_PREFS) return
        if (petitRefreshing) return
        petitRefreshing = true
        viewModelScope.launch {
            try {
                petit = petit.copy(loading = true)
                val app = getApplication<Application>()
                val installedRegions = PetitRegion.entries
                    .filter { repo.isInstalled(channel, it.pkg) }
                    .toSet()
                if (petitRegion !in installedRegions && installedRegions.isNotEmpty()) {
                    petitRegion = installedRegions.first()
                    lastControlSync = null
                    withContext(Dispatchers.IO) { runCatching { prefs.setPetitRegion(petitRegion) } }
                }
                val pkg = currentPkg
                val installed = repo.isInstalled(channel, pkg)
                val version = repo.gameVersion(channel, pkg)
                val rootOk = root.granted
                val gamePid = if (rootOk) {
                    withContext(Dispatchers.IO) { runCatching { AzurProbe.pid(pkg) }.getOrNull() }
                } else {
                    null
                }
                val running = gamePid != null

                var prefsState = if (rootOk && installed) {
                    withContext(Dispatchers.IO) { runCatching { petitPrefs.state(pkg) }.getOrNull() }
                } else {
                    null
                }
                // 之前选了 60 但游戏在运行：退出后静默补写；总开关关闭时不补写。
                if (pendingPrefs60 && petitFpsEnabled && rootOk && installed && !running && petitFps == 60) {
                    val result = withContext(Dispatchers.IO) {
                        runCatching { petitPrefs.write(pkg, 60) }.getOrNull()
                    }
                    if (result?.success == true) {
                        setPending60(false)
                        prefsState = withContext(Dispatchers.IO) {
                            runCatching { petitPrefs.state(pkg) }.getOrNull()
                        }
                    }
                }
                // 非 60 帧，或总开关关闭：只要还留着 60 帧备份，就还原 PlayerPrefs。
                if ((petitFps != 60 || !petitFpsEnabled) &&
                    prefsState?.backupExists == true && !running
                ) {
                    val result = withContext(Dispatchers.IO) {
                        runCatching { petitPrefs.restore(pkg) }.getOrNull()
                    }
                    if (result?.success == true) {
                        prefsState = withContext(Dispatchers.IO) {
                            runCatching { petitPrefs.state(pkg) }.getOrNull()
                        }
                    }
                }

                val lsp = if (rootOk && running) {
                    withContext(Dispatchers.IO) {
                        runCatching { LspStatus.probe(app, pkg, gamePid, "petit120.txt", 60) }.getOrNull()
                    }
                } else {
                    null
                }

                // 心跳能发现游戏清理控制文件、或之前未能读入所选帧率/总开关。
                val fps = petitFps
                val fpsEnabled = petitFpsEnabled
                val controlOutOfSync = lsp?.injected == true && (
                    if (fpsEnabled) {
                        lsp.error == "disabled" || (lsp.method == "setter" && lsp.target != fps)
                    } else {
                        lsp.error != "disabled"
                    }
                )
                val controlKey = Triple(pkg, fps, fpsEnabled)
                if (installed && rootOk && (lastControlSync != controlKey || controlOutOfSync)) {
                    val synced = runCatching {
                        LspControl.syncPetitFps(pkg, fps, fpsEnabled)
                    }.getOrDefault(false)
                    if (synced && petitFps == fps && petitFpsEnabled == fpsEnabled &&
                        currentPkg == pkg
                    ) lastControlSync = controlKey
                }

                // 分辨率总闸门/档位与当前选择对齐；App 被提前杀掉时这里会自愈。
                val resolutionKey = Triple(pkg, petitResolutionBoost, petitResolutionHeight)
                if (installed && rootOk && lastResolutionSync != resolutionKey) {
                    val synced = runCatching {
                        LspControl.syncPetitResolution(
                            pkg, petitResolutionBoost, petitResolutionHeight,
                        )
                    }.getOrDefault(false)
                    if (synced) lastResolutionSync = resolutionKey
                }

                val lspActive = if (rootOk) {
                    withContext(Dispatchers.IO) {
                        runCatching { LspActivation.active(app, pkg) }.getOrDefault(false)
                    }
                } else {
                    false
                }
                if (channel.kind != ChannelKind.UNITY_PREFS || currentPkg != pkg) return@launch
                petit = PetitUiState(
                    loading = false,
                    installed = installed,
                    version = version,
                    rootGranted = rootOk,
                    gameRunning = running,
                    gamePid = gamePid,
                    busy = false,
                    lspActive = lspActive,
                    lsp = lsp,
                    installedRegions = installedRegions,
                    prefs = prefsState,
                )
            } finally {
                petitRefreshing = false
            }
        }
    }

    fun updateParams(transform: (GfxParams) -> GfxParams) {
        editing = transform(editing)
    }

    fun resetEditing() {
        editing = baseline
    }

    fun applyConfig(onSuccess: () -> Unit = {}) {
        if (applying) return
        viewModelScope.launch {
            applying = true
            applyProgress = ApplyProgress(ApplyStage.VERIFY_ENV, 0, "准备中")
            val result = repo.apply(
                channel = channel,
                prev = baseline,
                target = editing,
                onProgress = { applyProgress = it },
            )
            applying = false
            message = result.message
            reportTelemetry(
                event = "config_applied",
                result = if (result.success) "success" else "failure",
            )
            if (result.success) {
                appliedInSession = true
                onSuccess()
                kotlinx.coroutines.delay(600)
                applyProgress = ApplyProgress()
                refresh()
            } else {
                // 失败只走底部 Snackbar 提示，不再弹失败对话框（applyProgress 清空即关闭进度弹窗）
                applyProgress = ApplyProgress()
            }
        }
    }

    fun clearApplyProgress() {
        applyProgress = ApplyProgress()
    }

    /** 供界面直接弹一条提示（例如未注入 ANF 补丁就点了开关）。 */
    fun showMessage(text: String) {
        message = text
    }

    /** 手动开关 ANF 补丁：开=写入补丁并 locked，关=还原原始字节。 */
    fun setAnfPatch(enabled: Boolean) {
        if (applying) return
        viewModelScope.launch {
            applying = true
            val result = withContext(Dispatchers.IO) {
                if (enabled) repo.patchAnf(channel) else repo.restoreAnfPatch(channel)
            }
            applying = false
            message = result.message
            anfState = withContext(Dispatchers.IO) { repo.anfStatus(channel) }
            repo.consumeAnfInvalidated()
            reportTelemetry(
                event = if (enabled) "anf_patch_on" else "anf_patch_off",
                result = if (result.success) "success" else "failure",
            )
        }
    }

    fun initializeConfig() {
        if (applying) return
        viewModelScope.launch {
            applying = true
            applyProgress = ApplyProgress(ApplyStage.VERIFY_ENV, 0, "准备初始化")
            val result = repo.initialize(channel, editing) { applyProgress = it }
            applying = false
            message = result.message
            reportTelemetry(
                event = "config_initialized",
                result = if (result.success) "success" else "failure",
            )
            if (result.success) {
                delay(700)
                applyProgress = ApplyProgress()
                refresh()
            } else {
                // 失败只走底部 Snackbar 提示，不再弹失败对话框（applyProgress 清空即关闭进度弹窗）
                applyProgress = ApplyProgress()
            }
        }
    }

    fun resetConfig() {
        if (resetting) return
        viewModelScope.launch {
            resetting = true
            val result = repo.reset(channel, snapshot?.ownerUid)
            resetting = false
            // 清除成功不弹任何提示（用户明确不要删除后的 toast）；失败才提示原因
            if (!result.success) message = result.message
            reportTelemetry(
                event = "config_reset",
                result = if (result.success) "success" else "failure",
            )
            refresh()
        }
    }

    /** 匿名上报：常开、失败静默，不阻塞任何本地流程。 */
    /** 补报上一次运行时的未捕获异常（堆栈已落在 crash-pending.txt）。 */
    private fun reportPendingCrash() {
        val marker = NteGfxApp.consumeCrashMarker(getApplication<Application>()) ?: return
        Logx.w(Logx.Module.UI, "补报崩溃", marker.lineSequence().take(3).joinToString(" / "))
        reportTelemetry(event = "crash", result = "fail")
    }

    private fun reportTelemetry(event: String, result: String? = null) {        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val uid = prefs.deviceUid()
                api.report(
                    uid,
                    TelemetryEvent(
                        event = event,
                        channel = channel.name.lowercase(),
                        result = result,
                        rootManager = if (event == "app_launch" && root.granted) {
                            root.manager.displayName
                        } else {
                            null
                        },
                    ),
                )
            }.onFailure { Logx.w(Logx.Module.NET, "遥测上报失败", it.message) }
        }
    }

    fun checkUpdate(manual: Boolean = false) {
        if (updateChecking) return
        viewModelScope.launch {
            updateChecking = true
            val state = api.checkUpdate(BuildConfig.VERSION_CODE, channel.name.lowercase())
            updateState = state
            updateChecking = false
            prefs.setLastUpdateCheck(System.currentTimeMillis())
            if (state is UpdateCheck.UpToDate && manual) updateUpToDate = true
        }
    }

    fun markAnnouncementSeen(id: String) {
        if (seenAnnouncementId == id) return
        seenAnnouncementId = id
        viewModelScope.launch { runCatching { prefs.markAnnouncementSeen(id) } }
    }

    fun consumeUpToDate() {
        updateUpToDate = false
    }

    /** 拉取公告；进入设置页时主动刷新，避免只依赖启动那一次。 */
    fun loadAnnouncement() {
        if (announcementLoading) return
        viewModelScope.launch {
            announcementLoading = true
            announcementFailed = false
            val uid = runCatching { prefs.deviceUid() }.getOrDefault("")
            when (val result = api.announcement(BuildConfig.VERSION_CODE, channel.name.lowercase(), uid)) {
                is AnnouncementResult.Ready -> {
                    announcement = result.value
                    announcementFailed = false
                }
                AnnouncementResult.Empty -> {
                    announcement = null
                    announcementFailed = false
                }
                AnnouncementResult.Failed -> {
                    announcementFailed = true
                }
            }
            announcementLoading = false
        }
    }

    fun consumeMessage() {
        message = null
    }

    /** 关闭更新弹窗（稍后再说），保持 updateChecking 状态可再次检查。 */
    fun consumeUpdate() {
        updateState = UpdateCheck.NotConfigured
    }

    fun setApiBaseUrl(url: String) = viewModelScope.launch {
        prefs.setApiBaseUrl(url.trim())
        refreshServerState()
    }

    /** 地址变更后立刻重拉公告与版本，让用户马上看到结果。 */
    private suspend fun refreshServerState() {
        settings = prefs.settings.first()
        api.baseUrl = settings.apiBaseUrl
        loadAnnouncement()
        checkUpdate()
    }

    fun setLauncherIcon(icon: LauncherIcon): Boolean {
        if (launcherIcon == icon) return true
        return runCatching { icon.select(getApplication<Application>()) }
            .onSuccess { launcherIcon = icon }
            .isSuccess
    }

    fun setThemeStyle(style: ThemeStyle) = viewModelScope.launch { prefs.setTheme(style) }

    fun setAccentColor(accent: AccentColor) = viewModelScope.launch { prefs.setAccent(accent) }

    fun setDarkMode(mode: DarkMode) = viewModelScope.launch { prefs.setDarkMode(mode) }

    fun setDynamicColor(enabled: Boolean) = viewModelScope.launch { prefs.setDynamicColor(enabled) }

    fun setLanguage(language: Language) = viewModelScope.launch { prefs.setLanguage(language) }


    fun setSkipCountdown(skip: Boolean) = viewModelScope.launch { prefs.setSkipCountdown(skip) }

    fun isInstalled(channel: Channel): Boolean = when (channel.kind) {
        // 蓝色星原三个区服任一安装即可进入页面，具体区服在页面里选。
        ChannelKind.UNITY_FPS -> AzurRegion.entries.any { repo.isInstalled(channel, it.pkg) }
        // 星布谷地同理。
        ChannelKind.UNITY_PREFS -> PetitRegion.entries.any { repo.isInstalled(channel, it.pkg) }
        ChannelKind.ENDFIELD -> EndfieldRegion.entries.any(::isEndfieldInstalled)
        ChannelKind.UE_INI -> repo.isInstalled(channel, channel.pkg)
    }

    fun deviceSummary(): String = buildString {
        appendLine("版本: ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
        appendLine("Android: ${Build.VERSION.RELEASE} / API ${Build.VERSION.SDK_INT}")
        appendLine("设备: ${com.yunxi.ntegfx.core.device.DeviceInfo.manufacturerModel()}")
        appendLine("处理器: ${com.yunxi.ntegfx.core.device.DeviceInfo.processor()}")
        appendLine("架构: ${com.yunxi.ntegfx.core.device.DeviceInfo.abi()}")
        appendLine("内核: ${com.yunxi.ntegfx.core.device.DeviceInfo.kernel()}")
        appendLine("Root: ${if (root.granted) "已授权" else "未授权"} · ${root.manager.displayName} ${root.version.orEmpty()}")
        appendLine("SELinux: ${root.selinux ?: "-"}")
        appendLine("区服: ${currentPkg}")
        when (channel.kind) {
            ChannelKind.UE_INI -> {
                appendLine("目录: ${channel.configDir}")
                appendLine("目录存在: ${snapshot?.dirExists ?: false}")
                appendLine("状态: ${snapshot?.state ?: "-"}")
                appendLine("机型档案: ${snapshot?.deviceProfile ?: "-"}")
                appendLine("详情: ${snapshot?.detail ?: "-"}")
            }
            ChannelKind.UNITY_FPS -> {
                appendLine("区服名称: ${region.labelZh}")
                appendLine("游戏版本: ${azur.version ?: "-"}")
                appendLine("目标帧率: $azurFps")
                appendLine("帧率开关: $azurFpsEnabled")
                appendLine("渲染分辨率增强: $azurResolutionBoost")
                appendLine("渲染目标高度: ${azurResolutionHeight}p")
                appendLine("助手内注入开关: ${azur.lspEnabled}")
            }
            ChannelKind.UNITY_PREFS -> {
                appendLine("区服名称: ${petitRegion.labelZh}")
                appendLine("游戏版本: ${petit.version ?: "-"}")
                appendLine("目标帧率: $petitFps")
                appendLine("渲染分辨率增强: $petitResolutionBoost")
                appendLine("LSPosed 已激活: ${petit.lspActive}")
            }
            ChannelKind.ENDFIELD -> appendLine("游戏版本: ${snapshot?.gameVersion ?: "-"}")
        }
    }

    private suspend fun writeSessionSnapshot() {
        withContext(Dispatchers.IO) {
            Logx.init(getApplication())
            val entries = buildList {
                add("应用版本" to "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
                add("Android 版本与 API" to "${Build.VERSION.RELEASE} / ${Build.VERSION.SDK_INT}")
                add("设备品牌与型号" to "${Build.MANUFACTURER} / ${Build.MODEL}")
                add("Root 管理器与版本" to runCatching { "${root.manager.displayName} ${root.version.orEmpty()}" }.getOrDefault("-"))
                add("SELinux 状态" to (root.selinux ?: "-"))
                add("游戏包名" to currentPkg)
                add("配置目录" to channel.configDir)
            }
            Logx.snapshot(entries)
        }
    }
}
