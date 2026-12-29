package com.yunxi.ntegfx.core.config

import com.yunxi.ntegfx.data.AaMethod
import com.yunxi.ntegfx.data.GfxParams
import com.yunxi.ntegfx.data.ParamSpec
import com.yunxi.ntegfx.data.ScalabilityGroup
import java.util.Locale

/**
 * 参数与三份配置文件之间的双向映射。
 *
 * 依据实际文件校正后的规则：
 * - 渲染倍率以 DeviceProfiles 的 `CVars=r.MobileContentScaleFactor` 为唯一来源；
 * - 窗口倍率由 MobileContentScaleFactor 控制，内部百分比保持 100；
 * - DeviceProfiles 的 156 个机型段必须全量替换，否则游戏按 GPU 匹配到哪段就读哪段的值。
 */
object ConfigCodec {


    private fun cvarRegex(key: String) =
        Regex("""(?m)^([ \t]*\+?CVars[ \t]*=[ \t]*${Regex.escape(key)}[ \t]*=)(.*)$""")

    private fun cvarReadRegex(key: String) =
        Regex("""(?m)^[ \t]*\+?CVars[ \t]*=[ \t]*${Regex.escape(key)}[ \t]*=[ \t]*(.+?)[ \t]*$""")

    // ---------------------------------------------------------------- 读取

    fun readCvar(text: String?, key: String): String? {
        if (text.isNullOrBlank()) return null
        return cvarReadRegex(key).find(text)?.groupValues?.get(1)?.trim()?.takeIf { it.isNotEmpty() }
    }

    /**
     * 读 Engine.ini 里的 CVar。
     *
     * Engine.ini 是普通 ini 语法（`r.ViewDistanceScale=8`），而 [readCvar] 只认
     * DeviceProfiles 的 `CVars=r.ViewDistanceScale=8` 这种行 —— 两者格式不同，
     * 混用会永远读不到（距离增强曾经因此在应用后回读成"关闭"）。
     */
    private fun readEngineCvar(doc: IniDocument?, key: String): Float? {
        val raw = doc?.get(key, ConfigSchema.SECTION_CONSOLE_VARS) ?: doc?.get(key)
        return raw?.trim()?.toFloatOrNull()
    }

    fun readProfileCvar(text: String, profile: String, key: String): String? =
        profileSection(text, profile)?.let { readCvar(text.substring(it), key) }

    fun countCvar(text: String?, key: String): Int {
        if (text.isNullOrBlank()) return 0
        return cvarReadRegex(key).findAll(text).count()
    }

    fun parseParams(gameUser: String?, device: String?, engine: String?): GfxParams {
        val g = gameUser?.takeIf { ConfigClassifier.isPlainText(it) }?.let(IniDocument::parse)
        val e = engine?.takeIf { ConfigClassifier.isPlainText(it) }?.let(IniDocument::parse)

        val frameRate = g?.get(ConfigSchema.KEY_FRAME_RATE)?.toFloatOrNull()?.toInt()
            ?.coerceIn(ParamSpec.frameRateRange) ?: 120

        // 倍率以 DeviceProfiles 为准；缺失时用 ScreenPercentage 反推（1:100）。
        val scaleFromDevice = readCvar(device, ConfigSchema.KEY_CONTENT_SCALE)?.toFloatOrNull()
        val scale = when {
            scaleFromDevice != null -> ParamSpec.clampScale(scaleFromDevice)
            else -> {
                val percent = readCvar(device, ConfigSchema.KEY_R_SCREEN_PERCENT)?.toFloatOrNull()
                    ?: g?.get(ConfigSchema.KEY_SCREEN_PERCENT)?.toFloatOrNull()
                if (percent != null) ParamSpec.clampScale(percent / 100f) else 2.0f
            }
        }

        val fgValues = listOf(
            g?.get(ConfigSchema.KEY_AFME),
            g?.get(ConfigSchema.KEY_HWFG),
            g?.get(ConfigSchema.KEY_MFRC),
            g?.get(ConfigSchema.KEY_FSR_FG),
        ).mapNotNull { it?.toUeBool() }
        val frameGeneration = if (fgValues.isEmpty()) true else fgValues.count { it } >= 2

        val min = e?.get(ConfigSchema.KEY_COLOR_MIN)?.toFloatOrNull()?.let(ParamSpec::clampMin) ?: 0.00f
        val mid = e?.get(ConfigSchema.KEY_COLOR_MID)?.toFloatOrNull()?.let(ParamSpec::clampMid) ?: 0.60f
        val max = e?.get(ConfigSchema.KEY_COLOR_MAX)?.toFloatOrNull()?.let(ParamSpec::clampMax) ?: 1.20f

        // 锐化只认 [Setting] 段的 Graphics_Sharpen；旧配置缺键时回到游戏原值 0.1。
        val sharpen = g?.get(ConfigSchema.KEY_SHARPEN, ConfigSchema.SECTION_SETTING)
            ?.toFloatOrNull()
            ?.let(ParamSpec::clampSharpen)
            ?: 0.10f

        // 自定义档位下逐项生效的分组值
        val sg = ScalabilityGroup.entries.associateWith { grp ->
            g?.get(grp.iniKey)?.toIntOrNull()?.coerceIn(0, 4) ?: 4
        }

        val forceLumen = readCvar(device, ConfigSchema.KEY_USE_MOBILE_LUMEN_SHADER_PLATFORM)?.trim() == "1"
        val poolMb = readEngineCvar(e, ConfigSchema.KEY_STREAMING_POOL)
            ?.toInt()
            ?.takeIf { it > 0 && readEngineCvar(e, ConfigSchema.KEY_STREAMING_FIXED_POOL) == 1f }
            ?.coerceIn(512, ParamSpec.streamingPoolOptions.last()) ?: 0
        // 旧版关闭降级时会删键。只对符合旧版固定池写入特征的配置还原关闭状态。
        val dropMips = readEngineCvar(e, ConfigSchema.KEY_STREAMING_DROP_MIPS)?.let { it == 1f }
            ?: !(poolMb > 0 &&
                readEngineCvar(e, ConfigSchema.KEY_STREAMING_TEMP_MEMORY) == 32f &&
                readEngineCvar(e, ConfigSchema.KEY_STREAMING_SCREEN_SIZE) == 1920f)
        return GfxParams(
            frameRateLimit = frameRate,
            renderScale = scale,
            frameGeneration = frameGeneration,
            forceLumen = forceLumen,
            lumenEnhanced = forceLumen && LumenQuality.read(e),
            unlockLumenFps = device?.lineSequence()?.any { it.trim() == FPS_MARK } == true,
            sharpen = sharpen,
            colorMin = min,
            colorMid = mid,
            colorMax = max,
            // -1 是游戏自己的"自定义"标记：此时单项 sg.* 才生效，预设不再覆盖。
            // 必须原样保留，不能 coerce 到 0，否则一应用就把画质打成"性能"。
            qualityPreset = g?.get(ConfigSchema.KEY_QUALITY)?.toIntOrNull()?.coerceIn(-1, 4) ?: 4,
            sgViewDistance = sg.getValue(ScalabilityGroup.VIEW_DISTANCE),
            sgFoliage = sg.getValue(ScalabilityGroup.FOLIAGE),
            sgTexture = sg.getValue(ScalabilityGroup.TEXTURE),
            sgShading = sg.getValue(ScalabilityGroup.SHADING),
            sgPostProcess = sg.getValue(ScalabilityGroup.POST_PROCESS),
            sgReflection = sg.getValue(ScalabilityGroup.REFLECTION),
            sgShadow = sg.getValue(ScalabilityGroup.SHADOW),
            sgGlobalIllumination = sg.getValue(ScalabilityGroup.GI),
            sgEffects = sg.getValue(ScalabilityGroup.EFFECTS),
            sgLandscape = sg.getValue(ScalabilityGroup.LANDSCAPE),
            npcQuality = g?.get(ConfigSchema.KEY_NPC_QUALITY)?.toIntOrNull()?.coerceIn(0, 4) ?: 3,
            cameraShake = g?.get(ConfigSchema.KEY_CAMERA_SHAKE)?.toUeBool() ?: true,
            damageFloats = g?.get(ConfigSchema.KEY_DAMAGE_FLOATS)?.toUeBool() ?: true,
            npcDialogMark = g?.get(ConfigSchema.KEY_NPC_DIALOG_MARK)?.toUeBool() ?: true,
            playerBufferList = g?.get(ConfigSchema.KEY_PLAYER_BUFFER)?.toUeBool() ?: true,
            monsterBufferList = g?.get(ConfigSchema.KEY_MONSTER_BUFFER)?.toUeBool() ?: true,
            lockDirection = g?.get(ConfigSchema.KEY_LOCK_DIRECTION)?.trim()
                ?.takeIf { it in LOCK_DIRECTIONS } ?: LOCK_DIRECTIONS.first(),
            manualLockButton = g?.get(ConfigSchema.KEY_MANUAL_LOCK)?.toUeBool() ?: true,
            aimAssist = g?.get(ConfigSchema.KEY_AIM_ASSIST)?.toUeBool() ?: true,
            climbOnlyWhenFalling = g?.get(ConfigSchema.KEY_CLIMB_ONLY_FALLING)?.toUeBool() ?: true,
            joystickMode = g?.get(ConfigSchema.KEY_JOYSTICK_MODE)?.trim()
                ?.takeIf { it == "Free" || it == "Fixed" } ?: "Free",
            resetCameraOnLock = g?.get(ConfigSchema.KEY_RESET_CAMERA_LOCK)?.toUeBool() ?: true,
            autoModifyCamera = g?.get(ConfigSchema.KEY_AUTO_MODIFY_CAMERA)?.toUeBool() ?: true,
            semiAutoThrottle = g?.get(ConfigSchema.KEY_SEMI_AUTO_THROTTLE)?.toUeBool() ?: false,
            autoDrivingCamera = g?.get(ConfigSchema.KEY_AUTO_DRIVING_CAMERA)?.toUeBool() ?: true,
            surroundSound = g?.get(ConfigSchema.KEY_SURROUND_SOUND)?.toIntOrNull()?.coerceIn(0, 1) ?: 0,
            audioCulture = g?.get(ConfigSchema.KEY_AUDIO_CULTURE)?.trim()
                ?.takeIf { it.isNotBlank() } ?: "zh",
            antiAliasing = AaMethod.from(g?.get(ConfigSchema.KEY_AA_METHOD)),
            // ANF 两个开关缺键时一律按"关闭"处理：它们需要 libUnreal.so 补丁才生效，
            // 不能让未打补丁的用户被默认打开。
            anfSr = g?.get(ConfigSchema.KEY_ANF_SR)?.toUeBool() ?: false,
            anfFrc = g?.get(ConfigSchema.KEY_ANF_FRC)?.toUeBool() ?: false,
            // 距离增强写的是 Engine.ini 的 [ConsoleVariables]，按数值反推档位。
            // 注意：这里必须用 ini 语法读（key=value），不能用 DeviceProfiles 的 CVars= 正则。
            distView = ParamSpec.tierOf(
                readEngineCvar(e, ConfigSchema.KEY_R_VIEW_DISTANCE),
                ParamSpec.VIEW_DISTANCE_VALUES,
            ),
            distFoliage = ParamSpec.tierOf(
                readEngineCvar(e, ConfigSchema.KEY_FOLIAGE_LOD),
                ParamSpec.FOLIAGE_DIST_VALUES.map { it.first },
            ),
            distMeshLod = ParamSpec.tierOf(
                readEngineCvar(e, ConfigSchema.KEY_STATIC_MESH_LOD),
                ParamSpec.MESH_LOD_VALUES,
            ),
            distStreaming = ParamSpec.tierOf(
                readEngineCvar(e, ConfigSchema.KEY_HLOD_RANGE),
                ParamSpec.STREAMING_VALUES.map { it.first },
            ),
            shadowQuality = ParamSpec.shadowTierOf(
                readEngineCvar(e, ConfigSchema.KEY_SHADOW_MAX_RESOLUTION),
            ),
            reflectionQuality = ParamSpec.reflectionTierOf(
                readEngineCvar(e, ConfigSchema.KEY_SSR_QUALITY),
                readEngineCvar(e, ConfigSchema.KEY_SSGI_QUALITY),
                readEngineCvar(e, ConfigSchema.KEY_REFLECTION_CAPTURE_RES),
            ),
            streamingPoolMb = poolMb,
            streamingMipBias = readEngineCvar(e, ConfigSchema.KEY_STREAMING_MIP_BIAS)
                ?.toInt()
                ?.coerceIn(0, 2) ?: 0,
            streamingDropMips = dropMips,
        )
    }

    // ---------------------------------------------------------------- 写入

    fun buildGameUserSettings(
        existing: String?,
        params: GfxParams,
        screenWidth: Int,
        screenHeight: Int,
        updateFrameRate: Boolean = true,
    ): String {
        val doc = if (existing != null && ConfigClassifier.isPlainText(existing)) {
            IniDocument.parse(existing)
        } else {
            IniDocument.parse(templateGameUserSettings(params, screenWidth, screenHeight))
        }
        val anchor = if (doc.hasSection(ConfigSchema.SECTION_GAME_USER)) ConfigSchema.SECTION_GAME_USER else null

        if (updateFrameRate || params.unlockLumenFps) writeFrameRate(doc, params, anchor)
        doc.set(ConfigSchema.KEY_DYNAMIC_RES, "False", anchor)
        doc.set(ConfigSchema.KEY_SCREEN_PERCENT, "100", anchor)
        doc.set(ConfigSchema.KEY_MOBILE_RES, "100.000000", anchor)
        if (doc.get("RayTracingQuality", anchor) == "Enable") doc.set("RayTracingQuality", "Disable", anchor)
        doc.set(ConfigSchema.KEY_AFME, bool(params.frameGeneration), anchor)
        doc.set(ConfigSchema.KEY_HWFG, bool(params.frameGeneration), anchor)
        doc.set(ConfigSchema.KEY_MFRC, bool(params.frameGeneration), anchor)
        doc.set(ConfigSchema.KEY_FSR_FG, bool(params.frameGeneration), anchor)
        doc.set(ConfigSchema.KEY_QUALITY, params.qualityPreset.toString(), anchor)
        writeScalability(doc, params)
        doc.set(ConfigSchema.KEY_NPC_QUALITY, params.npcQuality.toString(), anchor)
        writeGameSettings(doc, params, anchor)
        doc.set(ConfigSchema.KEY_AA_METHOD, params.antiAliasing.iniValue, anchor)
        // 动态分辨率固定关掉：开着时游戏会按帧率自动降分辨率，把用户设的值压回去。
        // 不暴露给用户，避免又多一个要理解的开关。（KEY_DYNAMIC_RES 在模板里已写）
        doc.set(ConfigSchema.KEY_ANF_SR, bool(params.anfSr), anchor)
        doc.set(ConfigSchema.KEY_ANF_FRC, bool(params.anfFrc), anchor)
        writeMobileLumen(doc, anchor, params.forceLumen)
        doc.set(ConfigSchema.KEY_SHARPEN, trimFloat(params.sharpen), ConfigSchema.SECTION_SETTING)

        if (doc.get(ConfigSchema.KEY_RES_X, anchor) == null) {
            doc.set(ConfigSchema.KEY_RES_X, screenWidth.toString(), anchor)
            doc.set(ConfigSchema.KEY_RES_Y, screenHeight.toString(), anchor)
        }
        return doc.toText()
    }

    /**
     * DeviceProfiles：把三组 CVar 在全部机型段中同步替换。
     *
     * [template] 用于补齐：老用户的文件是旧版模板生成的，新增的机型段（如 Immortalis）
     * 不在里面，只做 replaceCvar 是永远补不上的。传入模板后会把这些缺失的段追加进来。
     *
     * [requiredProfiles] 是游戏**实际匹配到的**档案名（见 [DeviceProfileProbe]）。模板里没有
     * 这一段时（典型：天玑 9400 命中 `Android_Mali_G9xx`）整份档案都不会执行，必须按名字补上。
     */
    fun buildDeviceProfiles(
        existing: String?,
        params: GfxParams,
        template: String? = null,
        requiredProfiles: List<String> = emptyList(),
    ): String {
        val percent = "100"
        val scale = trimFloat(params.renderScale)
        val source = existing?.takeIf(ConfigClassifier::isPlainText)
            ?: template?.takeIf(ConfigClassifier::isPlainText)
            ?: templateDeviceProfiles(params)

        var text = source
        text = replaceCvar(text, ConfigSchema.KEY_CONTENT_SCALE, scale)
        text = replaceCvar(text, ConfigSchema.KEY_R_SCREEN_PERCENT, percent)
        text = stripDeadDeviceCvars(text)
        if (template != null && ConfigClassifier.isPlainText(template)) {
            text = mergeMissingSections(text, template, scale, percent)
        }
        text = ensureProfileSections(text, requiredProfiles, scale, percent)
        return normalizeWindowScale(lumenProfiles(text, params))
    }

    // 窗口倍率只由 MobileContentScaleFactor 控制。内部保持 100%，次级视口由游戏决定。
    private fun normalizeWindowScale(text: String): String {
        val managed = Regex("""^\s*\+?CVars\s*=\s*(?:r\.SecondaryScreenPercentage\.GameViewport|r\.LargeScreenScaleFactorDeviation)\s*=.*""", RegexOption.IGNORE_CASE)
        val output = ArrayList<String>()
        var profile = false
        for (raw in text.split('\n')) {
            val line = raw.trimEnd('\r')
            if (line.trimStart().startsWith("[")) {
                profile = line.trim().endsWith(" DeviceProfile]", true)
                output.add(raw)
                if (profile) output.add("CVars=${ConfigSchema.KEY_LARGE_DEVIATION}=0" + if (raw.endsWith('\r')) "\r" else "")
            } else if (!profile || !managed.matches(line)) output.add(raw)
        }
        return output.joinToString("\n")
    }

    /** 同名段保留原有键，只补齐分辨率需要的 CVar。 */
    private fun ensureProfileSections(
        text: String,
        profiles: List<String>,
        scale: String,
        percent: String,
    ): String {
        val values = mapOf(
            ConfigSchema.KEY_R_SCREEN_PERCENT to percent,
            ConfigSchema.KEY_LARGE_DEVIATION to "0",
            ConfigSchema.KEY_CONTENT_SCALE to scale,
        )
        var result = text
        for (profile in profiles.map { it.trim().removeSuffix(ConfigSchema.SECTION_DEVICE_SUFFIX).trim() }.distinct()) {
            if (profile.isEmpty()) continue
            val range = profileSection(result, profile)
            if (range == null) {
                val entries = values + mapOf(
                    ConfigSchema.KEY_SHADOW_MAX_CSM_RESOLUTION to "32",
                    ConfigSchema.KEY_SHADOW_MAX_RESOLUTION to "4096",
                )
                result = result.trimEnd() + "\n\n[$profile${ConfigSchema.SECTION_DEVICE_SUFFIX}]\n" +
                    entries.entries.joinToString("\n", postfix = "\n") { (key, value) -> "CVars=$key=$value" }
            } else {
                val section = result.substring(range)
                val missing = values.filterKeys { readCvar(section, it) == null }
                if (missing.isNotEmpty()) {
                    val entries = missing.entries.joinToString("\n", prefix = "\n", postfix = "\n") { (key, value) ->
                        "CVars=$key=$value"
                    }
                    result = result.replaceRange(range, section.trimEnd() + entries + "\n")
                }
            }
        }
        return result
    }

    private fun profileSection(text: String, profile: String): IntRange? {
        val name = profile + ConfigSchema.SECTION_DEVICE_SUFFIX
        val header = SECTION_HEADER.findAll(text).firstOrNull { it.groupValues[1] == name } ?: return null
        val end = SECTION_HEADER.find(text, header.range.last + 1)?.range?.first ?: text.length
        return header.range.first until end
    }

    /** 把模板里有、现有文件里没有的机型段追加到末尾，并写入当前分辨率。 */
    private fun mergeMissingSections(
        existing: String,
        template: String,
        scale: String,
        percent: String,
    ): String {
        val have = SECTION_HEADER.findAll(existing).map { it.groupValues[1] }.toSet()
        val appended = StringBuilder()
        var count = 0
        for (block in splitSections(template)) {
            val name = block.name
            if (name in have) continue
            count++
            appended.append("\n[$name]")
            appended.append("\nCVars=${ConfigSchema.KEY_CONTENT_SCALE}=$scale")
            appended.append("\nCVars=${ConfigSchema.KEY_LARGE_DEVIATION}=0")
            appended.append("\nCVars=${ConfigSchema.KEY_R_SCREEN_PERCENT}=$percent")
            // 模板里其余 CVar 原样搬过来（阴影等），已存在的不重复
            block.cvars
                .filterNot {
                    it.startsWith(ConfigSchema.KEY_CONTENT_SCALE) ||
                        it.startsWith(ConfigSchema.KEY_SECONDARY_PERCENT) ||
                        it.startsWith(ConfigSchema.KEY_LARGE_DEVIATION) ||
                        it.startsWith(ConfigSchema.KEY_R_SCREEN_PERCENT)
                }
                .forEach { appended.append("\nCVars=$it") }
            appended.append('\n')
        }
        if (count == 0) return existing
        return existing.trimEnd('\n') + "\n" + appended
    }

    private data class SectionBlock(val name: String, val cvars: List<String>)

    private val SECTION_HEADER = Regex("(?m)^[ \\t]*\\[(.+?)][ \\t]*\\r?$")

    private fun splitSections(text: String): List<SectionBlock> {
        val out = mutableListOf<SectionBlock>()
        var name: String? = null
        var cvars = mutableListOf<String>()
        fun flush() {
            if (name != null) out += SectionBlock(name!!, cvars.toList())
            cvars = mutableListOf()
        }
        text.lineSequence().forEach { line ->
            val m = SECTION_HEADER.find(line)
            if (m != null) {
                flush()
                name = m.groupValues[1]
            } else if (name != null && line.trimStart().startsWith("CVars=")) {
                cvars += line.trim().removePrefix("CVars=")
            }
        }
        flush()
        return out
    }

    /**
     * 删掉在本作里查不到消费方的 CVar 行。
     * 已有用户的 DeviceProfiles 是旧模板（每个机型段 12 条，其中 7 条无效），
     * 应用时顺手清掉，不必让用户先「一键恢复」再重新初始化。
     */
    private fun stripDeadDeviceCvars(input: String): String {
        var out = input
        for (key in ConfigSchema.DEVICE_DEAD_CVARS) {
            // 末行可能没有换行符，所以结尾允许用 $ 兜底
            val pattern = Regex("(?m)^[ \\t]*CVars=" + Regex.escape(key) + "=.*(\\r?\\n|\\z)")
            out = pattern.replace(out, "")
        }
        return out.replace(Regex("(\\r?\\n){3,}"), "\n\n")
    }

    /**
     * 自定义档位（qualityPreset == -1）时，把 10 个分组写进 `[ScalabilityGroups]`。
     * 预设档位下不写——写了也会被游戏用预设覆盖，反而让「应用后单项被重置」更容易发生。
     */
    /** 锁定方式枚举（游戏内四档，实测前两档有效）。 */
    val LOCK_DIRECTIONS = listOf(
        "LockType_None",
        "LockType_JoystickAngle",
        "LockType_Angle",
        "LockType_Distance",
    )

    /** 非画质游戏设置：全部写进 HTGameUserSettings 段，键名来自 2026-12-01 真机实测。 */
    private fun writeFrameRate(doc: IniDocument, params: GfxParams, anchor: String?) {
        val key = ConfigSchema.KEY_FRAME_RATE
        doc.set(key, f6(params.frameRateLimit), doc.sectionContaining(key) ?: anchor)
    }

    private fun writeGameSettings(doc: IniDocument, params: GfxParams, anchor: String?) {
        doc.set(ConfigSchema.KEY_CAMERA_SHAKE, bool(params.cameraShake), anchor)
        doc.set(ConfigSchema.KEY_DAMAGE_FLOATS, bool(params.damageFloats), anchor)
        doc.set(ConfigSchema.KEY_NPC_DIALOG_MARK, bool(params.npcDialogMark), anchor)
        doc.set(ConfigSchema.KEY_PLAYER_BUFFER, bool(params.playerBufferList), anchor)
        doc.set(ConfigSchema.KEY_MONSTER_BUFFER, bool(params.monsterBufferList), anchor)
        doc.set(ConfigSchema.KEY_LOCK_DIRECTION, params.lockDirection, anchor)
        doc.set(ConfigSchema.KEY_MANUAL_LOCK, bool(params.manualLockButton), anchor)
        doc.set(ConfigSchema.KEY_AIM_ASSIST, bool(params.aimAssist), anchor)
        doc.set(ConfigSchema.KEY_CLIMB_ONLY_FALLING, bool(params.climbOnlyWhenFalling), anchor)
        doc.set(ConfigSchema.KEY_JOYSTICK_MODE, params.joystickMode, anchor)
        doc.set(ConfigSchema.KEY_RESET_CAMERA_LOCK, bool(params.resetCameraOnLock), anchor)
        doc.set(ConfigSchema.KEY_AUTO_MODIFY_CAMERA, bool(params.autoModifyCamera), anchor)
        doc.set(ConfigSchema.KEY_SEMI_AUTO_THROTTLE, bool(params.semiAutoThrottle), anchor)
        doc.set(ConfigSchema.KEY_AUTO_DRIVING_CAMERA, bool(params.autoDrivingCamera), anchor)
        doc.set(ConfigSchema.KEY_SURROUND_SOUND, params.surroundSound.toString(), anchor)
        doc.set(ConfigSchema.KEY_AUDIO_CULTURE, params.audioCulture, anchor)
    }

    private fun writeScalability(doc: IniDocument, params: GfxParams) {
        if (params.qualityPreset >= 0) return
        // 只写游戏界面里有对应入口的分组；无 UI 的几项先不动，等实测确认后再放开。
        ScalabilityGroup.entries.filter { it.hasGameUi }.forEach { group ->
            doc.set(group.iniKey, group.of(params).toString(), ConfigSchema.SECTION_SCALABILITY)
        }
    }

    fun buildEngine(existing: String?, params: GfxParams): String {
        val doc = if (existing != null && ConfigClassifier.isPlainText(existing)) {
            IniDocument.parse(existing)
        } else {
            IniDocument.parse(templateEngine(params))
        }
        val anchor = if (doc.hasSection(ConfigSchema.SECTION_ENGINE)) ConfigSchema.SECTION_ENGINE else null
        doc.set(ConfigSchema.KEY_COLOR_MIN, trimFloat(params.colorMin), anchor)
        doc.set(ConfigSchema.KEY_COLOR_MID, trimFloat(params.colorMid), anchor)
        doc.set(ConfigSchema.KEY_COLOR_MAX, trimFloat(params.colorMax), anchor)
        applyAnfCvars(doc, params)
        applyDistanceCvars(doc, params)
        applyMemoryCvars(doc, params)
        applyShadowCvars(doc, params)
        applyReflectionCvars(doc, params)
        applyLumenCvars(doc, params)
        return doc.toText()
    }

    /**
     * 距离增强：把四组档位翻译成 6 个 CVar，写进 `[ConsoleVariables]`。
     *
     * 档位为 0 时要把键删掉，否则用户降档后旧值还会留在文件里。
     */
    private fun applyDistanceCvars(doc: IniDocument, params: GfxParams) {
        val s = ConfigSchema.SECTION_CONSOLE_VARS
        fun put(key: String, value: Float) = doc.set(key, trimFloat(value), s)
        fun drop(key: String) = doc.remove(key, s)

        if (params.distView > 0) {
            put(
                ConfigSchema.KEY_R_VIEW_DISTANCE,
                ParamSpec.VIEW_DISTANCE_VALUES[params.distView.coerceIn(0, ParamSpec.DISTANCE_TIER_MAX)],
            )
        } else {
            drop(ConfigSchema.KEY_R_VIEW_DISTANCE)
        }

        if (params.distFoliage > 0) {
            val (foliageLod, grassCull) =
                ParamSpec.FOLIAGE_DIST_VALUES[params.distFoliage.coerceIn(0, ParamSpec.DISTANCE_TIER_MAX)]
            put(ConfigSchema.KEY_FOLIAGE_LOD, foliageLod)
            put(ConfigSchema.KEY_GRASS_CULL, grassCull)
        } else {
            drop(ConfigSchema.KEY_FOLIAGE_LOD)
            drop(ConfigSchema.KEY_GRASS_CULL)
        }

        if (params.distMeshLod > 0) {
            put(
                ConfigSchema.KEY_STATIC_MESH_LOD,
                ParamSpec.MESH_LOD_VALUES[params.distMeshLod.coerceIn(0, ParamSpec.DISTANCE_TIER_MAX)],
            )
        } else {
            drop(ConfigSchema.KEY_STATIC_MESH_LOD)
        }

        if (params.distStreaming > 0) {
            val (hlod, grid) = ParamSpec.STREAMING_VALUES[params.distStreaming.coerceIn(0, ParamSpec.DISTANCE_TIER_MAX)]
            put(ConfigSchema.KEY_HLOD_RANGE, hlod)
            put(ConfigSchema.KEY_GRID_RANGE, grid)
        } else {
            drop(ConfigSchema.KEY_HLOD_RANGE)
            drop(ConfigSchema.KEY_GRID_RANGE)
        }
    }

    /**
     * 内存与纹理：固定纹理池上限，避免流送池无限涨；同时压低单次流送的临时内存。
     *
     * 只在用户选择了纹理池时接管；选“默认”时把这几个键全部删掉，
     * 防止降档后旧值留在文件里继续生效。
     */
    private fun applyMemoryCvars(doc: IniDocument, params: GfxParams) {
        val s = ConfigSchema.SECTION_CONSOLE_VARS
        val managed = listOf(
            ConfigSchema.KEY_STREAMING_FIXED_POOL,
            ConfigSchema.KEY_STREAMING_POOL,
            ConfigSchema.KEY_STREAMING_TEMP_MEMORY,
            ConfigSchema.KEY_STREAMING_SCREEN_SIZE,
        )
        if (params.streamingPoolMb > 0) {
            doc.set(ConfigSchema.KEY_STREAMING_FIXED_POOL, "1", s)
            doc.set(ConfigSchema.KEY_STREAMING_POOL, params.streamingPoolMb.toString(), s)
            doc.set(ConfigSchema.KEY_STREAMING_TEMP_MEMORY, "32", s)
            doc.set(ConfigSchema.KEY_STREAMING_SCREEN_SIZE, "1920", s)
        } else {
            managed.forEach { doc.remove(it, s) }
        }

        doc.set(ConfigSchema.KEY_STREAMING_DROP_MIPS, if (params.streamingDropMips) "1" else "0", s)

        if (params.streamingMipBias > 0) {
            doc.set(ConfigSchema.KEY_STREAMING_MIP_BIAS, params.streamingMipBias.toString(), s)
        } else {
            doc.remove(ConfigSchema.KEY_STREAMING_MIP_BIAS, s)
        }
    }

    /**
     * 阴影质量：只写真正随档位变化的四项（分辨率/CSM 分辨率/距离/剔除阈值）。
     * 级联数（引擎上限 4）与过渡系数（上限 1.0）在所有档位都是同一个值，写了也没区别，不控制。
     */
    private fun applyShadowCvars(doc: IniDocument, params: GfxParams) {
        val s = ConfigSchema.SECTION_CONSOLE_VARS
        val keys = listOf(
            ConfigSchema.KEY_SHADOW_MAX_RESOLUTION,
            ConfigSchema.KEY_SHADOW_MAX_CSM_RESOLUTION,
            ConfigSchema.KEY_SHADOW_DISTANCE_SCALE,
            ConfigSchema.KEY_SHADOW_RADIUS_THRESHOLD,
        )
        if (params.shadowQuality > 0) {
            val tier = ParamSpec.SHADOW_TIERS[params.shadowQuality.coerceIn(0, ParamSpec.QUALITY_TIER_MAX)]
            doc.set(ConfigSchema.KEY_SHADOW_MAX_RESOLUTION, trimFloat(tier.maxResolution), s)
            doc.set(ConfigSchema.KEY_SHADOW_MAX_CSM_RESOLUTION, trimFloat(tier.maxCsmResolution), s)
            doc.set(ConfigSchema.KEY_SHADOW_DISTANCE_SCALE, trimFloat(tier.distanceScale), s)
            doc.set(ConfigSchema.KEY_SHADOW_RADIUS_THRESHOLD, trimFloat(tier.radiusThreshold), s)
        } else {
            keys.forEach { doc.remove(it, s) }
        }
    }

    /**
     * 反射质量：三档全部高于官方最高档。核心是 `r.SSR.MaxRoughness`（官方 0.4，只有很光滑的
     * 表面才出反射）和 `r.SkyLight.CubemapMaxResolution`（官方 128），再配 SSR 质量、SSGI 质量、
     * 反射捕获分辨率、去噪采样数与 VRS 降采样。
     * Lumen 的平台与许可开关由 applyLumenCvars 单独管理。
     */
    private fun applyReflectionCvars(doc: IniDocument, params: GfxParams) {
        val s = ConfigSchema.SECTION_CONSOLE_VARS
        val keys = listOf(
            ConfigSchema.KEY_SSR_QUALITY,
            ConfigSchema.KEY_SSGI_QUALITY,
            ConfigSchema.KEY_REFLECTION_CAPTURE_RES,
            ConfigSchema.KEY_SSR_MAX_ROUGHNESS,
            ConfigSchema.KEY_REFLECTION_DENOISER_SAMPLES,
            ConfigSchema.KEY_VRS_SSR,
            ConfigSchema.KEY_SKYLIGHT_CUBEMAP_RES,
        )
        if (params.reflectionQuality > 0) {
            val tier = ParamSpec.REFLECTION_TIERS[params.reflectionQuality.coerceIn(0, ParamSpec.QUALITY_TIER_MAX)]
            doc.set(ConfigSchema.KEY_SSR_QUALITY, trimFloat(tier.ssrQuality), s)
            doc.set(ConfigSchema.KEY_SSGI_QUALITY, trimFloat(tier.ssgiQuality), s)
            doc.set(ConfigSchema.KEY_REFLECTION_CAPTURE_RES, trimFloat(tier.captureResolution), s)
            doc.set(ConfigSchema.KEY_SSR_MAX_ROUGHNESS, trimFloat(tier.maxRoughness), s)
            doc.set(ConfigSchema.KEY_REFLECTION_DENOISER_SAMPLES, trimFloat(tier.denoiserSamples), s)
            doc.set(ConfigSchema.KEY_VRS_SSR, trimFloat(tier.vrsSsr), s)
            doc.set(ConfigSchema.KEY_SKYLIGHT_CUBEMAP_RES, trimFloat(tier.skyLightCubemap), s)
        } else {
            keys.forEach { doc.remove(it, s) }
        }
    }

    /**
     * ANF 的两条 CVar 是"能不能用"的总闸门，游戏自身从不注册它们（全库只有 Find 没有 Register），
     * 只能靠 ini 造出来。关掉 ANF 时一并移除，让游戏界面里的选项随之消失。
     */
    private fun applyAnfCvars(doc: IniDocument, params: GfxParams) {
        // 渲染分辨率也写进 [ConsoleVariables]：设备档案只在该机型被匹配到时才执行，
        // 少数机型匹配不到就会完全失效；Engine.ini 是全局的，可作兜底。
        val percent = "100"
        doc.set(ConfigSchema.KEY_R_SCREEN_PERCENT_GLOBAL, percent, ConfigSchema.SECTION_CONSOLE_VARS)
        doc.remove(ConfigSchema.KEY_R_SECONDARY_PERCENT_GLOBAL, ConfigSchema.SECTION_CONSOLE_VARS)

        // 实机可能由 DeviceProfile 覆盖此值，因此还要在匹配的机型段写入相同倍率。
        doc.set(ConfigSchema.KEY_CONTENT_SCALE, trimFloat(params.renderScale), ConfigSchema.SECTION_CONSOLE_VARS)

        // 兼容读取 [SystemSettings] 的版本。
        doc.set(ConfigSchema.KEY_R_SCREEN_PERCENT_GLOBAL, percent, ConfigSchema.SECTION_SYSTEM_SETTINGS)
        doc.remove(ConfigSchema.KEY_R_SECONDARY_PERCENT_GLOBAL, ConfigSchema.SECTION_SYSTEM_SETTINGS)
        doc.set(ConfigSchema.KEY_CONTENT_SCALE, trimFloat(params.renderScale), ConfigSchema.SECTION_SYSTEM_SETTINGS)

        // 抗锯齿「关闭」：只改 Graphics_AntiAliasing 不一定生效，把两个 CVar 一起压成 0。
        if (params.antiAliasing.disablesCvars) {
            doc.set(ConfigSchema.KEY_AA_CVAR, "0", ConfigSchema.SECTION_CONSOLE_VARS)
            doc.set(ConfigSchema.KEY_MOBILE_AA_CVAR, "0", ConfigSchema.SECTION_CONSOLE_VARS)
        } else {
            doc.remove(ConfigSchema.KEY_AA_CVAR, ConfigSchema.SECTION_CONSOLE_VARS)
            doc.remove(ConfigSchema.KEY_MOBILE_AA_CVAR, ConfigSchema.SECTION_CONSOLE_VARS)
        }

        // 游戏设置里那两行读的不是 bANFSR / bANFFRC，而是这两个 CVar：
        //   「ANF 超分」←→ r.AIFF.Enabled
        //   「ANF 插帧」←→ r.AIFF.FRC.Enable
        // 注意：Enabled 同时是 SupportSR/SupportFRC 的总闸门（为 0 时两行都不出现），
        // 所以只要任一开关打开就必须写 1，不能跟着超分开关关掉。
        // 插帧以前从来没写过 FRC.Enable，导致插帧开关在游戏里没有对应项——
        // 现在补上，让「插帧」开关真正控制「插帧」那一行。
        if (params.anfSr || params.anfFrc) {
            doc.set(ConfigSchema.KEY_AIFF_ALLOWED, "1", ConfigSchema.SECTION_CONSOLE_VARS)
            doc.set(ConfigSchema.KEY_AIFF_ENABLED, "1", ConfigSchema.SECTION_CONSOLE_VARS)
            doc.set(
                ConfigSchema.KEY_AIFF_FRC_ENABLE,
                if (params.anfFrc) "1" else "0",
                ConfigSchema.SECTION_CONSOLE_VARS,
            )
        } else {
            doc.remove(ConfigSchema.KEY_AIFF_ALLOWED, ConfigSchema.SECTION_CONSOLE_VARS)
            doc.remove(ConfigSchema.KEY_AIFF_ENABLED, ConfigSchema.SECTION_CONSOLE_VARS)
            doc.remove(ConfigSchema.KEY_AIFF_FRC_ENABLE, ConfigSchema.SECTION_CONSOLE_VARS)
        }
    }

    /**
     * 强制开启 Lumen 光照：
     * - Engine.ini 写工程级开关 bSupportsVulkanMobileLumen 与 GI/反射方法；
     * - [ConsoleVariables] 写入 Lumen 许可项。
     */
    private fun applyLumenCvars(doc: IniDocument, params: GfxParams) {
        val rs = ConfigSchema.SECTION_ENGINE
        val api = ConfigSchema.SECTION_ANDROID_RUNTIME
        val cv = ConfigSchema.SECTION_CONSOLE_VARS
        if (params.forceLumen) {
            // 同段重复键可能让游戏和助手读到不同的反射方法。
            if (doc.keysIn(rs).count { it.equals(ConfigSchema.KEY_REFLECTION_METHOD, true) } > 1) {
                doc.remove(ConfigSchema.KEY_REFLECTION_METHOD, rs)
            }
            if (doc.keysIn(cv).count { it.equals(ConfigSchema.KEY_LUMEN_REFLECTIONS_ALLOW, true) } > 1) {
                doc.remove(ConfigSchema.KEY_LUMEN_REFLECTIONS_ALLOW, cv)
            }

            doc.set(ConfigSchema.KEY_SUPPORTS_VULKAN_MOBILE_LUMEN, "True", api)
            doc.set(ConfigSchema.KEY_DYNAMIC_GI_METHOD, "1", rs)
            doc.set(ConfigSchema.KEY_REFLECTION_METHOD, "1", rs)
            doc.set(ConfigSchema.KEY_LUMEN_DIFFUSE_INDIRECT_ALLOW, "1", cv)
            doc.set(ConfigSchema.KEY_LUMEN_REFLECTIONS_ALLOW, "1", cv)
            doc.set(ConfigSchema.KEY_LUMEN_TRACE_MESH_SDF_ALLOW, "1", cv)
            doc.set(ConfigSchema.KEY_MOBILE_LUMEN_COMPOSITE, "1", cv)
        } else {
            doc.remove(ConfigSchema.KEY_SUPPORTS_VULKAN_MOBILE_LUMEN, api)
            doc.remove(ConfigSchema.KEY_DYNAMIC_GI_METHOD, rs)
            doc.remove(ConfigSchema.KEY_REFLECTION_METHOD, rs)
            doc.remove(ConfigSchema.KEY_LUMEN_DIFFUSE_INDIRECT_ALLOW, cv)
            doc.remove(ConfigSchema.KEY_LUMEN_REFLECTIONS_ALLOW, cv)
            doc.remove(ConfigSchema.KEY_LUMEN_TRACE_MESH_SDF_ALLOW, cv)
            doc.remove(ConfigSchema.KEY_MOBILE_LUMEN_COMPOSITE, cv)
        }
        LumenQuality.apply(doc, params)
    }

    private fun writeMobileLumen(doc: IniDocument, anchor: String?, enabled: Boolean) {
        doc.set(ConfigSchema.KEY_B_MOBILE_LUMEN, bool(enabled), anchor ?: ConfigSchema.SECTION_GAME_USER)
        val methods = mapOf("GIMethod" to "1", "ReflectionMethod" to "1")
        doc.updateOverrides(
            anchor ?: ConfigSchema.SECTION_GAME_USER, "; NteGfx.LumenMethods",
            methods.keys, if (enabled) methods else emptyMap(),
        )
    }

    // 平台键沿用旧版接管逻辑。距离场按段保存，关闭后还原原值或缺键状态。
    private fun applyLumenDeviceCvar(text: String, enabled: Boolean): String {
        val platform = ConfigSchema.KEY_USE_MOBILE_LUMEN_SHADER_PLATFORM
        val entry = Regex("""\+?CVars\s*=\s*([^=\s]+)\s*=.*""", RegexOption.IGNORE_CASE)
        val marker = "; NteGfx.LumenDistance"
        val saved = "$marker.Previous "
        val output = ArrayList<String>()
        var profile = false
        var generated = false
        for (raw in text.split('\n')) {
            val line = raw.trim()
            if (line.startsWith('[') && line.endsWith(']')) {
                profile = line.endsWith(" DeviceProfile]", ignoreCase = true)
                generated = false
                output.add(raw)
                if (profile && enabled) {
                    val cr = if (raw.endsWith('\r')) "\r" else ""
                    output.add("CVars=$platform=1$cr")
                    output.add(marker + cr)
                    output.add("CVars=r.DistanceFields=1$cr")
                }
                continue
            }
            if (!profile) {
                output.add(raw)
                continue
            }
            if (line == marker) {
                generated = true
                continue
            }
            val original = raw.removePrefix(saved)
            val key = entry.matchEntire(original.trim())?.groupValues?.get(1)
            when {
                key.equals(platform, true) -> Unit
                key.equals("r.DistanceFields", true) && generated -> Unit
                key.equals("r.DistanceFields", true) -> output.add(if (enabled) saved + original else original)
                else -> output.add(raw)
            }
            generated = false
        }
        return output.joinToString("\n")
    }

    private const val FPS_MARK = "; NteGfx.LumenFPS"
    private const val SAVED_FPS = "; NteGfx.PreviousFPS "
    private val fpsLine = Regex("""[ \t]*\+?CVars[ \t]*=[ \t]*t\.MaxFPS[ \t]*=.*""", RegexOption.IGNORE_CASE)

    // 只移除本助手生成的帧率行。用户或模板已有的上限按段保留，关闭时原样恢复。
    private fun lumenProfiles(text: String, params: GfxParams): String {
        val source = applyLumenDeviceCvar(text, params.forceLumen)
        if (!params.unlockLumenFps && FPS_MARK !in source && SAVED_FPS !in source) return source
        val lines = source.split('\n')
        val output = ArrayList<String>(lines.size)
        var profile = false
        var generated = false
        for (raw in lines) {
            val line = raw.trimEnd('\r')
            if (line == FPS_MARK) {
                generated = true
                continue
            }
            val skip = generated && fpsLine.matches(line)
            generated = false
            if (skip) continue
            val trimmed = line.trim()
            if (trimmed.startsWith('[') && trimmed.endsWith(']')) {
                profile = trimmed.endsWith(" DeviceProfile]", ignoreCase = true)
                output.add(raw)
                if (profile && params.unlockLumenFps) {
                    val cr = if (raw.endsWith('\r')) "\r" else ""
                    output.add("$FPS_MARK$cr")
                    output.add("CVars=t.MaxFPS=${params.frameRateLimit}$cr")
                }
                continue
            }
            val original = raw.removePrefix(SAVED_FPS)
            output.add(if (profile && params.unlockLumenFps && fpsLine.matches(original.trimEnd('\r'))) {
                SAVED_FPS + original
            } else original)
        }
        return output.joinToString("\n")
    }

    fun replaceCvar(text: String, key: String, value: String): String {
        val regex = cvarRegex(key)
        if (!regex.containsMatchIn(text)) return text
        return regex.replace(text) { match -> match.groupValues[1] + value }
    }

    // ---------------------------------------------------------------- 初始化模板处理

    internal fun prepareInitialization(
        game: String?, device: String?, engine: String?,
        templates: Triple<String, String, String>, params: GfxParams,
        screenWidth: Int, screenHeight: Int, requiredProfiles: List<String>,
    ): Triple<String, String, String> {
        // 完整配置仍按原有“重新初始化”行为处理。修复时只替换损坏的来源。
        val repair = !ConfigClassifier.isInitialized(game, device, engine)
        fun usable(text: String?) = text?.takeIf { repair && ConfigClassifier.isPlainText(it) }
        val profiles = usable(device)?.let {
            buildDeviceProfiles(it, params, templates.second, requiredProfiles)
        } ?: templates.second
        val renderer = usable(engine)?.let {
            IniDocument.parse(it).apply {
                set(ConfigSchema.KEY_MARKER, "1", ConfigSchema.SECTION_ENGINE)
            }.toText()
        } ?: templates.third
        return prepareTemplate(
            usable(game) ?: templates.first, profiles, renderer,
            params, screenWidth, screenHeight, requiredProfiles,
        )
    }

    /**
     * 把内置模板整理成可写入的初版：对齐屏幕百分比口径、修正布尔拼写、替换为本机分辨率。
     * 不改变段落结构与未知键。
     */
    fun prepareTemplate(
        gameUser: String,
        device: String,
        engine: String,
        params: GfxParams,
        screenWidth: Int,
        screenHeight: Int,
        requiredProfiles: List<String> = emptyList(),
    ): Triple<String, String, String> {
        val percent = "100"

        var deviceText = device
        deviceText = replaceCvar(deviceText, ConfigSchema.KEY_CONTENT_SCALE, trimFloat(params.renderScale))
        deviceText = replaceCvar(deviceText, ConfigSchema.KEY_R_SCREEN_PERCENT, percent)
        deviceText = stripDeadDeviceCvars(deviceText)
        // 游戏实际匹配到的档案名如果不在模板里，补一段；否则这份配置永远不会被执行。
        deviceText = ensureProfileSections(deviceText, requiredProfiles, trimFloat(params.renderScale), percent)
        deviceText = normalizeWindowScale(lumenProfiles(deviceText, params))

        val gDoc = IniDocument.parse(gameUser)
        val gAnchor = if (gDoc.hasSection(ConfigSchema.SECTION_GAME_USER)) {
            ConfigSchema.SECTION_GAME_USER
        } else {
            null
        }
        writeFrameRate(gDoc, params, gAnchor)
        gDoc.set(ConfigSchema.KEY_DYNAMIC_RES, "False", gAnchor)
        gDoc.set(ConfigSchema.KEY_SCREEN_PERCENT, "100", gAnchor)
        gDoc.set(ConfigSchema.KEY_MOBILE_RES, "100.000000", gAnchor)
        if (gDoc.get("RayTracingQuality", gAnchor) == "Enable") gDoc.set("RayTracingQuality", "Disable", gAnchor)
        gDoc.set(ConfigSchema.KEY_AFME, bool(params.frameGeneration), gAnchor)
        gDoc.set(ConfigSchema.KEY_HWFG, bool(params.frameGeneration), gAnchor)
        gDoc.set(ConfigSchema.KEY_MFRC, bool(params.frameGeneration), gAnchor)
        gDoc.set(ConfigSchema.KEY_FSR_FG, bool(params.frameGeneration), gAnchor)
        gDoc.set(ConfigSchema.KEY_QUALITY, params.qualityPreset.toString(), gAnchor)
        writeScalability(gDoc, params)
        gDoc.set(ConfigSchema.KEY_NPC_QUALITY, params.npcQuality.toString(), gAnchor)
        writeGameSettings(gDoc, params, gAnchor)
        gDoc.set(ConfigSchema.KEY_AA_METHOD, params.antiAliasing.iniValue, gAnchor)
        gDoc.set(ConfigSchema.KEY_ANF_SR, bool(params.anfSr), gAnchor)
        gDoc.set(ConfigSchema.KEY_ANF_FRC, bool(params.anfFrc), gAnchor)
        writeMobileLumen(gDoc, gAnchor, params.forceLumen)
        gDoc.set(ConfigSchema.KEY_SHARPEN, trimFloat(params.sharpen), ConfigSchema.SECTION_SETTING)

        val width = if (screenWidth > 0) screenWidth else 2780
        val height = if (screenHeight > 0) screenHeight else 1264
        gDoc.set(ConfigSchema.KEY_RES_X, width.toString(), gAnchor)
        gDoc.set(ConfigSchema.KEY_RES_Y, height.toString(), gAnchor)
        gDoc.set("LastUserConfirmedResolutionSizeX", width.toString(), gAnchor)
        gDoc.set("LastUserConfirmedResolutionSizeY", height.toString(), gAnchor)
        gDoc.set("DesiredScreenWidth", width.toString(), gAnchor)
        gDoc.set("DesiredScreenHeight", height.toString(), gAnchor)

        val eDoc = IniDocument.parse(engine)
        val eAnchor = if (eDoc.hasSection(ConfigSchema.SECTION_ENGINE)) ConfigSchema.SECTION_ENGINE else null
        eDoc.set(ConfigSchema.KEY_COLOR_MIN, trimFloat(params.colorMin), eAnchor)
        eDoc.set(ConfigSchema.KEY_COLOR_MID, trimFloat(params.colorMid), eAnchor)
        eDoc.set(ConfigSchema.KEY_COLOR_MAX, trimFloat(params.colorMax), eAnchor)
        applyAnfCvars(eDoc, params)
        // 首次接管时也要把距离增强写进去，否则用户选的档位会被初始化流程吞掉。
        applyDistanceCvars(eDoc, params)
        applyMemoryCvars(eDoc, params)
        // 阴影/反射同样必须写：初始化时如果把用户已选档位丢了，
        // 写回读校验（verify）就会对不上，用户看到的就是"初始化写入完成但校验未通过"。
        applyShadowCvars(eDoc, params)
        applyReflectionCvars(eDoc, params)
        applyLumenCvars(eDoc, params)

        return Triple(gDoc.toText(), deviceText, eDoc.toText())
    }

    // ---------------------------------------------------------------- 兜底模板

    fun templateGameUserSettings(params: GfxParams, screenWidth: Int, screenHeight: Int): String =
        buildString {
            appendLine("[${ConfigSchema.SECTION_GAME_USER}]")
            appendLine("Version=5")
            appendLine("${ConfigSchema.KEY_FRAME_RATE}=${f6(params.frameRateLimit)}")
            appendLine("${ConfigSchema.KEY_DYNAMIC_RES}=False")
            appendLine("${ConfigSchema.KEY_SCREEN_PERCENT}=100")
            appendLine("${ConfigSchema.KEY_MOBILE_RES}=100.000000")
            appendLine("${ConfigSchema.KEY_RES_X}=$screenWidth")
            appendLine("${ConfigSchema.KEY_RES_Y}=$screenHeight")
            appendLine("${ConfigSchema.KEY_AFME}=${bool(params.frameGeneration)}")
            appendLine("${ConfigSchema.KEY_HWFG}=${bool(params.frameGeneration)}")
            appendLine("${ConfigSchema.KEY_MFRC}=${bool(params.frameGeneration)}")
            appendLine("${ConfigSchema.KEY_FSR_FG}=${bool(params.frameGeneration)}")
            appendLine()
            appendLine("[${ConfigSchema.SECTION_SETTING}]")
            appendLine("${ConfigSchema.KEY_SHARPEN}=${trimFloat(params.sharpen)}")
        }

    fun templateDeviceProfiles(params: GfxParams): String {
        val percent = "100"
        return buildString {
            appendLine("[Android_Default DeviceProfile]")
            appendLine("CVars=${ConfigSchema.KEY_CONTENT_SCALE}=${trimFloat(params.renderScale)}")
            appendLine("CVars=${ConfigSchema.KEY_LARGE_DEVIATION}=0")
            appendLine("CVars=${ConfigSchema.KEY_R_SCREEN_PERCENT}=$percent")
        }
    }

    fun templateEngine(params: GfxParams): String = buildString {
        appendLine("[${ConfigSchema.SECTION_ENGINE}]")
        appendLine("${ConfigSchema.KEY_COLOR_MIN}=${trimFloat(params.colorMin)}")
        appendLine("${ConfigSchema.KEY_COLOR_MID}=${trimFloat(params.colorMid)}")
        appendLine("${ConfigSchema.KEY_COLOR_MAX}=${trimFloat(params.colorMax)}")
        // 防伪标记：走兜底模板时也必须带上，否则内置资源与兜底产物不一致
        appendLine("${ConfigSchema.KEY_MARKER}=1")
    }

    // ---------------------------------------------------------------- 工具

    private fun String.toUeBool(): Boolean = when (trim().lowercase(Locale.US)) {
        "true", "1", "yes" -> true
        else -> false
    }

    private fun bool(value: Boolean): String = if (value) "True" else "False"

    private fun f6(value: Number): String = String.format(Locale.US, "%.6f", value.toFloat())

    fun trimFloat(value: Float): String {
        val text = String.format(Locale.US, "%.4f", value)
        return text.trimEnd('0').trimEnd('.')
    }
}
