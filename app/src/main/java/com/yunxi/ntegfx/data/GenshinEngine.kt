package com.yunxi.ntegfx.data

import kotlin.math.roundToInt

/** 原神引擎层功能（LSPosed Preferences 组 `genshin`，修改后重启游戏生效）。 */
internal object GenshinEngine {

    const val FPS = "engine_fps"
    const val FRAME_MENU = "expand_frame_menu"
    const val RES = "engine_resolution"
    // Only older versions wrote this flag. Do not revive their dormant module
    // settings on upgrade. The next explicit module save retires it.
    const val LEGACY_RESOURCE_MODE = "use_resource_graphics"
    const val EFFECTS = "effects_resolution_enabled"
    const val DISTANCE_ENABLED = "render_distance_enabled"
    const val VEGETATION = "vegetation_render_multiplier"
    const val CHARACTERS = "character_render_multiplier"
    const val BUILDINGS = "building_render_multiplier"
    const val TERRAIN = "terrain_distance"
    const val LIGHT = "light_distance"
    const val TEXTURE = "texture_budget"
    // Only Star Rail still uses a manual frame rate.
    val range = 1..999
    // Legacy two-way setting, still used by Star Rail.
    fun resolution(name: String?) = when (EndfieldResolution.read(name)) {
        EndfieldResolution.NATIVE, EndfieldResolution.K3 -> EndfieldResolution.NATIVE
        else -> EndfieldResolution.ORIGINAL
    }
    fun rate(value: Int) = value.takeIf { it in range } ?: 0

    fun frameMenuEnabled(server: GenshinRegion, values: Map<String, *>) =
        server.hasGraphicsExtras && values[LEGACY_RESOURCE_MODE] != true && values[FRAME_MENU] == true

    const val PC_UI = "pc_ui_enabled"
    const val ANTI_FADE = "anti_fade_enabled"
}

internal enum class GenshinResolution(val stored: String) {
    ORIGINAL("ORIGINAL"), K1("GS_1K"), K2("GS_2K"), NATIVE("NATIVE");

    /** The game's main camera is landscape, even if the settings screen is portrait. */
    fun dimensions(width: Int, height: Int): Pair<Int, Int>? {
        val long = maxOf(width, height)
        val short = minOf(width, height)
        if (short < 200 || long > 8192) return null // Native engine's accepted range
        val target = when (this) {
            ORIGINAL -> return null
            K1 -> minOf(1080.0, short * 0.75)
            K2 -> minOf(1440.0, short * 0.90)
            NATIVE -> return long to short
        }
        val h = (target / 2).roundToInt() * 2
        if (h < 200) return null
        val w = (long.toDouble() * h / short / 2).roundToInt() * 2
        return w to h
    }

    companion object {
        // Older releases ignored K1/K2 and treated K3 as native. Do not reactivate stale values.
        fun read(value: String?) = if (value == "K3") NATIVE else entries.firstOrNull { it.stored == value } ?: ORIGINAL
    }
}

/** Models use a distance multiplier. Terrain, lighting and textures use a quality index. */
internal enum class GenshinLevel(val multiplier: Int, val index: Int) {
    ORIGINAL(1, 0), LOW(2, 1), MEDIUM(5, 2), HIGH(7, 3);

    companion object {
        fun fromMultiplier(value: Any?) = entries.firstOrNull { it.multiplier == value } ?: ORIGINAL
        fun fromIndex(value: Any?) = entries.firstOrNull { it.index == value } ?: ORIGINAL
    }
}

internal data class GenshinDistances(
    val vegetation: GenshinLevel = GenshinLevel.ORIGINAL,
    val characters: GenshinLevel = GenshinLevel.ORIGINAL,
    val distantScene: GenshinLevel = GenshinLevel.ORIGINAL,
)

internal data class GenshinRenderSettings(
    val resolution: GenshinResolution = GenshinResolution.ORIGINAL,
    val effects: Boolean = false,
    val distanceEnabled: Boolean = false,
    val distances: GenshinDistances = GenshinDistances(),
) {
    val activeDistances get() = if (distanceEnabled) distances else GenshinDistances()

    companion object {
        fun read(values: Map<String, *>): GenshinRenderSettings {
            val buildings = GenshinLevel.fromMultiplier(values[GenshinEngine.BUILDINGS])
            // Older profiles could enhance terrain, lights or textures without enhancing buildings.
            val scene = if (buildings != GenshinLevel.ORIGINAL) buildings else maxOf(
                GenshinLevel.fromIndex(values[GenshinEngine.TERRAIN]),
                GenshinLevel.fromIndex(values[GenshinEngine.LIGHT]),
                GenshinLevel.fromIndex(values[GenshinEngine.TEXTURE]),
            )
            val distances = GenshinDistances(
                vegetation = GenshinLevel.fromMultiplier(values[GenshinEngine.VEGETATION]),
                characters = GenshinLevel.fromMultiplier(values[GenshinEngine.CHARACTERS]),
                distantScene = scene,
            )
            return GenshinRenderSettings(
                resolution = if (values[GenshinEngine.LEGACY_RESOURCE_MODE] == true) GenshinResolution.ORIGINAL
                    else GenshinResolution.read(values[GenshinEngine.RES] as? String),
                effects = values[GenshinEngine.EFFECTS] == true,
                distanceEnabled = if (GenshinEngine.DISTANCE_ENABLED in values)
                    values[GenshinEngine.DISTANCE_ENABLED] == true else distances != GenshinDistances(),
                distances = distances,
            )
        }
    }
}

interface UnityGraphicsRegion {
    val pkg: String
    val labelZh: String
    val labelEn: String
    val prefs: String
}

enum class StarRailRegion(override val pkg: String, override val labelZh: String, override val labelEn: String, override val prefs: String) : UnityGraphicsRegion {
    OFFICIAL("com.miHoYo.hkrpg", "官服", "CN", "star_rail"),
    BILIBILI("com.miHoYo.hkrpg.bilibili", "B服", "Bilibili", "star_rail_bili"),
    GLOBAL("com.HoYoverse.hkrpgoversea", "国际服", "Global", "star_rail_global");

    // Keep all package identities and preference groups available for future support.
    val supported get() = this == OFFICIAL

    companion object {
        fun ofPackage(pkg: String?) = entries.firstOrNull { it.pkg == pkg }
        fun supportedPackage(pkg: String?) = ofPackage(pkg)?.takeIf { it.supported }
        fun saved(name: String?) = entries.firstOrNull { it.supported && it.name == name }
    }
}

enum class GenshinRegion(override val pkg: String, override val labelZh: String, override val labelEn: String, override val prefs: String) : UnityGraphicsRegion {
    OFFICIAL("com.miHoYo.Yuanshen", "官服", "CN", "genshin"),
    BILIBILI("com.miHoYo.ys.bilibili", "B服", "Bilibili", "genshin_bili"),
    GLOBAL("com.miHoYo.GenshinImpact", "国际服", "Global", "genshin_global");

    // Global uses a different Unity settings layout. Keep its identity for the server list.
    val supported get() = this == OFFICIAL || this == BILIBILI
    val hasGraphicsExtras get() = supported

    companion object {
        fun ofPackage(pkg: String?) = entries.firstOrNull { it.pkg == pkg }
        fun supportedPackage(pkg: String?) = ofPackage(pkg)?.takeIf { it.supported }
        fun saved(name: String?) = if (name == "GENSHIN") OFFICIAL else entries.firstOrNull { it.supported && it.name == name }
    }
}
