package com.yunxi.ntegfx.xposed

import android.app.Activity
import android.app.Application
import android.app.Instrumentation
import android.content.ContextWrapper
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs

/** Maintains the preferred refresh rate of the foreground Unity window. */
internal class UnityDisplayRate(
    private val tag: String,
    private val strictFrameRate: Boolean = false,
) : Application.ActivityLifecycleCallbacks, SurfaceHolder.Callback {
    private val main = Handler(Looper.getMainLooper())
    private val pending = AtomicBoolean()
    @Volatile private var requestedFps: Int? = null
    @Volatile private var activeHz = 0f
    private var registeredApp: Application? = null
    private var startupHook: XposedInterface.HookHandle? = null

    @Volatile private var activity: Activity? = null
    private var originalMode: Int? = null
    private var holder: SurfaceHolder? = null
    private var requestedSurface: Surface? = null
    private var surfaceHz: Float? = null
    private var lastModeRequest: Triple<Int, Int, Int>? = null

    @Synchronized
    fun register(app: Application) {
        if (registeredApp === app) return
        app.registerActivityLifecycleCallbacks(this)
        registeredApp = app
    }

    fun effectiveFps(fps: Int): Int =
        if (strictFrameRate) fps else frameRateForRefresh(fps, activeHz)

    fun bindPlayer(view: View) {
        if (activity != null) return
        view.post {
            if (activity != null || !view.hasWindowFocus()) return@post
            val game = generateSequence(view.context) { (it as? ContextWrapper)?.baseContext }
                .filterIsInstance<Activity>().firstOrNull() ?: return@post
            register(game.application)
            onActivityResumed(game)
        }
    }

    fun request(fps: Int?) {
        val previousFps = requestedFps
        requestedFps = fps
        if (fps == null && previousFps == null) return
        schedule()
    }

    private fun schedule() {
        if (pending.compareAndSet(false, true) && !main.post {
                pending.set(false)
                runCatching { applyRequest() }
                    .onFailure { Log.w(tag, "FPS display request failed", it) }
            }
        ) pending.set(false)
    }

    @Suppress("DEPRECATION")
    private fun applyRequest() {
        val active = activity ?: return
        val fps = requestedFps
        if (fps == null) {
            restore(active)
            return
        }
        val display = if (Build.VERSION.SDK_INT >= 30) active.display
            else active.windowManager.defaultDisplay
        val current = display?.mode ?: return
        activeHz = current.refreshRate
        val candidates = display.supportedModes
            .filter { it.physicalWidth == current.physicalWidth && it.physicalHeight == current.physicalHeight }
        val matched = if (strictFrameRate) {
            // 严格模式：优先找不小于目标帧率的模式，再取最接近的；没有就用最高刷新率模式。
            candidates.filter { it.refreshRate >= fps - 1f }
                .minByOrNull { abs(it.refreshRate - fps) }
                ?: candidates.maxByOrNull { it.refreshRate }
                ?: current
        } else {
            candidates.modeForFrameRate(fps) { it.refreshRate } ?: current
        }

        val window = active.window
        val attrs = window.attributes
        if (attrs.preferredDisplayModeId != matched.modeId) {
            if (originalMode == null) originalMode = attrs.preferredDisplayModeId
            attrs.preferredDisplayModeId = matched.modeId
            window.attributes = attrs
        }
        val modeRequest = Triple(fps, matched.modeId, current.modeId)
        if (lastModeRequest != modeRequest) {
            Log.i(tag, "FPS display request target=$fps modeId=${matched.modeId} requestedHz=${matched.refreshRate} activeHz=${current.refreshRate} effectiveFps=${effectiveFps(fps)}")
            lastModeRequest = modeRequest
        }

        if (Build.VERSION.SDK_INT < 30) return
        val visibleHolder = findSurface(window.decorView)?.holder
        if (holder !== visibleHolder) {
            detachSurface()
            holder = visibleHolder
            visibleHolder?.addCallback(this)
        }
        val surface = visibleHolder?.surface?.takeIf { it.isValid } ?: return
        val refresh = matched.refreshRate
        if (requestedSurface === surface && surfaceHz == refresh) return
        clearSurfaceVote()
        surface.setFrameRate(refresh, Surface.FRAME_RATE_COMPATIBILITY_DEFAULT)
        requestedSurface = surface
        surfaceHz = refresh
        Log.i(tag, "FPS surface request target=$fps requestedHz=$refresh")
    }

    private fun findSurface(view: View): SurfaceView? {
        if (!view.isShown) return null
        if (view is SurfaceView) return view
        if (view !is ViewGroup) return null
        return (0 until view.childCount).asSequence()
            .mapNotNull { findSurface(view.getChildAt(it)) }
            .maxByOrNull { it.width.toLong() * it.height }
    }

    private fun clearSurfaceVote() {
        val surface = requestedSurface
        requestedSurface = null
        surfaceHz = null
        if (Build.VERSION.SDK_INT >= 30 && surface?.isValid == true) {
            runCatching { surface.setFrameRate(0f, Surface.FRAME_RATE_COMPATIBILITY_DEFAULT) }
        }
    }

    private fun detachSurface() {
        holder?.removeCallback(this)
        holder = null
        clearSurfaceVote()
    }

    private fun restore(active: Activity) {
        detachSurface()
        lastModeRequest = null
        activeHz = 0f
        val mode = originalMode ?: return
        originalMode = null
        val window = active.window
        val attrs = window.attributes
        if (attrs.preferredDisplayModeId == mode) return
        attrs.preferredDisplayModeId = mode
        window.attributes = attrs
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        if (this.holder === holder) schedule()
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        if (this.holder === holder) schedule()
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        if (this.holder === holder) {
            requestedSurface = null
            surfaceHz = null
        }
    }

    override fun onActivityResumed(resumed: Activity) {
        activity?.takeIf { it !== resumed }?.let(::restore)
        activity = resumed
        schedule()
    }

    override fun onActivityPaused(paused: Activity) {
        if (activity !== paused) return
        restore(paused)
        activity = null
    }

    override fun onActivityCreated(activity: Activity, state: Bundle?) = Unit
    override fun onActivityStarted(activity: Activity) = Unit
    override fun onActivityStopped(activity: Activity) = Unit
    override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) = Unit
    override fun onActivityDestroyed(activity: Activity) = onActivityPaused(activity)

    companion object {
        fun install(
            module: XposedModule,
            packageName: String,
            tag: String,
            strictFrameRate: Boolean = false,
        ): UnityDisplayRate {
            val rate = UnityDisplayRate(tag, strictFrameRate)
            runCatching {
                val onCreate = Instrumentation::class.java.getMethod("callApplicationOnCreate", Application::class.java)
                rate.startupHook = module.hook(onCreate).intercept { chain ->
                    val app = chain.args[0] as? Application
                    if (app?.packageName == packageName) rate.register(app)
                    chain.proceed()
                }
            }.onFailure { Log.w(tag, "Could not register early window listener", it) }
            return rate
        }
    }
}
