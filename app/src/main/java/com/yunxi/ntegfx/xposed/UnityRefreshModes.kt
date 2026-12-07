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
