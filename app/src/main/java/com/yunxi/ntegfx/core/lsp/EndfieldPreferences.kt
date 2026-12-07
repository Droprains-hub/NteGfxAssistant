package com.yunxi.ntegfx.core.lsp

import com.yunxi.ntegfx.data.EndfieldGraphics
import com.yunxi.ntegfx.data.EndfieldResolution
import com.yunxi.ntegfx.data.EndfieldRegion
import io.github.libxposed.service.XposedService
import io.github.libxposed.service.XposedServiceHelper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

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

    fun read(service: XposedService, region: EndfieldRegion): Pair<Int, EndfieldResolution> {
        val values = service.getRemotePreferences(region.preferencesGroup).all
        return EndfieldGraphics.readFps(values[EndfieldGraphics.FPS] as? Int) to
            EndfieldResolution.read(values[EndfieldGraphics.RESOLUTION] as? String)
    }

    fun save(
        service: XposedService, region: EndfieldRegion, fps: Int, resolution: EndfieldResolution,
    ): Boolean = service.getRemotePreferences(region.preferencesGroup).edit()
            .putInt(EndfieldGraphics.FPS, fps)
            .putString(EndfieldGraphics.RESOLUTION, resolution.name)
            .commit()
}
