package com.yunxi.ntegfx.ui.text

import com.yunxi.ntegfx.data.AzurRegion
import com.yunxi.ntegfx.data.Channel
import com.yunxi.ntegfx.data.ConfigState
import com.yunxi.ntegfx.data.RenderScaleStatus
import com.yunxi.ntegfx.data.PetitRegion
import com.yunxi.ntegfx.data.ParamDiff
import com.yunxi.ntegfx.data.ParamKey

/** 规格 7.2：关键文案双语对照。 */
class UiStrings(val english: Boolean) {

    private fun t(zh: String, en: String): String = if (english) en else zh

    // 通用
    val appName get() = t("异环画质助手", "NTE Graphics Assistant")
    val confirm get() = t("确认", "Confirm")
    val cancel get() = t("取消", "Cancel")
    val close get() = t("关闭", "Close")
    val gotIt get() = t("已读", "Got it")
    val continueText get() = t("继续", "Continue")
    val next get() = t("下一步", "Next")
    val diagnosticFeedbackTitle get() = t("问题反馈", "Report an issue")
    val diagnosticFeedbackHint get() = t(
        "请描述问题。下一步开始抓取完整诊断日志，停止后导出到本机。",
        "Describe the issue. Next starts full diagnostic recording. Stop to export a local package.",
    )
    val diagnosticStop get() = t("停止并导出", "Stop and export")
    val diagnosticExporting get() = t("正在导出诊断包…", "Exporting diagnostics…")
    val diagnosticStartFailed get() = t("无法开始抓取日志", "Could not start recording logs")
    val back get() = t("返回", "Back")
    val loading get() = t("正在检测…", "Checking…")
    val notConfigured get() = t("暂未开放", "Not available yet")
    val unknown get() = t("未知", "Unknown")

    // 导航
    val tabHome get() = t("主页", "Home")
    val tabConfig get() = t("配置", "Config")
    val tabGameSettings get() = t("游戏设置", "Game")
    val tabSettings get() = t("设置", "Settings")

    // 主页
    val rootGrantedWith: (String) -> String = { manager ->
        if (english) "$manager authorized" else "$manager 已授权"
    }
    val rootNotGranted get() = t("未获得 Root 权限", "Root access not granted")
    fun rootAndLspGranted(manager: String): String =
        t("$manager＆LSPosed已授权", "$manager & LSPosed authorized")
    val lspNotGranted get() = t("LSPosed未授权", "LSPosed not authorized")
    fun rootAndLspNotGranted(manager: String): String =
        t("$manager＆LSPosed未授权", "$manager & LSPosed not authorized")
    val rootNotGrantedLspOk get() = t("Root未授权", "Root not authorized")
    val lspEnableHint get() = t(
        "请在 LSPosed 中启用「异环画质助手」并勾选当前游戏作用域",
        "Enable the module in LSPosed and check the current game's scope",
    )
    val rootGrantHint get() = t("请授予 Root 权限", "Grant Root access")
    val rootAndLspHint get() = t(
        "请授予 Root 权限，并在 LSPosed 中启用模块、勾选当前游戏作用域",
        "Grant Root access, then enable the module in LSPosed and check the current game's scope",
    )
    val rootInstalledNotGranted: (String) -> String = { manager ->
        if (english) "$manager installed, access not granted" else "已安装 $manager，但未授予本应用权限"
    }
    val goAuthorize get() = t("去授权", "Authorize")
    val tapToRecheck get() = t("点击状态卡可重新检测", "Tap the status card to check again")
    val selinuxLabel get() = t("SELinux", "SELinux")
    val kernelLabel get() = t("内核版本", "Kernel")
    val abiLabel get() = t("架构", "ABI")
    val rootManagerLabel get() = t("Root 管理器", "Root manager")
    val deviceAndGame get() = t("设备与游戏", "Device & game")
    val deviceInfo get() = t("设备信息", "Device")
    val authorizationStatus get() = t("授权状态", "Authorization")
    val gameInfo get() = t("游戏信息", "Game")
    val systemInfo get() = t("系统", "System")
    val androidVersion get() = t("安卓版本", "Android")
    val deviceModel get() = t("设备型号", "Model")
    val processorLabel get() = t("处理器", "Processor")
    val memoryLabel get() = t("内存", "Memory")
    val screenLabel get() = t("屏幕", "Display")
    val gameVersion get() = t("游戏版本", "Game version")
    val currentChannel get() = t("当前区服", "Server")
    val configStatus get() = t("安装状态", "Install state")
    val notInstalled get() = t("未安装", "Not installed")
    val installed get() = t("已安装", "Installed")
    val userGuide get() = t("原神启动", "Documentation")

    // 状态
    val stateOriginal get() = t("当前为游戏默认配置", "Game defaults")
    val stateApplied get() = t("已写入", "Config saved")
    val recheckRenderScale get() = t("重新验证倍率", "Recheck render scale")
    fun renderScaleStatus(status: RenderScaleStatus): String = when (status) {
        RenderScaleStatus.PENDING -> t("已写入，启动游戏后验证", "Config saved. Start the game to verify.")
        RenderScaleStatus.PROFILE_MISSING -> t("游戏选中的档案缺少倍率配置，请重新应用", "The selected game profile has no scale. Reapply settings.")
        RenderScaleStatus.MISMATCH -> t("倍率与配置不符", "Render scale does not match the config.")
        RenderScaleStatus.VERIFIED -> t("游戏已下发目标倍率", "The game applied the requested scale.")
    }
    val stateUnknown get() = t("1", "Unexpected format")
    val stateNoRoot get() = t("需要 Root 权限", "Root required")
    val emptyHint get() = t("未检测到相关文件，请检查权限或隐藏状态", "No config found. Launch the game once first.")

    // 初始化
    val initTitle get() = t("未初始化", "Not initialized")
    val initBody get() = t(
        "首次使用软件或更新游戏后需要重新初始化配置，初始化过后才可正常使用",
        "Re-initialize after first install or a game update. The app works only after initialization.",
    )
    val initAction get() = t("初始化配置", "Initialize")
    val initConfirmTitle get() = t("开始初始化？", "Initialize now?")
    val initConfirmBody get() = t(
        "将对游戏配置文件进行处理。",
        "GameUserSettings.ini, DeviceProfiles.ini and Engine.ini will be written and locked read-only. Existing plain-text configs will not be overwritten.",
    )
    val initDone get() = t("初始化完成", "Initialized. Configs written and locked.")
    val rewriteConfig get() = t("重新初始化", "Re-initialize")
    val initHintHome get() = t("尚未初始化，前往配置页完成初始化后使用", "Not initialized yet. Go to Config to initialize.")
    val initRequired get() = t("完成初始化后才能调整参数", "Initialize before adjusting parameters")

    // 配置页
    val configTitle get() = t("配置", "Config")
    val serverPicker get() = t("选择区服", "Select server")
    val nteGame get() = t("异环", "Neverness to Everness")
    val inUse get() = t("当前使用", "In use")
    val notInstalledCannotSelect get() = t("当前区服未安装，无法选择", "This server is not installed")
    val serverHelp get() = t(
        "如需补充其他区服，请加群提供信息给开发者。",
        "To add another server, join the group and send the details to the developer.",
    )
    val groupPerformance get() = t("性能", "Performance")
    val groupGraphics get() = t("画质", "Graphics")
    val groupRenderPerf get() = t("渲染与性能", "Rendering & performance")
    val groupPictureStyle get() = t("画面风格", "Picture style")
    val groupAdvancedGraphics get() = t("高级参数", "Advanced graphics")

    // ---------------------------------------------------------------- 距离增强
    val groupDistance get() = t("距离增强", "Draw distance")
    val distView get() = t("视野距离", "View distance")
    val distFoliage get() = t("植被距离", "Foliage distance")
    val distMeshLod get() = t("静态网格 LOD", "Static mesh LOD")
    val distStreaming get() = t("缩放", "Streaming")
    val distFoliageDensity get() = t("植被密度", "Foliage density (Test)")
    val distSkelLodRadius get() = t("角色 LOD 半径", "Skeletal LOD radius")

    /** 距离增强的六档名称，0 档复用 [off]；后两档风险较高，名称带「谨慎」提示。 */
    fun distanceLevelName(level: Int): String = when (level) {
        1 -> t("低", "Low")
        2 -> t("中", "Medium")
        3 -> t("高", "High")
        4 -> t("极致（谨慎）", "Extreme (caution)")
        5 -> t("极限（谨慎）", "Max (caution)")
        else -> off
    }
    // ---------------------------------------------------------------- 内存与纹理
    val groupMemory get() = t("内存与纹理", "Memory & textures")
    val streamingPool get() = t("纹理池上限", "Texture pool cap")
    val streamingMipBias get() = t("纹理 Mip 偏移", "Texture mip bias")
    val streamingDropMips get() = t("Mip 超限降级", "Mip drop on overflow")

    fun streamingPoolName(mb: Int): String =
        if (mb <= 0) t("默认", "Default") else "$mb MB"

    fun streamingMipBiasName(bias: Int): String = when (bias) {
        1 -> "+1"
        2 -> "+2"
        else -> t("默认", "Default")
    }

    val streamingPoolHelp get() = t(
        "固定纹理流送池上限（r.Streaming.PoolSize），同时把单次流送临时内存压到 32 MB、" +
            "纹理分辨率上限 1920、超限时允许降级 mip。16 GB 机型的高画质建议 2048 或 3072 MB；" +
            "4096/6144 MB 只建议在确认系统内存充足时使用，选默认则不接管，完全沿用游戏。",
        "Caps the texture streaming pool (r.Streaming.PoolSize), lowers temporary streaming memory to 32 MB, " +
            "caps effective texture screen size at 1920 and allows dropping mips under pressure. " +
            "On a 16 GB device use 2048 or 3072 MB for high quality; Default leaves the game untouched.",
    )
    val streamingMipBiasHelp get() = t(
        "全局纹理 mip 偏移。+1 相当于纹理分辨率降一级（约一半），+2 更省内存但更糊；" +
            "高画质 16 GB 机型建议先用默认，只有仍然闪退再往上加。",
        "Global texture mip bias. +1 halves texture resolution, +2 saves more memory but looks softer. " +
            "For high quality on 16 GB keep Default first and raise only if crashes persist.",
    )
    val streamingDropMipsHelp get() = t(
        "对应 r.Streaming.DropMips：纹理流送超限时允许引擎自动降低 mip，而不是继续向系统申请内存。" +
            "开启后贴图可能瞬时变糊，但能明显降低被系统杀进程的概率；高画质 16 GB 建议保持开启。",
        "Maps to r.Streaming.DropMips: when texture streaming exceeds the budget, let the engine drop mips " +
            "instead of requesting more memory. Textures may briefly blur, but it greatly reduces the chance of " +
            "being killed by the system. Keep it on for high quality on 16 GB.",
    )

    val frameRate get() = t("帧率设置", "Frame rate")
    val renderResolution get() = t("渲染精度", "Render precision")
    val supersample get() = t("超采样倍率", "Supersampling scale")
    val frameGeneration get() = t("帧生成", "Frame generation")
    val frameGenerationHint get() = t("同时控制 MEMC、硬件帧生成与 FSR 帧生成", "Controls MEMC, hardware frame generation and FSR together")
    val anfPatch get() = t("ANF 补丁", "ANF patch")
    val anfPatchNote get() = t("测试功能，部分设备无法使用。", "Test feature; may not work on some devices.")
    val anfPatchUpdateWarn get() = t(
        "游戏热更前请先关闭补丁，否则可能更新失败闪退",
        "Turn the patch off before a game hotfix, or the update may fail",
    )
    val anfPatchRequired get() = t("ANF补丁未注入，请注入后使用", "Inject the ANF patch first")
    val anfPatchMissing get() = t("未找到游戏库", "library not found")
    val anfPatchUnsupported get() = t("该版本不支持", "unsupported build")
    val anfPatchUnknown get() = t("状态未知", "unknown state")
    val anfSr get() = t("ANF 超分", "ANF super resolution")
    val anfSrHint get() = t("开启时游戏会自动关闭 ANF 插帧", "Requires the ANF patch; the game disables ANF frame generation while it is on")
    val anfFrc get() = t("ANF 插帧", "ANF frame generation")
    val npcQuality get() = t("交通系统", "Traffic / NPC density")

    // ------------------------------------------------------------ 游戏设置（非画质）
    val gameSettingsTitle get() = t("游戏设置", "Game settings")
    val gameSettingsWarning get() = t(
        "当前功能正在测试，受限于测试环境不同，部分功能可能失效或出现意料之外的效果，如需还原，请使用配置页的“清除修改”功能",
        "This feature is under test. Results may vary or fail on different devices. To restore, use \"Clear changes\" on the Config tab.",
    )
    val controlSystemSection get() = t("系统功能", "System")
    val controlOperationSection get() = t("锁定与操作", "Lock & controls")
    val controlCameraSection get() = t("相机与载具", "Camera & vehicle")
    val soundSection get() = t("声音", "Audio")
    val otherSection get() = t("其他", "Other")
    val accountSection get() = t("账号", "Account")

    val cameraShake get() = t("屏幕抖动", "Camera shake")
    val damageFloats get() = t("伤害显示", "Damage numbers")
    val npcDialogMark get() = t("对话头顶标识", "Dialogue marker")
    val playerBufferList get() = t("角色状态栏", "Player status bar")
    val monsterBufferList get() = t("怪物状态栏", "Monster status bar")
    val lockDirection get() = t("锁定方式", "Lock mode")
    val manualLockButton get() = t("手动锁定", "Manual lock")
    val aimAssist get() = t("辅助瞄准", "Aim assist")
    val climbOnlyWhenFalling get() = t("战斗跳跃攀爬", "Combat jump climb")
    val joystickMode get() = t("摇杆模式", "Joystick mode")
    val resetCameraOnLock get() = t("按下锁定镜头回正", "Recenter on lock")
    val autoModifyCamera get() = t("移动镜头修正", "Auto camera correction")
    val semiAutoThrottle get() = t("长按保持油门", "Hold throttle")
    val autoDrivingCamera get() = t("自动驾驶回正相机", "Auto-drive camera")
    val surroundSound get() = t("输出模式", "Output mode")
    val audioCulture get() = t("语音语言", "Voice language")

    fun lockDirectionName(value: String): String = when (value) {
        "LockType_JoystickAngle" -> t("操作杆朝向优先", "Joystick direction")
        "LockType_Angle" -> t("角度优先", "Angle")
        "LockType_Distance" -> t("距离优先", "Distance")
        else -> t("智能锁定", "Smart lock")
    }

    fun joystickModeName(value: String): String =
        if (value == "Fixed") t("固定摇杆", "Fixed") else t("自由摇杆", "Free")

    fun surroundSoundName(value: Int): String =
        if (value == 1) t("杜比全景声", "Dolby Atmos") else t("耳机", "Headphones")

    fun audioCultureName(value: String): String = when (value) {
        "ja" -> t("日语", "Japanese")
        "en" -> t("英语", "English")
        else -> t("中文", "Chinese")
    }
    val sharpen get() = t("画面锐化", "Sharpening")
    val tonePreset get() = t("色调预设", "Tone preset")
    val tonePresetHelp get() = t(
        "标准为游戏原版曲线；柔和抬升黑位、画面更平更亮；高对比压暗中间调、画面更通透；亮调整体提亮；暗调接近电影调色。",
        "Applies a combination of the shadow, midtone and highlight anchors at once. Standard is the game's original curve. You can still fine-tune each anchor afterwards; the preset then shows as Custom.",
    )
    val tonePresetCustom get() = t("自定义", "Custom")
    val colorMid get() = t("中间调", "Midtones")
    val colorMin get() = t("暗部", "Shadows")
    val colorHigh get() = t("高光", "Highlights")
    val pictureBrightness get() = t("画面亮度", "Picture brightness")
    val toneMapping get() = t("色调映射", "Tone mapping")
    val brightnessHint get() = t("本项不修改游戏内亮度设置", "Does not change the in-game brightness setting")
    val confirmChanges get() = t("确认修改", "Confirm changes")
    val noChanges get() = t("暂无修改", "No changes")
    val applyChanges get() = t("应用修改", "Apply")
    val launchGame get() = t("启动游戏", "Launch")
    val launchGameHint get() = t("先应用修改后才能启动", "Apply first to launch")
    val restoreDefaults get() = t("清除修改", "Clear changes")
    val custom get() = t("自定义", "Custom")
    val on get() = t("开", "On")
    val off get() = t("关", "Off")
    val native get() = t("原生 1.0×", "Native 1.0×")
    val hd get() = t("高清 2.0×（推荐）", "HD 2.0× (default)")
    val supersampleDefault get() = t("超采样 3.5×", "Supersample 3.5×")
    val highScaleWarning get() = t("更高倍率将显著增加 GPU 负载与发热", "Higher scale significantly increases GPU load and heat")
    val renderScaleRange get() = t("范围 1.0–4.0，步进 0.1", "Range 1.0–4.0, step 0.1")

    // 游戏设置
    val groupQualityTier get() = t("画质档位", "Quality tiers")
    val qualityPreset get() = t("画质预设", "Quality preset")
    val qualityPresetHelp get() = t(
        "游戏自身的画质预设档位，从低到高共五档：性能、流畅、平衡、极致、原画。切换后等同于在游戏「设置」页选择对应的整体档位。",
        "The game's overall quality preset, five levels from Performance to Original. Switching it drives material, foliage, view distance and post processing together, equivalent to the in-game graphics preset.",
    )
    val antiAliasing get() = t("抗锯齿", "Anti-aliasing")

    fun aaMethodName(method: com.yunxi.ntegfx.data.AaMethod): String = when (method) {
        com.yunxi.ntegfx.data.AaMethod.OFF -> t("关闭", "Off")
        com.yunxi.ntegfx.data.AaMethod.GSR -> "GSR"
        com.yunxi.ntegfx.data.AaMethod.TAA -> "TAA"
    }
    val antiAliasingHelp get() = t(
        "画面边缘抗锯齿算法。GSR 为高通 Game Super Resolution，边缘更锐利、GPU 开销略低；TAA 为时间抗锯齿，运动画面更平滑，但快速转向时可能出现轻微拖影。",
        "Edge anti-aliasing algorithm. GSR is Qualcomm Game Super Resolution: sharper edges at slightly lower GPU cost. TAA is temporal anti-aliasing: smoother in motion, with slight ghosting on fast turns.",
    )
    val comingSoon get() = t("敬请期待", "Coming soon")
    /** 暂时置灰、点了只提示的测试项统一文案。 */
    val testingLocked get() = t("正在测试中，暂不开放", "In testing, not available yet")

    // ------------------------------------------------------------ 阴影 / 反射 / 综合光照
    val shadowQuality get() = t("阴影质量（测试）", "Shadow quality (Test)")
    val reflectionQuality get() = t("反射质量（测试）", "Reflection quality (Test)")
    val lightingEffects get() = t("综合光照效果", "Lighting effects (Test)")

    /** 阴影/反射统一的四档名：0=关，1=低，2=中，3=高。 */
    fun qualityTierName(level: Int): String = when (level) {
        1 -> t("低", "Low")
        2 -> t("中", "Medium")
        3 -> t("高", "High")
        else -> t("关", "Off")
    }

    val shadowQualityHelp get() = t(
        "分四档：关=不修改，完全跟随游戏；低/中/高三档都高于官方默认值（官方：分辨率 1024、阴影距离 1.0、剔除阈值 0.01），逐级提高阴影分辨率（最大/CSM）和阴影距离、降低剔除阈值。级联数与过渡系数在引擎里已到上限，所有档位数值一样，因此不单独控制。",
        "Four levels. Off leaves the game untouched; Low/Medium/High are all higher than the game's default (defaults: 1024 resolution, 1.0 distance, 0.01 radius threshold), raising shadow map resolution (max/CSM) and shadow distance while lowering the radius threshold. Cascade count and transition scale are already at the engine cap, so they are not exposed.",
    )
    val reflectionQualityHelp get() = t(
        "分四档：关=不修改；低/中/高三档全部高于官方最高档（官方：SSR 质量 1、允许出反射的粗糙度 0.4、反射捕获 128、天空光反射 128、去噪采样 8）。核心是把 SSR 的粗糙度阈值提到 0.7/0.85/1.0，让路面、墙面、植被等粗糙表面也有屏幕空间反射，同时逐级提高 SSR/SSGI 质量、反射捕获分辨率、天空光反射清晰度与去噪采样，并关掉 SSR 的可变速率降采样。代价是 GPU 开销，高档对帧率影响明显。",
        "Four levels. Off leaves the game untouched; Low/Medium/High are all above the game's highest preset (SSR quality 1, SSR max roughness 0.4, reflection capture 128, sky light cubemap 128, denoiser samples 8). The key change is raising the SSR roughness limit to 0.7/0.85/1.0 so rough surfaces like roads, walls and foliage also reflect, plus higher SSR/SSGI quality, reflection capture resolution, sky reflection sharpness and denoiser samples, with SSR variable-rate shading disabled. Costs GPU time; High has a clear frame-rate impact.",
    )
    val lightingEffectsHelp get() = t(
        "把全局光照、间接光、天空/大气、云雾、光照函数、泛光/色调等统一成一组「中等质量」预设。开=一次性写入这组参数；关=不修改，保持游戏原设置。本身不再分级。",
        "Bundles GI, indirect lighting, sky/atmosphere, volumetric fog/clouds, light functions and bloom/tone mapping into one medium-quality preset. On applies the whole set once; Off leaves the game untouched. No sub-levels.",
    )

    fun qualityPresetName(level: Int): String = when (level) {
        -1 -> t("自定义", "Custom")
        0 -> t("性能", "Performance")
        1 -> t("流畅", "Smooth")
        2 -> t("平衡", "Balanced")
        3 -> t("极致", "Extreme")
        else -> t("原画", "Original")
    }

    /** NPC / 车流密度档位名，与游戏内单项设置的五档一致。 */
    fun npcQualityName(level: Int): String = when (level) {
        0 -> t("极低", "Lowest")
        1 -> t("低", "Low")
        2 -> t("中", "Medium")
        3 -> t("高", "High")
        else -> t("极致", "Highest")
    }

    /** 自定义档位下每个 sg.* 分组的名称。 */
    fun sgLevelName(level: Int): String = npcQualityName(level)

    fun sgGroupName(group: com.yunxi.ntegfx.data.ScalabilityGroup): String = when (group) {
        com.yunxi.ntegfx.data.ScalabilityGroup.VIEW_DISTANCE -> t("视距", "View distance")
        com.yunxi.ntegfx.data.ScalabilityGroup.FOLIAGE -> t("植被", "Foliage")
        com.yunxi.ntegfx.data.ScalabilityGroup.TEXTURE -> t("贴图纹理", "Textures")
        com.yunxi.ntegfx.data.ScalabilityGroup.SHADING -> t("材质", "Shading")
        com.yunxi.ntegfx.data.ScalabilityGroup.POST_PROCESS -> t("后处理", "Post processing")
        com.yunxi.ntegfx.data.ScalabilityGroup.REFLECTION -> t("反射", "Reflections")
        com.yunxi.ntegfx.data.ScalabilityGroup.SHADOW -> t("阴影", "Shadows")
        com.yunxi.ntegfx.data.ScalabilityGroup.GI -> t("全局光照", "Global illumination")
        com.yunxi.ntegfx.data.ScalabilityGroup.EFFECTS -> t("特效", "Effects")
        com.yunxi.ntegfx.data.ScalabilityGroup.LANDSCAPE -> t("地形", "Landscape")
    }

    val customQuality get() = t("自定义", "Custom")
    val sgLevelSuffix get() = t("档", "level")

    fun tonePresetName(preset: com.yunxi.ntegfx.data.TonePreset?): String = when (preset) {
        com.yunxi.ntegfx.data.TonePreset.STANDARD -> t("标准", "Standard")
        com.yunxi.ntegfx.data.TonePreset.SOFT -> t("柔和", "Soft")
        com.yunxi.ntegfx.data.TonePreset.PUNCHY -> t("高对比", "Contrast")
        com.yunxi.ntegfx.data.TonePreset.BRIGHT -> t("亮调（测试）", "Bright")
        com.yunxi.ntegfx.data.TonePreset.CINEMATIC -> t("暗调（测试）", "Cinematic")
        null -> tonePresetCustom
    }

    // 应用确认
    val confirmApplyTitle get() = t("确认应用以下修改？", "Apply these changes?")
    val confirmApplyCountdown get() = t("%d 秒后可确认", "Available in %ds")
    val doNotAskAgain get() = t("不再提示", "Don't ask again")
    val applying get() = t("正在应用…", "Applying…")
    val applySuccess get() = t("应用成功，请启动游戏", "Applied and locked")
    val applyFailed get() = t("应用失败", "Apply failed")
    val undoChangesTitle get() = t("有 %d 项修改尚未应用，是否放弃？", "%d unapplied changes. Discard them?")
    val unsavedTitle get() = t("尚未应用的修改", "Unapplied changes")
    val discard get() = t("放弃", "Discard")
    val keepEditing get() = t("继续编辑", "Keep editing")

    // 恢复
    val resetRunning get() = t("正在清除…", "Clearing…")

    // 阶段
    fun stage(stage: com.yunxi.ntegfx.data.ApplyStage): String = when (stage) {
        com.yunxi.ntegfx.data.ApplyStage.VERIFY_ENV -> t("校验中", "Verifying environment")
        com.yunxi.ntegfx.data.ApplyStage.WRITE_TEMP -> t("加载中", "Writing temp file")
        com.yunxi.ntegfx.data.ApplyStage.ATOMIC_REPLACE -> t("执行中", "Replacing atomically")
        com.yunxi.ntegfx.data.ApplyStage.LOCK -> t("已确认", "Locking read-only")
        com.yunxi.ntegfx.data.ApplyStage.VERIFY_RESULT -> t("校验写入", "Verifying files")
        com.yunxi.ntegfx.data.ApplyStage.DONE -> t("完成", "Done")
        com.yunxi.ntegfx.data.ApplyStage.FAILED -> t("失败", "Failed")
        com.yunxi.ntegfx.data.ApplyStage.IDLE -> t("待机", "Idle")
    }

    // 设置
    val appearance get() = t("外观", "Appearance")
    val themeStyle get() = t("主题风格", "Theme style")
    val themeAurora get() = t("极光", "Aurora")
    val accentColor get() = t("强调色", "Accent color")
    val accentDefault get() = t("默认", "Default")
    val accentBlue get() = t("湛蓝", "Blue")
    val accentGreen get() = t("翠绿", "Green")
    val accentOrange get() = t("暖橙", "Orange")
    val darkMode get() = t("明暗模式", "Appearance mode")
    val followSystem get() = t("跟随系统", "Follow system")
    val light get() = t("浅色", "Light")
    val dark get() = t("深色", "Dark")
    val dynamicColor get() = t("动态取色", "Dynamic color")
    val dynamicColorHint get() = t("仅 MD3 主题在 Android 12 及以上可用", "MD3 only, Android 12+")
    val iconChoice get() = t("图标选择", "App icon")
    val iconA get() = t("图标 A", "Icon A")
    val iconB get() = t("图标 B", "Icon B")
    val iconChangeFailed get() = t("图标切换失败，请重试", "Couldn't change the icon. Try again.")
    val language get() = t("语言", "Language")
    val simplifiedChinese get() = t("简体中文", "简体中文")
    val englishLabel get() = t("English", "English")
    val announcement get() = t("软件公告", "Announcements")
    val announcementLoading get() = t("正在获取公告…", "Loading announcement…")
    val announcementEmpty get() = t("暂无公告", "No announcements")
    val announcementFailed get() = t("公告获取失败", "Failed to load announcement")
    val announcementRetry get() = t("点击重试", "Tap to retry")
    val upToDateTitle get() = t("已是最新版本", "Up to date")
    val upToDateBody get() = t("当前版本 v%s 已是最新，无需更新。", "You're on v%s, the latest version.")
    val aboutSupport get() = t("关于与支持", "About")
    val versionLabel get() = t("版本号", "Version")
    val sourceCode get() = t("查看源代码", "Source code")
    val licenses get() = t("开放源代码许可", "Open source licenses")
    val checkUpdate get() = t("获取更新", "Check for updates")
    val lastChecked get() = t("最近检查：%s", "Last checked: %s")
    val debugPanel get() = t("调试信息", "Debug info")
    val updateAvailable get() = t("发现新版本", "Update available")
    val updateGoDownload get() = t("去下载", "Download")
    val updateLater get() = t("稍后再说", "Later")
    val announcementDetail get() = t("公告详情", "Announcement")


    // ---------------------------------------------------------------- 蓝色星原 120 帧
    val azurRegionLabel get() = t("区服", "Server")
    val azurFpsLabel get() = t("帧率上限", "Frame rate cap")
    val azurFpsCustom get() = t("自定义", "Custom")
    val azurFpsCustomTitle get() = t("自定义帧率上限", "Custom frame rate cap")
    val azurFpsField get() = t("帧率（30–240）", "FPS (30–240)")
    fun azurFpsCustomValue(fps: Int): String =
        if (english) "Custom · $fps" else "自定义 · $fps"

    val azurResolutionBoost get() = t("渲染分辨率增强", "Render resolution boost")
    fun regionName(region: AzurRegion): String = if (english) region.labelEn else region.labelZh

    val azurLspUnsupportedBuild get() = t("该游戏构建未适配", "Unsupported game build")
    val azurLspEngineNotReady get() = t("等待引擎帧率控制初始化", "Waiting for engine frame pacing")
    val azurLspOff get() = t("已关闭", "Off")
    fun unityFpsError(error: String?): String? = when {
        error == null -> null
        error.startsWith("unsupported_build") -> azurLspUnsupportedBuild
        error == "starting" || error == "engine_not_ready" -> azurLspEngineNotReady
        error == "applying" -> t("正在应用帧率上限", "Applying frame rate cap")
        error == "setter_failed" -> t("引擎调用失败，正在重试", "Engine call failed, retrying")
        error == "no_lib" -> azurLspNoLib
        error.startsWith("native_load_failed") -> azurLspNativeLoadFailed
        error.startsWith("bad_value") -> azurLspBadValue
        error == "disabled" -> azurLspOff
        else -> error
    }

    val azurLspNoLib get() = t("未找到 libunity.so", "libunity.so not found")
    val azurLspNativeLoadFailed get() = t("模块加载失败", "Module load failed")
    val azurLspBadValue get() = t("写入被拒绝（当前值异常）", "Write rejected (unexpected value)")

    // ---------------------------------------------------------------- 星布谷地帧率（LSPosed）
    val petitGroup get() = t("帧率", "Frame rate")
    val petitRegionLabel get() = t("区服", "Server")
    val petitRegionMissing get() = t(
        "未检测到游戏，请检查是否被隐藏。",
        "Game not detected. Check whether it is hidden.",
    )
    val petitPrefsSet60 get() = t("游戏设置已写入 60 帧", "Game settings saved at 60 FPS")
    val petitFpsLabel get() = t("帧率设置", "Frame rate")
    val petitResolutionBoost get() = t("渲染分辨率增强", "Render resolution boost")
    val petitCustom get() = t("自定义", "Custom")
    val petitCustomTitle get() = t("自定义帧率", "Custom frame rate")
    val petitFpsField get() = t("帧率", "FPS")
    val lspActivated get() = t("LSPosed 已激活", "LSPosed active")
    val lspNotActivated get() = t("LSPosed 未激活", "LSPosed inactive")
    val gameTabUnsupported get() = t("当前游戏不支持，请切换为异环", "Not supported; switch to NTE")
    fun petitRegionName(region: PetitRegion): String = if (english) region.labelEn else region.labelZh
    val petitLspTitle get() = t("LSPosed 注入", "LSPosed injection")
    val petitGameNotRunning get() = t("游戏未运行", "Game not running")
    val petitGameRunning get() = t("游戏运行中，请先完全退出游戏", "Game is running; quit it first")
    val petitNoRoot get() = t("需要 Root 权限", "Root required")
    val petitNotInstalled get() = t("未安装星布谷地", "Petit Planet not installed")
    fun petitLspInjected(fps: Int): String =
        if (english) "Engine cap: $fps FPS" else "引擎帧率上限 $fps"
    val petitLspPending get() = t("正在应用帧率上限", "Applying frame rate cap")
    val petitLspOff get() = t("已关闭", "Off")
    val petitLspNotInjected get() = t("未注入", "Not injected")
    val petitLspNoFramework get() = t("未检测到 LSPosed", "LSPosed not found")
    val petitLspUnsupportedBuild get() = t("该游戏构建未适配", "Unsupported game build")
    val petitLspEngineNotReady get() = t("等待引擎帧率控制初始化", "Waiting for engine frame pacing")
    val petitLspNoLib get() = t("未找到 libunity.so", "libunity.so not found")
    val petitLspNativeLoadFailed get() = t("模块加载失败", "Module load failed")
    val petitLspBadValue get() = t("写入被拒绝（当前值异常）", "Write rejected (unexpected value)")
    fun petitLspLowMaxHz(hz: Float): String =
        if (english) "Injected · display max ${hz.toInt()}Hz" else "已注入 · 屏幕最高 ${hz.toInt()}Hz"
    fun petitLspLowCurrentHz(hz: Float): String =
        if (english) "Injected · system at ${hz.toInt()}Hz" else "已注入 · 系统当前 ${hz.toInt()}Hz"
    val petitLspEnable get() = t("去 LSPosed 启用", "Open LSPosed")
    val petitLspRecheck get() = t("重新检测", "Recheck")
    val petitLspHintOff get() = t(
        "开启步骤：安装 LSPosed → 在模块列表启用「异环画质助手」→ 作用域勾选「星布谷地」→ 重启游戏。",
        "Steps: install LSPosed, enable this module, scope it to Petit Planet, then restart the game.",
    )

    // 60 帧：直接写 PlayerPrefs
    val petitPrefsTitle get() = t("帧率写入（PlayerPrefs）", "Frame rate (PlayerPrefs)")
    val petitPrefsWritten get() = t("已写入 · 重启游戏生效", "Written · restart the game")
    val petitPrefsOff get() = t("未写入", "Not written")
    val petitPrefsNoFile get() = t("未找到设置文件，请先启动一次游戏", "Settings file not found; launch the game once")
    val petitPrefsNoBlob get() = t(
        "设置表格式不匹配，游戏版本可能已更新",
        "Settings format mismatch; the game build may have changed",
    )
    val petitPrefsReadFailed get() = t("读取设置文件失败", "Failed to read the settings file")
    val petitPrefsHint get() = t(
        "关闭游戏后写入，重启游戏生效；首次写入会备份原设置。",
        "Quit the game before writing; restart to apply. The original file is backed up on first write.",
    )
    val petitPrefsRewrite get() = t("重新写入", "Write again")

    // 动态
    fun channelName(channel: Channel): String = if (english) channel.fullNameEn else channel.fullNameZh

    fun channelState(state: ConfigState, hasRoot: Boolean, isInstalled: Boolean): String = when {
        !isInstalled -> notInstalled
        !hasRoot -> stateNoRoot
        state == ConfigState.APPLIED -> inUse
        else -> installed
    }

    fun paramLabel(key: ParamKey): String = when (key) {
        ParamKey.FRAME_RATE -> frameRate
        ParamKey.RENDER_SCALE -> renderResolution
        ParamKey.FRAME_GENERATION -> frameGeneration
        ParamKey.ANF_SR -> anfSr
        ParamKey.ANF_FRC -> anfFrc
        ParamKey.SHARPEN -> sharpen
        ParamKey.TONE_PRESET -> tonePreset
        ParamKey.COLOR_MIN -> colorMin
        ParamKey.COLOR_MID -> colorMid
        ParamKey.COLOR_MAX -> colorHigh
        ParamKey.QUALITY_PRESET -> qualityPreset
        ParamKey.NPC_QUALITY -> npcQuality
        ParamKey.AA_METHOD -> antiAliasing
        ParamKey.SHADOW_QUALITY -> shadowQuality
        ParamKey.REFLECTION_QUALITY -> reflectionQuality
        ParamKey.LIGHTING_EFFECTS -> lightingEffects
        ParamKey.DIST_VIEW -> distView
        ParamKey.DIST_FOLIAGE -> distFoliage
        ParamKey.DIST_MESH_LOD -> distMeshLod
        ParamKey.DIST_STREAMING -> distStreaming
        ParamKey.DIST_FOLIAGE_DENSITY -> distFoliageDensity
        ParamKey.DIST_SKEL_LOD_RADIUS -> distSkelLodRadius
        ParamKey.STREAMING_POOL -> streamingPool
        ParamKey.STREAMING_MIP_BIAS -> streamingMipBias
        ParamKey.STREAMING_DROP_MIPS -> streamingDropMips
        ParamKey.CAMERA_SHAKE -> cameraShake
        ParamKey.DAMAGE_FLOATS -> damageFloats
        ParamKey.NPC_DIALOG_MARK -> npcDialogMark
        ParamKey.PLAYER_BUFFER -> playerBufferList
        ParamKey.MONSTER_BUFFER -> monsterBufferList
        ParamKey.LOCK_DIRECTION -> lockDirection
        ParamKey.MANUAL_LOCK -> manualLockButton
        ParamKey.AIM_ASSIST -> aimAssist
        ParamKey.CLIMB_ONLY_FALLING -> climbOnlyWhenFalling
        ParamKey.JOYSTICK_MODE -> joystickMode
        ParamKey.RESET_CAMERA_LOCK -> resetCameraOnLock
        ParamKey.AUTO_MODIFY_CAMERA -> autoModifyCamera
        ParamKey.SEMI_AUTO_THROTTLE -> semiAutoThrottle
        ParamKey.AUTO_DRIVING_CAMERA -> autoDrivingCamera
        ParamKey.SURROUND_SOUND -> surroundSound
        ParamKey.AUDIO_CULTURE -> audioCulture
    }

    fun paramHelp(key: ParamKey): String = when (key) {
        ParamKey.FRAME_RATE -> t(
            "限制游戏渲染线程每秒输出的最大帧数。上限越高，高负载场景下越不容易掉帧，但 GPU 持续满载会带来更高的功耗与发热；超过屏幕刷新率的部分不会产生额外可见收益，建议与设备刷新率对齐。",
            "Caps the maximum frames the render thread outputs per second. Higher limits reduce stutter in heavy scenes at the cost of power and heat; values above the display refresh rate bring no visible benefit.",
        )
        ParamKey.RENDER_SCALE -> t(
            "设置游戏内部渲染分辨率相对屏幕物理分辨率的比例，可调 0.35×–3.5×。低于 1.0× 为降采样，能显著提升帧率但画面会变模糊；1.0× 为原生分辨率；高于 1.0× 为超采样，边缘与远景更清晰，GPU 光栅化负载近似按面积增长。",
            "Scales the internal render resolution against the physical display, range 0.35×–3.5×. Below 1.0× renders fewer pixels for higher frame rate but looks softer; 1.0× is native; above 1.0× supersamples for sharper edges at higher GPU cost.",
        )
        ParamKey.FRAME_GENERATION -> t(
            "同时接管 MEMC 运动补偿、硬件帧生成与 FSR 帧生成三项插帧技术。开启后可在相同渲染帧率下提升视觉流畅度，代价是增加输入延迟，快速转向时可能出现残影。",
            "Drives MEMC, hardware frame generation and FSR together. Raises perceived smoothness at the same render rate, at the cost of roughly one frame of input latency and slight ghosting on fast turns.",
        )
        ParamKey.ANF_SR -> t(
            "开启时游戏会自动关闭 ANF 插帧，在不支持的硬件上打开上可能会起反效果",
            "The game's built-in AI super resolution (AIFF SR). It lowers the render resolution and lets AIFF upscale it; measured GPU load drops by about 13%. It requires the ANF patch or the option never appears, it turns ANF frame generation off while active, and on non-target GPUs 3D detail ends up softer than native.",
        )
        ParamKey.ANF_FRC -> t(
            "开启 ANF 超分后会被游戏自动关闭",
            "The game's built-in AI frame generation (AIFF FRC), inserting generated frames between real ones. Also requires the ANF patch, and the game disables it whenever ANF SR is on. AIFF only recognises Adreno 840/845/850, so other GPUs may silently do nothing.",
        )
        ParamKey.SHARPEN -> t(
            "游戏自带的锐化强度（Graphics_Sharpen），直接作用于最终成像的清晰度。",
            "The game's built-in sharpening strength (Graphics_Sharpen), applied directly to the final image. Original is 0.1; raising it to 0.4–0.6 noticeably sharpens edges and distant detail. Higher values cause white halos and amplify noise. Start from 0.5 and fine-tune.",
        )
        ParamKey.TONE_PRESET -> tonePresetHelp
        ParamKey.COLOR_MIN -> t(
            "调整色调映射曲线的暗部锚点，决定画面最暗区域的黑位。提高会抬升暗部亮度、显出更多暗处细节，代价是整体发灰、通透感下降。",
            "Moves the black anchor of the tone mapping curve. Keep 0 for the deepest blacks and highest contrast; raising it lifts shadows and reveals more dark detail at the cost of a washed-out image.",
        )
        ParamKey.COLOR_MID -> t(
            "调整色调映射曲线中间段的锚点，直接决定画面整体明度与中间调对比。数值偏高会提亮暗部、画面偏灰；偏低则对比更强、暗部细节减少。",
            "Moves the mid anchor of the tone mapping curve, controlling overall brightness and midtone contrast. Higher values lift shadows and flatten the image; lower values deepen contrast.",
        )
        ParamKey.COLOR_MAX -> t(
            "调整色调映射曲线的高光上限，控制最亮区域的压缩程度。数值越高，天空与灯光等高光区域保留的细节越多；过高会导致整体泛白、眩光扩散。",
            "Sets the highlight ceiling of the tone mapping curve. Higher values preserve more detail in skies and lights; too high washes the image out and spreads glare.",
        )
        ParamKey.QUALITY_PRESET -> qualityPresetHelp
        ParamKey.NPC_QUALITY -> t(
            "本工具会把游戏设置内的交通系统锁定，若在游戏里改这一项将无法保存，请在这里修改后重新应用。",
            "Controls how densely the city spawns NPCs, pedestrians, traffic and MassTraffic vehicles (NPCQuality, which drives HTMassCrowdAudienceSpawnRatioByQuality). The five levels match the in-game option, and it is independent of the quality preset, so GraphicQualityLevel does not override it. Note: this tool locks the config read-only, so changing it inside the game will not persist — change it here and re-apply.",
        )
        ParamKey.AA_METHOD -> antiAliasingHelp
        ParamKey.SHADOW_QUALITY -> shadowQualityHelp
        ParamKey.REFLECTION_QUALITY -> reflectionQualityHelp
        ParamKey.LIGHTING_EFFECTS -> lightingEffectsHelp
        ParamKey.DIST_VIEW -> t(
            "同时调整两个引擎参数：r.ViewDistanceScale 缩放所有物体的最大绘制距离，foliage.LODDistanceScale 把植被的 LOD 切换点推远。档位越高远景越完整，代价是显存和三角形数量；实测中等档常驻内存会增加约 2 GB，极限档可能被系统回收导致游戏重启。",
            "Drives r.ViewDistanceScale and foliage.LODDistanceScale together. Higher tiers keep distant geometry and tree LODs longer, costing VRAM and triangles; the medium tier already adds ~2 GB of resident memory, and the extreme tier may get killed by the system.",
        )
        ParamKey.DIST_FOLIAGE -> t(
            "同时调整植被的 LOD 切换距离（foliage.LODDistanceScale）和草地剔除距离（grass.CullDistanceScale）。档位越高，树木/花草的 LOD 切换点和草地渲染范围都推得越远；高档位对显存和填充率压力明显。植被密度是另一个独立滑条，只控制数量、不控制距离。",
            "Drives foliage LOD distance (foliage.LODDistanceScale) and grass cull distance (grass.CullDistanceScale) together. Higher tiers push both farther out, costing VRAM and fill rate. Foliage density is a separate row that controls quantity, not distance.",
        )
        ParamKey.DIST_MESH_LOD -> t(
            "静态网格的 LOD 切换距离缩放（r.StaticMeshLODDistanceScale）。数值越小，同样距离会被判定为更近、使用更高精度模型——注意方向与其它项相反：越大越糊，越小越清晰。",
            "Static mesh LOD distance scale (r.StaticMeshLODDistanceScale). Smaller values make the same distance count as closer, selecting higher-detail meshes — the direction is opposite to the other rows.",
        )
        ParamKey.DIST_STREAMING -> t(
            "同时调整 World Partition 的 HLOD 加载范围与世界分区网格加载范围。档位越高，远景建筑越晚变糊、周围预加载的区块越多，代价是常驻内存与进入场景的加载时间。这一项对内存影响最大。",
            "Drives the World Partition HLOD loading range and grid loading range together. Higher tiers delay distant-building blur and preload more cells, at the cost of resident memory and load time. This row has the largest memory impact.",
        )
        ParamKey.DIST_FOLIAGE_DENSITY -> t(
            "植被密度（foliage.DensityScale + grass.DensityScale）。引擎把这个值限制在 0–1，1.0 表示全部实例都加载；官方最高画质档只写 0.6（草地 1.0、植被 0.6），所以以前的 2/4/6/8/10 倍档全被夹成同一个值、看起来无效。现在按真实生效区间分五档：0.72 / 0.80 / 0.88 / 0.94 / 1.00，最高档比官方最高档多约 67% 的植被实例；草地密度固定 1.0，把低画质预设（0.2）拉满。",
            "Foliage density (foliage.DensityScale + grass.DensityScale). The engine clamps this to 0–1 where 1.0 means every instance is loaded; the game's highest preset only writes 0.6, which is why the old 2x–10x tiers all collapsed to the same value and appeared to do nothing. The five tiers now use the real 0–1 range: 0.72 / 0.80 / 0.88 / 0.94 / 1.00, with the top tier loading about 67% more foliage instances than the game's highest preset. Grass density is pinned to 1.0, pulling low presets (0.2) up to full.",
        )
        ParamKey.DIST_SKEL_LOD_RADIUS -> t(
            "角色/骨骼网格的 LOD 半径缩放（r.SkeletalMeshLODRadiusScale）。档位越高，远处的角色、NPC、怪物越晚降低模型精度，远景人群和战斗场景更清晰，代价是显存和骨骼计算。",
            "Skeletal mesh LOD radius scale (r.SkeletalMeshLODRadiusScale). Higher tiers keep characters, NPCs and monsters at higher detail farther away, costing VRAM and skinning work.",
        )
        ParamKey.STREAMING_POOL -> streamingPoolHelp
        ParamKey.STREAMING_MIP_BIAS -> streamingMipBiasHelp
        ParamKey.STREAMING_DROP_MIPS -> streamingDropMipsHelp
        ParamKey.CAMERA_SHAKE,
        ParamKey.DAMAGE_FLOATS,
        ParamKey.NPC_DIALOG_MARK,
        ParamKey.PLAYER_BUFFER,
        ParamKey.MONSTER_BUFFER,
        ParamKey.LOCK_DIRECTION,
        ParamKey.MANUAL_LOCK,
        ParamKey.AIM_ASSIST,
        ParamKey.CLIMB_ONLY_FALLING,
        ParamKey.JOYSTICK_MODE,
        ParamKey.RESET_CAMERA_LOCK,
        ParamKey.AUTO_MODIFY_CAMERA,
        ParamKey.SEMI_AUTO_THROTTLE,
        ParamKey.AUTO_DRIVING_CAMERA,
        ParamKey.SURROUND_SOUND,
        ParamKey.AUDIO_CULTURE -> t(
            "2026-12-01 真机实测确认：写进 GameUserSettings.ini 的 HTGameUserSettings 段后，游戏设置页显示值会跟着变。",
            "Verified on device (2026-12-01): writing this key into the HTGameUserSettings section changes the value shown in the game's settings page.",
        )
    }

    fun formatParam(key: ParamKey, value: Float): String = when (key) {
        ParamKey.FRAME_RATE -> "${value.toInt()}"
        ParamKey.FRAME_GENERATION, ParamKey.ANF_SR, ParamKey.ANF_FRC,
        ParamKey.LIGHTING_EFFECTS ->
            if (value >= 0.5f) on else off
        ParamKey.RENDER_SCALE -> com.yunxi.ntegfx.data.ParamSpec.scaleLabel(value)
        ParamKey.SHARPEN,
        ParamKey.TONE_PRESET,
        ParamKey.COLOR_MIN,
        ParamKey.COLOR_MID,
        ParamKey.COLOR_MAX -> String.format(java.util.Locale.US, "%.2f", value)
        ParamKey.QUALITY_PRESET -> qualityPresetName(value.toInt())
        ParamKey.NPC_QUALITY -> npcQualityName(value.toInt())
        ParamKey.AA_METHOD -> if (value < 0.5f) "GSR" else "TAA"
        ParamKey.SHADOW_QUALITY,
        ParamKey.REFLECTION_QUALITY -> qualityTierName(value.toInt())
        ParamKey.DIST_VIEW,
        ParamKey.DIST_FOLIAGE,
        ParamKey.DIST_MESH_LOD,
        ParamKey.DIST_STREAMING,
        ParamKey.DIST_FOLIAGE_DENSITY,
        ParamKey.DIST_SKEL_LOD_RADIUS -> distanceLevelName(value.toInt())
        ParamKey.CAMERA_SHAKE,
        ParamKey.DAMAGE_FLOATS,
        ParamKey.NPC_DIALOG_MARK,
        ParamKey.PLAYER_BUFFER,
        ParamKey.MONSTER_BUFFER,
        ParamKey.MANUAL_LOCK,
        ParamKey.AIM_ASSIST,
        ParamKey.CLIMB_ONLY_FALLING,
        ParamKey.RESET_CAMERA_LOCK,
        ParamKey.AUTO_MODIFY_CAMERA,
        ParamKey.SEMI_AUTO_THROTTLE,
        ParamKey.AUTO_DRIVING_CAMERA -> if (value >= 0.5f) on else off
        ParamKey.SURROUND_SOUND -> surroundSoundName(value.toInt())
        ParamKey.STREAMING_POOL -> streamingPoolName(value.toInt())
        ParamKey.STREAMING_MIP_BIAS -> streamingMipBiasName(value.toInt())
        ParamKey.STREAMING_DROP_MIPS -> if (value >= 0.5f) on else off
        ParamKey.LOCK_DIRECTION,
        ParamKey.JOYSTICK_MODE,
        ParamKey.AUDIO_CULTURE -> t("已修改", "Changed")
    }

    fun diffLine(diff: ParamDiff): String =
        "${paramLabel(diff.key)}  ${formatParam(diff.key, diff.from)} → ${formatParam(diff.key, diff.to)}"
}
