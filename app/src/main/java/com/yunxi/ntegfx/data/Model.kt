package com.yunxi.ntegfx.data

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 区服类型：决定配置页走哪条实现。
 *
 * - [UE_INI]：异环系，读写 `GameUserSettings.ini` / `Engine.ini`；
 * - [UNITY_FPS]：蓝色星原，Unity 引擎，只改 `Application.targetFrameRate`，没有 ini 可写；
 * - [UNITY_PREFS]：星布谷地，Unity 引擎，帧率存在 PlayerPrefs（`*.v2.playerprefs.xml`），
 *   用 root 直接改设置文件，不需要 LSPosed。
 */
enum class ChannelKind { UE_INI, UNITY_FPS, UNITY_PREFS, ENDFIELD }

/**
 * 游戏配置目标：异环的五个区服，以及蓝色星原和星布谷地的游戏入口。
 * 蓝色星原的具体包名由 [AzurRegion] 在下级选择，星布谷地由 [PetitRegion] 选择。
 */
enum class Channel(
    val pkg: String,
    val shortName: String,
    val fullNameZh: String,
    val fullNameEn: String,
    val kind: ChannelKind = ChannelKind.UE_INI,
) {
    OFFICIAL("com.hottagames.yh.laohu", "官服", "官服", "Official server"),
    BILI("com.hottagames.yh.bilibili", "B服", "哔哩哔哩服", "bilibili server"),
    GLOBAL("tw.com.iwplay.nte", "台服", "台服", "TW server"),
    INTL("com.hottagames.nte", "国际服", "国际服", "International server"),
    PW("com.pwrd.yh.laohu", "完美服", "完美世界服", "Perfect World"),

    /**
     * 蓝色星原：旅谣（Unity 2022.3 / IL2CPP）。
     *
     * 顶层只显示「蓝色星原」，不指定区服；官服/B服/台服在配置页的 [AzurRegion] 里选。
     */
    AZUR("com.manjuu.promilia", "蓝", "蓝色星原", "Azur Promilia", ChannelKind.UNITY_FPS),

    /**
     * 星布谷地（Petit Planet，Unity 2022.3 / IL2CPP）。
     *
     * 帧率不走 LSPosed：游戏把画质设置序列化后存进 Unity PlayerPrefs
     * （`shared_prefs/<包名>.v2.playerprefs.xml`），其中 key=20 是画面帧率。
     * 关闭游戏后用 root 改这个文件即可，具体包名由 [PetitRegion] 选择。
     */
    PETIT("com.miHoYo.Planet", "星", "星布谷地", "Petit Planet", ChannelKind.UNITY_PREFS),
    ENDFIELD(EndfieldGraphics.PACKAGE, "终", "明日方舟：终末地", "Arknights: Endfield", ChannelKind.ENDFIELD);

    /** 规格 3.1：统一使用 /data/user/0 展开形式。仅 UE 通道有意义。 */
    val configDir: String
        get() = "/data/user/0/$pkg/files/UnrealGame/HT/HT/Saved/Config/Android"

    /**
     * 游戏日志目录。`HT.log` 里有一行 `LogAndroid: Selected Device Profile: [XXX]`，
     * 它是游戏**实际匹配到的机型档案名**——决定 DeviceProfiles.ini 里哪一段会执行。
     */
    val logDir: String
        get() = "/data/user/0/$pkg/files/UnrealGame/HT/HT/Saved/Logs"

    val usesIni: Boolean get() = kind == ChannelKind.UE_INI

    companion object {
        fun ofPackage(pkg: String?): Channel? = when {
            AzurRegion.ofPackage(pkg) != null -> AZUR
            PetitRegion.ofPackage(pkg) != null -> PETIT
            EndfieldRegion.ofPackage(pkg) != null -> ENDFIELD
            else -> entries.firstOrNull { it.pkg == pkg }
        }
    }
}

/** 蓝色星原的三个包名。 */
enum class AzurRegion(
    val pkg: String,
    val labelZh: String,
    val labelEn: String,
) {
    OFFICIAL("com.manjuu.promilia", "官服", "Official"),
    BILI("com.manjuu.promilia.bilibili", "B服", "bilibili"),
    TW("gg.com.jimi.azurpromilia", "台服", "TW");

    companion object {
        fun ofPackage(pkg: String?): AzurRegion? = entries.firstOrNull { it.pkg == pkg }
    }
}

/** 可选的帧率上限。 */
object AzurFpsOptions {
    const val DEFAULT = 120
    const val MIN = 30
    const val MAX = 240
    val values = listOf(90, 120, 144, 165)

    fun isPreset(value: Int): Boolean = value in values

    fun isValid(value: Int?): Boolean = value != null && value in MIN..MAX
}

/**
 * 蓝色星原渲染分辨率档位。
 *
 * 只存目标高度（1080/1440/2160），宽度由设备屏幕比例换算，
 * 这样平板 16:10、手机 20:9 都不会被拉成 16:9。
 */
object AzurResolutionOptions {
    /** 0 = 设备原生屏幕分辨率（2880×1800 这类），不是某个固定高度。 */
    const val DEVICE = 0
    const val DEFAULT = 1440
    val values = listOf(1080, 1440, 2160, DEVICE)

    fun isValid(value: Int?): Boolean = value != null && value in values
}

/**
 * 星布谷地的三个区服包名。
 *
 * 官服包名来自安装包（`com.miHoYo.Planet`），国际服来自 Google Play
 * （`com.HoYoverse.Planet`）。B服沿用米哈游一贯的 `.bilibili` 后缀命名，
 * 官方页面写的是「官B同服」，说明 B 服客户端存在；没有包体，包名按同厂规则推断。
 */
enum class PetitRegion(
    val pkg: String,
    val labelZh: String,
    val labelEn: String,
) {
    OFFICIAL("com.miHoYo.Planet", "官服", "Official"),
    BILI("com.miHoYo.Planet.bilibili", "B服", "bilibili"),
    GLOBAL("com.HoYoverse.Planet", "国际服", "Global");

    companion object {
        fun ofPackage(pkg: String?): PetitRegion? = entries.firstOrNull { it.pkg == pkg }
    }
}

/**
 * 星布谷地的强制帧率档位（LSPosed 注入）。
 *
 * 手机端默认锁 30 帧；模块直接调用 Unity 的 `Application::set_targetFrameRate`，
 * 所以按设备能力提供 60 / 90 / 120 三档，关闭注入时还原 30。
 */
object PetitFpsOptions {
    const val DEFAULT = 60
    const val MIN = 30
    const val MAX = 240
    val presets = listOf(60, 90, 120)

    fun isPreset(fps: Int?): Boolean = fps != null && fps in presets

    fun isValid(fps: Int?): Boolean = fps != null && fps in MIN..MAX
}

/**
 * 星布谷地渲染分辨率档位。
 *
 * 只存目标高度（1080/1440/2160），宽度由模块按设备当前屏幕比例换算；
 * 0 = 设备原生分辨率。
 */
object PetitResolutionOptions {
    const val DEVICE = 0
    const val DEFAULT = 1440
    val values = listOf(1080, 1440, 2160, DEVICE)

    fun isValid(value: Int?): Boolean = value != null && value in values

    fun labelZh(value: Int): String = when (value) {
        1080 -> "1K"
        1440 -> "2K"
        2160 -> "3K"
        else -> "设备"
    }

    fun labelEn(value: Int): String = when (value) {
        1080 -> "1K"
        1440 -> "2K"
        2160 -> "3K"
        else -> "Device"
    }
}

/** 规格 3.4：由文件内容判定的三态，外加"目录不存在"。 */
enum class ConfigState {
    NOT_INITIALIZED,
    ORIGINAL,
    APPLIED,
    UNKNOWN,
}

enum class ParamKey {
    FRAME_RATE,
    RENDER_SCALE,
    FRAME_GENERATION,
    ANF_SR,
    ANF_FRC,
    SHARPEN,
    TONE_PRESET,
    COLOR_MIN,
    COLOR_MID,
    COLOR_MAX,
    QUALITY_PRESET,
    NPC_QUALITY,
    AA_METHOD,
    SHADOW_QUALITY,
    REFLECTION_QUALITY,
    LIGHTING_EFFECTS,
    DIST_VIEW,
    DIST_FOLIAGE,
    DIST_MESH_LOD,
    DIST_STREAMING,
    DIST_FOLIAGE_DENSITY,
    DIST_SKEL_LOD_RADIUS,

    // 游戏设置（非画质）
    CAMERA_SHAKE,
    DAMAGE_FLOATS,
    NPC_DIALOG_MARK,
    PLAYER_BUFFER,
    MONSTER_BUFFER,
    LOCK_DIRECTION,
    MANUAL_LOCK,
    AIM_ASSIST,
    CLIMB_ONLY_FALLING,
    JOYSTICK_MODE,
    RESET_CAMERA_LOCK,
    AUTO_MODIFY_CAMERA,
    SEMI_AUTO_THROTTLE,
    AUTO_DRIVING_CAMERA,
    SURROUND_SOUND,
    AUDIO_CULTURE,

    // 内存与纹理
    STREAMING_POOL,
    STREAMING_MIP_BIAS,
    STREAMING_DROP_MIPS;

    val isBoolean: Boolean
        get() = this == FRAME_GENERATION || this == ANF_SR ||
            this == ANF_FRC || this == LIGHTING_EFFECTS ||
            this == CAMERA_SHAKE || this == DAMAGE_FLOATS ||
            this == NPC_DIALOG_MARK || this == PLAYER_BUFFER ||
            this == MONSTER_BUFFER || this == MANUAL_LOCK ||
            this == AIM_ASSIST || this == CLIMB_ONLY_FALLING ||
            this == RESET_CAMERA_LOCK || this == AUTO_MODIFY_CAMERA ||
            this == SEMI_AUTO_THROTTLE || this == AUTO_DRIVING_CAMERA ||
            this == STREAMING_DROP_MIPS
}

data class ParamDiff(
    val key: ParamKey,
    val from: Float,
    val to: Float,
)

/** 抗锯齿算法，对应 `MobileAAMethod`。 */
enum class AaMethod(val iniValue: String) {
    OFF("None"),
    GSR("GSR"),
    TAA("TAA");

    /** 关闭时同时要把这两个 CVar 压成 0，只改设置项不一定生效。 */
    val disablesCvars: Boolean get() = this == OFF

    companion object {
        fun from(value: String?): AaMethod =
            entries.firstOrNull { it.iniValue.equals(value?.trim(), ignoreCase = true) } ?: TAA
    }
}

/** 游戏画质预设，对应 `GraphicQualityLevel` 的 0–4。 */
enum class QualityPreset(val level: Int) {
    PERFORMANCE(0),
    SMOOTH(1),
    BALANCED(2),
    EXTREME(3),
    ORIGINAL(4);

    companion object {
        fun from(value: Int?): QualityPreset =
            entries.firstOrNull { it.level == value } ?: ORIGINAL
    }
}

/**
 * 色调曲线一键预设，绑定 `r.Color.Min/Mid/Max` 三元组。
 * 数值取自实测文档：Min=0 保持最深黑场；Mid 决定整体明度（0.9 明显偏亮、0.2 偏黑）；
 * Max 控制高光压缩程度。所有取值均落在 ParamSpec 的 0.05 网格与钳位区间内。
 */
enum class TonePreset(
    val colorMin: Float,
    val colorMid: Float,
    val colorMax: Float,
) {
    /** 游戏原版曲线：0.00 / 0.60 / 1.20。 */
    STANDARD(0.00f, 0.60f, 1.20f),
    /** 抬黑位、提中间调，画面更柔更亮，适合暗场景。 */
    SOFT(0.05f, 0.70f, 1.25f),
    /** 压中间调、抬白点，对比更强、画面更通透。 */
    PUNCHY(0.00f, 0.50f, 1.40f),
    /** 整体提亮，适合户外强光下看清暗部。 */
    BRIGHT(0.00f, 0.75f, 1.30f),
    /** 压中间调与高光，暗部略抬，接近电影调色。 */
    CINEMATIC(0.05f, 0.50f, 1.10f);

    /** 与给定参数是否一致（半步容差，滑条步进为 0.05）。 */
    fun matches(params: GfxParams): Boolean =
        abs(params.colorMin - colorMin) < 0.03f &&
            abs(params.colorMid - colorMid) < 0.03f &&
            abs(params.colorMax - colorMax) < 0.03f

    companion object {
        /** 当前参数不匹配任何预设时返回 null（界面显示为自定义）。 */
        fun currentOf(params: GfxParams): TonePreset? = entries.firstOrNull { it.matches(params) }
    }
}

/** 界面暴露的全部可调参数。 */
/**
 * `[ScalabilityGroups]` 里可逐项调节的分组。
 *
 * 只有在 `GraphicQualityLevel = -1`（自定义模式）时这些值才生效；
 * 档位为 0–4 时游戏会用预设覆盖它们。
 *
 * 其中 REFLECTION / SHADOW / GI / EFFECTS / LANDSCAPE 五组在游戏界面里没有入口，
 * 只能通过配置文件修改。
 */
enum class ScalabilityGroup(val iniKey: String, val hasGameUi: Boolean) {
    VIEW_DISTANCE("sg.ViewDistanceQuality", true),
    FOLIAGE("sg.FoliageQuality", true),
    TEXTURE("sg.TextureQuality", true),
    SHADING("sg.ShadingQuality", true),
    POST_PROCESS("sg.PostProcessQuality", true),
    REFLECTION("sg.ReflectionQuality", false),
    SHADOW("sg.ShadowQuality", false),
    GI("sg.GlobalIlluminationQuality", false),
    EFFECTS("sg.EffectsQuality", false),
    LANDSCAPE("sg.LandscapeQuality", false);

    fun of(p: GfxParams): Int = when (this) {
        VIEW_DISTANCE -> p.sgViewDistance
        FOLIAGE -> p.sgFoliage
        TEXTURE -> p.sgTexture
        SHADING -> p.sgShading
        POST_PROCESS -> p.sgPostProcess
        REFLECTION -> p.sgReflection
        SHADOW -> p.sgShadow
        GI -> p.sgGlobalIllumination
        EFFECTS -> p.sgEffects
        LANDSCAPE -> p.sgLandscape
    }

    fun apply(p: GfxParams, level: Int): GfxParams = when (this) {
        VIEW_DISTANCE -> p.copy(sgViewDistance = level)
        FOLIAGE -> p.copy(sgFoliage = level)
        TEXTURE -> p.copy(sgTexture = level)
        SHADING -> p.copy(sgShading = level)
        POST_PROCESS -> p.copy(sgPostProcess = level)
        REFLECTION -> p.copy(sgReflection = level)
        SHADOW -> p.copy(sgShadow = level)
        GI -> p.copy(sgGlobalIllumination = level)
        EFFECTS -> p.copy(sgEffects = level)
        LANDSCAPE -> p.copy(sgLandscape = level)
    }
}

data class GfxParams(
    val frameRateLimit: Int = 120,
    val renderScale: Float = 2.0f,
    val frameGeneration: Boolean = true,
    /** ANF 超分（AIFF SR），需要配合 libUnreal.so 补丁才会真正生效。 */
    val anfSr: Boolean = false,
    /** ANF 插帧（AIFF FRC）。开启 ANF 超分时游戏会自动关闭它。 */
    val anfFrc: Boolean = false,
    val sharpen: Float = 0.10f,
    val colorMin: Float = 0.00f,
    val colorMid: Float = 0.60f,
    val colorMax: Float = 1.20f,
    val qualityPreset: Int = 4,
    /** 自定义档位下逐项生效的 [ScalabilityGroup] 值（0–4），仅 qualityPreset == -1 时使用。 */
    val sgViewDistance: Int = 4,
    val sgFoliage: Int = 4,
    val sgTexture: Int = 4,
    val sgShading: Int = 4,
    val sgPostProcess: Int = 4,
    val sgReflection: Int = 4,
    val sgShadow: Int = 4,
    val sgGlobalIllumination: Int = 4,
    val sgEffects: Int = 4,
    val sgLandscape: Int = 4,
    /** NPC / 车流密度档位（0–4），对应 NPCQuality。 */
    val npcQuality: Int = 3,
    val antiAliasing: AaMethod = AaMethod.TAA,
    /** 阴影质量四档（0=关，1=低，2=中，3=高），写入 Engine.ini `[ConsoleVariables]`。 */
    val shadowQuality: Int = 0,
    /** 反射质量四档（0=关，1=低，2=中，3=高）。 */
    val reflectionQuality: Int = 0,
    /** 综合光照效果（GI/间接光/天空/大气/云雾/光照/观感合并），只有开/关。 */
    val lightingEffects: Boolean = false,
    /**
     * 距离增强四档（0=关闭，1=中，2=高，3=极限），写进 Engine.ini 的 `[ConsoleVariables]`。
     *
     * 这四项和游戏内部的画质设置完全无关：游戏只管理分辨率/抗锯齿那几项，
     * 视距、植被、LOD、世界分区这些它不碰，所以 ini 里的值能留下来。
     * 代价是内存：中等档实测常驻内存从 3.3 GB 涨到 5.4 GB，极限档会把手机顶到 OOM。
     */
    val distView: Int = 0,
    /** 植被距离 = `foliage.LODDistanceScale` + `grass.CullDistanceScale`（LOD 距离 + 草地剔除距离）。 */
    val distFoliage: Int = 0,
    val distMeshLod: Int = 0,
    val distStreaming: Int = 0,
    /** 植被密度 = `foliage.DensityScale`，档位越高草木越密。 */
    val distFoliageDensity: Int = 0,
    /** 角色 LOD 半径 = `r.SkeletalMeshLODRadiusScale`，档位越高远处角色越晚降级。 */
    val distSkelLodRadius: Int = 0,

    // ---------------------------------------------------------------- 游戏设置（非画质）
    val cameraShake: Boolean = true,
    val damageFloats: Boolean = true,
    val npcDialogMark: Boolean = true,
    val playerBufferList: Boolean = true,
    val monsterBufferList: Boolean = true,
    /** LockType_None / LockType_JoystickAngle / LockType_Angle / LockType_Distance */
    val lockDirection: String = "LockType_None",
    val manualLockButton: Boolean = true,
    val aimAssist: Boolean = true,
    val climbOnlyWhenFalling: Boolean = true,
    /** Free / Fixed */
    val joystickMode: String = "Free",
    val resetCameraOnLock: Boolean = true,
    val autoModifyCamera: Boolean = true,
    val semiAutoThrottle: Boolean = false,
    val autoDrivingCamera: Boolean = true,
    /** 0=耳机，1=杜比全景声 */
    val surroundSound: Int = 0,
    /** AudioCulture：zh / ja / en */
    val audioCulture: String = "zh",

    // ---------------------------------------------------------------- 内存与纹理
    /** 纹理流送池上限（MB）；0 = 不接管，沿用游戏默认。 */
    val streamingPoolMb: Int = 0,
    /** 纹理 Mip 偏移：0=默认，1=降一级，2=降两级。 */
    val streamingMipBias: Int = 0,
    /** 纹理池超预算时允许丢 mip，避免硬撑到 OOM。 */
    val streamingDropMips: Boolean = true,
) {
    fun diffFrom(other: GfxParams): List<ParamDiff> {
        val list = mutableListOf<ParamDiff>()
        if (frameRateLimit != other.frameRateLimit) {
            list += ParamDiff(ParamKey.FRAME_RATE, other.frameRateLimit.toFloat(), frameRateLimit.toFloat())
        }
        if (renderScale != other.renderScale) {
            list += ParamDiff(ParamKey.RENDER_SCALE, other.renderScale, renderScale)
        }
        if (frameGeneration != other.frameGeneration) {
            list += ParamDiff(
                ParamKey.FRAME_GENERATION,
                if (other.frameGeneration) 1f else 0f,
                if (frameGeneration) 1f else 0f,
            )
        }
        if (anfSr != other.anfSr) {
            list += ParamDiff(ParamKey.ANF_SR, if (other.anfSr) 1f else 0f, if (anfSr) 1f else 0f)
        }
        if (anfFrc != other.anfFrc) {
            list += ParamDiff(ParamKey.ANF_FRC, if (other.anfFrc) 1f else 0f, if (anfFrc) 1f else 0f)
        }
        if (sharpen != other.sharpen) {
            list += ParamDiff(ParamKey.SHARPEN, other.sharpen, sharpen)
        }
        if (colorMin != other.colorMin) {
            list += ParamDiff(ParamKey.COLOR_MIN, other.colorMin, colorMin)
        }
        if (colorMid != other.colorMid) {
            list += ParamDiff(ParamKey.COLOR_MID, other.colorMid, colorMid)
        }
        if (colorMax != other.colorMax) {
            list += ParamDiff(ParamKey.COLOR_MAX, other.colorMax, colorMax)
        }
        if (qualityPreset != other.qualityPreset) {
            list += ParamDiff(ParamKey.QUALITY_PRESET, other.qualityPreset.toFloat(), qualityPreset.toFloat())
        }
        if (npcQuality != other.npcQuality) {
            list += ParamDiff(ParamKey.NPC_QUALITY, other.npcQuality.toFloat(), npcQuality.toFloat())
        }
        // 自定义档位下才比较各分组，避免预设模式下刷一堆无意义的差异；
        // 只比较软件里实际开放的分组，隐藏的 5 项不参与，防止产生看不见的差异。
        if (qualityPreset < 0 && other.qualityPreset < 0) {
            ScalabilityGroup.entries.filter { it.hasGameUi }.forEach { g ->
                val a = g.of(other)
                val b = g.of(this)
                if (a != b) list += ParamDiff(ParamKey.QUALITY_PRESET, a.toFloat(), b.toFloat())
            }
        }
        if (antiAliasing != other.antiAliasing) {
            list += ParamDiff(
                ParamKey.AA_METHOD,
                other.antiAliasing.ordinal.toFloat(),
                antiAliasing.ordinal.toFloat(),
            )
        }
        if (shadowQuality != other.shadowQuality) {
            list += ParamDiff(ParamKey.SHADOW_QUALITY, other.shadowQuality.toFloat(), shadowQuality.toFloat())
        }
        if (reflectionQuality != other.reflectionQuality) {
            list += ParamDiff(
                ParamKey.REFLECTION_QUALITY,
                other.reflectionQuality.toFloat(),
                reflectionQuality.toFloat(),
            )
        }
        if (lightingEffects != other.lightingEffects) {
            list += ParamDiff(
                ParamKey.LIGHTING_EFFECTS,
                if (other.lightingEffects) 1f else 0f,
                if (lightingEffects) 1f else 0f,
            )
        }
        if (distView != other.distView) {
            list += ParamDiff(ParamKey.DIST_VIEW, other.distView.toFloat(), distView.toFloat())
        }
        if (distFoliage != other.distFoliage) {
            list += ParamDiff(ParamKey.DIST_FOLIAGE, other.distFoliage.toFloat(), distFoliage.toFloat())
        }
        if (distMeshLod != other.distMeshLod) {
            list += ParamDiff(ParamKey.DIST_MESH_LOD, other.distMeshLod.toFloat(), distMeshLod.toFloat())
        }
        if (distStreaming != other.distStreaming) {
            list += ParamDiff(ParamKey.DIST_STREAMING, other.distStreaming.toFloat(), distStreaming.toFloat())
        }
        if (distFoliageDensity != other.distFoliageDensity) {
            list += ParamDiff(
                ParamKey.DIST_FOLIAGE_DENSITY,
                other.distFoliageDensity.toFloat(),
                distFoliageDensity.toFloat(),
            )
        }
        if (distSkelLodRadius != other.distSkelLodRadius) {
            list += ParamDiff(
                ParamKey.DIST_SKEL_LOD_RADIUS,
                other.distSkelLodRadius.toFloat(),
                distSkelLodRadius.toFloat(),
            )
        }

        fun boolDiff(key: ParamKey, before: Boolean, after: Boolean) {
            if (before != after) {
                list += ParamDiff(key, if (before) 1f else 0f, if (after) 1f else 0f)
            }
        }
        boolDiff(ParamKey.CAMERA_SHAKE, other.cameraShake, cameraShake)
        boolDiff(ParamKey.DAMAGE_FLOATS, other.damageFloats, damageFloats)
        boolDiff(ParamKey.NPC_DIALOG_MARK, other.npcDialogMark, npcDialogMark)
        boolDiff(ParamKey.PLAYER_BUFFER, other.playerBufferList, playerBufferList)
        boolDiff(ParamKey.MONSTER_BUFFER, other.monsterBufferList, monsterBufferList)
        boolDiff(ParamKey.MANUAL_LOCK, other.manualLockButton, manualLockButton)
        boolDiff(ParamKey.AIM_ASSIST, other.aimAssist, aimAssist)
        boolDiff(ParamKey.CLIMB_ONLY_FALLING, other.climbOnlyWhenFalling, climbOnlyWhenFalling)
        boolDiff(ParamKey.RESET_CAMERA_LOCK, other.resetCameraOnLock, resetCameraOnLock)
        boolDiff(ParamKey.AUTO_MODIFY_CAMERA, other.autoModifyCamera, autoModifyCamera)
        boolDiff(ParamKey.SEMI_AUTO_THROTTLE, other.semiAutoThrottle, semiAutoThrottle)
        boolDiff(ParamKey.AUTO_DRIVING_CAMERA, other.autoDrivingCamera, autoDrivingCamera)
        if (lockDirection != other.lockDirection) list += ParamDiff(ParamKey.LOCK_DIRECTION, 0f, 1f)
        if (joystickMode != other.joystickMode) list += ParamDiff(ParamKey.JOYSTICK_MODE, 0f, 1f)
        if (surroundSound != other.surroundSound) {
            list += ParamDiff(ParamKey.SURROUND_SOUND, other.surroundSound.toFloat(), surroundSound.toFloat())
        }
        if (audioCulture != other.audioCulture) list += ParamDiff(ParamKey.AUDIO_CULTURE, 0f, 1f)
        if (streamingPoolMb != other.streamingPoolMb) {
            list += ParamDiff(
                ParamKey.STREAMING_POOL,
                other.streamingPoolMb.toFloat(),
                streamingPoolMb.toFloat(),
            )
        }
        if (streamingMipBias != other.streamingMipBias) {
            list += ParamDiff(
                ParamKey.STREAMING_MIP_BIAS,
                other.streamingMipBias.toFloat(),
                streamingMipBias.toFloat(),
            )
        }
        if (streamingDropMips != other.streamingDropMips) {
            list += ParamDiff(
                ParamKey.STREAMING_DROP_MIPS,
                if (other.streamingDropMips) 1f else 0f,
                if (streamingDropMips) 1f else 0f,
            )
        }
        return list
    }
}

object ParamSpec {
    val frameRateOptions = listOf(30, 45, 60, 90, 120, 144)
    val frameRateRange = 30..240

    // ------------------------------------------------------------ 距离增强
    /** 统一六档：0=关闭，1=低，2=中，3=高，4=极致（谨慎），5=极限（谨慎）。 */
    const val DISTANCE_TIER_MAX = 5

    /** 视野距离 = `r.ViewDistanceScale`。 */
    val VIEW_DISTANCE_VALUES = listOf(1.0f, 2.0f, 4.0f, 6.0f, 8.0f, 10.0f)

    /** 植被距离 = `foliage.LODDistanceScale` + `grass.CullDistanceScale`。 */
    val FOLIAGE_DIST_VALUES = listOf(
        1.0f to 1.0f,
        2.0f to 2.0f,
        4.0f to 4.0f,
        6.0f to 6.0f,
        8.0f to 8.0f,
        10.0f to 10.0f,
    )

    /** 静态网格 LOD = `r.StaticMeshLODDistanceScale`，**越小越清晰**，按倍率取倒数。 */
    val MESH_LOD_VALUES = listOf(1.0f, 0.5f, 0.25f, 1.0f / 6.0f, 0.125f, 0.1f)

    /** 缩放 = `wp.Runtime.HLODLoadingRangeScale` + `wp.Runtime.GridLoadingRangeScale`。 */
    val STREAMING_VALUES = listOf(
        1.0f to 1.0f,
        2.0f to 2.0f,
        4.0f to 4.0f,
        6.0f to 6.0f,
        8.0f to 8.0f,
        10.0f to 10.0f,
    )

    /**
     * 植被密度 = `foliage.DensityScale` + `grass.DensityScale`。
     *
     * 引擎把 `foliage.DensityScale` 硬夹在 0.0–1.0（1.0 = 全部实例），官方最高画质档也才写 0.6，
     * 所以以前那套 2/4/6/8/10 倍率全被夹成同一个值，滑到哪档画面都一样——这就是「无效」的原因。
     * 现在按 0–1 区间取真实生效的五个值，全部高于官方最高档的 0.6；草地密度官方最高档已是 1.0，
     * 无法再高，固定写 1.0 只用来把低画质档（官方 0.2）拉满。
     */
    val FOLIAGE_DENSITY_VALUES = listOf(0.0f, 0.72f, 0.80f, 0.88f, 0.94f, 1.00f)

    /** 草地密度固定拉满；官方最高档 1.0、最低档 0.2，写 1.0 至少不会比官方低。 */
    const val GRASS_DENSITY_FULL = 1.0f

    /** 角色 LOD 半径 = `r.SkeletalMeshLODRadiusScale`。 */
    val SKEL_LOD_RADIUS_VALUES = listOf(1.0f, 2.0f, 4.0f, 6.0f, 8.0f, 10.0f)

    // ------------------------------------------------------------ 阴影 / 反射 / 综合光照
    /** 阴影/反射质量统一四档：0=关，1=低，2=中，3=高。 */
    const val QUALITY_TIER_MAX = 3

    /**
     * 阴影质量。只保留真正会改变画面的项：
     * 级联数（引擎上限 4）与过渡系数（上限 1.0）在所有档位取同一个值，写了也没区别，故不控制。
     */
    data class ShadowTier(
        val maxResolution: Float,
        val maxCsmResolution: Float,
        val distanceScale: Float,
        val radiusThreshold: Float,
    )

    val SHADOW_TIERS = listOf(
        ShadowTier(0f, 0f, 0f, 0f),                // 关：不写任何键（跟随官方）
        // 以下三档全部高于官方默认（官方：1024 / 1024 / 1.0 / 0.01）
        ShadowTier(2048f, 2048f, 1.5f, 0.009f),    // 低
        ShadowTier(4096f, 4096f, 2.0f, 0.008f),    // 中
        ShadowTier(8192f, 8192f, 3.0f, 0.007f),    // 高
    )

    /**
     * 反射质量。官方最高档实际只给到 SSR=1 / 粗糙度阈值 0.4 / 反射捕获=128 / 天空光立方图=128，
     * 所以屏幕空间反射只在很光滑的表面上一小片一小片地出现，观感上「几乎没有反射」。
     *
     * 这里三档全部抬到官方之上，核心是 [maxRoughness]（覆盖范围）与 [skyLightCubemap]（环境反射精度）：
     * - 官方：SSR=1 / SSGI=3 / 捕获=128 / 粗糙度=0.4 / 天空光=128 / 去噪=8 / VRS=2
     * - 低：SSR=3 / SSGI=4 / 捕获=256 / 粗糙度=0.70 / 天空光=256 / 去噪=16 / VRS=0
     * - 中：SSR=4 / SSGI=4 / 捕获=512 / 粗糙度=0.85 / 天空光=384 / 去噪=32 / VRS=0
     * - 高：SSR=4 / SSGI=4 / 捕获=1024 / 粗糙度=1.00 / 天空光=512 / 去噪=64 / VRS=0
     */
    data class ReflectionTier(
        val ssrQuality: Float,
        val ssgiQuality: Float,
        val captureResolution: Float,
        val maxRoughness: Float,
        val denoiserSamples: Float,
        val skyLightCubemap: Float,
        val vrsSsr: Float,
    )

    val REFLECTION_TIERS = listOf(
        ReflectionTier(0f, 0f, 0f, 0f, 0f, 0f, 0f),   // 关：不写任何键（跟随官方）
        ReflectionTier(3f, 4f, 256f, 0.70f, 16f, 256f, 0f),   // 低
        ReflectionTier(4f, 4f, 512f, 0.85f, 32f, 512f, 0f),   // 中
        ReflectionTier(4f, 4f, 1024f, 1.00f, 64f, 512f, 0f),  // 高
    )

    /** 综合光照效果：开时下发这组「中等质量」预设；关时不写任何键（不修改）。 */
    val LIGHTING_PRESET = listOf(
        "r.LightShaftQuality" to "1",
        "r.LightShaftDownSampleFactor" to "2",
        "r.SkyAtmosphere.SampleCountMin" to "4",
        "r.SkyAtmosphere.SampleCountMax" to "32",
        // 天空光立方图分辨率归「反射质量」管，避免两个开关同写一颗键互相覆盖。
        //
        // 体积雾：项目设置把 r.VolumetricFog 锁成 0，只写下面几颗网格参数就是"假生效"，
        // 雾本身根本不渲染。所以这里把总开关一起写上——[ConsoleVariables] 的优先级高于
        // 项目设置，游戏内实测可覆盖；网格参数取官方最高档的 8/128/4，保证能跑而不是全高。
        "r.VolumetricFog" to "1",
        "r.VolumetricFog.GridPixelSize" to "8",
        "r.VolumetricFog.GridSizeZ" to "128",
        "r.VolumetricFog.HistoryMissSupersampleCount" to "4",
        "r.BloomQuality" to "4",
        "r.Tonemapper.Quality" to "4",
        "r.EyeAdaptationQuality" to "2",
        "r.TranslucencyLightingVolumeDim" to "32",
        "r.AnisotropicMaterials" to "1",
        "r.HairStrands.SkyAO.SampleCount" to "8",
        "r.Mobile.AmbientOcclusionQuality" to "2",
        "r.DiffuseIndirect.ApplyAOToSceneColor" to "1",
    )

    /** 由 `r.Shadow.MaxResolution` 反推阴影档位；键缺失返回 0（关）。 */
    fun shadowTierOf(maxResolution: Float?): Int {
        if (maxResolution == null) return 0
        return SHADOW_TIERS.indices.drop(1).firstOrNull { i ->
            kotlin.math.abs(maxResolution - SHADOW_TIERS[i].maxResolution) < 1.0f
        } ?: 0
    }

    /** 由 SSR/SSGI/反射捕获分辨率反推反射档位；都缺失返回 0（关）。 */
    fun reflectionTierOf(ssrQuality: Float?, ssgiQuality: Float?, capture: Float?): Int {
        if (ssrQuality == null && ssgiQuality == null && capture == null) return 0
        if (capture != null) {
            if (kotlin.math.abs(capture - 1024f) < 1f) return 3
            if (kotlin.math.abs(capture - 512f) < 1f) return 2
            if (kotlin.math.abs(capture - 256f) < 1f) return 1
        }
        if (ssgiQuality != null) {
            if (ssgiQuality >= 2.5f) return 3
            if (ssgiQuality >= 1.5f) return 2
            if (ssgiQuality >= 0.5f) return 1
        }
        return 0
    }

    /** 由配置文件里的数值反推档位（取最接近的一档）；缺键返回关闭。 */
    fun tierOf(value: Float?, table: List<Float>): Int {
        if (value == null) return 0
        return table.indices.minByOrNull { kotlin.math.abs(table[it] - value) } ?: 0
    }

    const val QUALITY_PRESET_MIN = 0
    const val QUALITY_PRESET_MAX = 4
    const val RENDER_SCALE_MIN = 0.35f
    const val RENDER_SCALE_MAX = 3.5f
    const val RENDER_SCALE_STEP = 0.05f

    /** 锐化区间：原值 0.1，实测建议 0.4–0.8；超过 0.8 白边明显，不开放。 */
    const val SHARPEN_MIN = 0.00f
    const val SHARPEN_MAX = 0.80f
    const val COLOR_MIN_MIN = 0.00f
    const val COLOR_MIN_MAX = 2.00f
    const val COLOR_MID_MIN = 0.20f
    const val COLOR_MID_MAX = 2.40f
    const val COLOR_MAX_MIN = 0.60f
    const val COLOR_MAX_MAX = 4.80f

    /**
     * 渲染倍率与屏幕百分比的口径：以 DeviceProfiles 为准，1 : 100 线性对应。
     * 3.0× → 300，3.5× → 350，4.0× → 400。     */
    fun screenPercentage(scale: Float): Int = (scale * 100f).roundToInt()

    fun scaleLabel(scale: Float): String {
        val steps = (scale * 20f).roundToInt()
        val text = if (steps % 2 == 0) {
            String.format(java.util.Locale.US, "%.1f", scale)
        } else {
            String.format(java.util.Locale.US, "%.2f", scale)
        }
        return "$text×"
    }

    fun clampScale(scale: Float): Float =
        ((scale.coerceIn(RENDER_SCALE_MIN, RENDER_SCALE_MAX) * 20f).roundToInt() / 20f)

    fun clampSharpen(value: Float): Float =
        ((value.coerceIn(SHARPEN_MIN, SHARPEN_MAX) * 20f).roundToInt() / 20f)

    fun clampMid(value: Float): Float =
        ((value.coerceIn(COLOR_MID_MIN, COLOR_MID_MAX) * 20f).roundToInt() / 20f)

    fun clampMin(value: Float): Float =
        ((value.coerceIn(COLOR_MIN_MIN, COLOR_MIN_MAX) * 20f).roundToInt() / 20f)

    fun clampMax(value: Float): Float =
        ((value.coerceIn(COLOR_MAX_MIN, COLOR_MAX_MAX) * 20f).roundToInt() / 20f)
}

/** 一次检测得到的完整现场信息。 */
data class ConfigSnapshot(
    val channel: Channel,
    val installed: Boolean = false,
    val dirExists: Boolean = false,
    val state: ConfigState = ConfigState.NOT_INITIALIZED,
    val params: GfxParams? = null,
    val gameVersion: String? = null,
    val ownerUid: Int? = null,
    /**
     * 上次启动游戏时实际匹配到的机型档案（如 Android_Mali_G9xx）。
     *
     * 它和 DeviceProfiles.ini 里的段名对不上时，整份档案都不会执行——
     * 这是「改了分辨率没反应」的头号原因，所以诊断摘要里要能看到它。
     */
    val deviceProfile: String? = null,
    val detail: String? = null,
    val checkedAt: Long = System.currentTimeMillis(),
)

/** 应用配置的分阶段进度，对应规格 5.4 进度表。 */
enum class ApplyStage {
    IDLE,
    VERIFY_ENV,
    WRITE_TEMP,
    ATOMIC_REPLACE,
    LOCK,
    VERIFY_RESULT,
    DONE,
    FAILED,
}

data class ApplyProgress(
    val stage: ApplyStage = ApplyStage.IDLE,
    val percent: Int = 0,
    val detail: String? = null,
)

data class ApplyResult(
    val success: Boolean,
    val message: String,
    val failedStage: ApplyStage? = null,
    val durationMs: Long = 0L,
)
