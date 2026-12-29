package com.yunxi.ntegfx.xposed

import android.app.Activity
import android.content.Context
import android.os.Handler
import android.util.Log
import com.yunxi.ntegfx.data.GenshinCaption
import com.yunxi.ntegfx.data.GenshinDistances
import com.yunxi.ntegfx.data.GenshinRegion
import com.yunxi.ntegfx.data.GenshinRenderSettings
import kotlin.math.roundToInt
import com.yunxi.ntegfx.data.GenshinEngine
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.ModuleLoadedParam
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam

/** 原神引擎层 Hook：仅在已勾选的游戏主进程加载，图像页的趣味控件独立于画质与帧率设置。 */
class GenshinEngineHook : XposedModule() {
    private var region: GenshinRegion? = null
    private val startup = GameVersionCheck()

    override fun onModuleLoaded(param: ModuleLoadedParam) {
        region = GenshinRegion.supportedPackage(param.processName)
    }

    override fun onPackageReady(param: PackageReadyParam) {
        val server = region ?: return
        if (!param.isFirstPackage || param.packageName != server.pkg) return
        startup.register(this, server.pkg) { start(server) }
    }

    private fun start(server: GenshinRegion) {
        runCatching {
            val values = runCatching { getRemotePreferences(server.prefs).all }.getOrNull().orEmpty()
            val pcUi = values[GenshinEngine.PC_UI] == true
            val antiFade = values[GenshinEngine.ANTI_FADE] == true
            val frameMenu = GenshinEngine.frameMenuEnabled(server, values)
            val render = GenshinRenderSettings.read(values)
            val distances = render.activeDistances
            val metrics = android.content.res.Resources.getSystem().displayMetrics
            val size = render.resolution.dimensions(metrics.widthPixels, metrics.heightPixels)
            if (values[GenshinEngine.LEGACY_RESOURCE_MODE] == true && !pcUi && !antiFade && !render.effects &&
                distances == GenshinDistances() && values[GenshinCaption.ENABLED] != true) return@runCatching
            UnityNativeLoader.load(moduleApplicationInfo, "libgenshin_gfx.so")
            val engine = GenshinEngineNative()
            val result = engine.start(
                pcUi, antiFade, fps = 0, width = size?.first ?: 0, height = size?.second ?: 0, menu = frameMenu,
                effects = render.effects,
                vegetation = distances.vegetation.multiplier,
                characters = distances.characters.multiplier,
                buildings = distances.distantScene.multiplier,
                terrain = distances.distantScene.index,
                light = distances.distantScene.index,
                texture = distances.distantScene.index,
            )
            if (result >= 0 && frameMenu) menu = engine
            Log.i(TAG, "Engine hooks requested pcUi=$pcUi antiFade=$antiFade menu=$frameMenu size=$size render=$render result=$result")
        }.onFailure { Log.w(TAG, "Engine hooks unavailable: ${it.javaClass.simpleName}") }
    }

    companion object {
        private const val TAG = "NteGfxGenshin"
        @Volatile internal var menu: GenshinEngineNative? = null
            private set
    }
}

internal class GenshinEngineNative {
    external fun start(
        pcUi: Boolean, antiFade: Boolean, fps: Int, width: Int, height: Int, menu: Boolean,
        effects: Boolean, vegetation: Int, characters: Int, buildings: Int,
        terrain: Int, light: Int, texture: Int,
    ): Int
    external fun syncMenu(saved: Int, maxHz: Int): Int
}

/** A menu choice is a rate, never an index into the game's AndroidPerf table. */
internal class GenshinMenuDisplay(
    private val engine: GenshinEngineNative,
    private val display: UnityDisplayRate,
    private val handler: Handler,
    activity: Activity,
) : Runnable {
    private val prefs = activity.getSharedPreferences("ntegfx_frame_menu", Context.MODE_PRIVATE)
    private var saved = prefs.getInt("fps", 0)
    private var requested = 0

    @Suppress("DEPRECATION")
    private val maxHz = activity.windowManager.defaultDisplay.let { screen ->
        val current = screen.mode
        val highest = screen.supportedModes.filter {
            it.physicalWidth == current.physicalWidth && it.physicalHeight == current.physicalHeight
        }.maxOfOrNull { it.refreshRate } ?: current.refreshRate
        highest.roundToInt().coerceIn(1, 999)
    }

    private fun sync() {
        val choice = engine.syncMenu(saved, maxHz)
        if (choice == 0) return
        if (choice != saved) {
            prefs.edit().putInt("fps", choice).apply()
            saved = choice
        }
        val target = if (choice == -1) maxHz else choice
        if (target != requested) {
            display.request(target)
            requested = target
        }
    }

    override fun run() {
        runCatching { sync() }.onSuccess { handler.postDelayed(this, 250L) }
            .onFailure { Log.w("NteGfxGenshin", "Frame menu sync unavailable", it) }
    }

    fun stop() {
        handler.removeCallbacks(this)
        runCatching { sync() }
    }
}
