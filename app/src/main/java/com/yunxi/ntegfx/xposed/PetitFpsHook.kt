package com.yunxi.ntegfx.xposed

import android.app.Application
import android.content.pm.ApplicationInfo
import android.graphics.Point
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.WindowManager
import android.widget.Toast
import com.yunxi.ntegfx.BuildConfig
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.ModuleLoadedParam
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import java.io.File
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 星布谷地 LSPosed 入口（libxposed API 102，静态作用域）。
 *
 * 支持官服 / B服 / 国际服三个包名。模块被注入哪个包，就只处理哪个包。
 *
 * 帧率走 `libunity.so` 里的 `Application::set_targetFrameRate`：
 *
 *   - 1.0.0 构建（26,887,816 B）里 setter 在 `0x987E4C`，先把值写进
 *     `s_TargetFrameRate`（`0x19A2FD0`），再和 `s_LastTargetFrameRate`
 *     （`0x1A8C078`）比较；
 *   - 不相等时调用 apply（`0xD79CAC`），由 compute（`0xD79C00`）算出
 *     `1e9 / fps * factor` 的帧间隔并下发给帧节奏器；
 *   - 只写变量不会触发 apply，所以这里和蓝色星原一样直接调 setter，并在主线程执行。
 *
 * 手机端默认 30 帧；关闭注入时模块不再写任何值，把帧率交还给游戏自己的设置
 * （60 帧走 PlayerPrefs 时就是靠游戏自己读设置）。
 */
class PetitFpsHook : XposedModule() {

    override fun onModuleLoaded(param: ModuleLoadedParam) {
        Log.i(PetitModule.TAG, "module loaded, process=${param.processName}")
    }

    override fun onPackageReady(param: PackageReadyParam) {
        if (param.packageName !in PetitModule.PACKAGES) return
        if (!param.isFirstPackage) return
        if (!started.compareAndSet(false, true)) return
        // 模块 APK 路径由 LSPosed 直接给出；游戏进程受包可见性限制，自己查不到模块包。
        val module = runCatching { moduleApplicationInfo }.getOrNull()
        val displayRate = UnityDisplayRate.install(this, param.packageName, PetitModule.TAG)
        Thread(
            { PetitModule.runInGame(param.packageName, module, displayRate) },
            "ntegfx-petit120",
        ).apply { isDaemon = true }.start()
    }

    private companion object {
        val started = AtomicBoolean(false)
    }
}

internal object PetitModule {

    const val TAG = "NteGfxPetit"

    /** 官服 / B服 / 国际服。 */
    val PACKAGES = setOf(
        "com.miHoYo.Planet",
        "com.miHoYo.Planet.bilibili",
        "com.HoYoverse.Planet",
    )

    // 1.0.0 (2020) libunity.so 的静态偏移；硬门禁是同地址的指令签名。
    private const val TFR_OFFSET = 0x19A2FD0L
    private const val CACHED_OFFSET = 0x1A8C078L
    private const val MODE_OFFSET = 0x1A8C07CL
    private const val SETTER_OFFSET = 0x987E4CL
    private const val COMPUTE_OFFSET = 0xD79C00L
    private const val APPLY_OFFSET = 0xD79CACL

    /** Screen.SetResolution icall thunk 与 ScreenManager 字段。 */
    private const val SET_RESOLUTION_OFFSET = 0x98F8CCL
    private const val SCREEN_MANAGER_PTR_OFFSET = 0x1A6EF10L
    private const val REQUESTED_W_OFFSET = 0x08L
    private const val REQUESTED_H_OFFSET = 0x0CL
    private const val CURRENT_W_OFFSET = 0xE8L
    private const val CURRENT_H_OFFSET = 0xECL

    private const val TOAST_ONE = "免费资源，禁止倒卖"

    /** 目标帧率范围：60/90/120 和自定义值都落在这里。 */
    private const val MIN_TARGET_FPS = 30
    private const val MAX_TARGET_FPS = 240
    private const val DEFAULT_TARGET_FPS = 60

    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }
    private val resolutionPending = AtomicBoolean(false)
    private val resolutionCallOk = AtomicBoolean(false)

    fun runInGame(pkg: String, module: ApplicationInfo?, displayRate: UnityDisplayRate) {
        val app = awaitApplication()
        if (app == null) {
            log("注入失败")
            return
        }
        if (!isMainProcess(pkg)) {
            log("非主进程，跳过")
            return
        }
        displayRate.register(app)
        startCreditToasts(app)
        heartbeat(app, pkg, null, null, null, null, null, null, null, "none", "starting")

        val version = runCatching {
            app.packageManager.getPackageInfo(pkg, 0).versionName
        }.getOrNull()
        log("package=$pkg version=$version")

        val (maxHz, hz) = displayInfo(app)
        val libSize = UnityNativeLoader.unitySize(app.applicationInfo)
        val native = runCatching {
            val moduleInfo = module ?: app.packageManager.getApplicationInfo(BuildConfig.APPLICATION_ID, 0)
            UnityNativeLoader.load(moduleInfo, "libazur120.so")
            AzurNative()
        }.getOrElse {
            val detail = (it.message ?: it.javaClass.simpleName).replace('\n', ' ').take(180)
            heartbeat(app, pkg, null, null, null, maxHz, hz, libSize, null, "none", "native_load_failed:$detail")
            log("加载 native 失败：$detail")
            return
        }
        val base = UnityNativeLoader.awaitUnity(native, TFR_OFFSET, CACHED_OFFSET, SETTER_OFFSET, APPLY_OFFSET + 16L)
        if (base == 0L) {
            heartbeat(app, pkg, null, null, null, maxHz, hz, libSize, null, "none", "unity_mapping_unavailable")
            log("未找到符合当前构建要求的 libunity 映射")
            return
        }
        log("libunity 已加载，size=$libSize")

        val tfrAddr = base + TFR_OFFSET
        val cachedAddr = base + CACHED_OFFSET
        val modeAddr = base + MODE_OFFSET
        val setterAddr = base + SETTER_OFFSET
        val setResolutionAddr = base + SET_RESOLUTION_OFFSET

        // 代码签名是硬门禁：setter 指令里同时编码了 s_TargetFrameRate 的页地址与偏移，
        // 签名不匹配就说明偏移不能复用，直接写变量可能写坏别的数据，所以只上报不写。
        if (!verifyBuild(native, base)) {
            heartbeat(
                app, pkg, null, null, null, maxHz, hz, libSize, null, "none",
                "unsupported_build:$libSize",
            )
            log("libunity 代码签名不匹配，停止写入")
            return
        }

        val frameRate = UnityFrameRateController(
            native, tfrAddr, cachedAddr, modeAddr, setterAddr, supportsModeZero = true,
        )
        var lastFrameRateStatus: Triple<Int, Int, String?>? = null
        // 总开关关闭时恢复到这个值，而不是继续保留上次注入的帧率。
        val startupTarget = native.readInt(tfrAddr)
        val originalFps = startupTarget.takeIf { it in 1..240 } ?: DEFAULT_TARGET_FPS
        var originalRestored = false
        log("原帧率=$originalFps")

        // 视距初始化钩子曾在 UnityMain 的 QualitySettings 构造过程中触发原生崩溃。
        var originalResolution: Pair<Int, Int>? = null
        var lastResolutionRequestAt = 0L
        val resolutionSupported = verifyResolution(native, base)
        if (!resolutionSupported) log("SetResolution 签名不匹配，分辨率增强不可用")

        while (true) {
            runCatching {
                val mode = native.readInt(modeAddr)
                val desired = readTargetFps(app)
                val (curMaxHz, curHz) = displayInfo(app)
                val controlOn = readControl(app)
                val fpsEnabled = controlOn && readFpsEnabled(app)
                val effective = displayRate.effectiveFps(desired)
                val error = if (fpsEnabled) {
                    originalRestored = false
                    frameRate.update(effective, mode) {
                        readControl(app) && readFpsEnabled(app) &&
                            readTargetFps(app) == desired &&
                            displayRate.effectiveFps(desired) == effective
                    }
                } else {
                    // 只恢复一次；engine 还没就绪时下一轮继续试。
                    if (!originalRestored) {
                        val restore = frameRate.update(originalFps, mode) {
                            !readControl(app) || !readFpsEnabled(app)
                        }
                        if (restore == null || restore == "applying") originalRestored = true
                    }
                    "disabled"
                }
                val value = native.readInt(tfrAddr)
                val cached = native.readInt(cachedAddr)
                val useDisplayMode = fpsEnabled && error != "engine_not_ready"
                displayRate.request(desired.takeIf { useDisplayMode })
                if (lastFrameRateStatus != Triple(desired, effective, error)) {
                    log("FPS target=$desired effective=$effective value=$value cached=$cached mode=$mode status=${error ?: "applied"}")
                    lastFrameRateStatus = Triple(desired, effective, error)
                }

                // ---------------------------------------------------- 分辨率增强
                val boost = readResolutionBoost(app)
                val targetHeight = readResolutionHeight(app)
                var requested: Pair<Int, Int>? = null
                var current: Pair<Int, Int>? = null
                val manager = native.readPtr(base + SCREEN_MANAGER_PTR_OFFSET)
                if (manager != 0L) {
                    requested = native.readInt(manager + REQUESTED_W_OFFSET) to
                        native.readInt(manager + REQUESTED_H_OFFSET)
                    current = native.readInt(manager + CURRENT_W_OFFSET) to
                        native.readInt(manager + CURRENT_H_OFFSET)
                }
                // 用游戏自己的当前朝向决定横/竖，避免 App 在前台（竖屏）时把游戏压成竖屏尺寸。
                val (screenW, screenH) = realDisplaySize(app, current)
                // 档位只给高度，宽度按设备比例算；0 = 设备原生。
                val target = if (screenW > 0 && screenH > 0) {
                    if (targetHeight == 0) {
                        screenW to screenH
                    } else {
                        val width = (screenW.toDouble() * targetHeight / screenH)
                            .toInt()
                            .let { if (it % 2 == 0) it else it + 1 }
                        if (width > 0) width to targetHeight else null
                    }
                } else {
                    null
                }
                if (manager != 0L && target != null) {
                    val cur = current
                    if (boost && resolutionSupported) {
                        if (originalResolution == null &&
                            cur != null &&
                            cur.first >= MIN_TARGET_FPS &&
                            cur.second >= MIN_TARGET_FPS
                        ) {
                            originalResolution = cur
                        }
                        val now = SystemClock.elapsedRealtime()
                        if (cur != null && cur.first > 0 && cur.second > 0 &&
                            cur != target &&
                            now - lastResolutionRequestAt > 3_000L
                        ) {
                            lastResolutionRequestAt = now
                            requestResolution(native, setResolutionAddr, target.first, target.second)
                        }
                    } else if (!boost) {
                        val original = originalResolution
                        if (original != null) {
                            if (cur != null && cur.first > 0 && cur.second > 0 &&
                                cur != original
                            ) {
                                requestResolution(
                                    native, setResolutionAddr,
                                    original.first, original.second,
                                )
                            }
                            originalResolution = null
                        }
                    }
                }
                val resExtra = buildString {
                    appendLine("effective=$effective")
                    appendLine("res=${if (boost) "on" else "off"}")
                    appendLine("resscreen=${screenW}x${screenH}")
                    appendLine("resh=$targetHeight")
                    appendLine("restarget=${target?.first ?: -1}x${target?.second ?: -1}")
                    appendLine("resreq=${requested?.first ?: -1}x${requested?.second ?: -1}")
                    appendLine("rescur=${current?.first ?: -1}x${current?.second ?: -1}")
                    appendLine("rescall=${if (resolutionCallOk.get()) 1 else 0}")
                    if (!resolutionSupported) appendLine("reserr=unsupported_signature")
                }
                heartbeat(
                    app, pkg, desired.takeIf { fpsEnabled }, value, cached, curMaxHz, curHz,
                    libSize, mode, if (fpsEnabled) "setter" else "none", error, extra = resExtra,
                )
            }.onFailure { log("异常：${it.message}") }
            Thread.sleep(1_000L)
        }
    }

    /** 在主线程调 Screen.SetResolution；同一时间只挂一个调用。 */
    private fun requestResolution(native: AzurNative, fn: Long, width: Int, height: Int) {
        if (!resolutionPending.compareAndSet(false, true)) return
        mainHandler.post {
            try {
                val ok = runCatching {
                    native.callSetResolution(fn, width, height, 1)
                }.getOrDefault(false)
                resolutionCallOk.set(ok)
                if (!ok) log("SetResolution($width x $height) 返回 false")
            } finally {
                resolutionPending.set(false)
            }
        }
    }

    /** 分辨率增强开关：files/ntegfx/resolution = 1/0；缺文件按关闭。 */
    private fun readResolutionBoost(app: Application): Boolean = runCatching {
        val file = File(app.filesDir, "ntegfx/resolution")
        file.isFile && file.readText().trim() == "1"
    }.getOrDefault(false)

    /** 分辨率目标高度：1080 / 1440 / 2160；0 或缺失 = 设备原生。 */
    private fun readResolutionHeight(app: Application): Int = runCatching {
        val file = File(app.filesDir, "ntegfx/resolution_height")
        val value = if (file.isFile) file.readText().trim().toIntOrNull() else null
        if (value == 1080 || value == 1440 || value == 2160) value else 0
    }.getOrDefault(0)

    /** 帧率总开关：files/ntegfx/fps_enabled = 1/0；缺文件按关闭。 */
    private fun readFpsEnabled(app: Application): Boolean = runCatching {
        val file = File(app.filesDir, "ntegfx/fps_enabled")
        file.isFile && file.readText().trim() == "1"
    }.getOrDefault(false)

    /**
     * 每台设备自己的真实显示尺寸（像素），按**游戏当前朝向**排列。
     *
     * 不能直接拿 currentWindowMetrics 的宽高：App 在前台竖屏时，后台游戏的
     * display 也会跟着变成竖屏，直接把 1264×2780 写进游戏会把横屏游戏压成竖屏。
     * 这里用游戏 ScreenManager 当前的宽高判断朝向，再对显示尺寸排序。
     */
    @Suppress("DEPRECATION")
    private fun realDisplaySize(
        app: Application,
        current: Pair<Int, Int>?,
    ): Pair<Int, Int> = runCatching {
        val wm = app.getSystemService(WindowManager::class.java)
        val (w, h) = if (Build.VERSION.SDK_INT >= 30) {
            val bounds = wm.currentWindowMetrics.bounds
            if (bounds.width() > 0 && bounds.height() > 0) {
                bounds.width() to bounds.height()
            } else {
                val point = Point()
                wm.defaultDisplay.getRealSize(point)
                point.x to point.y
            }
        } else {
            val point = Point()
            wm.defaultDisplay.getRealSize(point)
            point.x to point.y
        }
        if (w <= 0 || h <= 0) return@runCatching 0 to 0
        val landscape = when {
            current != null && current.first > 0 && current.second > 0 ->
                current.first >= current.second
            else -> app.resources.configuration.orientation ==
                android.content.res.Configuration.ORIENTATION_LANDSCAPE
        }
        if (landscape) maxOf(w, h) to minOf(w, h) else minOf(w, h) to maxOf(w, h)
    }.getOrDefault(0 to 0)

    /**
     * 开屏提示：和蓝色星原 / 异环同款两条。
     *
     * 与目标帧率、分辨率增强开关无关。
     */
    /**
     * 星布谷地启动到首帧比异环慢，Toast 太早会被系统随窗口切换一起收掉，
     * 所以等游戏界面稳定后再弹。
     */
    private fun startCreditToasts(app: Application) {
        Thread({
            Thread.sleep(12_000L)
            toast(app, TOAST_ONE)
        }, "ntegfx-petit-credit").apply { isDaemon = true }.start()
    }

    /** 缺文件按开启处理：模块只要被 LSPosed 注入就应该生效。 */
    private fun readControl(app: Application): Boolean = runCatching {
        val file = File(app.filesDir, "ntegfx/enabled")
        if (!file.isFile) true else file.readText().trim() != "0"
    }.getOrDefault(true)

    /** 目标帧率由 App 写入 files/ntegfx/target_fps；缺文件/非法值按 60。 */
    private fun readTargetFps(app: Application): Int = runCatching {
        val file = File(app.filesDir, "ntegfx/target_fps")
        val value = if (file.isFile) file.readText().trim().toIntOrNull() else null
        if (value != null && value in MIN_TARGET_FPS..MAX_TARGET_FPS) value else DEFAULT_TARGET_FPS
    }.getOrDefault(DEFAULT_TARGET_FPS)

    // ------------------------------------------------------------ 环境探测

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

    private fun isMainProcess(pkg: String): Boolean = runCatching {
        val raw = File("/proc/self/cmdline").readBytes().toString(Charsets.UTF_8)
        raw.substringBefore('\u0000') == pkg
    }.getOrDefault(false)

    @Suppress("DEPRECATION")
    private fun displayInfo(app: Application): Pair<Float, Float> = runCatching {
        val wm = app.getSystemService(WindowManager::class.java)
        val display = wm.defaultDisplay
        val max = display.supportedModes.maxOfOrNull { it.refreshRate } ?: display.refreshRate
        max to display.refreshRate
    }.getOrDefault(0f to 0f)

    /**
     * 代码签名：1.0.0 构建的 setter / compute / apply 指令字。
     * 即使 libunity 是从 APK 直接映射、拿不到文件哈希，也能靠这段确认偏移正确。
     */
    private val SETTER_SIG = intArrayOf(
        0xF81E0FFE.toInt(), 0xA9014FF4.toInt(), 0xB0008834.toInt(),
        0xB9407A88.toInt(), 0xF00080C9.toInt(), 0xB90FD120.toInt(),
    )
    private val COMPUTE_SIG = intArrayOf(
        0x9000616A.toInt(), 0x528003C9, 0xB98F154A.toInt(),
        0x7100051F, 0x1A88B128, 0x52994009,
    )
    private val APPLY_SIG = intArrayOf(
        0xA9BF4FFE.toInt(), 0xF0006893.toInt(), 0xB9407E68.toInt(), 0x34000368,
    )
    private val RESOLUTION_SIG = intArrayOf(
        0xF00086E9.toInt(), 0xF9478929.toInt(), 0xF9400064.toInt(),
        0x2A0203E8, 0x2A0103E2, 0xF940012A.toInt(),
        0x2A0003E1, 0xAA0903E0.toInt(), 0x2A0803E3,
        0xF9400945.toInt(), 0xD61F00A0.toInt(),
    )

    private fun verifyResolution(native: AzurNative, base: Long): Boolean = runCatching {
        RESOLUTION_SIG.indices.all {
            native.readInt(base + SET_RESOLUTION_OFFSET + it * 4L) == RESOLUTION_SIG[it]
        }
    }.getOrDefault(false)

    private fun verifyBuild(native: AzurNative, base: Long): Boolean = runCatching {
        SETTER_SIG.indices.all {
            native.readInt(base + SETTER_OFFSET + it * 4L) == SETTER_SIG[it]
        } && COMPUTE_SIG.indices.all {
            native.readInt(base + COMPUTE_OFFSET + it * 4L) == COMPUTE_SIG[it]
        } && APPLY_SIG.indices.all {
            native.readInt(base + APPLY_OFFSET + it * 4L) == APPLY_SIG[it]
        }
    }.getOrDefault(false)

    private fun heartbeat(
        app: Application,
        pkg: String,
        targetFps: Int?,
        value: Int?,
        cached: Int?,
        maxHz: Float?,
        hz: Float?,
        libSize: Long?,
        mode: Int?,
        method: String,
        error: String?,
        extra: String? = null,
    ) {
        runCatching {
            val dir = File(app.filesDir, "ntegfx").apply { mkdirs() }
            val target = File(dir, "petit120.txt")
            val temp = File(dir, "petit120.tmp")
            temp.writeText(
                buildString {
                    appendLine("ts=${System.currentTimeMillis()}")
                    appendLine("pid=${android.os.Process.myPid()}")
                    appendLine("pkg=$pkg")
                    appendLine("target=${targetFps ?: -999}")
                    appendLine("value=${value ?: -999}")
                    appendLine("cached=${cached ?: -999}")
                    if (mode != null) appendLine("mode=$mode")
                    if (libSize != null) appendLine("libsize=$libSize")
                    if (maxHz != null) appendLine("maxhz=${fmt(maxHz)}")
                    if (hz != null) appendLine("hz=${fmt(hz)}")
                    appendLine("method=$method")
                    if (error != null) appendLine("error=$error")
                    if (!extra.isNullOrBlank()) appendLine(extra.trimEnd())
                },
            )
            if (!temp.renameTo(target)) {
                target.writeText(temp.readText())
                temp.delete()
            }
            // LspActivation 的兜底心跳：证明模块至少被注入过一次。
            val module = File(dir, "module.txt")
            module.writeText("pkg=$pkg\nts=${System.currentTimeMillis()}\n")
        }
    }

    private fun fmt(value: Float): String = String.format(Locale.US, "%.1f", value)

    private fun toast(app: Application, text: String) {
        Handler(Looper.getMainLooper()).post {
            runCatching { Toast.makeText(app, text, Toast.LENGTH_LONG).show() }
        }
    }

    private fun log(message: String) {
        runCatching { Log.i(TAG, message) }
    }
}
