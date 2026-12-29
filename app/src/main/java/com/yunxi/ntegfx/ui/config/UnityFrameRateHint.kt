package com.yunxi.ntegfx.ui.config

import androidx.compose.material3.MaterialTheme
import com.yunxi.ntegfx.ui.text.DisplayText as Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalView
import com.yunxi.ntegfx.ui.LocalStrings
import com.yunxi.ntegfx.xposed.frameRateForRefresh
import com.yunxi.ntegfx.xposed.modeForFrameRate
import kotlin.math.roundToInt

@Composable
internal fun UnityFrameRateHint(fps: Int?) {
    if (fps == null || fps <= 0) return
    val display = LocalView.current.display ?: return
    val active = display.mode
    val planned = display.supportedModes
        .filter { it.physicalWidth == active.physicalWidth && it.physicalHeight == active.physicalHeight }
        .modeForFrameRate(fps) { it.refreshRate } ?: active
    val effective = frameRateForRefresh(fps, planned.refreshRate)
    if (effective == fps) return
    val hz = planned.refreshRate.roundToInt()
    Text(
        text = if (LocalStrings.current.english) {
            "$fps FPS selected · up to $effective FPS at $hz Hz on this display"
        } else {
            "目标 $fps 帧 · 本屏幕在 ${hz} Hz 下最多按 $effective 帧调度"
        },
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
