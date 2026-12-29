package com.yunxi.ntegfx.xposed

import kotlin.math.roundToInt

/** Unity mobile presents frames at integer divisions of the active display refresh. */
internal fun frameRateForRefresh(fps: Int, hz: Float): Int {
    if (fps <= 0 || hz < 1f || !hz.isFinite()) return fps
    val refresh = hz.roundToInt()
    return (minOf(fps, refresh) downTo 1).first { refresh % it == 0 }
}

/** Maximize the sustainable cap without exceeding the user's selection. */
internal fun <T> List<T>.modeForFrameRate(fps: Int, refreshRate: (T) -> Float): T? =
    maxWithOrNull(compareBy<T> { frameRateForRefresh(fps, refreshRate(it)) }
        .thenByDescending(refreshRate))

// The OPD2409 uses a 120 Hz display mode for Genshin's 121 FPS engine preset.
internal fun needsPad120Switch(pkg: String, model: String, fps: Int, requested: Float, active: Float) =
    pkg == "com.miHoYo.Yuanshen" && model.equals("OPD2409", ignoreCase = true) &&
        fps == 121 && kotlin.math.abs(requested - 120f) < 0.5f && kotlin.math.abs(active - 144f) < 0.5f
