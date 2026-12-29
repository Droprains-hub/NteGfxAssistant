package com.yunxi.ntegfx.xposed

import android.app.Application
import android.app.Instrumentation
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import com.yunxi.ntegfx.data.GameVersionRule
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import java.util.concurrent.atomic.AtomicBoolean

/** Run just after binding, ahead of the first Activity. Never sleep or repeatedly jump the queue. */
internal fun whenGameApplicationReady(pkg: String, tag: String, start: (Application) -> Unit): Boolean =
    runCatching {
        val handler = Handler(Looper.getMainLooper())
        val current = Class.forName("android.app.ActivityThread").getMethod("currentApplication")
        val deadline = SystemClock.uptimeMillis() + 60_000L
        handler.postAtFrontOfQueue(object : Runnable {
            private var retryMs = 50L

            override fun run() {
                runCatching {
                    val app = current.invoke(null) as? Application
                    if (app == null) {
                        if (SystemClock.uptimeMillis() >= deadline) {
                            Log.w(tag, "Application not ready for $pkg")
                            return
                        }
                        handler.postDelayed(this, retryMs)
                        retryMs = (retryMs * 2).coerceAtMost(1_000L)
                        return
                    }
                    if (app.packageName == pkg && Application.getProcessName() == pkg) start(app)
                }.onFailure { Log.w(tag, "Could not start game features for $pkg", it) }
            }
        })
    }.getOrElse {
        Log.w(tag, "Could not schedule application lookup for $pkg", it)
        false
    }

/** The early callback and the queued fallback share one version check, including a rejected check. */
internal class GameStartupGate(private val pkg: String) {
    private val checked = AtomicBoolean()

    fun startOnce(appPackage: String, process: String, supported: () -> Boolean, start: () -> Unit) {
        if (appPackage != pkg || process != pkg || !checked.compareAndSet(false, true)) return
        if (supported()) start()
    }
}

/** The framework owns the result and exception. Only isolate failures in our own callback. */
internal inline fun <T> afterApplicationCreated(
    create: () -> T,
    onFailure: (Throwable) -> Unit,
    onCreated: (T) -> Unit,
): T {
    val result = create()
    runCatching { onCreated(result) }.onFailure(onFailure)
    return result
}

internal class GameVersionCheck {
    private var early: XposedInterface.HookHandle? = null
    private var queued = false

    // Split APKs can trigger more than one PackageReady. Retry only if neither path was installed.
    @Synchronized
    fun register(module: XposedModule, pkg: String, start: (Application) -> Unit) {
        if (early != null || queued) return
        val gate = GameStartupGate(pkg)
        fun launch(app: Application) {
            gate.startOnce(app.packageName, Application.getProcessName(),
                { GameVersionRule.supportsInstalled(app.packageManager, pkg) },
                { start(app) },
            )
        }

        // The Application is attached when newApplication returns. NTE needs its library preparation
        // before onCreate, so a main-queue callback alone would be too late.
        early = runCatching {
            val factory = Instrumentation::class.java.getMethod(
                "newApplication", ClassLoader::class.java, String::class.java, Context::class.java,
            )
            module.hook(factory).intercept { chain ->
                afterApplicationCreated({ chain.proceed() }, { Log.w("NteGfx", "Could not initialize $pkg", it) }) {
                    if (it is Application) launch(it)
                }
            }
        }.onFailure { Log.w("NteGfx", "Early application callback unavailable for $pkg", it) }.getOrNull()
        // A custom Instrumentation or late module registration can skip the public factory.
        queued = whenGameApplicationReady(pkg, "NteGfx", ::launch)
    }
}
