package com.yunxi.ntegfx.xposed

import com.yunxi.ntegfx.data.GameVersionRule
import com.yunxi.ntegfx.data.GenshinRegion
import com.yunxi.ntegfx.data.StarRailRegion
import com.yunxi.ntegfx.data.UnityGraphicsRegion
import android.app.Activity
import android.app.Instrumentation
import android.os.SystemClock
import android.os.Handler
import com.yunxi.ntegfx.data.WatermarkTarget
import android.os.Looper
import android.util.Log
import com.yunxi.ntegfx.data.GenshinCaption
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.ModuleLoadedParam
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import java.lang.ref.WeakReference

class GenshinUidHook : XposedModule() {
    private var region: UnityGraphicsRegion? = null
    private var pauseHook: XposedInterface.HookHandle? = null
    private var resumeHook: XposedInterface.HookHandle? = null
    private val handler by lazy { Handler(Looper.getMainLooper()) }
    private var work: Runnable? = null
    private var menuDisplay: GenshinMenuDisplay? = null

    override fun onModuleLoaded(param: ModuleLoadedParam) {
        region = GenshinRegion.supportedPackage(param.processName) ?: StarRailRegion.supportedPackage(param.processName)
    }

    @Synchronized
    override fun onPackageReady(param: PackageReadyParam) {
        val server = region ?: return
        if (!param.isFirstPackage || param.packageName != server.pkg) return
        if (resumeHook != null) return
        val rail = server is StarRailRegion
        val main = if (rail) "com.mihoyo.combosdk.ComboSDKActivity" else MAIN
        val tag = if (rail) "NteGfxStarRail" else TAG
        val rate = if (rail) null else UnityDisplayRate(tag, preferSupportedTarget = true)
        val loader = param.classLoader
        pauseHook = pauseHook ?: hook(Instrumentation::class.java.getMethod("callActivityOnPause", Activity::class.java))
            .intercept { chain ->
                if (chain.args[0]?.javaClass?.name == main) {
                    stop()
                    menuDisplay?.stop()
                    menuDisplay = null
                }
                chain.proceed()
            }
        resumeHook = hook(Instrumentation::class.java.getMethod("callActivityOnResume", Activity::class.java))
            .intercept { chain ->
                val result = chain.proceed()
                val activity = chain.args[0] as? Activity
                if (activity != null && activity.javaClass.name == main) {
                    stop()
                    runCatching {
                        if (!rail && !GameVersionRule.supportsInstalled(activity.packageManager, server.pkg))
                            return@runCatching
                        val menu = GenshinEngineHook.menu
                        if (rate != null && menu != null) {
                            rate.bindActivity(activity)
                            menuDisplay?.stop()
                            menuDisplay = GenshinMenuDisplay(menu, rate, handler, activity).also { it.run() }
                        }
                        val prefs = getRemotePreferences(server.prefs)
                        if (prefs.getBoolean(GenshinCaption.ENABLED, false)) {
                            val text = GenshinCaption.WATERMARK
                            start(WeakReference(activity), loader, text, WatermarkTarget.forServer(server), tag)
                        }
                    }.onFailure { Log.w(tag, "Watermark binding unavailable: " + it.javaClass.simpleName) }
                }
                result
            }
    }

    private fun stop() {
        work?.let { handler.removeCallbacks(it) }
        work = null
    }

    private fun start(ref: WeakReference<Activity>, loader: ClassLoader, text: String, target: WatermarkTarget, tag: String) {
        val send = loader.loadClass("com.unity3d.player.UnityPlayer").getMethod(
            "UnitySendMessage", String::class.java, String::class.java, String::class.java
        )
        // Scenes may recreate the watermark. The Unity bridge is asynchronous and provides no readback.
        // Only the two explicit labels are presentation targets. Do not change the actual user ID.
        val refresh = object : Runnable {
            val startedAt = SystemClock.uptimeMillis()
            var sent = false
            override fun run() {
                val activity = ref.get() ?: return
                if (work !== this || activity.isDestroyed || activity.isFinishing) return
                val focused = activity.hasWindowFocus()
                if (focused) {
                    try {
                        send.invoke(null, target.path, "set_text", text)
                        target.phoneLabel?.let { send.invoke(null, it, "set_text", GenshinCaption.PHONE_VALUE) }
                        if (!sent) Log.i(tag, "Watermark message dispatched")
                        sent = true
                    } catch (e: Exception) {
                        Log.w(tag, "Watermark dispatch failed: " + e.javaClass.simpleName)
                        stop()
                        return
                    }
                }
                handler.postDelayed(this, target.refreshMs(SystemClock.uptimeMillis() - startedAt, focused))
            }
        }
        work = refresh
        handler.postDelayed(refresh, target.initialDelayMs)
    }

    private companion object {
        const val TAG = "NteGfxGenshin"
        const val MAIN = "com.miHoYo.GetMobileInfo.MainActivity"
    }
}
