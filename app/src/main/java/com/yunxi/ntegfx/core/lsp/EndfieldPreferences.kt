package com.yunxi.ntegfx.core.lsp

import com.yunxi.ntegfx.data.EndfieldGraphics
import com.yunxi.ntegfx.data.EndfieldDisplayOptions
import com.yunxi.ntegfx.data.EndfieldOverlayPalette
import com.yunxi.ntegfx.data.EndfieldRegion
import io.github.libxposed.service.XposedService

internal data class EndfieldSettings(
    val fps: Int,
    val display: EndfieldDisplayOptions,
    val liveFps: Boolean,
)

internal object EndfieldPreferences {
    fun read(service: XposedService, region: EndfieldRegion): EndfieldSettings {
        val values = service.getRemotePreferences(region.preferencesGroup).all
        return EndfieldSettings(
            fps = EndfieldGraphics.readFps(values[EndfieldGraphics.FPS] as? Int),
            display = EndfieldDisplayOptions.read(values),
            liveFps = values[EndfieldGraphics.LIVE_FPS] == true,
        )
    }

    fun setLiveFps(
        service: XposedService,
        region: EndfieldRegion,
        enabled: Boolean,
        palette: EndfieldOverlayPalette,
    ): Boolean = service.getRemotePreferences(region.preferencesGroup).edit()
            .putBoolean(EndfieldGraphics.LIVE_FPS, enabled)
            .putString(EndfieldGraphics.LIVE_APPEARANCE, palette.encode())
            .commit()

    fun save(
        service: XposedService, region: EndfieldRegion, fps: Int, display: EndfieldDisplayOptions,
    ): Boolean = service.getRemotePreferences(region.preferencesGroup).edit()
            .putInt(EndfieldGraphics.FPS, fps)
            .putString(EndfieldGraphics.RESOLUTION, display.resolution.name)
            .putBoolean(EndfieldGraphics.ANTI_DITHER, display.antiDither)
            .putBoolean(EndfieldGraphics.DESKTOP_UI, display.desktopUi)
            .putBoolean(EndfieldGraphics.HIDE_UID, display.hideUid)
            .commit()
}
