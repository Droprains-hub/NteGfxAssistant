package com.yunxi.ntegfx.xposed

import com.yunxi.ntegfx.core.lsp.LspFramework
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.ModuleLoadedParam
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam

/** libxposed 在构造之后才绑定框架。所有游戏入口都在首次回调中校验当前实例。 */
abstract class LspModule : XposedModule() {
    @Volatile private var initialized = false

    final override fun onModuleLoaded(param: ModuleLoadedParam) {
        initialized = false
        if (!runCatching { LspFramework.isSupported(frameworkName) }.getOrDefault(false)) return
        onLspModuleLoaded(param)
        initialized = true
    }

    final override fun onPackageReady(param: PackageReadyParam) {
        if (initialized) onLspPackageReady(param)
    }

    protected abstract fun onLspModuleLoaded(param: ModuleLoadedParam)
    protected abstract fun onLspPackageReady(param: PackageReadyParam)
}
