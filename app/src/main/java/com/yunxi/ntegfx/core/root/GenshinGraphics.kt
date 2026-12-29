package com.yunxi.ntegfx.core.root

import android.content.Context
import com.yunxi.ntegfx.data.GenshinRegion
import com.yunxi.ntegfx.data.EndfieldResolution

internal data class GenshinSettings(
    val legacyMenu120: Boolean = false,
    val legacyRate: Boolean = false,
    val resolution: EndfieldResolution = EndfieldResolution.ORIGINAL,
)

@Suppress("UNUSED_PARAMETER")
internal class GenshinGraphics(context: Context, region: GenshinRegion) {
    val hasLegacyPreferences: Boolean = false
    fun read(): GenshinSettings = error("公开版不支持读取游戏资源")
    fun apply(previous: GenshinSettings, next: GenshinSettings): Unit =
        error("公开版不支持修改游戏资源")
}
