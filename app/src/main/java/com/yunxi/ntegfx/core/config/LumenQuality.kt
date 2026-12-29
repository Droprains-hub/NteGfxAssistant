package com.yunxi.ntegfx.core.config

import com.yunxi.ntegfx.data.GfxParams

internal object LumenQuality {
    private const val SECTION = ConfigSchema.SECTION_CONSOLE_VARS
    private const val MARKER = "; NteGfx.LumenEnhanced"
    private const val LEGACY = "; NteGfx.LumenQuality"
    private val values = linkedMapOf(
        "r.Lumen.Reflections.ScreenTraces" to "1",
        "r.Lumen.Reflections.SampleSceneColorAtHit" to "1",
        "r.Lumen.Reflections.DownsampleFactor" to "1",
        "r.Lumen.Reflections.ScreenSpaceReconstruction" to "1",
        "r.Lumen.Reflections.ScreenSpaceReconstruction.NumSamples" to "8",
        "r.Lumen.Reflections.Temporal" to "1",
        "r.Lumen.Reflections.MaxRoughnessToTrace" to "1.0",
        "r.LumenScene.SurfaceCache.CardMaxResolution" to "1024",
    )
    private val legacyKeys = values.keys + setOf(
        "r.LumenScene.ViewDistanceOverride", "r.Lumen.TraceDistanceScale",
        "r.Lumen.IrradianceFieldGather.GridResolution",
        "r.Lumen.IrradianceFieldGather.NumProbesToTraceBudget",
    )

    fun read(doc: IniDocument?): Boolean {
        if (doc == null) return false
        if (doc.hasMarker(SECTION, LEGACY)) return true
        if (!doc.hasMarker(SECTION, MARKER)) return false
        val keys = doc.keysIn(SECTION)
        val renderer = ConfigSchema.SECTION_ENGINE
        val method = ConfigSchema.KEY_REFLECTION_METHOD
        return doc.keysIn(renderer).count { it.equals(method, true) } == 1 &&
            doc.get(method, renderer)?.toDoubleOrNull() == 1.0 &&
            (values + (ConfigSchema.KEY_LUMEN_REFLECTIONS_ALLOW to "1")).all { (key, value) ->
                keys.count { it.equals(key, true) } == 1 &&
                    doc.get(key, SECTION)?.toDoubleOrNull() == value.toDouble()
            }
    }

    fun apply(doc: IniDocument, params: GfxParams) {
        // 先还原旧档位保存的用户值，再仅接管增强参数。反射许可归 Lumen 总开关管理。
        doc.updateOverrides(SECTION, LEGACY, legacyKeys, emptyMap())
        val enabled = params.forceLumen && params.lumenEnhanced
        doc.updateOverrides(SECTION, MARKER, values.keys, if (enabled) values else emptyMap())
    }
}
