package com.yunxi.ntegfx.xposed

import android.app.BroadcastOptions
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.SystemClock
import android.util.Log
import android.view.View
import com.yunxi.ntegfx.BuildConfig
import com.yunxi.ntegfx.core.lsp.StarRailFrameReceiver
import com.yunxi.ntegfx.data.GenshinCaption
import com.yunxi.ntegfx.data.StarRailEngine
import com.yunxi.ntegfx.data.StarRailEngine.CACHE
import com.yunxi.ntegfx.data.StarRailEngine.COMPARE
import com.yunxi.ntegfx.data.StarRailEngine.MODE
import com.yunxi.ntegfx.data.StarRailEngine.TARGET
import com.yunxi.ntegfx.data.StarRailEngine.WAIT
import com.yunxi.ntegfx.data.StarRailFrameMenu
import com.yunxi.ntegfx.data.StarRailProfile
import com.yunxi.ntegfx.data.StarRailRateOverride
import com.yunxi.ntegfx.data.StarRailRegion
import com.yunxi.ntegfx.data.StarRailSessionProfile
import com.yunxi.ntegfx.data.WatermarkTarget
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.ModuleLoadedParam
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam

private const val TAG = "NteGfxStarRail"

/** Run only in the selected server's Unity player. No change to PlayerPrefs or game resources. */
class StarRailGraphicsHook : XposedModule() {
    private var region: StarRailRegion? = null
    private var renderHook: Any? = null
    // Reuse the window listener if a later step fails and registration is retried.
    private var installedDisplay: UnityDisplayRate? = null

    override fun onModuleLoaded(param: ModuleLoadedParam) {
        region = StarRailRegion.supportedPackage(param.processName)
    }

    // Vector may deliver PackageReady again for split APKs. Only a live handle counts.
    @Synchronized
    override fun onPackageReady(param: PackageReadyParam) {
        val server = region ?: return
        if (!param.isFirstPackage || param.packageName != server.pkg) return
        if (renderHook != null) return
        runCatching {
            val module = moduleApplicationInfo
            val loader = param.classLoader
            val engine = lazy(LazyThreadSafetyMode.NONE) {
                runCatching {
                    UnityNativeLoader.load(module, "libazur120.so")
                    AzurNative()
                }.onFailure { Log.w(TAG, "Engine controls unavailable", it) }.getOrNull()
            }
            // Register before the game loads Unity's UI libraries. No performance
            // preference is captured here, even if Android prestarts this process.
            val camera = runCatching {
                UnityNativeLoader.load(module, "libstarrail_display.so")
                StarRailDisplay()
            }.onFailure { Log.w(TAG, "Graphics module unavailable", it) }.getOrNull()
            val display = installedDisplay ?: runCatching {
                UnityDisplayRate.install(server.pkg, TAG, strictFrameRate = true, preferSupportedTarget = true)
                    .also { installedDisplay = it }
            }.onFailure { Log.w(TAG, "FPS unavailable", it) }.getOrNull()
            if (camera == null && display == null) return
            val prefs by lazy(LazyThreadSafetyMode.NONE) { getRemotePreferences(server.prefs) }
            val player = loader.loadClass("com.unity3d.player.UnityPlayer")
            val render = player.getDeclaredMethod("access\$300", player)
            check(render.returnType == Boolean::class.javaPrimitiveType)
            val session = StarRailSession({ StarRailProfile.read(prefs.all) }, engine, display, camera, module.uid)
            renderHook = hook(render).intercept { chain ->
                val result = chain.proceed()
                val view = chain.args[0] as? View
                if (result == true && view != null) session.frame(view)
                result
            }
            // This small Java wrapper can be inlined in Unity's message handler.
            val caller = loader.loadClass("com.unity3d.player.UnityPlayer\$e\$1")
            deoptimize(caller.getDeclaredMethod("handleMessage", Message::class.java))
            Log.i(TAG, "Unity render callback installed")
        }.onFailure { Log.w(TAG, "Unable to start graphics control", it) }
    }
}

private class StarRailSession(
    private val readProfile: () -> StarRailProfile,
    private val engine: Lazy<AzurNative?>,
    private val display: UnityDisplayRate?,
    private var camera: StarRailDisplay?,
    private val moduleUid: Int,
) {
    private val profile = StarRailSessionProfile()
    private var pacing: StarRailFrames? = null
    private var frameControlFailed = false
    private var readFailed = false
    private var startMs = 0L
    private var nextCheck = 0L
    private var nextRead = 0L
    private var nextReport = 0L
    private var frames = 0
    @Volatile private var readAfterConfirmation = false

    // The framework's in-game preference handle is read-only. Let the
    // assistant commit just this selection, away from the Unity render thread.
    private fun confirmRate(player: View, expected: Int, choice: Int) {
        val context = player.context.applicationContext
        val main = Handler(Looper.getMainLooper())
        val started = SystemClock.elapsedRealtime()
        main.post {
            var replied = false
            val playerReply = Messenger(Handler(main.looper) { msg ->
                if (msg.sendingUid != moduleUid || SystemClock.elapsedRealtime() - started > 5500) return@Handler true
                when (msg.what) {
                    StarRailFrameMenu.REQUEST -> if (!replied) {
                        replied = true
                        runCatching {
                            msg.replyTo?.send(Message.obtain(null, StarRailFrameMenu.CONFIRM, choice, expected))
                        }.onFailure { Log.w(TAG, "Unable to submit in-game FPS", it) }
                    }
                    StarRailFrameMenu.SAVED -> if (replied && msg.arg1 == choice) {
                        if (msg.arg2 == 1) Log.i(TAG, "Confirmed in-game FPS $choice")
                        else Log.w(TAG, "In-game FPS selection was not accepted")
                        readAfterConfirmation = true
                    }
                }
                true
            })
            runCatching {
                val intent = Intent(StarRailFrameMenu.ACTION)
                    .setClassName(BuildConfig.APPLICATION_ID, StarRailFrameReceiver::class.java.name)
                    .putExtra(StarRailFrameMenu.CALLBACK, playerReply)
                    .addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
                if (Build.VERSION.SDK_INT >= 34) {
                    val options = BroadcastOptions.makeBasic().setShareIdentityEnabled(true)
                    context.sendBroadcast(intent, null, options.toBundle())
                } else context.sendBroadcast(intent)
            }.onFailure { Log.w(TAG, "Unable to sync in-game FPS", it) }
        }
    }

    private fun refresh(now: Long) {
        nextRead = now + 1000L
        val saved = runCatching { readProfile() }.onFailure {
            if (!readFailed) Log.w(TAG, "Will retry reading graphics preferences", it)
            readFailed = true
        }.getOrNull() ?: return
        readFailed = false
        if (!profile.update(saved)) return
        val selected = profile.active
        nextReport = 0L
        Log.i(TAG, "Unity profile target=${selected.fps} resolution=${selected.resolution} " +
            "pcUi=${selected.pcUi} antiFade=${selected.antiFade} frameMenu=${selected.menuRate}")
        if (!frameControlFailed && selected.fps > 0 && pacing == null && display != null) {
            pacing = engine.value?.let { StarRailFrames(it, display) }
        }
    }

    // Initialize on the first successful render, including on prewarmed processes.
    // A resumed player checks the live controls before its next sample.
    fun frame(player: View) {
        val now = SystemClock.elapsedRealtime()
        frames++
        if (now < nextCheck) return
        if (readAfterConfirmation || now >= nextRead || now - nextCheck > 250) {
            readAfterConfirmation = false
            refresh(now)
        }
        nextCheck = now + 250
        // Always drive the scoped settings UI, even while preferences are unavailable.
        val active = profile.active
        val report = now >= nextReport
        pacing?.let { control ->
            runCatching { control.apply(player, active.fps, report, frames, now - startMs) }.onFailure {
                frameControlFailed = true
                pacing = null
                control.release()
                Log.w(TAG, "Frame control stopped", it)
            }
        }
        camera?.let { control ->
            runCatching {
                val chosen = control.apply(active)
                if (active.menuRate != StarRailFrameMenu.DISABLED && StarRailFrameMenu.contains(chosen))
                    confirmRate(player, active.fps, chosen)
            }.onFailure {
                camera = null
                Log.w(TAG, "Display controls stopped", it)
            }
        }
        if (report) {
            nextReport = now + if (startMs == 0L) 5000 else 30000
            frames = 0
            startMs = now
        }
    }
}

internal class StarRailDisplay {
    private var captionsEnabled = false
    private external fun nativeCaption(slot: Int, path: String, text: String?)
    private external fun nativePresentation(pcUi: Boolean, antiFade: Boolean, nativeResolution: Boolean, menuRate: Int): Int

    fun apply(selected: StarRailProfile): Int {
        val confirmed = nativePresentation(selected.pcUi, selected.antiFade, selected.nativeResolution, selected.menuRate)
        if (captionsEnabled != selected.hideUid) {
            val target = WatermarkTarget.STAR_RAIL
            nativeCaption(0, target.path, GenshinCaption.WATERMARK.takeIf { selected.hideUid })
            target.phoneLabel?.let { nativeCaption(1, it, GenshinCaption.PHONE_VALUE.takeIf { selected.hideUid }) }
            captionsEnabled = selected.hideUid
        }
        return confirmed
    }
}

private class StarRailFrames(
    private val native: AzurNative,
    private val display: UnityDisplayRate,
) {
    private var base = 0L
    private var changes = 0
    private val rate = StarRailRateOverride()
    private var overriding = false

    fun apply(player: View, requested: Int, report: Boolean, frames: Int, elapsed: Long) {
        if (requested == 0 && !overriding) return
        if (base == 0L) {
            val candidate = native.unityBase(TARGET, MODE, WAIT, COMPARE + 12)
            check(candidate != 0L && native.unityBase(TARGET, CACHE, WAIT, COMPARE + 12) == candidate)
            check(StarRailEngine.hasFrameFields { native.readInt(candidate + it) }) { "Unity frame fields unavailable" }
            base = candidate
            display.bindPlayer(player)
        }
        val current = native.readInt(base + TARGET)
        val cached = native.readInt(base + CACHE)
        val mode = native.readInt(base + MODE)
        rate.target(requested, current, mode)?.let { target ->
            // Unity detects target changes in its Android player loop.
            // Leave its interval cache untouched so the next frame picks up the new target.
            check(native.writeInt(base + TARGET, target)) { "Target rejected" }
            if (changes++ < 5) Log.i(TAG, "Unity FPS before=$current target=$target mode=$mode cache=$cached")
        }
        if (report && elapsed > 0L && frames > 1) {
            Log.i(TAG, "Unity target=$current cache=$cached mode=$mode requested=$requested " +
                "renderCalls=$frames elapsedMs=$elapsed changes=$changes")
        }
        overriding = requested > 0 || rate.pending
        display.request(requested.takeIf { it > 60 })
    }

    fun release() = display.request(null)
}
