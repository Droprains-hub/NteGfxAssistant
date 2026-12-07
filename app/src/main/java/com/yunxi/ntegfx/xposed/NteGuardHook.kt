package com.yunxi.ntegfx.xposed

import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.ModuleLoadedParam
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam

/**
 * 《异环》LSPosed 守卫入口（libxposed API 102）。
 *
 * 同步执行：版本检查 + 失效删配置必须在引擎读配置之前完成，所以不能丢到后台线程。
 */
class NteGuardHook : XposedModule() {

    override fun onModuleLoaded(param: ModuleLoadedParam) {
        NteGuard.log("module loaded, process=${param.processName}")
    }

    override fun onPackageReady(param: PackageReadyParam) {
        if (param.packageName !in NteGuard.PACKAGES) return
        if (!param.isFirstPackage) return
        NteGuard.run(param.packageName)
    }
}
