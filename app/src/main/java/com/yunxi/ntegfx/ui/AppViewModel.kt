package com.yunxi.ntegfx.ui

import com.yunxi.ntegfx.data.GenshinRegion
import com.yunxi.ntegfx.data.StarRailRegion
import com.yunxi.ntegfx.data.ZenlessClient
import com.yunxi.ntegfx.wuwa.GameServer
import android.app.Application
import android.content.Intent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.yunxi.ntegfx.BuildConfig
import com.yunxi.ntegfx.core.AppScope
import com.yunxi.ntegfx.core.NteEnhance
import com.yunxi.ntegfx.core.lsp.AzurProbe
import com.yunxi.ntegfx.core.lsp.LspActivation
import com.yunxi.ntegfx.core.lsp.LspControl
import com.yunxi.ntegfx.core.lsp.LspStatus
import com.yunxi.ntegfx.core.lsp.XposedFramework
import com.yunxi.ntegfx.core.lsp.XposedServices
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
import com.yunxi.ntegfx.data.SilverRegion
import com.yunxi.ntegfx.data.EndfieldRegion
import com.yunxi.ntegfx.data.ConfigSnapshot
import com.yunxi.ntegfx.data.GameVersionRule
import com.yunxi.ntegfx.data.GfxParams
import com.yunxi.ntegfx.data.PetitFpsOptions
import com.yunxi.ntegfx.data.PetitRegion
import com.yunxi.ntegfx.data.PetitResolutionOptions
import com.yunxi.ntegfx.domain.GfxRepository
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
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
    var settingsReady by mutableStateOf(false)
        private set
    var hasSelectedGame by mutableStateOf(false)
        private set
    var wuwaServer by mutableStateOf<GameServer?>(null)
        private set
    var silverRegion by mutableStateOf<SilverRegion?>(null)
        private set
    val isSilver get() = silverRegion != null
    val isWuwa get() = wuwaServer != null
    val activePackage: String
        get() = silverRegion?.pkg ?: wuwaServer?.packageName ?: currentPkg

    private var refreshJob: Job? = null
    var root by mutableStateOf(RootStatus())
        private set

    private var lspJob: Job? = null
    internal var lsp by mutableStateOf<LspActivation.State?>(null)
        private set
    val lspActive get() = lsp?.active == true
    val frameworkName get() = lsp?.label ?: "Xposed"

    /** Recheck just the module, without resetting unsaved graphics edits. */
    internal fun refreshLsp() {
        if (!hasSelectedGame) return
        lspJob?.cancel()
        val pkg = activePackage
        val services = XposedServices.bound.value
        val granted = root.granted
        if (lsp?.service?.let { it !in services } == true) lsp = null
        lspJob = viewModelScope.launch {
            val state = withContext(Dispatchers.IO) {
                val app = getApplication<Application>()
                fun probe() = LspActivation.detect(app, pkg, granted)
                val first = probe()
                if (first.service != null && (first.authorized == null || first.framework == null)) {
                    delay(250L)
                    val next = probe()
                    if (next.service !== first.service) next else next.copy(
                        framework = next.framework ?: first.framework,
                        authorized = next.authorized ?: first.authorized,
                    )
                } else first
            }
            if (pkg == activePackage && services === XposedServices.bound.value) lsp = state
        }
    }

    private fun resetLsp() {
        lspJob?.cancel()
        lsp = null
    }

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

    var genshinRegion by mutableStateOf(GenshinRegion.OFFICIAL)
        private set
    var starRailRegion by mutableStateOf(StarRailRegion.OFFICIAL)
        private set
    var endfieldRegion by mutableStateOf(EndfieldRegion.OFFICIAL)
        private set

    /** 当前实际使用的游戏包名。 */
    val currentPkg: String
        get() = when (channel.kind) {
            ChannelKind.UNITY_FPS -> region.pkg
            ChannelKind.UNITY_PREFS -> petitRegion.pkg
            ChannelKind.ENDFIELD -> endfieldRegion.pkg
            ChannelKind.GENSHIN -> genshinRegion.pkg
            ChannelKind.STAR_RAIL -> starRailRegion.pkg
            ChannelKind.UE_INI, ChannelKind.ZZZ -> channel.pkg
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
    var releaseNotesPending by mutableStateOf(false)
        private set

    /** 蓝色星原 120 帧页面的状态；只有选中 [Channel.AZUR] 时才会刷新。 */
    var azur by mutableStateOf(AzurUiState())
        private set

    /** 星布谷地帧率页面的状态；只有选中 [Channel.PETIT] 时才会刷新。 */
    var petit by mutableStateOf(PetitUiState())
        private set

    internal var silverGraphicsSource: String? = null
    internal var silverGraphicsDraft by mutableStateOf<Map<com.yunxi.ntegfx.silver.SilverOption, Int>?>(null)
    var silverDraft by mutableStateOf(mapOf<String,String>())
    var useFpsHook by mutableStateOf(false)
        private set
    private var hookTarget by mutableStateOf(120)
    val supportsFrameMenu get() = channel.usesIni
    var frameMenu by mutableStateOf(false)
        private set
    val displayedFps get() = if (useFpsHook) hookTarget else editing.frameRateLimit
    val dirtyCount: Int get() = if (isSilver) silverDraft.size + (if (silverGraphicsDraft != null) 1 else 0) else editing.diffFrom(baseline).size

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
        if (kind == ChannelKind.UNITY_PREFS && !supportsPetit(pkg)) return
        val fps = if (kind == ChannelKind.UNITY_PREFS) petitFps else azurFps
        val app = getApplication<Application>()
        val intent = runCatching { app.packageManager.getLaunchIntentForPackage(pkg) }.getOrNull()
        if (intent == null) {
            message = "未找到游戏启动入口"
            return
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (kind == ChannelKind.UE_INI && root.granted) {
            val target = channel
            viewModelScope.launch {
                repo.repairBeforeLaunch(target)
                if (currentPkg == pkg) runCatching { app.startActivity(intent) }
                    .onFailure { message = "启动游戏失败：${it.message}" }
            }
            return
        }
        if (kind != ChannelKind.UNITY_FPS && kind != ChannelKind.UNITY_PREFS) {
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
            message = "设置失败，请先给画质助手 Root 授权"
            return
        }
        viewModelScope.launch {
            val synced = syncUnityFps(kind, pkg, fps)
            val needsPrefs = kind == ChannelKind.UNITY_PREFS && fps == 60
            val prefsApplied = if (needsPrefs) {
                withContext(Dispatchers.IO) {
                    runCatching {
                        if (petitPrefs.isGameRunning(pkg)) petitPrefs.state(pkg).fps == 60
                        else petitPrefs.write(pkg, 60).success
                    }.getOrDefault(false)
                }
            } else false
            val currentFps = if (kind == ChannelKind.UNITY_PREFS) petitFps else azurFps
            if (channel.kind != kind || currentPkg != pkg || currentFps != fps) return@launch
            if (needsPrefs) setPending60(!prefsApplied)
            if (needsPrefs && !prefsApplied) {
                message = "设置失败，将在游戏初始化并退出后重试"
            }
            if (!synced && !prefsApplied) {
                message = "设置失败，请检查 root 权限和游戏区服后重试"
                return@launch
            }
            runCatching { app.startActivity(intent) }
                .onFailure { message = "启动游戏失败：${it.message}" }
        }
    }

    private fun supportsPetit(pkg: String) = GameVersionRule.PETIT.allows(repo.gameVersion(channel, pkg), pkg)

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
                ) message = "设置失败，请检查 root 权限和游戏区服后重试"
            }
        }
    }

    val canEdit: Boolean
        get() = root.granted && lspActive &&
            snapshot?.state == com.yunxi.ntegfx.data.ConfigState.APPLIED

    init {
        viewModelScope.launch {
            settings = prefs.settings.first()
            azurFps = settings.azurFps
            azurFpsEnabled = settings.azurFpsEnabled
            azurResolutionBoost = settings.azurResolutionBoost
            azurResolutionHeight = settings.azurResolutionHeight
            petitFps = settings.petitFps
            petitFpsEnabled = settings.petitFpsEnabled
            petitResolutionBoost = settings.petitResolutionBoost
            petitResolutionHeight = settings.petitResolutionHeight
            pendingPrefs60 = settings.petitPending60
            val readCode = prefs.readReleaseCode()
            releaseNotesPending = shouldShowReleaseNotes(BuildConfig.VERSION_CODE, readCode) {
                @Suppress("DEPRECATION")
                val info = application.packageManager.getPackageInfo(application.packageName, 0)
                info.lastUpdateTime > info.firstInstallTime
            }
            settingsReady = true
            if (readCode == null && !releaseNotesPending) markReleaseRead()
            prefs.settings.collect { updated ->
                settings = updated
            }
        }
    }

    fun refresh(requestRoot: Boolean = false) {
        refreshJob?.cancel()
        val target = channel
        val targetPackage = activePackage
        val standalone = isSilver || isWuwa
        refreshJob = viewModelScope.launch {
            checking = true
            val skipRoot = !requestRoot && !standalone && target.kind == ChannelKind.GENSHIN &&
                !root.granted && !LspActivation.managerPresent(getApplication())
            val status = if (skipRoot) root else withContext(Dispatchers.IO) {
                if (requestRoot) RootDetector.requestAccess()
                RootDetector.detect()
            }
            root = status
            refreshLsp()
            if (standalone) {
                checking = false
                return@launch
            }
            fpsWrite?.join()
            val snap = repo.detect(target, status.granted, targetPackage)
            val nteSupported = target.usesIni && GameVersionRule.NTE.allows(snap.gameVersion, targetPackage)
            val (activeFps, savedFps, menuEnabled) = if (nteSupported && status.granted && snap.installed) {
                withContext(Dispatchers.IO) {
                    val active = NteEnhance.readFps(target.pkg)
                    Triple(
                        active,
                        active ?: NteEnhance.readFps(target.pkg, saved = true),
                        active == null && NteEnhance.frameMenuEnabled(target.pkg),
                    )
                }
            } else Triple(null, null, false)
            if (channel != target || currentPkg != targetPackage) return@launch
            snapshot = snap
            baseline = snap.params ?: GfxParams()
            useFpsHook = activeFps != null
            frameMenu = menuEnabled
            hookTarget = savedFps ?: baseline.frameRateLimit
            editing = baseline
            checking = false
            anfState = if (nteSupported) {
                withContext(Dispatchers.IO) { repo.anfStatus(target) }
            } else {
                null
            }
            if (channel.kind == ChannelKind.UNITY_FPS) {
                refreshAzur()
            }
            if (channel.kind == ChannelKind.UNITY_PREFS) {
                refreshPetit()
            }
        }
    }

    val canSwitchGame: Boolean get() = !applying && !resetting

    fun isServerInstalled(pkg: String): Boolean =
        Channel.ofPackage(pkg)?.let { repo.isInstalled(it, pkg) } ?: (
            (SilverRegion.ofPackage(pkg) != null || GameServer.fromPackageName(pkg) != null ||
                ZenlessClient.ofPackage(pkg) != null) &&
                runCatching { getApplication<Application>().packageManager.getPackageInfo(pkg, 0) }.isSuccess
        )

    fun selectGameServer(pkg: String): Boolean {
        if (!settingsReady || !canSwitchGame) return false
        if (!GameVersionRule.supportsInstalled(getApplication<Application>().packageManager, pkg)) return false
        val wuwa = GameServer.fromPackageName(pkg)
        val silver = SilverRegion.ofPackage(pkg)
        if (wuwa != null || silver != null) {
            if (!isServerInstalled(pkg)) return false
            if (hasSelectedGame && activePackage == pkg) return true
            refreshJob?.cancel()
            resetEditing()
            wuwaServer = wuwa
            silverRegion = silver
            hasSelectedGame = true
            snapshot = null
            resetLsp()
            checking = true
            message = null
            if (wuwa != null) {
                getApplication<Application>().getSharedPreferences("wuwa_presets", 0)
                    .edit().putString("server", pkg).apply()
            }
            return true
        }
        val target = Channel.ofPackage(pkg) ?: return false
        if (!repo.isInstalled(target, pkg)) return false
        if (hasSelectedGame && !isWuwa && !isSilver && currentPkg == pkg) return true

        val serverName = when (target.kind) {
            ChannelKind.GENSHIN -> {
                genshinRegion = GenshinRegion.supportedPackage(pkg) ?: return false
                genshinRegion.name
            }
            ChannelKind.STAR_RAIL -> {
                starRailRegion = StarRailRegion.supportedPackage(pkg) ?: return false
                starRailRegion.name
            }
            ChannelKind.ZZZ -> target.pkg
            ChannelKind.UE_INI -> if (target.supportedNte) target.name else return false
            ChannelKind.UNITY_FPS -> {
                region = AzurRegion.ofPackage(pkg) ?: return false
                region.name
            }
            ChannelKind.UNITY_PREFS -> {
                petitRegion = PetitRegion.ofPackage(pkg) ?: return false
                petitRegion.name
            }
            ChannelKind.ENDFIELD -> {
                endfieldRegion = EndfieldRegion.ofPackage(pkg) ?: return false
                endfieldRegion.name
            }
        }

        silverRegion = null
        wuwaServer = null
        channel = target
        hasSelectedGame = true
        snapshot = null
        resetLsp()
        anfState = null
        baseline = GfxParams()
        editing = baseline
        appliedInSession = false
        message = null
        azur = AzurUiState(loading = target.kind == ChannelKind.UNITY_FPS)
        petit = PetitUiState(loading = target.kind == ChannelKind.UNITY_PREFS)
        viewModelScope.launch {
            prefs.rememberGameServer(target.kind, serverName)
        }
        refresh()
        return true
    }

    /** 总开关关闭后，保留上次选择，不再接收新的帧率。 */
    fun selectAzurFps(fps: Int) {
        if (channel.kind != ChannelKind.UNITY_FPS || !azurFpsEnabled || !AzurFpsOptions.isValid(fps)) return
        val changed = azurFps != fps
        azurFps = fps
        val pkg = currentPkg
        if (!root.granted) {
            message = "设置失败，请检查 root 权限和游戏区服后重试"
        } else if (repo.isInstalled(channel, pkg)) {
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
            message = "设置失败，请检查 root 权限和游戏区服后重试"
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
                        message = "设置失败，请检查 root 权限和游戏区服后重试"
                    }
                }
            }
        }
    }

    // ------------------------------------------------------------ 蓝色星原 120 帧（LSPosed）

    /** 重新读取游戏进程 pid 与 LSPosed 注入心跳。 */
    fun refreshAzur() {
        if (channel.kind != ChannelKind.UNITY_FPS || checking) return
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
            if (!ok) message = "设置失败，请检查 root 权限和游戏区服后重试"
            refreshAzur()
        }
    }

    /** Some framework builds have no standalone launchable manager. */
    fun openLsposed() {
        val app = getApplication<Application>()
        val managers = lsp?.framework?.let { listOf(it) } ?: XposedFramework.entries
        for (framework in managers) {
            val pkg = framework.manager
            val launch = runCatching { app.packageManager.getLaunchIntentForPackage(pkg) }.getOrNull()
            val alternate = when (framework) {
                XposedFramework.VECTOR -> Intent(Intent.ACTION_MAIN).addCategory("$pkg.LAUNCH_MANAGER")
                XposedFramework.LSPOSED -> Intent("$pkg.LAUNCH_MANAGER")
            }
            for (intent in listOfNotNull(launch, alternate.setPackage(pkg))) {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (runCatching { app.startActivity(intent) }.isSuccess) return
            }
        }
        message = "未找到 $frameworkName 管理器，请从系统通知或模块管理入口打开，勾选本模块与当前游戏"
    }

    // ------------------------------------------------------------ 星布谷地帧率（LSPosed 注入）

    /**
     * 选择帧率并同步到 LSPosed；60 帧额外写入 PlayerPrefs。
     *
     * 总开关关闭时只记录选择，不写 PlayerPrefs，也不改注入控制文件。
     */
    fun selectPetitFps(fps: Int) {
        if (!supportsPetit(currentPkg)) return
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
            message = "设置失败，请检查 root 权限和游戏区服后重试"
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
        if (!supportsPetit(currentPkg)) return
        if (petitFpsEnabled == enabled) return
        petitFpsEnabled = enabled
        lastControlSync = null
        val pkg = currentPkg
        viewModelScope.launch { prefs.setPetitFpsEnabled(enabled) }
        if (!repo.isInstalled(channel, pkg)) return
        if (!root.granted) {
            message = "设置失败，请检查 root 权限和游戏区服后重试"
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
        if (!supportsPetit(currentPkg)) return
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
        if (!supportsPetit(currentPkg)) return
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
        if (channel.kind != ChannelKind.UNITY_PREFS || checking) return
        if (petitRefreshing) return
        petitRefreshing = true
        viewModelScope.launch {
            try {
                petit = petit.copy(loading = true)
                val app = getApplication<Application>()
                val installedRegions = PetitRegion.entries
                    .filter { repo.isInstalled(channel, it.pkg) }
                    .toSet()
                val pkg = currentPkg
                val installed = repo.isInstalled(channel, pkg)
                val version = repo.gameVersion(channel, pkg)
                if (!GameVersionRule.PETIT.allows(version, pkg)) {
                    petit = PetitUiState(
                        loading = false, installed = installed, version = version,
                        rootGranted = root.granted, installedRegions = installedRegions,
                    )
                    return@launch
                }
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
                        lsp.error == "disabled" || ((lsp.method == "setter" || lsp.method == "prefs") && lsp.target != fps)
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

                if (channel.kind != ChannelKind.UNITY_PREFS || currentPkg != pkg) return@launch
                petit = PetitUiState(
                    loading = false,
                    installed = installed,
                    version = version,
                    rootGranted = rootOk,
                    gameRunning = running,
                    gamePid = gamePid,
                    busy = false,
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
        val next = transform(editing)
        editing = when {
            frameMenu -> next.copy(frameRateLimit = baseline.frameRateLimit)
            next.unlockLumenFps && useFpsHook -> next.copy(frameRateLimit = hookTarget)
            else -> next
        }
    }

    private var fpsWrite: Job? = null

    fun selectFrameMenu(enabled: Boolean) {
        if (!supportsFrameMenu || !canEdit || applying || checking || useFpsHook || frameMenu == enabled) return
        val target = channel
        val previous = fpsWrite
        frameMenu = enabled
        if (enabled) editing = editing.copy(frameRateLimit = baseline.frameRateLimit)
        fpsWrite = viewModelScope.launch {
            previous?.join()
            if (!GameVersionRule.NTE.allows(repo.gameVersion(target), target.pkg)) return@launch
            val ok = withContext(Dispatchers.IO) {
                runCatching { NteEnhance.setFrameMenu(target.pkg, enabled).ok }.getOrDefault(false)
            }
            if (!ok && channel == target && fpsWrite == coroutineContext[Job]) refresh()
        }
    }

    fun selectFpsMode(hook: Boolean) {
        if (frameMenu) return
        if (!channel.usesIni || applying || checking || hook == useFpsHook) return
        useFpsHook = hook
        // 切换到 B 时取消未应用的 A 档位，避免后续应用其他画质项时写入 GUS 帧率。
        editing = editing.copy(frameRateLimit = if (hook && editing.unlockLumenFps) hookTarget else baseline.frameRateLimit)
        syncFpsMode()
    }

    fun selectFps(value: Int) {
        if (frameMenu) return
        if (!channel.usesIni || applying || checking || value !in 30..240) return
        if (useFpsHook) {
            hookTarget = value
            if (editing.unlockLumenFps) editing = editing.copy(frameRateLimit = value)
            syncFpsMode()
        } else {
            editing = editing.copy(frameRateLimit = value)
        }
    }

    private fun syncFpsMode() {
        val target = channel
        val fps = hookTarget.takeIf { useFpsHook }
        val previous = fpsWrite
        fpsWrite = viewModelScope.launch {
            previous?.join()
            if (!GameVersionRule.NTE.allows(repo.gameVersion(target), target.pkg)) return@launch
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    if (fps == null) {
                        check(NteEnhance.pauseFps(target.pkg).ok)
                        null
                    } else {
                        check(NteEnhance.writeFps(target.pkg, fps).ok)
                        fps
                    }
                }
            }
            if (channel != target || fpsWrite != coroutineContext[Job]) return@launch
            result.onSuccess { if (it != null) hookTarget = it }.onFailure {
                message = "设置失败，请检查 root 权限和游戏区服后重试"
                val active = withContext(Dispatchers.IO) { NteEnhance.readFps(target.pkg) }
                if (channel == target && fpsWrite == coroutineContext[Job]) {
                    useFpsHook = active != null
                    if (active != null) hookTarget = active
                }
            }
        }
    }

    fun resetEditing() {
        silverDraft = emptyMap()
        silverGraphicsSource = null
        silverGraphicsDraft = null
        editing = baseline
    }

    fun applyConfig(onSuccess: () -> Unit = {}) {
        if (applying) return
        viewModelScope.launch {
            applying = true
            applyProgress = ApplyProgress(ApplyStage.VERIFY_ENV, 0, "准备中")
            fpsWrite?.join()
            val result = repo.apply(
                channel = channel,
                prev = baseline,
                target = if (editing.unlockLumenFps) editing.copy(frameRateLimit = displayedFps) else editing,
                onProgress = { applyProgress = it },
            )
            applying = false
            if (!result.success) message = result.message
            if (result.success) {
                appliedInSession = true
                onSuccess()
                kotlinx.coroutines.delay(600)
                applyProgress = ApplyProgress()
                refresh()
            } else {
                // 失败只走底部 Snackbar 提示，不再弹失败对话框（applyProgress 清空即关闭进度弹窗）
                applyProgress = ApplyProgress()
                if (result.configCommitted) refresh()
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
        }
    }

    fun clearAbnormalConfig(pkg: String) {
        val target = channel
        if (applying || resetting || activePackage != pkg || target.pkg != pkg || !target.usesIni ||
            snapshot?.channel != target || snapshot?.needsConfigRepair != true
        ) return
        resetting = true
        viewModelScope.launch {
            try {
                fpsWrite?.join()
                val result = repo.clearAbnormalConfig(target)
                if (result.success) {
                    snapshot = snapshot?.copy(needsConfigRepair = false)
                    refresh()
                }
                message = result.message
            } finally {
                resetting = false
            }
        }
    }

    fun initializeConfig() {
        if (applying || resetting) return
        viewModelScope.launch {
            applying = true
            applyProgress = ApplyProgress(ApplyStage.VERIFY_ENV, 0, "准备初始化")
            fpsWrite?.join()
            val result = repo.initialize(channel, editing) { applyProgress = it }
            applying = false
            if (!result.success) message = result.message
            if (result.success) {
                delay(700)
                applyProgress = ApplyProgress()
                refresh()
            } else {
                // 失败只走底部 Snackbar 提示，不再弹失败对话框（applyProgress 清空即关闭进度弹窗）
                applyProgress = ApplyProgress()
                if (result.configCommitted) refresh()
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
            refresh()
        }
    }

    fun markReleaseRead() {
        releaseNotesPending = false
        viewModelScope.launch { runCatching { prefs.markReleaseRead(BuildConfig.VERSION_CODE) } }
    }

    fun consumeMessage() {
        message = null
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
        ChannelKind.ENDFIELD -> EndfieldRegion.entries.any { repo.isInstalled(channel, it.pkg) }
        ChannelKind.GENSHIN -> GenshinRegion.entries.any { repo.isInstalled(channel, it.pkg) }
        ChannelKind.STAR_RAIL -> StarRailRegion.entries.any { repo.isInstalled(channel, it.pkg) }
        ChannelKind.UE_INI, ChannelKind.ZZZ -> repo.isInstalled(channel, channel.pkg)
    }
}
