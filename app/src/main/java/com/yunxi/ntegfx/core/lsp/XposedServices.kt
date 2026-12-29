package com.yunxi.ntegfx.core.lsp

import io.github.libxposed.service.XposedService
import io.github.libxposed.service.XposedServiceHelper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

internal object XposedServices : XposedServiceHelper.OnServiceListener {
    private val services = MutableStateFlow<List<XposedService>>(emptyList())
    val bound = services.asStateFlow()

    fun register() = XposedServiceHelper.registerListener(this)

    override fun onServiceBind(service: XposedService) {
        services.update { listOf(service) + it.filterNot { old -> old === service } }
    }

    override fun onServiceDied(service: XposedService) {
        services.update { it.filterNot { old -> old === service } }
    }

    fun query(pkg: String? = null): ModuleService<XposedService>? =
        selectService(bound.value, pkg, { it.frameworkName }, { it.scope })
}

internal data class ModuleService<T>(
    val service: T? = null,
    val scoped: Boolean? = null,
    val vectorDetected: Boolean = false,
)

/** Read the identity first. Only an identified LSPosed service may supply scope or settings. */
internal fun <T : Any> selectService(
    services: List<T>, pkg: String?, name: (T) -> String, scope: (T) -> List<String>,
): ModuleService<T>? {
    if (services.isEmpty()) return null
    var lsposed: T? = null
    for (service in services) {
        val framework = runCatching { name(service) }.getOrNull()
        if (LspFramework.isVector(framework)) return ModuleService(vectorDetected = true)
        if (lsposed == null && LspFramework.isSupported(framework)) lsposed = service
    }
    val service = lsposed ?: return ModuleService()
    val scoped = pkg?.let { runCatching { it in scope(service) }.getOrNull() }
    return ModuleService(service, scoped)
}

/** Retry only reads that threw during service startup. Never replay writes or scope requests. */
internal suspend fun <T> readModuleSettings(read: () -> T): T {
    for (wait in listOf(150L, 400L)) {
        try {
            return read()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            delay(wait)
        }
    }
    return read()
}
