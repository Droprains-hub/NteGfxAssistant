package com.yunxi.ntegfx.data

import kotlin.math.roundToInt

internal object EndfieldGraphics {
    const val PACKAGE = "com.hypergryph.endfield"
    const val DIAGNOSTIC_TAG = "NteGfxEndfield"
    const val FPS = "target_fps"
    const val RESOLUTION = "resolution"
    const val ANTI_DITHER = "anti_dither"
    const val DESKTOP_UI = "desktop_ui"
    const val HIDE_UID = "hide_uid"
    const val LIVE_FPS = "live_fps"
    const val LIVE_APPEARANCE = "live_fps_appearance"

    val fpsPresets = AzurFpsOptions.values

    fun readFps(value: Int?): Int = value?.takeIf(AzurFpsOptions::isValid) ?: 0
}

enum class EndfieldRegion(
    val pkg: String,
    val labelZh: String,
    val labelEn: String,
    internal val preferencesGroup: String,
) {
    OFFICIAL(EndfieldGraphics.PACKAGE, "官服", "Mainland official", "endfield_graphics"),
    BILI("com.hypergryph.endfield.bilibili", "哔哩哔哩服", "bilibili", "endfield_graphics_bili"),
    GLOBAL("com.gryphline.endfield.gp", "台服 / 国际服", "Taiwan / Global", "endfield_graphics_google_play");

    companion object {
        fun ofPackage(packageName: String?) = entries.firstOrNull { it.pkg == packageName }
    }
}

internal enum class EndfieldResolution(val label: String, private val shortEdgeFactor: Double) {
    ORIGINAL("原版", 0.0),
    NATIVE("原生", 1.0),
    K1("1K", 0.6),
    K2("2K", 0.8),
    K3("3K", 1.0);

    /** Tiers are fractions of the device's own short edge, so any panel keeps its aspect and
     *  never renders above native: 1K/2K/3K = 60%/80%/100% of the screen. */
    fun dimensions(width: Int, height: Int): Pair<Int, Int>? {
        if (shortEdgeFactor <= 0.0 || width <= 0 || height <= 0) return null
        if (this == NATIVE) return width to height
        val aspect = maxOf(width, height).toDouble() / minOf(width, height)
        val nativeShort = minOf(width, height)
        val shortEdge = maxOf(2, (nativeShort * shortEdgeFactor).roundToInt() / 2 * 2)
        val longEdge = (shortEdge * aspect / 2).roundToInt() * 2
        return if (width >= height) longEdge to shortEdge else shortEdge to longEdge
    }

    companion object {
        fun read(name: String?) = entries.firstOrNull { it.name == name } ?: ORIGINAL
    }
}

internal data class EndfieldDisplayOptions(
    val resolution: EndfieldResolution = EndfieldResolution.ORIGINAL,
    val antiDither: Boolean = false,
    val desktopUi: Boolean = false,
    val hideUid: Boolean = false,
) {
    companion object {
        fun read(values: Map<String, *>): EndfieldDisplayOptions = EndfieldDisplayOptions(
            resolution = EndfieldResolution.read(values[EndfieldGraphics.RESOLUTION] as? String),
            antiDither = values[EndfieldGraphics.ANTI_DITHER] == true,
            desktopUi = values[EndfieldGraphics.DESKTOP_UI] == true,
            hideUid = values[EndfieldGraphics.HIDE_UID] == true,
        )
    }
}

internal data class EndfieldOverlayPalette(
    val surface: Int,
    val input: Int,
    val border: Int,
    val text: Int,
    val supportingText: Int,
    val accent: Int,
    val onAccent: Int,
) {
    fun encode(): String = listOf(surface, input, border, text, supportingText, accent, onAccent).joinToString(",")

    companion object {
        fun read(encoded: String?): EndfieldOverlayPalette? {
            val fields = encoded?.split(',')?.mapNotNull(String::toIntOrNull) ?: return null
            if (fields.size != 7 || encoded.count { it == ',' } != 6) return null
            return EndfieldOverlayPalette(fields[0], fields[1], fields[2], fields[3], fields[4], fields[5], fields[6])
        }
    }
}
