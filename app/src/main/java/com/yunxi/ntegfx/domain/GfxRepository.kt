package com.yunxi.ntegfx.domain

import android.content.Context
import android.util.Log
import com.yunxi.ntegfx.core.config.ConfigClassifier
import com.yunxi.ntegfx.core.config.ConfigCodec
import com.yunxi.ntegfx.core.config.ConfigSchema
import com.yunxi.ntegfx.core.config.DeviceProfileProbe
import com.yunxi.ntegfx.core.config.GameIniCipher
import com.yunxi.ntegfx.core.config.IniDocument
import com.yunxi.ntegfx.core.device.DeviceLimit
import com.yunxi.ntegfx.core.lsp.LspActivation
import com.yunxi.ntegfx.core.log.Logx
import com.yunxi.ntegfx.core.root.AnfPatcher
import com.yunxi.ntegfx.core.root.FileOpResult
import com.yunxi.ntegfx.core.root.RootDetector
import com.yunxi.ntegfx.core.root.RootFileOperator
import com.yunxi.ntegfx.data.AaMethod
import com.yunxi.ntegfx.data.ApplyProgress
import com.yunxi.ntegfx.data.ApplyResult
import com.yunxi.ntegfx.data.ApplyStage
import com.yunxi.ntegfx.data.Channel
import com.yunxi.ntegfx.data.ChannelKind
import com.yunxi.ntegfx.data.ConfigSnapshot
import com.yunxi.ntegfx.data.ConfigState
import com.yunxi.ntegfx.data.GfxParams
import com.yunxi.ntegfx.data.ParamKey
import com.yunxi.ntegfx.data.ParamSpec
import com.yunxi.ntegfx.data.ScalabilityGroup
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.math.abs

/**
 * 业务编排：检测 → 读取 → 应用 → 校验 → 一键恢复。
 * 配置变更串行执行，写入或校验失败时恢复原始文件。
 */
class GfxRepository(private val context: Context) {

    private val ops = RootFileOperator()
    private val configMutation = Mutex()

    private suspend fun <T> mutateConfig(block: suspend () -> T): T =
        withContext(Dispatchers.IO) { configMutation.withLock { block() } }

    // ------------------------------------------------------------ 环境

    fun isInstalled(channel: Channel, pkg: String = channel.pkg): Boolean = runCatching {
        context.packageManager.getPackageInfo(pkg, 0)
    }.isSuccess

    fun gameVersion(channel: Channel, pkg: String = channel.pkg): String? = runCatching {
        context.packageManager.getPackageInfo(pkg, 0).versionName
    }.getOrNull()

    fun gameUid(channel: Channel, pkg: String = channel.pkg): Int? = runCatching {
        context.packageManager.getApplicationInfo(pkg, 0).uid
    }.getOrNull()

    fun screenSize(): Pair<Int, Int> {
        val metrics = context.resources.displayMetrics
        val long = maxOf(metrics.widthPixels, metrics.heightPixels)
        val short = minOf(metrics.widthPixels, metrics.heightPixels)
        return long to short
    }

    // ------------------------------------------------------------ 检测

    suspend fun detect(
        channel: Channel,
        rootGranted: Boolean,
        pkg: String = channel.pkg,
    ): ConfigSnapshot = withContext(Dispatchers.IO) {
        val pkgInstalled = isInstalled(channel, pkg)
        val version = gameVersion(channel, pkg)

        // 蓝色星原 / 星布谷地都没有 UE 的 ini 配置：前者走 LSPosed，后者走 PlayerPrefs，
        // 这里只回报安装状态，不碰 UE 目录、不解密、不判状态。
        if (channel.kind != ChannelKind.UE_INI) {
            return@withContext ConfigSnapshot(
                channel = channel,
                installed = pkgInstalled,
                // ORIGINAL 让首页不显示「去初始化」提示；这个通道本来就没有 ini 可初始化。
                state = ConfigState.ORIGINAL,
                gameVersion = version,
                ownerUid = gameUid(channel, pkg),
            )
        }

        val dir = channel.configDir

        if (!rootGranted) {
            return@withContext ConfigSnapshot(
                channel = channel,
                installed = pkgInstalled,
                gameVersion = version,
                detail = "root_denied",
            )
        }

        val dirSnapshot = ops.readConfigDir(dir)

        if (dirSnapshot.error != null) {
            Logx.e(Logx.Module.FILE, "读取配置失败", dirSnapshot.error)
            return@withContext ConfigSnapshot(
                channel = channel,
                installed = pkgInstalled,
                gameVersion = version,
                detail = dirSnapshot.error,
            )
        }

        if (!dirSnapshot.dirExists) {
            Logx.w(Logx.Module.FILE, "配置不存在", dir)
            runCatching {
                ops.diagnose(channel.pkg).forEachIndexed { index, line ->
                    Logx.i(Logx.Module.FILE, "诊断#$index", line.take(240))
                }
            }
            return@withContext ConfigSnapshot(
                channel = channel,
                installed = pkgInstalled,
                dirExists = false,
                gameVersion = version,
                detail = "配置不存在：\$dir",
            )
        }

        // 游戏落盘是逐行密文，也可能（历史版本/用户手动）是明文，统一先解码再解析。
        val gameRaw = dirSnapshot.content(ConfigSchema.FILE_GAME_USER)
        val deviceRaw = dirSnapshot.content(ConfigSchema.FILE_DEVICE)
        val engineRaw = dirSnapshot.content(ConfigSchema.FILE_ENGINE)
        val gameText = GameIniCipher.decodeIfNeeded(gameRaw)
        val deviceText = GameIniCipher.decodeIfNeeded(deviceRaw)
        val engineText = GameIniCipher.decodeIfNeeded(engineRaw)

        Logx.i(
            Logx.Module.FILE,
            "配置读取",
            "文件=${dirSnapshot.files.keys.joinToString(",")}",
            "GameUserSettings=${gameRaw?.length ?: -1}B(密文=${GameIniCipher.looksEncrypted(gameRaw)}) " +
                "DeviceProfiles=${deviceRaw?.length ?: -1}B Engine=${engineRaw?.length ?: -1}B",
        )
        if (dirSnapshot.listing.isNotBlank()) {
            Logx.i(Logx.Module.FILE, "目录列表", dirSnapshot.listing.replace('\n', '｜').take(600))
        }

        // 防伪标记：本工具写出的 Engine.ini 一定带 Slate.YunxiIndices，
        // 游戏自己的文件不会有。密文状态下这是唯一可靠的区分手段。
        val ours = engineText?.contains(ConfigSchema.KEY_MARKER) == true
        val initialized = ConfigClassifier.isInitialized(gameText, deviceText, engineText)
        val state = when {
            initialized && ours -> ConfigState.APPLIED
            initialized -> ConfigState.ORIGINAL
            ConfigClassifier.isPlainText(gameText) -> ConfigState.UNKNOWN
            gameText == null && deviceText == null && engineText == null -> ConfigState.NOT_INITIALIZED
            else -> ConfigState.NOT_INITIALIZED
        }
        val params = if (state == ConfigState.APPLIED) {
            ConfigCodec.parseParams(gameText, deviceText, engineText)
        } else {
            null
        }

        val missing = buildList {
            if (!ConfigClassifier.isPlainText(gameText)) add(ConfigSchema.FILE_GAME_USER)
            if (!ConfigClassifier.isPlainText(deviceText)) add(ConfigSchema.FILE_DEVICE)
            if (!ConfigClassifier.isPlainText(engineText)) add(ConfigSchema.FILE_ENGINE)
        }

        // 上次启动时游戏实际匹配到的机型档案：和写进 DeviceProfiles 的段名对不上，
        // 说明这份配置根本没被执行（分辨率不生效就是这个原因）。
        val selection = DeviceProfileProbe.inspect(channel.logDir)
        val profile = selection?.profile
        val renderScaleStatus = params?.let {
            DeviceProfileProbe.renderScaleStatus(
                selection, deviceText.orEmpty(), it.renderScale, dirSnapshot.deviceProfileModifiedAtSeconds,
            )
        }

        Logx.i(
            Logx.Module.CONFIG,
            "检测完成",
            "区服=${channel.pkg} 文件状态=$state 机型档案=${profile ?: "-"} 倍率校验=${renderScaleStatus ?: "-"}",
            if (initialized) "渲染倍率=${ConfigCodec.readCvar(deviceText, ConfigSchema.KEY_CONTENT_SCALE)} CVar段数=${ConfigCodec.countCvar(deviceText, ConfigSchema.KEY_CONTENT_SCALE)}"
            else "待初始化=${missing.joinToString(",")}",
        )

        ConfigSnapshot(
            channel = channel,
            installed = true,
            dirExists = true,
            state = state,
            params = params,
            gameVersion = version,
            ownerUid = gameUid(channel),
            deviceProfile = profile,
            renderScaleStatus = renderScaleStatus,
            detail = when {
                initialized -> null
                state == ConfigState.UNKNOWN -> "关键参数异常，请重新初始化"
                else -> "待初始化：${missing.joinToString("、")}"
            },
        )
    }

    // ------------------------------------------------------------ 初始化

    /**
     * 首次接管：从本地构建提供的模板初始化游戏配置。
     * 仅在缺失或密文状态下由 UI 触发，已有明文文件的用户不会被覆盖。
     */
    suspend fun initialize(
        channel: Channel,
        params: GfxParams,
        onProgress: (ApplyProgress) -> Unit,
    ): ApplyResult = mutateConfig {
        if (!GameIniCipher.hasKey) {
            return@mutateConfig ApplyResult(false, "当前构建未配置游戏 INI 密钥", ApplyStage.VERIFY_ENV)
        }
        val started = System.currentTimeMillis()
        val root = RootDetector.detect()
        if (!root.granted) {
            return@mutateConfig ApplyResult(false, "Root 权限已失效，请重新授权", ApplyStage.VERIFY_ENV)
        }
        if (!LspActivation.active(context, channel.pkg)) {
            return@mutateConfig ApplyResult(
                false,
                "请先在 LSPosed 中启用「异环画质助手」并勾选异环",
                ApplyStage.VERIFY_ENV,
            )
        }

        onProgress(ApplyProgress(ApplyStage.VERIFY_ENV, 6, "读取内置配置"))
        val templateGame = readTemplate(ConfigSchema.FILE_GAME_USER)
        val templateDevice = readTemplate(ConfigSchema.FILE_DEVICE)
        val templateEngine = readTemplate(ConfigSchema.FILE_ENGINE)
        if (templateGame == null || templateDevice == null || templateEngine == null) {
            return@mutateConfig ApplyResult(false, "当前构建未包含初始化模板", ApplyStage.VERIFY_ENV)
        }

        if (ops.isProcessRunning(channel.pkg)) {
            return@mutateConfig ApplyResult(false, "请先完全退出游戏再执行", ApplyStage.VERIFY_ENV)
        }
        val dir = channel.configDir
        val mkdir = ops.mkdirs(dir)
        if (!mkdir.success) {
            return@mutateConfig ApplyResult(false, "无法创建文件", ApplyStage.VERIFY_ENV)
        }

        // 机型限制（红魔统一 60 帧）：写盘与校验都用生效参数，避免回读对不上
        val effective = params.copy(
            frameRateLimit = DeviceLimit.applyFrameRateLimit(params.frameRateLimit),
        )
        val (width, height) = screenSize()
        val deviceProfile = DeviceProfileProbe.probe(channel.logDir)
        val (gameContent, deviceContent, engineContent) = ConfigCodec.prepareTemplate(
            gameUser = templateGame,
            device = templateDevice,
            engine = templateEngine,
            params = effective,
            screenWidth = width,
            screenHeight = height,
            requiredProfiles = listOf(deviceProfile ?: DeviceProfileProbe.FALLBACK_PROFILE),
        )
        Logx.i(
            Logx.Module.CONFIG,
            "机型段写入",
            "游戏匹配=${deviceProfile ?: "未知"} CVar段数=${ConfigCodec.countCvar(deviceContent, ConfigSchema.KEY_CONTENT_SCALE)}",
            if (deviceProfile == null) "日志里没有匹配结果，只写模板已有段" else "已写入",
        )

        val result = writeConfigs(
            channel, effective, deviceProfile, started, onProgress,
            Triple(gameContent, deviceContent, engineContent), initializing = true,
        )
        if (!result.success) return@mutateConfig result
        val duration = result.durationMs

        Logx.i(
            Logx.Module.CONFIG,
            "初始化完成",
            "倍率=${ConfigCodec.trimFloat(params.renderScale)} 百分比=${ParamSpec.screenPercentage(params.renderScale)} CVar段数=${ConfigCodec.countCvar(deviceContent, ConfigSchema.KEY_CONTENT_SCALE)}",
            "成功",
            duration,
        )
        onProgress(ApplyProgress(ApplyStage.DONE, 100, "初始化完成"))
        result
    }

    private fun readTemplate(name: String): String? = runCatching {
        context.assets.open("config/$name").bufferedReader(Charsets.UTF_8).use { reader ->
            reader.readText().removePrefix("\uFEFF")
        }
    }.getOrNull()

    // ------------------------------------------------------------ 应用

    suspend fun apply(
        channel: Channel,
        prev: GfxParams?,
        target: GfxParams,
        onProgress: (ApplyProgress) -> Unit,
    ): ApplyResult = mutateConfig {
        if (!GameIniCipher.hasKey) {
            return@mutateConfig ApplyResult(false, "当前构建未配置游戏 INI 密钥", ApplyStage.VERIFY_ENV)
        }
        val started = System.currentTimeMillis()
        onProgress(ApplyProgress(ApplyStage.VERIFY_ENV, 4, "校验中"))
        val root = RootDetector.detect()
        if (!root.granted) {
            Logx.e(Logx.Module.ROOT, "应用中止", "Root 未授权")
            return@mutateConfig ApplyResult(false, "Root 权限已失效，请重新授权", ApplyStage.VERIFY_ENV)
        }

        val dir = channel.configDir
        if (ops.isProcessRunning(channel.pkg)) {
            Logx.e(Logx.Module.FILE, "应用中止", "游戏进程运行中", channel.pkg)
            return@mutateConfig ApplyResult(
                false,
                "请先完全退出游戏再执行",
                ApplyStage.VERIFY_ENV,
            )
        }

        if (!LspActivation.active(context, channel.pkg)) {
            return@mutateConfig ApplyResult(
                false,
                "请先在 LSPosed 中启用「异环画质助手」并勾选异环",
                ApplyStage.VERIFY_ENV,
            )
        }

        // ANF 补丁现在由界面上的独立开关控制，这里只做状态提示，不再自动打补丁。
        var anfNote: String? = null
        if (target.anfSr || target.anfFrc) {
            val patchState = AnfPatcher.status(channel.pkg)
            if (patchState.state != AnfPatcher.State.PATCHED) {
                anfNote = "尚未启用 ANF 补丁"
            }
            Logx.i(Logx.Module.FILE, "ANF 补丁状态", patchState.state.name, channel.pkg)
        }
        val dirSnapshot = ops.readConfigDir(dir)
        if (dirSnapshot.error != null) {
            return@mutateConfig ApplyResult(false, dirSnapshot.error, ApplyStage.VERIFY_ENV)
        }
        if (!dirSnapshot.dirExists) {
            Logx.e(Logx.Module.FILE, "应用中止", "配置目录不存在", dir)
            return@mutateConfig ApplyResult(
                false,
                "未检测到游戏文件，请先启动一次游戏",
                ApplyStage.VERIFY_ENV,
            )
        }

        // 读回来的可能是密文，必须先解码；否则 ConfigClassifier.isPlainText() 判否，
        // build* 会退回内置模板，把用户已有的设置全部冲掉。
        val gameRaw = dirSnapshot.content(ConfigSchema.FILE_GAME_USER)
        val deviceRaw = dirSnapshot.content(ConfigSchema.FILE_DEVICE)
        val engineRaw = dirSnapshot.content(ConfigSchema.FILE_ENGINE)
        val existingGame = GameIniCipher.decodeIfNeeded(gameRaw)
        val existingDevice = GameIniCipher.decodeIfNeeded(deviceRaw)
        val existingEngine = GameIniCipher.decodeIfNeeded(engineRaw)
        if ((GameIniCipher.looksEncrypted(gameRaw) && existingGame == null) ||
            (GameIniCipher.looksEncrypted(deviceRaw) && existingDevice == null) ||
            (GameIniCipher.looksEncrypted(engineRaw) && existingEngine == null)
        ) {
            return@mutateConfig ApplyResult(false, "现有游戏配置无法解密", ApplyStage.VERIFY_ENV)
        }
        val (width, height) = screenSize()

        // 机型限制（红魔统一 60 帧）：写盘、校验、diff 都按生效参数来
        val effective = target.copy(
            frameRateLimit = DeviceLimit.applyFrameRateLimit(target.frameRateLimit),
        )

        // 画质页和游戏设置页共用一份 GUS。应用时只覆盖本次在 App 里改过的键，
        // 其余沿用文件现值，避免""（反之同理）。
        val current = ConfigCodec.parseParams(existingGame, existingDevice, existingEngine)
        val changed = (prev?.let { target.diffFrom(it) } ?: emptyList()).map { it.key }.toSet()
        fun <T> pick(key: ParamKey, app: T, file: T): T = if (key in changed) app else file
        val merged = effective.copy(
            npcQuality = pick(ParamKey.NPC_QUALITY, effective.npcQuality, current.npcQuality),
            cameraShake = pick(ParamKey.CAMERA_SHAKE, effective.cameraShake, current.cameraShake),
            damageFloats = pick(ParamKey.DAMAGE_FLOATS, effective.damageFloats, current.damageFloats),
            npcDialogMark = pick(ParamKey.NPC_DIALOG_MARK, effective.npcDialogMark, current.npcDialogMark),
            playerBufferList = pick(ParamKey.PLAYER_BUFFER, effective.playerBufferList, current.playerBufferList),
            monsterBufferList = pick(ParamKey.MONSTER_BUFFER, effective.monsterBufferList, current.monsterBufferList),
            lockDirection = pick(ParamKey.LOCK_DIRECTION, effective.lockDirection, current.lockDirection),
            manualLockButton = pick(ParamKey.MANUAL_LOCK, effective.manualLockButton, current.manualLockButton),
            aimAssist = pick(ParamKey.AIM_ASSIST, effective.aimAssist, current.aimAssist),
            climbOnlyWhenFalling = pick(ParamKey.CLIMB_ONLY_FALLING, effective.climbOnlyWhenFalling, current.climbOnlyWhenFalling),
            joystickMode = pick(ParamKey.JOYSTICK_MODE, effective.joystickMode, current.joystickMode),
            resetCameraOnLock = pick(ParamKey.RESET_CAMERA_LOCK, effective.resetCameraOnLock, current.resetCameraOnLock),
            autoModifyCamera = pick(ParamKey.AUTO_MODIFY_CAMERA, effective.autoModifyCamera, current.autoModifyCamera),
            semiAutoThrottle = pick(ParamKey.SEMI_AUTO_THROTTLE, effective.semiAutoThrottle, current.semiAutoThrottle),
            autoDrivingCamera = pick(ParamKey.AUTO_DRIVING_CAMERA, effective.autoDrivingCamera, current.autoDrivingCamera),
            surroundSound = pick(ParamKey.SURROUND_SOUND, effective.surroundSound, current.surroundSound),
            audioCulture = pick(ParamKey.AUDIO_CULTURE, effective.audioCulture, current.audioCulture),
        )

        val gameContent = ConfigCodec.buildGameUserSettings(existingGame, merged, width, height)
        // 先问游戏「你匹配到的是哪一段」，缺段就补段；否则整份档案都不会执行。
        val deviceProfile = DeviceProfileProbe.probe(channel.logDir)
        val deviceContent = ConfigCodec.buildDeviceProfiles(
            existingDevice,
            effective,
            template = readTemplate(ConfigSchema.FILE_DEVICE),
            requiredProfiles = listOf(deviceProfile ?: DeviceProfileProbe.FALLBACK_PROFILE),
        )
        // 这一段是「分辨率到底会不会生效」的直接证据：段名对不上，写多少条 CVar 都是死的。
        Logx.i(
            Logx.Module.CONFIG,
            "机型段写入",
            "游戏匹配=${deviceProfile ?: "未知"} CVar段数=${ConfigCodec.countCvar(deviceContent, ConfigSchema.KEY_CONTENT_SCALE)}",
            when {
                deviceProfile == null -> "日志里没有匹配结果，只写模板已有段"
                deviceContent.contains("[${deviceProfile}${ConfigSchema.SECTION_DEVICE_SUFFIX}]") -> "已写入"
                else -> "缺失"
            },
            null,
        )
        val engineContent = ConfigCodec.buildEngine(existingEngine, effective)
        val result = writeConfigs(
            channel, merged, deviceProfile, started, onProgress,
            Triple(gameContent, deviceContent, engineContent), initializing = false, anfNote = anfNote,
        )
        if (!result.success) return@mutateConfig result
        val duration = result.durationMs

        val diffSummary = prev?.let { p ->
            merged.diffFrom(p).joinToString(", ") { "${it.key}: ${it.from} -> ${it.to}" }
        } ?: "首次应用"
        Logx.i(Logx.Module.CONFIG, "应用配置", diffSummary, "成功", duration)
        onProgress(ApplyProgress(ApplyStage.DONE, 100, "已完成"))
        result
    }

    private suspend fun writeConfigs(
        channel: Channel,
        expected: GfxParams,
        deviceProfile: String?,
        started: Long,
        onProgress: (ApplyProgress) -> Unit,
        contents: Triple<String, String, String>,
        initializing: Boolean,
        anfNote: String? = null,
    ): ApplyResult {
        val dir = channel.configDir
        // 先构建全部文件，避免在部分落盘之后才开始编码下一个文件。
        val files = listOf(
            ConfigSchema.FILE_GAME_USER to GameIniCipher.encrypt(contents.first),
            ConfigSchema.FILE_DEVICE to GameIniCipher.encrypt(contents.second),
            ConfigSchema.FILE_ENGINE to GameIniCipher.encrypt(contents.third),
        )
        val operation = if (initializing) "initialize" else "apply"
        val backup = ops.backupConfigs(dir).getOrElse {
            Log.w("NteGfxConfig", "pkg=${channel.pkg} operation=$operation stage=backup result=failed")
            return ApplyResult(false, it.message ?: "备份配置失败", ApplyStage.VERIFY_ENV)
        }
        val paths = files.map { (name, _) -> "$dir/$name" }
        val stages = listOf(ApplyStage.WRITE_TEMP, ApplyStage.ATOMIC_REPLACE, ApplyStage.LOCK)
        val percents = if (initializing) listOf(28, 58, 82) else listOf(18, 48, 72)
        var committed = false
        var rollback: FileOpResult? = null
        val outcome = try {
            val failed = files.withIndex().firstNotNullOfOrNull { (index, file) ->
                val (name, content) = file
                onProgress(ApplyProgress(stages[index], percents[index], "写入 $name"))
                val result = ops.writeAtomic(paths[index], content)
                logOp(name, result)
                if (result.success) null else ApplyResult(
                    false,
                    "写入 $name 失败：${result.message}",
                    result.failedStep()?.let { stageOf(it.name) } ?: stages[index],
                )
            }
            failed ?: run {
                onProgress(ApplyProgress(ApplyStage.VERIFY_RESULT, if (initializing) 94 else 90, "校验写入结果"))
                val verify = verify(paths[0], paths[1], paths[2], expected, deviceProfile)
                if (!verify.ok) {
                    ApplyResult(false, "配置校验未通过：${verify.summary()}", ApplyStage.VERIFY_RESULT)
                } else {
                    prepareGsr(channel, expected).fold(
                        onSuccess = {
                            committed = true
                            val baseMessage = if (initializing) "初始化完成" else "配置已写入并锁定"
                            val message = when {
                                it -> "$baseMessage，已关闭 ANF 补丁以启用 GSR"
                                anfNote != null -> "$baseMessage；$anfNote"
                                else -> baseMessage
                            }
                            ApplyResult(true, message, null)
                        },
                        onFailure = { ApplyResult(false, it.message ?: "无法应用 GSR", ApplyStage.VERIFY_ENV) },
                    )
                }
            }
        } finally {
            val result = ops.finishConfigBackup(backup, restore = !committed)
            if (!result.success) logOp(if (committed) "清理配置备份" else "恢复原配置", result)
            if (!committed) rollback = result
        }
        val duration = System.currentTimeMillis() - started
        if (outcome.success) {
            Log.i("NteGfxConfig", "pkg=${channel.pkg} operation=$operation result=committed")
            return outcome.copy(durationMs = duration)
        }

        Log.w(
            "NteGfxConfig",
            "pkg=${channel.pkg} operation=$operation stage=${outcome.failedStage} result=failed restored=${rollback?.success}",
        )
        val recovery = if (rollback?.success == true) "已恢复写入前的配置"
        else "自动恢复未完成，备份保留在 ${backup.backupDir}"
        onProgress(ApplyProgress(ApplyStage.FAILED, 100, recovery))
        return outcome.copy(message = "${outcome.message}；$recovery", durationMs = duration)
    }

    // ------------------------------------------------------------ 恢复

    suspend fun reset(channel: Channel, ownerUid: Int?): ApplyResult = mutateConfig {
        val started = System.currentTimeMillis()
        val root = RootDetector.detect()
        if (!root.granted) {
            return@mutateConfig ApplyResult(false, "Root 权限已失效，请重新授权", ApplyStage.VERIFY_ENV)
        }
        val dir = channel.configDir
        if (!ops.probe(dir).exists) {
            return@mutateConfig ApplyResult(false, "配置目录不存在，无需恢复", ApplyStage.VERIFY_ENV)
        }

        val uid = ownerUid ?: gameUid(channel)
        val files = ops.listFiles(dir).filter { it.endsWith(".ini") }
        Logx.i(Logx.Module.FILE, "一键恢复开始", "文件数=${files.size}")

        // 一键恢复要把 ANF 补丁一并撤掉，否则"恢复"之后游戏还带着被改过的 libUnreal.so。
        var anfNote: String? = null
        if (ops.isProcessRunning(channel.pkg)) {
            return@mutateConfig ApplyResult(false, "请先完全退出游戏再恢复", ApplyStage.VERIFY_ENV)
        }
        AnfPatcher.restore(channel.pkg).fold(
            onSuccess = { anfNote = "ANF 补丁：$it" },
            onFailure = { anfNote = "ANF 补丁未还原（${it.message}）" },
        )
        Logx.i(Logx.Module.FILE, "ANF 还原", anfNote ?: "", channel.pkg)

        if (uid != null) {
            files.forEach { name ->
                val path = "$dir/$name"
                val probe = ops.probe(path)
                if (probe.exists && probe.owner == "root") {
                    val unlocked = ops.unlock(path, uid)
                    logOp("解锁 $name", unlocked)
                }
            }
        }

        var cleared = ops.clearDir(dir)
        logOp("清空目录", cleared)
        var remaining = ops.listFiles(dir)
        // 个别 ROM 会把文件锁在 root 或不给 rm 权限：再解锁一次并重试，别让"恢复"悄悄失败
        if (remaining.isNotEmpty() && uid != null) {
            remaining.forEach { name -> runCatching { ops.unlock("$dir/$name", uid) } }
            cleared = ops.clearDir(dir)
            logOp("清空目录（重试）", cleared)
            remaining = ops.listFiles(dir)
        }
        val success = remaining.isEmpty()
        val duration = System.currentTimeMillis() - started

        if (success) {
            Logx.i(Logx.Module.FILE, "一键恢复完成", "清空 ${files.size} 项", "成功", duration)
            val msg = buildString {
                append("已清除配置文件（${files.size} 项）。请完全退出并重新启动游戏，游戏会自动生成官方默认配置")
                if (anfNote != null) append("；").append(anfNote)
            }
            ApplyResult(true, msg, null, duration)
        } else {
            val detail = "仍有文件未能删除：${remaining.joinToString(", ")}"
            Logx.e(Logx.Module.FILE, "一键恢复失败", detail, null, duration)
            ApplyResult(false, detail, ApplyStage.FAILED, duration)
        }
    }

    // ------------------------------------------------------------ 校验

    /** 回读校验结果：是否通过 + 具体原因（失败时直接展示给用户，不再让人“去查日志”）。 */
    private data class VerifyOutcome(
        val valuesMatch: Boolean,
        val perms: Boolean,
        val issues: List<String>,
    ) {
        val ok: Boolean get() = valuesMatch && perms
        fun summary(): String = issues.take(4).joinToString("；").ifBlank { "未知原因" }
    }

    private fun verify(
        gamePath: String,
        devicePath: String,
        enginePath: String,
        expected: GfxParams,
        deviceProfile: String?,
    ): VerifyOutcome {
        val game = GameIniCipher.decodeIfNeeded(ops.readText(gamePath))
            ?: return VerifyOutcome(false, false, listOf("GameUserSettings.ini 读取失败"))
        val device = GameIniCipher.decodeIfNeeded(ops.readText(devicePath))
            ?: return VerifyOutcome(false, false, listOf("DeviceProfiles.ini 读取失败"))
        val engine = GameIniCipher.decodeIfNeeded(ops.readText(enginePath))
            ?: return VerifyOutcome(false, false, listOf("Engine.ini 读取失败"))
        if (!ConfigClassifier.isPlainText(game)) {
            return VerifyOutcome(false, false, listOf("GameUserSettings.ini 不是明文"))
        }

        val parsed = ConfigCodec.parseParams(game, device, engine)
        val issues = valueIssues(parsed, expected).toMutableList()
        if (deviceProfile != null) {
            val scale = ConfigCodec.readProfileCvar(device, deviceProfile, ConfigSchema.KEY_CONTENT_SCALE)
            val expectedScale = ConfigCodec.trimFloat(expected.renderScale)
            if (scale?.toFloatOrNull() != expectedScale.toFloat()) {
                issues += "机型档案 $deviceProfile 的渲染倍率=${scale ?: "缺失"}，应为 $expectedScale"
            }
        }

        Logx.i(
            Logx.Module.CONFIG,
            "键值回读",
            "倍率=${parsed.renderScale} 帧率=${parsed.frameRateLimit} " +
                "档位=${parsed.qualityPreset} NPC=${parsed.npcQuality} " +
                "距离=${parsed.distView}/${parsed.distFoliage}/${parsed.distMeshLod}/${parsed.distStreaming}" +
                " 密度=${parsed.distFoliageDensity} 角色LOD=${parsed.distSkelLodRadius} " +
                "阴影=${parsed.shadowQuality} 反射=${parsed.reflectionQuality} 光照=${parsed.lightingEffects}",
            if (issues.isEmpty()) "ok" else issues.joinToString("；"),
        )

        val expectedMode = ConfigSchema.LOCK_MODE.toString()
        val lockIssues = listOf(gamePath, devicePath, enginePath).mapNotNull { path ->
            val name = path.substringAfterLast('/')
            val probe = ops.probe(path)
            when {
                !probe.exists -> "$name 不存在"
                probe.owner != "root" -> "$name 属主异常（${probe.owner.ifBlank { "未知" }}）"
                probe.mode != expectedMode -> "$name 权限=${probe.mode}"
                else -> null
            }
        }
        if (issues.isNotEmpty()) Logx.w(Logx.Module.CONFIG, "键值校验不一致", issues.joinToString("；"))
        if (lockIssues.isNotEmpty()) Logx.w(Logx.Module.CONFIG, "权限校验不通过", lockIssues.joinToString("；"))
        return VerifyOutcome(issues.isEmpty(), lockIssues.isEmpty(), issues + lockIssues)
    }

    /** 只比较键值，不涉及文件权限；写文件模式与注入模式共用。 */
    private fun valueIssues(parsed: GfxParams, expected: GfxParams): List<String> = buildList {
        if (parsed.frameRateLimit != expected.frameRateLimit) {
            add("帧率 ${parsed.frameRateLimit} 应为 ${expected.frameRateLimit}")
        }
        if (ParamSpec.screenPercentage(parsed.renderScale) != ParamSpec.screenPercentage(expected.renderScale)) {
            add("渲染精度 ${ParamSpec.screenPercentage(parsed.renderScale)}% 应为 ${ParamSpec.screenPercentage(expected.renderScale)}%")
        }
        if (abs(parsed.sharpen - expected.sharpen) >= 0.01f) add("锐化不一致")
        if (abs(parsed.colorMin - expected.colorMin) >= 0.01f ||
            abs(parsed.colorMid - expected.colorMid) >= 0.01f ||
            abs(parsed.colorMax - expected.colorMax) >= 0.01f
        ) {
            add("色调不一致")
        }
        if (parsed.qualityPreset != expected.qualityPreset) add("画质预设不一致")
        if (parsed.antiAliasing != expected.antiAliasing) add("抗锯齿不一致")
        if (parsed.frameGeneration != expected.frameGeneration) add("帧生成不一致")
        if (parsed.anfSr != expected.anfSr) add("ANF 超分不一致")
        if (parsed.anfFrc != expected.anfFrc) add("ANF 插帧不一致")
        if (parsed.npcQuality != expected.npcQuality) add("交通系统不一致")
        if (parsed.distView != expected.distView) add("视野距离不一致")
        if (parsed.distFoliage != expected.distFoliage) add("植被距离不一致")
        if (parsed.distMeshLod != expected.distMeshLod) add("静态网格 LOD 不一致")
        if (parsed.distStreaming != expected.distStreaming) add("缩放不一致")
        if (parsed.distFoliageDensity != expected.distFoliageDensity) add("植被密度不一致")
        if (parsed.distSkelLodRadius != expected.distSkelLodRadius) add("角色 LOD 半径不一致")
        if (parsed.shadowQuality != expected.shadowQuality) add("阴影质量不一致")
        if (parsed.reflectionQuality != expected.reflectionQuality) add("反射质量不一致")
        if (parsed.lightingEffects != expected.lightingEffects) add("综合光照效果不一致")
        if (expected.qualityPreset < 0) {
            ScalabilityGroup.entries.forEach { group ->
                if (group.of(parsed) != group.of(expected)) add("${group.zhLabel()}分组不一致")
            }
        }
    }

    private fun ScalabilityGroup.zhLabel(): String = when (this) {
        ScalabilityGroup.VIEW_DISTANCE -> "视距"
        ScalabilityGroup.FOLIAGE -> "植被"
        ScalabilityGroup.TEXTURE -> "贴图纹理"
        ScalabilityGroup.SHADING -> "材质"
        ScalabilityGroup.POST_PROCESS -> "后处理"
        ScalabilityGroup.REFLECTION -> "反射"
        ScalabilityGroup.SHADOW -> "阴影"
        ScalabilityGroup.GI -> "全局光照"
        ScalabilityGroup.EFFECTS -> "特效"
        ScalabilityGroup.LANDSCAPE -> "地形"
    }

    // ------------------------------------------------------------ ANF 补丁

    /** 检测到游戏热更、补丁因此失效时置位，由 ViewModel 取走并提示一次。 */
    @Volatile
    private var anfInvalidatedByUpdate = false

    fun consumeAnfInvalidated(): Boolean {
        val value = anfInvalidatedByUpdate
        anfInvalidatedByUpdate = false
        return value
    }

    /**
     * 只读探测 ANF 补丁状态，不改动任何文件。
     *
     * 顺带处理热更：如果库大小和上次记录的差很多，说明游戏更新过了。
     * 此时必须主动清 `chattr +i` —— 锁着的话热更器替换文件会失败，
     * 游戏启动就自己退出（EXIT_SELF，没有 tombstone，用户看到的就是"闪退"）。
     */
    suspend fun anfStatus(channel: Channel): AnfPatcher.Status = withContext(Dispatchers.IO) {
        val st = AnfPatcher.status(channel.pkg)
        val cached = AnfPatcher.cachedLibSize()
        if (cached != null && st.size > 0 && cached != st.size) {
            AnfPatcher.healAfterUpdate(channel.pkg)
            anfInvalidatedByUpdate = true
            Logx.i(
                Logx.Module.FILE,
                "检测到游戏热更，已清理 ANF 锁定",
                "$cached -> ${st.size}",
                channel.pkg,
            )
            AnfPatcher.status(channel.pkg)
        } else {
            st
        }
    }

    /** 打 ANF 补丁。界面上的独立开关调用它。 */
    suspend fun patchAnf(channel: Channel): ApplyResult = withContext(Dispatchers.IO) {
        val started = System.currentTimeMillis()
        if (!RootDetector.detect().granted) {
            return@withContext ApplyResult(false, "Root 权限已失效，请重新授权", ApplyStage.VERIFY_ENV)
        }
        if (ops.isProcessRunning(channel.pkg)) {
            return@withContext ApplyResult(false, "请先完全退出游戏", ApplyStage.VERIFY_ENV)
        }
        val gamePath = "${channel.configDir}/${ConfigSchema.FILE_GAME_USER}"
        val rawSettings = ops.readText(gamePath)
        val settings = GameIniCipher.decodeIfNeeded(rawSettings)
        if (GameIniCipher.looksEncrypted(rawSettings) && settings == null) {
            return@withContext ApplyResult(false, "现有游戏配置无法解密", ApplyStage.VERIFY_ENV)
        }
        val aaMethod = settings?.let { IniDocument.parse(it).get(ConfigSchema.KEY_AA_METHOD, ConfigSchema.SECTION_GAME_USER) }
        if (AaMethod.from(aaMethod) == AaMethod.GSR) {
            return@withContext ApplyResult(false, "ANF 补丁会让 GSR 回退到 TAA，请先应用其它抗锯齿设置", ApplyStage.VERIFY_ENV)
        }
        val r = AnfPatcher.apply(channel.pkg)
        val duration = System.currentTimeMillis() - started
        r.fold(
            onSuccess = {
                Logx.i(Logx.Module.FILE, "ANF 补丁完成", it, "成功", duration)
                ApplyResult(true, "ANF补丁注入成功", null, duration)
            },
            onFailure = {
                Logx.e(Logx.Module.FILE, "ANF 补丁失败", it.message ?: "未知错误", null)
                ApplyResult(false, it.message ?: "补丁失败", ApplyStage.FAILED, duration)
            },
        )
    }

    /** 游戏检测到 ANF 支持时会把 GSR 切换为 TAA，补丁开启时即使关闭超分和插帧也会触发。 */
    private suspend fun prepareGsr(channel: Channel, params: GfxParams): Result<Boolean> {
        if (params.antiAliasing != AaMethod.GSR || AnfPatcher.status(channel.pkg).state != AnfPatcher.State.PATCHED) {
            return Result.success(false)
        }
        if (params.anfSr || params.anfFrc) {
            return Result.failure(IllegalStateException("GSR 与 ANF 补丁冲突，请先关闭 ANF 超分和插帧再应用"))
        }
        val result = restoreAnfPatch(channel)
        return if (result.success) Result.success(true)
        else Result.failure(IllegalStateException("无法启用 GSR，${result.message}"))
    }

    /** 校验并还原 ANF 函数序言，解除游戏库锁定。 */
    suspend fun restoreAnfPatch(channel: Channel): ApplyResult = withContext(Dispatchers.IO) {
        val started = System.currentTimeMillis()
        if (!RootDetector.detect().granted) {
            return@withContext ApplyResult(false, "Root 权限已失效，请重新授权", ApplyStage.VERIFY_ENV)
        }
        if (ops.isProcessRunning(channel.pkg)) {
            return@withContext ApplyResult(false, "请先完全退出游戏", ApplyStage.VERIFY_ENV)
        }
        val r = AnfPatcher.restore(channel.pkg)
        val duration = System.currentTimeMillis() - started
        r.fold(
            onSuccess = {
                Logx.i(Logx.Module.FILE, "ANF 还原完成", it, "成功", duration)
                ApplyResult(true, "已移除ANF补丁", null, duration)
            },
            onFailure = {
                Logx.e(Logx.Module.FILE, "ANF 还原失败", it.message ?: "未知错误", null)
                ApplyResult(false, it.message ?: "还原失败", ApplyStage.FAILED, duration)
            },
        )
    }

    private fun logOp(name: String, result: FileOpResult) {
        result.steps.forEach { step ->
            val level = if (step.ok) Logx.Level.INFO else Logx.Level.ERROR
            val line = "命令=${step.command.take(160)} 退出码=${step.code}"
            when (level) {
                Logx.Level.INFO -> Logx.i(Logx.Module.FILE, "$name · ${step.name}", line, "ok", step.durationMs)
                else -> Logx.e(Logx.Module.FILE, "$name · ${step.name}", line, step.stderr.ifBlank { "failed" }, step.durationMs)
            }
        }
    }

    private fun stageOf(stepName: String): ApplyStage = when {
        stepName.contains("目录") -> ApplyStage.VERIFY_ENV
        stepName.contains("临时") -> ApplyStage.WRITE_TEMP
        stepName.contains("替换") -> ApplyStage.ATOMIC_REPLACE
        stepName.contains("属主") || stepName.contains("权限") -> ApplyStage.LOCK
        else -> ApplyStage.WRITE_TEMP
    }
}
