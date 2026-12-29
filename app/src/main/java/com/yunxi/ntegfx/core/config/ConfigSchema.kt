package com.yunxi.ntegfx.core.config

import com.yunxi.ntegfx.data.ConfigState

/** 仅识别可直接解析的 INI 文本。 */
object ConfigClassifier {

    private val sectionRegex = Regex("""(?m)^[ \t]*\[[^\]]+]""")
    private val entryRegex = Regex("""(?m)^[ \t]*[A-Za-z0-9_.|]+\s*=""")

    fun classify(text: String?): ConfigState {
        if (text.isNullOrBlank()) return ConfigState.NOT_INITIALIZED

        val hasSection = sectionRegex.containsMatchIn(text)
        val hasEntry = entryRegex.containsMatchIn(text)
        if (hasSection && hasEntry) return ConfigState.APPLIED

        return ConfigState.UNKNOWN
    }

    fun isPlainText(text: String?): Boolean = classify(text) == ConfigState.APPLIED

    fun initializationState(game: String?, device: String?, engine: String?): ConfigState = when {
        !isInitialized(game, device, engine) -> ConfigState.NOT_INITIALIZED
        engine?.contains(ConfigSchema.KEY_MARKER) == true -> ConfigState.APPLIED
        else -> ConfigState.ORIGINAL
    }

    /** 三份文件是否都已就位且为明文——这是"已初始化"的唯一判据。 */
    fun isInitialized(gameUser: String?, device: String?, engine: String?): Boolean =
        isPlainText(gameUser) && isPlainText(device) && isPlainText(engine)
}

/**
 * 三份配置文件的真实键位，依据用户提供的 Android.zip 校正。
 *
 * GameUserSettings 的主段是游戏私有的 HTGame 类；Engine 走 RendererSettings；
 * DeviceProfiles 是 156 段 GPU 机型表，同一组 CVar 在每个段重复出现。
 */
object ConfigSchema {
    const val SECTION_GAME_USER = "/Script/HTGame.HTGameUserSettings"
    const val SECTION_ENGINE = "/Script/Engine.RendererSettings"
    const val SECTION_SCALABILITY = "ScalabilityGroups"
    const val SECTION_SETTING = "Setting"

    /** 游戏自读的锐化强度，位于 GameUserSettings.ini 的 [Setting] 段；原值 0.1。 */
    const val KEY_SHARPEN = "Graphics_Sharpen"

    const val KEY_FRAME_RATE = "FrameRateLimit"
    const val KEY_DYNAMIC_RES = "bUseDynamicResolution"
    const val KEY_SCREEN_PERCENT = "ScreenPercentage"
    const val KEY_MOBILE_RES = "MobileRes"
    const val KEY_LARGE_DEVIATION = "r.LargeScreenScaleFactorDeviation"
    const val KEY_RES_X = "ResolutionSizeX"
    const val KEY_RES_Y = "ResolutionSizeY"
    const val KEY_QUALITY = "GraphicQualityLevel"

    /**
     * NPC / 车流密度。驱动 MassCrowd 与 MassTraffic 的生成比例
     * （对应 `HTMassCrowdAudienceSpawnRatioByQuality`），游戏设置里的"交通系统"档位即此键。
     * 它独立于画质预设，不受 `GraphicQualityLevel` 覆盖。
     */
    const val KEY_NPC_QUALITY = "NPCQuality"

    // ------------------------------------------------ 游戏设置（非画质，2026-12-01 实测）
    const val KEY_CAMERA_SHAKE = "bCameraShake"
    const val KEY_DAMAGE_FLOATS = "bOpenDamageFloatsWidget"
    const val KEY_NPC_DIALOG_MARK = "bNpcCanDialogMarkShow"
    const val KEY_PLAYER_BUFFER = "bOpenPlayerBufferList"
    const val KEY_MONSTER_BUFFER = "bOpenMonsterBufferList"
    const val KEY_LOCK_DIRECTION = "LockDirectionCondition"
    const val KEY_MANUAL_LOCK = "bShowManualLockButton"
    const val KEY_AIM_ASSIST = "bEnableAimAssist"
    const val KEY_CLIMB_ONLY_FALLING = "bCanClimbOnlyWhenFallingInCombat"
    const val KEY_JOYSTICK_MODE = "JoyStickMode"
    const val KEY_RESET_CAMERA_LOCK = "bResetCameraWhenLockTarget"
    const val KEY_AUTO_MODIFY_CAMERA = "bAutoModifyCameraWhileRunning"
    const val KEY_SEMI_AUTO_THROTTLE = "bSemiAutoThrottle"
    const val KEY_AUTO_DRIVING_CAMERA = "bAutoDrivingAdjustCamera"
    const val KEY_SURROUND_SOUND = "SurroundSound"
    const val KEY_AUDIO_CULTURE = "AudioCulture"

    // ------------------------------------------------ 内存与纹理
    const val KEY_STREAMING_POOL = "r.Streaming.PoolSize"
    const val KEY_STREAMING_FIXED_POOL = "r.Streaming.UseFixedPoolSize"
    const val KEY_STREAMING_TEMP_MEMORY = "r.Streaming.MaxTempMemoryAllowed"
    const val KEY_STREAMING_SCREEN_SIZE = "r.Streaming.MaxEffectiveScreenSize"
    const val KEY_STREAMING_DROP_MIPS = "r.Streaming.DropMips"
    const val KEY_STREAMING_MIP_BIAS = "r.Streaming.MipBias"

    /** 抗锯齿关闭时要把这两个 CVar 压成 0，只改设置项不一定生效。 */
    const val KEY_AA_CVAR = "r.AntiAliasingMethod"
    const val KEY_MOBILE_AA_CVAR = "r.Mobile.AntiAliasing"
    const val KEY_BRIGHTNESS = "BrightnessSetting"
    const val KEY_AA_METHOD = "MobileAAMethod"

    const val KEY_AFME = "MobileAFME"
    const val KEY_HWFG = "bMobileHWFG"
    const val KEY_MFRC = "bMobileMFRC"
    const val KEY_FSR_FG = "bFSRFrameGeneration"

    const val KEY_CONTENT_SCALE = "r.MobileContentScaleFactor"
    const val KEY_SECONDARY_PERCENT = "r.SecondaryScreenPercentage.GameViewport"
    const val KEY_R_SCREEN_PERCENT = "r.ScreenPercentage"

    const val KEY_COLOR_MIN = "r.Color.Min"
    const val KEY_COLOR_MID = "r.Color.Mid"
    const val KEY_COLOR_MAX = "r.Color.Max"

    /** 防伪标记键：非游戏 CVar，仅用于辨认"本工具生成"的文件。 */
    const val KEY_MARKER = "Slate.PublicConfig"

    // ------------------------------------------------ Lumen（强制开启）

    /** 设备档位里的 Lumen 开关；写入 DeviceProfiles 全部机型段。 */
    const val KEY_USE_MOBILE_LUMEN_SHADER_PLATFORM = "r.Vulkan.UseMobileLumenShaderPlatform"

    /** 工程设置：Vulkan MobileLumen 平台总闸门，位于 Engine.ini 的 AndroidRuntimeSettings 段。 */
    const val SECTION_ANDROID_RUNTIME = "/Script/AndroidRuntimeSettings.AndroidRuntimeSettings"
    const val KEY_SUPPORTS_VULKAN_MOBILE_LUMEN = "bSupportsVulkanMobileLumen"

    /** 游戏设置里的 Lumen 总开关，位于 HTGameUserSettings 段。 */
    const val KEY_B_MOBILE_LUMEN = "bMobileLumen"

    /** 引擎渲染方法：1 = Lumen。 */
    const val KEY_DYNAMIC_GI_METHOD = "r.DynamicGlobalIlluminationMethod"
    const val KEY_REFLECTION_METHOD = "r.ReflectionMethod"

    /** Engine.ini [ConsoleVariables] 中的 Lumen 许可项。 */
    const val KEY_LUMEN_DIFFUSE_INDIRECT_ALLOW = "r.Lumen.DiffuseIndirect.Allow"
    const val KEY_LUMEN_REFLECTIONS_ALLOW = "r.Lumen.Reflections.Allow"
    const val KEY_LUMEN_TRACE_MESH_SDF_ALLOW = "r.Lumen.TraceMeshSDFs.Allow"
    const val KEY_MOBILE_LUMEN_COMPOSITE = "r.MobileLumen.DiffuseIndirectComposite"

    // ------------------------------------------------ ANF（AIFF 插件）

    /** ANF 超分开关，属于 HTGameUserSettings 段。 */
    const val KEY_ANF_SR = "bANFSR"

    /** ANF 插帧开关，属于 HTGameUserSettings 段。 */
    const val KEY_ANF_FRC = "bANFFRC"

    /** ANF 的总闸门 CVar 所在段。游戏自身从不注册它，必须由外部 ini 造出来。 */
    const val SECTION_CONSOLE_VARS = "ConsoleVariables"

    /**
     * `[SystemSettings]` 段的 CVar 在**设备档案之后**应用，可以覆盖 DeviceProfiles 里的值。
     *
     * 这是给 Mali / Immortalis（天玑）机型兜底用的：那些机型的 GPU 名字
     * （如 Immortalis-G925）匹配不到我们 DeviceProfiles 里的任何段，
     * 档案里的分辨率设置根本不会执行；而 `[ConsoleVariables]` 应用得更早，
     * 会被游戏自带档案里的值覆盖回去。实测 `[SystemSettings]` 优先级最高。
     */
    const val SECTION_SYSTEM_SETTINGS = "SystemSettings"

    /** 缺失时 SupportSR() 恒返回 0，UI 选项不会出现。 */
    const val KEY_AIFF_ALLOWED = "r.AIFF.Runtime.Allowed"

    /** 缺失时 ApplyANFSR() 会提前返回并把 bANFSR 写回 False。 */
    const val KEY_AIFF_ENABLED = "r.AIFF.Enabled"

    /**
     * ANF 插帧的实际开关。游戏设置里「ANF 插帧」那一行读的就是它
     * （不是 bANFFRC），以前没写这个键，所以插帧开关在游戏里没有对应效果。
     */
    const val KEY_AIFF_FRC_ENABLE = "r.AIFF.FRC.Enable"

    /** 全局渲染分辨率百分比。写进 [SECTION_CONSOLE_VARS] 作为设备档案之外的兜底。 */
    const val KEY_R_SCREEN_PERCENT_GLOBAL = "r.ScreenPercentage"

    /** 同上，作用于 GameViewport 的次级百分比。 */
    const val KEY_R_SECONDARY_PERCENT_GLOBAL = "r.SecondaryScreenPercentage.GameViewport"

    // ------------------------------------------------------------ 距离增强
    // 这 6 个 CVar 游戏自己不管（不在它的画质设置里），所以写进
    // [SECTION_CONSOLE_VARS] 能留下来。实测中等档常驻内存 +2.2 GB。

    /** 视野距离：整体缩放每个物体的最大绘制距离。 */
    const val KEY_R_VIEW_DISTANCE = "r.ViewDistanceScale"

    /** 植被 LOD 切换距离，越大远处树保持高模越久。 */
    const val KEY_FOLIAGE_LOD = "foliage.LODDistanceScale"

    /** 草地剔除距离，越大草地铺得越远。 */
    const val KEY_GRASS_CULL = "grass.CullDistanceScale"

    /** 静态网格 LOD 选择距离，**越小越清晰**。 */
    const val KEY_STATIC_MESH_LOD = "r.StaticMeshLODDistanceScale"

    /** World Partition 的 HLOD 加载范围，越大远景建筑越晚变糊。 */
    const val KEY_HLOD_RANGE = "wp.Runtime.HLODLoadingRangeScale"

    /** World Partition 的网格加载范围，越大周围预加载的 cell 越多。 */
    const val KEY_GRID_RANGE = "wp.Runtime.GridLoadingRangeScale"

    // ------------------------------------------------------------ 阴影质量（0 关 / 1 低 / 2 中 / 3 高）
    const val KEY_SHADOW_MAX_RESOLUTION = "r.Shadow.MaxResolution"
    const val KEY_SHADOW_MAX_CSM_RESOLUTION = "r.Shadow.MaxCSMResolution"
    const val KEY_SHADOW_DISTANCE_SCALE = "r.Shadow.DistanceScale"
    const val KEY_SHADOW_RADIUS_THRESHOLD = "r.Shadow.RadiusThreshold"

    // ------------------------------------------------------------ 反射质量（0 关 / 1 低 / 2 中 / 3 高）
    const val KEY_SSR_QUALITY = "r.SSR.Quality"
    const val KEY_SSGI_QUALITY = "r.SSGI.Quality"
    const val KEY_REFLECTION_CAPTURE_RES = "r.ReflectionCaptureResolution"

    /**
     * SSR 允许出反射的最大粗糙度。官方工程设置是 0.4，意味着只有很光滑的表面才有屏幕空间反射；
     * 提到 0.7~1.0 后路面、墙面、植物等粗糙表面都会出现反射，这是「反射太弱」的主因。
     */
    const val KEY_SSR_MAX_ROUGHNESS = "r.SSR.MaxRoughness"

    /** 反射去噪器重建采样数。默认 8，越大反射越干净、抖动越少，代价是 GPU 开销。 */
    const val KEY_REFLECTION_DENOISER_SAMPLES = "r.Reflections.Denoiser.ReconstructionSamples"

    /** SSR 的可变速率着色等级。默认 2（按屏幕区域降采样），0=全分辨率，反射边缘不发糊。 */
    const val KEY_VRS_SSR = "r.VRS.SSR"

    /** 天空光反射立方图分辨率。官方 128，越大金属/水面上的环境反射越清晰。 */
    const val KEY_SKYLIGHT_CUBEMAP_RES = "r.SkyLight.CubemapMaxResolution"

    const val FILE_GAME_USER = "GameUserSettings.ini"
    const val FILE_DEVICE = "DeviceProfiles.ini"
    const val FILE_ENGINE = "Engine.ini"

    /**
     * DeviceProfiles.ini 的段名固定是 `<ProfileName> DeviceProfile`。
     *
     * 游戏日志里打印的是不带后缀的 ProfileName（`Selected Device Profile: [Android_Mali_G9xx]`），
     * 补段时必须自己拼上这个后缀。
     */
    const val SECTION_DEVICE_SUFFIX = " DeviceProfile"

    /**
     * 只读锁定的目标权限。
     *
     * 必须是 444 而非 400：文件属主被改为 root 后，游戏进程以自身 UID 运行属于 other，
     * 400 会让游戏连读取都失败（配置不生效）。444 允许所有人读、仅 root 可写，
     * 既保证游戏能加载配置，又阻止其退出时回写。
     */
    const val LOCK_MODE = 444

    /** DeviceProfiles 中需要全量同步的三组 CVar。 */
    val DEVICE_CVARS = listOf(KEY_CONTENT_SCALE, KEY_LARGE_DEVIATION, KEY_R_SCREEN_PERCENT)

    /**
     * 本作 libUnreal.so 中查不到的 CVar。
     * 原模板把它们写进了 DeviceProfiles 的每个机型段，实际不会生效，
     * 应用时会从已有文件里剔除，避免继续发送无效配置。
     */
    val DEVICE_DEAD_CVARS = listOf(
        "r.Shadow.PerObjectShadowMapResolution",
        "r.TextureQuality",
        "r.MaxTextureResolution",
        "r.Mobile.EnableHighQualityMaterials",
        "sg.Mobile.EnableHighQualityMaterials",
        "r.imp.SSMbScaleLod0",
        "r.imp.SSMbScaleLod1",
    )
}
