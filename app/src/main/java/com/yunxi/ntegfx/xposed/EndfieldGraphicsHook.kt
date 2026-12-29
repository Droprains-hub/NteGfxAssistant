package com.yunxi.ntegfx.xposed

import android.os.Message
import android.os.SystemClock
import android.util.Log
import android.view.View
import com.yunxi.ntegfx.data.EndfieldDisplayOptions
import com.yunxi.ntegfx.data.EndfieldGraphics
import com.yunxi.ntegfx.data.EndfieldRegion
import com.yunxi.ntegfx.data.EndfieldResolution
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
    // Reuse the window listener if a later step fails and registration is retried.
    private var installedDisplay: UnityDisplayRate? = null

    override fun onModuleLoaded(param: ModuleLoadedParam) {
        processRegion = EndfieldRegion.ofPackage(param.processName)
    }

    // Vector may deliver PackageReady again for split APKs. Only a live handle counts.
    @Synchronized
    override fun onPackageReady(param: PackageReadyParam) {
        val region = processRegion ?: return
        if (!param.isFirstPackage || param.packageName != region.pkg) return
        if (renderHook != null) return
        Log.i(TAG, "pkg=${region.pkg} LSPosed package ready")
        runCatching {
            var prefs = runCatching { getRemotePreferences(region.preferencesGroup) }.getOrNull()
            val unityPlayer = param.classLoader.loadClass("com.unity3d.player.UnityPlayer")
            val render = unityPlayer.getDeclaredMethod("access\$500", unityPlayer)
            val native = EndfieldNative()
            UnityNativeLoader.load(moduleApplicationInfo, "libendfieldgfx.so")
            runCatching { native.installEarlyHooks() }
                .onFailure { Log.w(TAG, "Early Vulkan hooks failed", it) }

            val displayRate = installedDisplay ?: UnityDisplayRate.install(region.pkg, TAG, preferSupportedTarget = true)
                .also { installedDisplay = it }
            runCatching {
                val savedFps = EndfieldGraphics.readFps(prefs?.getInt(EndfieldGraphics.FPS, 0))
                displayRate.request(savedFps.takeIf { it > 0 })
            }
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
                            EndfieldDisplayOptions.read(values),
                        )
                    }.onFailure { Log.w(TAG, "Graphics settings update failed", it) }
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

        }.onFailure { Log.w(TAG, "pkg=${region.pkg} Endfield graphics module could not start", it) }
    }

    private companion object {
        const val TAG = EndfieldGraphics.DIAGNOSTIC_TAG
    }
}

internal class EndfieldNative {
    external fun unityBase(): Long
    external fun targetFps(base: Long): Int
    external fun setTargetFps(base: Long, fps: Int)
    external fun renderResolution(): Long
    external fun requestRenderResolution(width: Int, height: Int): Int
    external fun requestDpiResolution(width: Int): Int
    external fun requestPipelineResolution(height: Int): Int
    external fun requestScreenResolution(width: Int, height: Int): Int
    external fun setForcedScreenResolution(width: Int, height: Int)
    external fun installScreenHook(): Int
    external fun setSurfaceGeometry(surface: android.view.Surface, width: Int, height: Int): Int
    external fun dumpResolutionSettings()
    external fun dumpPipelineMethods()
    external fun setHideUid(enabled: Boolean)
    external fun scanMembers(needle: String)
    external fun scanClassMembers(className: String, needle: String)
    external fun requestBufferScale(widthScale: Float, heightScale: Float): Int
    external fun requestFixedDpiFactor(factor: Float): Int
    external fun syncCameraPixelRect(): Int
    external fun pumpHideUid()
    external fun requestSwapchainResolution(width: Int, height: Int): Int
    external fun forceResolutionFields(width: Int, height: Int): Int
    external fun forceDisplayFields(width: Int, height: Int): Int
    external fun forceDisplaySize(width: Int, height: Int): Int
    external fun startResolutionKeeper(width: Int, height: Int): Int
    external fun stopResolutionKeeper()
    external fun isScreenSize(width: Int, height: Int): Int
    external fun installVulkanHooks(width: Int, height: Int): Int
    external fun installWindowHooks(width: Int, height: Int): Int
    external fun installEarlyHooks(): Int
    external fun setSwapchainForce(width: Int, height: Int)
    external fun probeScreenMethods()
    external fun logScreenState()
    external fun updateDesktopUi(enabled: Boolean): Int
    external fun setCameraDither(enabled: Boolean): Int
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
    private val visuals = EndfieldVisualSession(native)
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

    fun update(
        player: View,
        savedFps: Int,
        liveEnabled: Boolean,
        appearance: String?,
        display: EndfieldDisplayOptions,
    ) {
        if (!liveEnabled || savedTarget != savedFps) liveTarget.set(null)
        savedTarget = savedFps
        val fps = liveTarget.get() ?: savedFps
        applyFrameRate(player, fps)
        visuals.update(player, display)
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

private class EndfieldVisualSession(private val native: EndfieldNative) {
    private var antiDither = false
    private var hideUid = false
    private var ditherResult: Int? = null
    private var desktopUi: Boolean? = null
    private var inputResult: Int? = null
    private var resolutionTarget: Pair<Int, Int>? = null
    private var resolutionDirty = false
    private var lastSettingsDump = 0L
    private var lastPipelinePush = 0L
    private var lastHgSwapchainCall = 0L
    private var lastDrsCall = 0L
    private var lastRebuildNudge = 0L
    private var lastDpiProbe = 0L
    private var mismatchTicks = 0
    private var forceWithdrawn = false
    private var forceWithdrawnLogged = false
    private var resolutionAttempts = 0
    private var resolutionResult: Int? = null
    private var nextResolution = 0L
    private var earliestResolution = 0L
    private var previousReadback = 0L

    fun update(player: View, options: EndfieldDisplayOptions) {
        if (earliestResolution == 0L) earliestResolution = SystemClock.elapsedRealtime() + 4_000L
        if (antiDither != options.antiDither || (options.antiDither && ditherResult == 0)) {
            val result = if (options.antiDither && native.unityBase() == 0L) 0
                else native.setCameraDither(options.antiDither)
            if (result != ditherResult || antiDither != options.antiDither) {
                Log.i(TAG, "Anti-dither enabled=${options.antiDither} result=$result")
            }
            antiDither = options.antiDither
            ditherResult = result
        }
        if (desktopUi != null || options.desktopUi) {
            val result = native.updateDesktopUi(options.desktopUi)
            if (result != inputResult || desktopUi != options.desktopUi) {
                Log.i(TAG, "PC layout enabled=${options.desktopUi} result=$result")
            }
            inputResult = result
            desktopUi = options.desktopUi.takeIf { it || result != 1 }
        }
        if (hideUid != options.hideUid) {
            native.setHideUid(options.hideUid)
            hideUid = options.hideUid
        }
        if (options.hideUid) {
            native.pumpHideUid()
        }
        val resolution = options.resolution
        if (resolution == EndfieldResolution.ORIGINAL) {
            native.stopResolutionKeeper()
            native.setSwapchainForce(0, 0)
            native.setForcedScreenResolution(0, 0)
            native.logScreenState()
            updateResolution(null)
        } else if (player.width > 0 && player.height > 0) {
            val mode = if (resolution == EndfieldResolution.NATIVE) player.display?.mode else null
            val width = when {
                mode == null -> player.width
                player.width >= player.height -> maxOf(mode.physicalWidth, mode.physicalHeight)
                else -> minOf(mode.physicalWidth, mode.physicalHeight)
            }
            val height = when {
                mode == null -> player.height
                player.width >= player.height -> minOf(mode.physicalWidth, mode.physicalHeight)
                else -> maxOf(mode.physicalWidth, mode.physicalHeight)
            }
            val target = resolution.dimensions(width, height)
            // Periodic HG settings snapshot: verifies the internal render height follows.
            val now = android.os.SystemClock.elapsedRealtime()
            if (now - lastSettingsDump >= 10_000) {
                lastSettingsDump = now
                native.dumpResolutionSettings()
            }
            // Push the HG pipeline height as well: the swapchain alone only upscales.
            // Known issue: with TAAU height raised, HG's camera pixel rect is not updated and
            // the 3D viewport collapses to a corner (see handover doc), so this stays off
            // until UpdateHGCameraPixelRect is wired up.
            if (ENABLE_NATIVE_INTERNAL && target != null && now - lastPipelinePush >= 4_000) {
                lastPipelinePush = now
                native.requestPipelineResolution(target.second)
                native.syncCameraPixelRect()
            }
            // Ask Unity's dynamic-resolution scaler for native buffers.
            if (ENABLE_DRS_OVERRIDE && target != null && now - lastDrsCall >= 3_000) {
                lastDrsCall = now
                native.requestBufferScale(1f, 1f)
            }
            // Nudge a swapchain rebuild while the game may still sit on its own 2/3 surface.
            if (target != null && native.isScreenSize(target.first, target.second) == 1 &&
                now - lastRebuildNudge >= 5_000 && now - earliestResolution <= 300_000
            ) {
                lastRebuildNudge = now
                native.requestRenderResolution(target.first, target.second)
            }
            // HG's own swapchain entry: resizes the swapchain and the internal viewport together.
            if (ENABLE_HG_SWAPCHAIN_CALL && target != null && now - lastHgSwapchainCall >= 3_000) {
                lastHgSwapchainCall = now
                native.requestSwapchainResolution(target.first, target.second)
            }
            // Vulkan swapchain extent is forced to the selected tier (cleared on 原版).
            if (ENABLE_VULKAN_PROBE) {
                native.installVulkanHooks(0, 0)
                native.installWindowHooks(0, 0)
                if (ENABLE_VULKAN_FORCE) {
                    // Guard: forcing a larger extent while Unity still believes the screen is
                    // smaller renders into the top-left corner with huge black borders, so the
                    // rewrite is withdrawn until the keeper makes Screen match the target.
                    val matches = if (target != null) native.isScreenSize(target.first, target.second) else -1
                    if (target != null && matches == 0) {
                        mismatchTicks++
                    } else {
                        mismatchTicks = 0
                    }
                    if (target != null && mismatchTicks >= 4) {
                        forceWithdrawn = true
                        if (!forceWithdrawnLogged) {
                            forceWithdrawnLogged = true
                            Log.w(TAG, "Swapchain force withdrawn: Screen does not match $target")
                        }
                    } else if (target != null && matches == 1) {
                        forceWithdrawn = false
                        forceWithdrawnLogged = false
                    }
                    val forced = if (forceWithdrawn) null else target
                    native.setSwapchainForce(forced?.first ?: 0, forced?.second ?: 0)
                }
            }
            // Unity re-derives ScreenManager width periodically, so assert it continuously.
            if (ENABLE_RESOLUTION_KEEPER && target != null) {
                native.startResolutionKeeper(target.first, target.second)
            }
            // Arm then install on the very first tick so the game's startup call is covered.
            if (ENABLE_SCREEN_REWRITE) {
                native.setForcedScreenResolution(target?.first ?: 0, target?.second ?: 0)
                native.installScreenHook()
            } else {
                native.setForcedScreenResolution(0, 0)
            }
            native.logScreenState()
            // The player surface itself must adopt the size; Unity derives Screen from it.
            if (ENABLE_SCREEN_REWRITE && (resolutionDirty || target == null)) {
                runCatching {
                    val surfaceView = findSurfaceView(player)
                    val surface = surfaceView?.holder?.surface
                    if (target != null && surface != null && surface.isValid) {
                        surfaceView.holder.setFixedSize(target.first, target.second)
                        native.setSurfaceGeometry(surface, target.first, target.second)
                    }
                }.onFailure { Log.w(TAG, "Surface resize path failed", it) }
            }
            updateResolution(target)
        }
    }

    private fun updateResolution(target: Pair<Int, Int>?) {
        val now = SystemClock.elapsedRealtime()
        if (now < earliestResolution) return
        if (resolutionTarget != target) {
            resolutionTarget = target
            resolutionDirty = true
            resolutionAttempts = 0
            resolutionResult = null
            nextResolution = 0L
            previousReadback = 0L
            native.logScreenState()
            native.dumpResolutionSettings()
            native.probeScreenMethods()
        }
        if (!resolutionDirty) return
        val readback = native.renderResolution()
        if (readback != previousReadback) {
            Log.i(TAG, "Unity rendering size=${readback.label()}")
            previousReadback = readback
        }
        if (now < nextResolution || resolutionAttempts >= 4) return
        val desired = target?.let { (w, h) -> (w.toLong() shl 32) or h.toLong() }
        if (desired != null && readback == desired) {
            resolutionAttempts = 0
            return
        }
        val result = when {
            target == null -> {
                val dpi = native.requestDpiResolution(0)
                val pipeline = native.requestPipelineResolution(0)
                val display = native.requestRenderResolution(0, 0)
                minOf(dpi, pipeline, display)
            }
            resolutionAttempts == 0 ->
                if (ENABLE_SCREEN_REWRITE) {
                    native.forceDisplaySize(target.first, target.second)
                    native.requestScreenResolution(target.first, target.second)
                } else {
                    native.requestRenderResolution(target.first, target.second)
                }
            resolutionAttempts == 1 -> native.requestDpiResolution(target.first)
            resolutionAttempts == 2 ->
                if (ENABLE_SCREEN_REWRITE) {
                    native.forceResolutionFields(target.first, target.second)
                    native.forceDisplayFields(target.first, target.second)
                    native.requestPipelineResolution(target.second)
                } else {
                    native.requestPipelineResolution(target.second)
                }
            else -> native.requestRenderResolution(target.first, target.second)
        }
        if (result != resolutionResult || resolutionAttempts in 1..2) {
            Log.i(TAG, "Render resolution requested=${desired?.label() ?: "game default"} result=$result")
        }
        resolutionResult = result
        if (target == null && result == 1) resolutionDirty = false
        if (result != 0 || resolutionAttempts == 1) resolutionAttempts++
        nextResolution = now + 2_000L
    }

    private fun Long.label() = "${this ushr 32}x${toInt()}"

    private fun findSurfaceView(view: View): android.view.SurfaceView? = when (view) {
        is android.view.SurfaceView -> view
        is android.view.ViewGroup -> (0 until view.childCount)
            .asSequence()
            .map { findSurfaceView(view.getChildAt(it)) }
            .firstOrNull { it != null }
        else -> null
    }

    companion object {
        private const val TAG = EndfieldGraphics.DIAGNOSTIC_TAG

        /** Experimental: rewrite the game's own Screen.SetResolution calls.
         *  Verified to reach the hook, but on 1.7.2 Unity pins the screen width at 1920
         *  regardless of the arguments (only the height follows arg 1, applied deferred),
         *  so it stays off until that width behaviour is understood. */
        private const val ENABLE_SCREEN_REWRITE = false

        /** Assert ScreenManager width/height continuously; the engine re-derives them. */
        private const val ENABLE_RESOLUTION_KEEPER = true

        /** Hook vkGetPhysicalDeviceSurfaceCapabilitiesKHR / vkCreateSwapchainKHR. */
        private const val ENABLE_VULKAN_PROBE = true

        /** Rewrite the swapchain extent to the target. Off until caps are known. */
        private const val ENABLE_VULKAN_FORCE = false

        /** Push HG TAAU height; now paired with camera pixel rect sync. */
        private const val ENABLE_PIPELINE_HEIGHT_PUSH = false

        /** Force native internal rendering: TAAU height + camera pixel rect rebuild. */
        private const val ENABLE_NATIVE_INTERNAL = true

        /** Call HGRenderPipeline.SetSwapchainResolution(size): pipeline-native resize. */
        private const val ENABLE_HG_SWAPCHAIN_CALL = false

        /** Ask Unity's dynamic-resolution manager for 1.0 buffer scale (native rendering). */
        private const val ENABLE_DRS_OVERRIDE = false
    }
}
