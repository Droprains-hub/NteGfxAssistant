package com.yunxi.ntegfx.core.lsp

import com.yunxi.ntegfx.data.EndfieldGraphics
import com.yunxi.ntegfx.data.EndfieldOverlayPalette
import com.yunxi.ntegfx.data.EndfieldResolution
import com.yunxi.ntegfx.data.EndfieldRegion
import io.github.libxposed.service.XposedService
import io.github.libxposed.service.XposedServiceHelper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

internal data class EndfieldSettings(
    val fps: Int,
    val resolution: EndfieldResolution,
    val liveFps: Boolean,
)

internal object EndfieldPreferences : XposedServiceHelper.OnServiceListener {
    private val connected = MutableStateFlow<XposedService?>(null)
    val service = connected.asStateFlow()

    fun register() = XposedServiceHelper.registerListener(this)

    override fun onServiceBind(service: XposedService) {
        connected.value = service
    }

    override fun onServiceDied(service: XposedService) {
        connected.update { if (it === service) null else it }
    }

    fun read(service: XposedService, region: EndfieldRegion): EndfieldSettings {
        val values = service.getRemotePreferences(region.preferencesGroup).all
        return EndfieldSettings(
            fps = EndfieldGraphics.readFps(values[EndfieldGraphics.FPS] as? Int),
            resolution = EndfieldResolution.read(values[EndfieldGraphics.RESOLUTION] as? String),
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
        service: XposedService, region: EndfieldRegion, fps: Int, resolution: EndfieldResolution,
    ): Boolean = service.getRemotePreferences(region.preferencesGroup).edit()
            .putInt(EndfieldGraphics.FPS, fps)
            .putString(EndfieldGraphics.RESOLUTION, resolution.name)
            .commit()
}
