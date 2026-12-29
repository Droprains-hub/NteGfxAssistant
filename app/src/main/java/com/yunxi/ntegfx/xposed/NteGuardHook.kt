package com.yunxi.ntegfx.xposed

import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.ModuleLoadedParam
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam

/**
 * 《异环》LSPosed 守卫入口（libxposed API 102）。
 *
 * 在应用 onCreate 前核对客户端版本，再启动游戏功能。
 */
class NteGuardHook : XposedModule() {
    private val startup = GameVersionCheck()
    private var processName: String? = null

    override fun onModuleLoaded(param: ModuleLoadedParam) {
        processName = param.processName
        NteGuard.log("module loaded, process=${param.processName}")
    }

    override fun onPackageReady(param: PackageReadyParam) {
        if (param.packageName !in NteGuard.PACKAGES) return
        if (!param.isFirstPackage || param.packageName != processName) return
        startup.register(this, param.packageName, NteGuard::run)
    }
}
