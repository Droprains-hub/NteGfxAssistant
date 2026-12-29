package com.yunxi.ntegfx.xposed

import android.app.Activity
import android.app.Application
import android.content.SharedPreferences
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.util.Log
import com.yunxi.ntegfx.data.SilverRegion
import com.yunxi.ntegfx.silver.SilverCamera
import com.yunxi.ntegfx.silver.SilverControls
import com.yunxi.ntegfx.silver.SilverMenuConfig
import com.yunxi.ntegfx.silver.silverStartupCommands
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.ModuleLoadedParam
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 白银之城帧率 / 分辨率 hook。
 *
 * 为什么不用配置文件：游戏的画质档位在 native 里应用，`Engine.ini`、`GameUserSettings.ini`
 * 里的值会在启动后约 7 秒被菜单档位重新覆盖，实测 `t.MaxFPS` 与 `FrameRateLimit=120`
 * 都会被吃掉。唯一不依赖逆向偏移的入口是引擎自带控制台：
 *
 * `com.epicgames.unreal.GameActivity.nativeConsoleCommand(String)` 是 PUBLIC NATIVE 的
 * JNI 方法（APK 反编译已确认），模块注入游戏进程后直接反射调用，等价于在游戏里敲命令。
 *
 * 目标值由助手写进游戏自己的外部目录，游戏进程无需 root 即可读取：
 *
 *   /sdcard/Android/data/<package>/files/ntegfx_silver.cfg
 *
 * 格式（每行一条，# 开头为注释）：
 *
 *   fps=120                      -> t.MaxFPS 120
 *   res=2880                     -> r.Mobile.DesiredResX 2880
 *   cmd=r.VSync 0                -> 原样下发
 *
 * 启动后按多个时间点重放，因为菜单档位要等引擎初始化完才会覆盖一次。
 * 另由 SilverGameMenu 接入官服的游戏图像页。适配不可用时沿用原有控制台流程。
 */
class SilverConsoleHook : XposedModule() {
    private var menu: SilverGameMenu? = null
    private var menuChecked = false
    private var preferences: SharedPreferences? = null

    private fun readControls(): SilverControls {
        if (!menuChecked) return SilverControls.FILE_ONLY
        return runCatching {
            val prefs = preferences ?: getRemotePreferences(SilverMenuConfig.GROUP).also { preferences = it }
            SilverControls.read(prefs)
        }.onFailure { preferences = null }.getOrDefault(SilverControls.NONE)
    }

    override fun onModuleLoaded(param: ModuleLoadedParam) {
        Log.i(TAG, "module loaded, process=${param.processName}")
    }

    override fun onPackageReady(param: PackageReadyParam) {
        if (!param.isFirstPackage) return
        val region = SilverRegion.ofPackage(param.packageName) ?: return
        if (!started.compareAndSet(false, true)) return
        if (!whenGameApplicationReady(region.pkg, TAG) { app -> register(app, region) }) {
            started.set(false)
        }
    }

    private fun register(app: Application, region: SilverRegion) {
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            private var cameraRequest: Runnable? = null
            private var consoleRequest: Runnable? = null
            private var hasResumed = false

            override fun onActivityResumed(activity: Activity) {
                if (activity.javaClass.name != GAME_ACTIVITY) return
                if (region == SilverRegion.OFFICIAL) {
                    val commands = activity.getExternalFilesDir(null)?.let(::silverStartupCommands).orEmpty()
                    if (!menuChecked) {
                        menuChecked = true
                        menu = SilverGameMenu.create(activity, moduleApplicationInfo, commands, ::readControls)
                    }
                    menu?.resume(activity, commands)
                }
                Log.i(TAG, "GameActivity resumed，开始下发控制台命令")
                consoleRequest?.let { main.removeCallbacks(it) }
                val commandRequest = Runnable { apply(activity) }
                consoleRequest = commandRequest
                if (hasResumed) main.postDelayed(commandRequest, RESUME_DELAY)
                hasResumed = true
                DELAYS.forEach { main.postDelayed(commandRequest, it) }
                cameraRequest?.let { main.removeCallbacks(it) }
                cameraRequest = Runnable {
                    cameraRequest = null
                    if (!activity.isDestroyed && !activity.isFinishing) applyCamera(activity)
                }.also { main.postDelayed(it, 900L) }
            }

            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityStarted(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) {
                if (activity.javaClass.name != GAME_ACTIVITY) return
                menu?.pause(activity)
                cameraRequest?.let { main.removeCallbacks(it) }
                cameraRequest = null
                consoleRequest?.let { main.removeCallbacks(it) }
                consoleRequest = null
            }
            override fun onActivityStopped(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
    }

    private fun applyCamera(activity: Activity) {
        runCatching {
            val folder = activity.getExternalFilesDir(null) ?: return
            val action = SilverCamera.take(
                File(folder, SilverCamera.FILE_NAME), Process.myPid(),
                Process.getStartElapsedRealtime(), SystemClock.elapsedRealtime()
            ) ?: return
            console(activity, action.command)
            Log.i(TAG, "camera ${action.name} submitted, visual result unknown")
        }.onFailure { Log.w(TAG, "camera request failed", it) }
    }

    private fun apply(activity: Activity) {
        if (activity.isDestroyed || activity.isFinishing) return
        val folder = activity.getExternalFilesDir(null) ?: return
        val original = silverStartupCommands(folder)
        // Enforce exclusivity even while the game menu is loading or unavailable.
        val controls = readControls()
        menu?.refresh(original, controls)
        val commands = controls.replay(original)
        if (commands.isEmpty()) return
        for (command in commands) {
            val ok = runCatching { console(activity, command) }
            Log.i(TAG, "console `$command` -> ${if (ok.isSuccess) "ok" else ok.exceptionOrNull()?.javaClass?.simpleName}")
            if (ok.isFailure) return
        }
    }

    /** 反射调用 GameActivity.nativeConsoleCommand，参数是完整的一行 UE 控制台命令。 */
    private fun console(activity: Activity, command: String) {
        val method = activity.javaClass.getMethod("nativeConsoleCommand", String::class.java)
        method.invoke(activity, command)
    }

    private companion object {
        const val TAG = "NteGfxSilver"
        const val GAME_ACTIVITY = "com.epicgames.unreal.GameActivity"

        const val RESUME_DELAY = 900L

        /** Replay during startup while the game initializes and reapplies its graphics preset. */
        val DELAYS = longArrayOf(6_000L, 10_000L, 20_000L, 35_000L, 60_000L, 90_000L)

        val started = AtomicBoolean(false)
        val main by lazy { Handler(Looper.getMainLooper()) }
    }
}
