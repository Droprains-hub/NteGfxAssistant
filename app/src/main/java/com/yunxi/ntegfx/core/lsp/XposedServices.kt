package com.yunxi.ntegfx.core.lsp

import io.github.libxposed.service.XposedService
import io.github.libxposed.service.XposedServiceHelper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

internal enum class XposedFramework(val title: String, val manager: String) {
    LSPOSED("LSPosed", "org.lsposed.manager"),
    VECTOR("Vector", "org.matrix.vector.manager");

    companion object {
        fun fromName(name: String?) = entries.firstOrNull { it.title.equals(name?.trim(), ignoreCase = true) }

        fun fromModule(id: String) = when (id) {
            "zygisk_vector" -> VECTOR
            "zygisk_lsposed", "riru_lsposed", "lsposed" -> LSPOSED
            else -> null
        }
    }
}

/** The framework may deliver several binders. Keep scope and preferences on the same one. */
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

    fun query(pkg: String): ModuleService<XposedService>? =
        selectService(bound.value, pkg, { it.frameworkName }, { it.scope })
}

internal data class ModuleService<T>(val service: T, val name: String?, val scoped: Boolean?)

/** A failed IPC is unknown. A successful empty scope is an explicit negative. */
internal fun <T> selectService(
    services: List<T>, pkg: String, name: (T) -> String, scope: (T) -> List<String>,
): ModuleService<T>? {
    val candidates = services.map { service ->
        ModuleService(
            service,
            runCatching { name(service) }.getOrNull(),
            runCatching { pkg in scope(service) }.getOrNull(),
        )
    }
    val chosen = candidates.firstOrNull { it.scoped == true }
        ?: candidates.firstOrNull { it.scoped != null } ?: candidates.firstOrNull() ?: return null
    // Do not infer a unique framework if two providers give the same answer.
    val ambiguous = candidates.any { it.scoped == chosen.scoped && !it.name.equals(chosen.name, true) }
    return if (ambiguous) chosen.copy(name = null) else chosen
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
