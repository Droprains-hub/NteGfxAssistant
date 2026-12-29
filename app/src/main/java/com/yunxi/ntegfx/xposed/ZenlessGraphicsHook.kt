package com.yunxi.ntegfx.xposed

import android.app.Application
import android.content.Context
import android.content.res.Resources
import android.hardware.display.DisplayManager
import android.os.Message
import android.os.SystemClock
import android.util.Log
import android.view.Display
import com.yunxi.ntegfx.data.ZenlessRegion
import com.yunxi.ntegfx.data.ZenlessSettings
import kotlin.math.roundToInt
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.ModuleLoadedParam
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam

/** Zenless CN has a separate Unity engine and must never enter the Genshin resource writer. */
class ZenlessGraphicsHook : XposedModule() {
    private var mainProcess = false
    private val startup = GameVersionCheck()
    private var renderHook: XposedInterface.HookHandle? = null

    override fun onModuleLoaded(param: ModuleLoadedParam) {
        mainProcess = param.processName == ZenlessRegion.pkg
    }

    override fun onPackageReady(param: PackageReadyParam) {
        if (!mainProcess || !param.isFirstPackage || param.packageName != ZenlessRegion.pkg) return
        val loader = param.classLoader
        startup.register(this, ZenlessRegion.pkg) { app ->
            runCatching { start(app, loader) }
                .onFailure { Log.w(TAG, "Unity graphics initialization skipped", it) }
        }
    }

    private fun start(app: Application, loader: ClassLoader) {
        val settings = ZenlessSettings.read(getRemotePreferences(ZenlessRegion.prefs).all)
        if (!settings.enabled) return
        if (UnityNativeLoader.unitySize(app.applicationInfo) != 27_514_248L) {
            Log.w(TAG, "Unsupported Unity library")
            return
        }
        val display = runCatching {
            app.getSystemService(DisplayManager::class.java)?.getDisplay(Display.DEFAULT_DISPLAY)
        }.getOrNull()
        val modes = display?.supportedModes.orEmpty()
        val metrics = Resources.getSystem().displayMetrics
        val size = settings.outputSize(
            modes.map { it.physicalWidth to it.physicalHeight }, metrics.widthPixels to metrics.heightPixels,
        )
        val current = display?.mode
        val peak = modes.filter {
            current != null && it.physicalHeight == current.physicalHeight && it.physicalWidth == current.physicalWidth
        }.maxOfOrNull { it.refreshRate } ?: display?.refreshRate ?: 60f
        val choices = if (settings.frameMenu) {
            app.getSharedPreferences("ntegfx_zenless_frame", Context.MODE_PRIVATE)
        } else null

        // classes4.dex in CN 451 calls this wrapper around nativeRender from handleMessage.
        val player = loader.loadClass("com.unity3d.player.UnityPlayer")
        val render = player.getDeclaredMethod("access\$300", player)
        check(render.returnType == Boolean::class.javaPrimitiveType)
        val caller = loader.loadClass("com.unity3d.player.UnityPlayer\$e\$1")
        deoptimize(caller.getDeclaredMethod("handleMessage", Message::class.java))
        UnityNativeLoader.load(moduleApplicationInfo, "libzenless_gfx.so")
        val refresh = if (settings.frameMenu) {
            UnityDisplayRate(TAG, preferSupportedTarget = true).apply { register(app) }
        } else null
        var controller: ZenlessController? = ZenlessController(
            engine = ZenlessNative(),
            size = size,
            frameMenu = settings.frameMenu,
            antiFade = settings.antiFade,
            hideUid = settings.hideUid,
            saved = choices?.all?.get("fps") as? Int ?: 0,
            peakHz = peak.roundToInt().coerceIn(1, 999),
            save = { fps -> choices?.edit()?.putInt("fps", fps)?.apply() },
            display = { refresh?.request(it) },
            report = { Log.i(TAG, it) },
        )
        renderHook = hook(render).intercept { chain ->
            val result = chain.proceed()
            if (result == true) {
                try {
                    controller?.frame(SystemClock.elapsedRealtime())
                } catch (error: Throwable) {
                    controller = null
                    refresh?.request(null)
                    Log.w(TAG, "Unity controls stopped", error)
                }
            }
            result
        }
    }

    private companion object {
        const val TAG = "NteGfxZenless"
    }
}

internal class ZenlessNative : ZenlessEngine {
    external override fun attach(): Int
    external override fun menu(selected: Int): Int
    external override fun antiFade(): Boolean
    external override fun replaceUid(caption: String): Boolean
    external override fun targetRate(fps: Int): Int
    external override fun screenSize(): Long
    external override fun ensureRenderScale(): Float
    external override fun requestSize(width: Int, height: Int): Boolean
}
