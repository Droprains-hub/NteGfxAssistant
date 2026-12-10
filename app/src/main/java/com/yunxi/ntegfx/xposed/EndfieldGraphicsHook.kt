package com.yunxi.ntegfx.xposed

import android.app.Application
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.SystemClock
import android.util.Log
import android.view.View
import android.widget.Toast
import com.yunxi.ntegfx.data.EndfieldGraphics
import com.yunxi.ntegfx.data.EndfieldRegion
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.ModuleLoadedParam
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.roundToInt

/** The synthetic render wrapper runs on Unity's player thread. */
class EndfieldGraphicsHook : XposedModule() {
    private var processRegion: EndfieldRegion? = null
    private var renderHook: Any? = null

    override fun onModuleLoaded(param: ModuleLoadedParam) {
        processRegion = EndfieldRegion.ofPackage(param.processName)
    }

    override fun onPackageReady(param: PackageReadyParam) {
        val region = processRegion ?: return
        if (!param.isFirstPackage || param.packageName != region.pkg) return
        Log.i(TAG, "pkg=${region.pkg} LSPosed package ready")
        runCatching {
            var prefs = runCatching { getRemotePreferences(region.preferencesGroup) }.getOrNull()
            val unityPlayer = param.classLoader.loadClass("com.unity3d.player.UnityPlayer")
            val render = unityPlayer.getDeclaredMethod("access\$500", unityPlayer)
            val native = EndfieldNative()
            UnityNativeLoader.load(moduleApplicationInfo, "libendfieldgfx.so")

            val displayRate = UnityDisplayRate.install(this, region.pkg, TAG)
            val session = EndfieldGraphicsSession(region.pkg, native, displayRate)
            var renderObserved = false
            /* Keep the handle alive: an unreferenced hook can be collected. */
            renderHook = hook(render).intercept { chain ->
                val result = chain.proceed()
                val player = chain.args[0] as? View
                if (result == true && player != null && session.onRender(player)) {
                    if (!renderObserved) {
                        renderObserved = true
                        Log.i(TAG, "pkg=${region.pkg} Unity render callback reached")
                    }
                    runCatching {
                        val settings = prefs ?: getRemotePreferences(region.preferencesGroup).also { prefs = it }
                        val values = settings.all
                        val fps = EndfieldGraphics.readFps(values[EndfieldGraphics.FPS] as? Int)
                        session.update(
                            player,
                            fps,
                            values[EndfieldGraphics.LIVE_FPS] == true,
                            values[EndfieldGraphics.LIVE_APPEARANCE] as? String,
                        )
                    }.onFailure { Log.w(TAG, "Frame rate update failed", it) }
                }
                result
            }
            // ART can inline the small synthetic wrapper into Unity's message handler.
            // Clear that compiled caller so it still reaches the LSPosed hook.
            runCatching {
                val callback = param.classLoader.loadClass("com.unity3d.player.UnityPlayer\$e\$1")
                val handler = callback.getDeclaredMethod("handleMessage", Message::class.java)
                Log.i(TAG, "Unity render caller deoptimized=${deoptimize(handler)}")
            }.onFailure { Log.w(TAG, "Could not deoptimize Unity render caller", it) }
            Log.i(TAG, "pkg=${region.pkg} render hook installed")

            /* 与异环/星布谷地一致的启动提示，避免被当作商品转卖。 */
            Thread({
                val app = awaitApplication()
                if (app != null) startCreditToasts(app)
            }, "ntegfx-endfield-credit-wait").apply { isDaemon = true }.start()
        }.onFailure { Log.w(TAG, "pkg=${region.pkg} Endfield graphics module could not start", it) }
    }

    /** 打开游戏后 5 秒弹第一条，再停 5 秒弹第二条。 */
    private fun startCreditToasts(app: Application) {
        Thread({
            Thread.sleep(5_000L)
            toast(app, TOAST_ONE)
        }, "ntegfx-endfield-credit").apply { isDaemon = true }.start()
    }

    private fun toast(app: Application, text: String) {
        Handler(Looper.getMainLooper()).post {
            runCatching { Toast.makeText(app, text, Toast.LENGTH_LONG).show() }
        }
    }

    /** Application 在 onPackageReady 之后几十毫秒才创建，所以轮询等待。 */
    private fun awaitApplication(): Application? {
        repeat(1200) {
            val app = runCatching {
                Class.forName("android.app.ActivityThread")
                    .getMethod("currentApplication")
                    .invoke(null) as? Application
            }.getOrNull()
            if (app != null) return app
            Thread.sleep(50L)
        }
        return null
    }

    private companion object {
        const val TAG = EndfieldGraphics.DIAGNOSTIC_TAG
        const val TOAST_ONE = "免费资源，禁止倒卖"
    }
}

internal class EndfieldNative {
    external fun unityBase(): Long
    external fun targetFps(base: Long): Int
    external fun setTargetFps(base: Long, fps: Int)
}

private class EndfieldGraphicsSession(
    private val pkg: String,
    private val native: EndfieldNative,
    private val displayRate: UnityDisplayRate,
) {
    private val liveTarget = AtomicReference<Int?>(null)
    private val liveChanged = AtomicBoolean()
    private val overlay = EndfieldFpsOverlay { fps ->
        liveTarget.set(fps)
        liveChanged.set(true)
        Log.i(TAG, "pkg=$pkg live frame rate submitted=$fps")
    }
    private var savedTarget: Int? = null
    private var nextUpdate = 0L
    private var originalFps: Int? = null
    private var observedFps: Triple<Int, Int, Int>? = null
    private var nextUnityProbe = 0L
    private var nativeBase = 0L

    private var sampleStartedAt = 0L
    private var lastRenderAt = 0L
    private var renderCount = 0

    fun onRender(player: View): Boolean {
        val now = SystemClock.elapsedRealtime()
        val gap = now - lastRenderAt
        lastRenderAt = now
        if (sampleStartedAt == 0L || gap > 2_000) {
            sampleStartedAt = now
            renderCount = 0
        } else {
            renderCount++
            val duration = now - sampleStartedAt
            if (duration >= 10_000) {
                val rate = (renderCount * 10_000.0 / duration).roundToInt() / 10.0
                val refreshHz = runCatching { player.display?.refreshRate }.getOrNull()
                Log.i(
                    TAG,
                    "pkg=$pkg renderCallbacksPerSecond=$rate callbacks=$renderCount durationMs=$duration " +
                        "view=${player.width}x${player.height} displayHz=${refreshHz ?: "unknown"} " +
                        "requestedFps=${observedFps?.first ?: "unknown"} " +
                        "effectiveFps=${observedFps?.second ?: "unknown"} engineReadback=${observedFps?.third ?: "unknown"}",
                )
                sampleStartedAt = now
                renderCount = 0
            }
        }
        if (!liveChanged.getAndSet(false) && now < nextUpdate) return false
        nextUpdate = now + 1_000
        return true
    }

    fun update(player: View, savedFps: Int, liveEnabled: Boolean, appearance: String?) {
        if (!liveEnabled || savedTarget != savedFps) liveTarget.set(null)
        savedTarget = savedFps
        val fps = liveTarget.get() ?: savedFps
        applyFrameRate(player, fps)
        overlay.show(player, fps.takeIf { liveEnabled }, appearance)
    }

    private fun applyFrameRate(player: View, fps: Int) {
        if (fps == 0 && originalFps == null) {
            observedFps = null
            return
        }
        if (nativeBase == 0L) {
            val now = SystemClock.elapsedRealtime()
            if (now < nextUnityProbe) return
            nativeBase = native.unityBase()
            if (nativeBase == 0L) {
                nextUnityProbe = now + 10_000L
                Log.w(TAG, "Supported Unity build not found. Will retry")
                return
            }
        }

        val gameFps = native.targetFps(nativeBase)
        if (fps != 0 && originalFps == null) originalFps = gameFps
        if (fps > 0) displayRate.bindPlayer(player)
        displayRate.request(fps.takeIf { it > 0 })
        val targetFps = if (fps > 0) displayRate.effectiveFps(fps) else originalFps
        if (targetFps == null) return
        val engineReadback = if (targetFps != gameFps) {
            native.setTargetFps(nativeBase, targetFps)
            native.targetFps(nativeBase)
        } else gameFps
        val sample = Triple(fps, targetFps, engineReadback)
        if (sample != observedFps) {
            Log.i(TAG, "Target frame rate requested=$fps effective=$targetFps engineReadback=$engineReadback")
        }
        observedFps = sample
        if (fps == 0 && engineReadback == targetFps) originalFps = null
    }

    private companion object {
        const val TAG = EndfieldGraphics.DIAGNOSTIC_TAG
    }
}
