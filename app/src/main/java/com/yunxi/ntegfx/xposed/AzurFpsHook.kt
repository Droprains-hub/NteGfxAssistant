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
import kotlin.math.roundToInt

/**
 * LSPosed 模块入口（libxposed API 102，静态作用域）。
 *
 * 支持蓝色星原三个区服包名：官服 / B服 / 台服。模块被注入哪个包，就只处理哪个包。
 *
 * 120 帧通过 `Application::set_targetFrameRate(120)` 实现，而不是直接写
 * `libunity.so + 0x17734AC`：写变量不会经过 `notify/apply`，帧间隔缓存不会更新，
 * 部分设备/场景会表现为「回读 120、实际 60」。
 */
class AzurFpsHook : XposedModule() {

    override fun onModuleLoaded(param: ModuleLoadedParam) {
        Log.i(AzurModule.TAG, "module loaded, process=${param.processName}")
    }

    override fun onPackageReady(param: PackageReadyParam) {
        if (param.packageName !in AzurModule.PACKAGES) return
        if (!param.isFirstPackage) return
        if (!started.compareAndSet(false, true)) return
        val module = runCatching { moduleApplicationInfo }.getOrNull()
        val displayRate = UnityDisplayRate.install(
            this, param.packageName, AzurModule.TAG, strictFrameRate = true,
        )
        Thread(
            { AzurModule.runInGame(param.packageName, module, displayRate) },
            "ntegfx-azur120",
        ).apply { isDaemon = true }.start()
    }

    private companion object {
        val started = AtomicBoolean(false)
    }
}

internal object AzurModule {

    const val TAG = "NteGfxAzur"

    /** 官服 / B服 / 台服。 */
    val PACKAGES = setOf(
        "com.manjuu.promilia",
        "com.manjuu.promilia.bilibili",
        "gg.com.jimi.azurpromilia",
    )

    private const val TFR_OFFSET = 0x17734ACL
    private const val CACHED_OFFSET = 0x1801D38L
    private const val MODE_OFFSET = 0x1801D3CL
    private const val SETTER_OFFSET = 0x7CA438L

    private const val TOAST_ONE = "免费资源，禁止倒卖"

    /** 自定义帧率范围与 App 的输入范围保持一致。 */
    private const val MIN_TARGET_FPS = 30
    private const val MAX_TARGET_FPS = 240
    private const val DEFAULT_TARGET_FPS = 120

    private val RESOLUTION_HEIGHTS = setOf(0, 1080, 1440, 2160)
    private const val DEFAULT_RESOLUTION_HEIGHT = 1440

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
        // 按「打开游戏后 5 秒」计时：从进程起来就开始排，不等到 libunity 加载完。
        startCreditToasts(app)
        // 高帧率必须有物理刷新率支撑：把游戏窗口切到与目标帧率匹配的 display mode。
        displayRate.register(app)
        heartbeat(app, pkg, null, null, null, null, null, null, "none", "starting")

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
            heartbeat(app, pkg, null, null, null, maxHz, hz, libSize, "none", "native_load_failed:$detail")
            log("加载 native 失败：$detail")
            return
        }
        val base = UnityNativeLoader.awaitUnity(native, TFR_OFFSET, CACHED_OFFSET, 0x796AD4L, 0x9B82B8L + 16L)
        if (base == 0L) {
            heartbeat(app, pkg, null, null, null, maxHz, hz, libSize, "none", "unity_mapping_unavailable")
            log("未找到符合当前构建要求的 libunity 映射")
            return
        }
        log("libunity 已加载，size=$libSize")

        // 与星布谷地同一入口：ScreenManager 虚表 +0x10 的字段写入器。
        // 只改 surface 尺寸会让 Unity 的 viewport 与 buffer 不一致（黑边/拉伸），
        // 必须走 Screen.SetResolution 这一层。
        val resolutionSupported = verifyScreenSetResolution(native, base)
        if (!resolutionSupported) log("Screen.SetResolution 签名不匹配，分辨率增强不可用")

        val tfrAddr = base + TFR_OFFSET
        val cachedAddr = base + CACHED_OFFSET
        val modeAddr = base + MODE_OFFSET
        val setterAddr = base + SETTER_OFFSET

        if (!verifyBuild(native, base)) {
            heartbeat(app, pkg, null, null, null, maxHz, hz, libSize, "none", "unsupported_build:$libSize")
            log("libunity 代码签名不匹配，停止写入")
            return
        }

        // 蓝色星原 1.0.1 的 frame pacing mode 在标题/资源下载界面恒为 0，
        // 且引擎已把 targetFrameRate / cached 初始化为 30。缺少 mode-0 兜底时
        // canApply() 恒为 false，setter 一次都不会调用，帧率会一直停在 30。
        // 这里与星布谷地分支保持一致：mode=0 但帧率字段有效时仍允许调用 setter。
        val frameRate = UnityFrameRateController(
            native, tfrAddr, cachedAddr, modeAddr, setterAddr, supportsModeZero = true,
        )
        var lastStatus: Triple<Int, Int, String?>? = null
        var originalResolution: Pair<Int, Int>? = null
        var lastResolutionRequestAt = 0L
        while (true) {
            runCatching {
                val mode = native.readInt(modeAddr)
                val masterEnabled = readControl(app)
                val fpsEnabled = masterEnabled && readFpsEnabled(app)
                val desired = readTargetFps(app)
                val (curMaxHz, curHz) = displayInfo(app)
                val effective = if (fpsEnabled) {
                    displayRate.request(desired)
                    displayRate.effectiveFps(desired)
                } else {
                    desired
                }
                val status = if (fpsEnabled) {
                    frameRate.update(effective, mode) {
                        readControl(app) && readFpsEnabled(app) &&
                            readTargetFps(app) == desired &&
                            displayRate.effectiveFps(desired) == effective
                    }
                } else {
                    null
                }
                val error = if (!masterEnabled) "disabled" else status
                val method = if (fpsEnabled) "setter" else "off"
                val value = native.readInt(tfrAddr)
                val cached = native.readInt(cachedAddr)

                // ------------------------------------------------ 渲染分辨率增强
                val boost = readResolutionBoost(app)
                val targetHeight = readResolutionHeight(app)
                val (screenW, screenH) = landscapeDisplaySize(app)
                val target = if (screenW > 0 && screenH > 0) {
                    if (targetHeight == 0) {
                        // 0 = 设备原生分辨率，横屏原生物理尺寸。
                        screenW to screenH
                    } else {
                        val width = (screenW.toDouble() * targetHeight / screenH)
                            .roundToInt()
                            .let { if (it % 2 == 0) it else it + 1 }
                        if (width > 0) width to targetHeight else null
                    }
                } else {
                    null
                }
                // 签名不匹配时绝不能碰这些地址：偏移可能指向任意代码。
                val current = if (resolutionSupported) {
                    unpackSize(native.screenCurrent(base))
                } else {
                    null
                }
                if (resolutionSupported && target != null) {
                    if (boost) {
                        if (originalResolution == null &&
                            current != null &&
                            current.first > 0 &&
                            current.second > 0 &&
                            current != target
                        ) {
                            originalResolution = current
                        }
                        val now = SystemClock.elapsedRealtime()
                        if (current != null && current != target &&
                            now - lastResolutionRequestAt > 3_000L
                        ) {
                            lastResolutionRequestAt = now
                            requestScreenResolution(native, base, target.first, target.second)
                        }
                    } else {
                        val original = originalResolution
                        if (original != null) {
                            if (current != null && current != original) {
                                requestScreenResolution(
                                    native, base, original.first, original.second,
                                )
                            }
                            originalResolution = null
                        }
                    }
                }
                val requested = if (resolutionSupported) {
                    unpackSize(native.screenRequested(base))
                } else {
                    null
                }
                val resExtra = buildString {
                    appendLine("effective=$effective")
                    appendLine("res=${if (boost) "on" else "off"}")
                    appendLine("resheight=$targetHeight")
                    appendLine("restarget=${target?.first ?: -1}x${target?.second ?: -1}")
                    appendLine("resscreen=${screenW}x${screenH}")
                    appendLine("resreq=${requested?.first ?: -1}x${requested?.second ?: -1}")
                    appendLine("rescur=${current?.first ?: -1}x${current?.second ?: -1}")
                    appendLine("rescall=${if (resolutionCallOk.get()) 1 else 0}")
                    if (!resolutionSupported) appendLine("reserr=unsupported_signature")
                }

                heartbeat(
                    app, pkg, desired, value, cached, curMaxHz, curHz, libSize, method,
                    error, mode, resExtra,
                )
                if (lastStatus != Triple(desired, effective, error)) {
                    log("FPS target=$desired effective=$effective value=$value cached=$cached mode=$mode status=${error ?: "applied"}")
                    lastStatus = Triple(desired, effective, error)
                }
            }.onFailure { log("异常：${it.message}") }
            Thread.sleep(1_000L)
        }
    }

    /** 在主线程调 Screen.SetResolution；同一时间只挂一个调用。 */
    private fun requestScreenResolution(
        native: AzurNative,
        base: Long,
        width: Int,
        height: Int,
    ) {
        if (!resolutionPending.compareAndSet(false, true)) return
        mainHandler.post {
            try {
                val ok = runCatching {
                    native.callScreenSetResolution(base, width, height, 1)
                }.getOrDefault(false)
                resolutionCallOk.set(ok)
                if (!ok) log("Screen.SetResolution($width x $height) 返回 false")
            } finally {
                resolutionPending.set(false)
            }
        }
    }

    /** 把 native 的 (w << 32) | h 拆回一对正整数；-1/0 视为无效。 */
    private fun unpackSize(value: Long): Pair<Int, Int>? {
        if (value == -1L) return null
        val width = (value shr 32).toInt()
        val height = value.toInt()
        return if (width > 0 && height > 0) width to height else null
    }

    /**
     * 打开游戏后 5 秒弹第一条，显示 3 秒（LENGTH_LONG），再停 2 秒弹第二条。
     * 注入被 App 关掉时不弹。
     */
    private fun startCreditToasts(app: Application) {
        Thread({
            Thread.sleep(5_000L)
            if (readControl(app)) toast(app, TOAST_ONE)
        }, "ntegfx-azur-credit").apply { isDaemon = true }.start()
    }

    /** 缺文件按开启处理：模块只要被 LSPosed 注入就应该生效。 */
    private fun readControl(app: Application): Boolean = runCatching {
        val file = File(app.filesDir, "ntegfx/enabled")
        if (!file.isFile) true else file.readText().trim() != "0"
    }.getOrDefault(true)

    /** 目标帧率由 App 写入 files/ntegfx/target_fps；缺文件/非法值按 120。 */
    private fun readTargetFps(app: Application): Int = runCatching {
        val file = File(app.filesDir, "ntegfx/target_fps")
        val value = if (file.isFile) file.readText().trim().toIntOrNull() else null
        if (value != null && value in MIN_TARGET_FPS..MAX_TARGET_FPS) value else DEFAULT_TARGET_FPS
    }.getOrDefault(DEFAULT_TARGET_FPS)

    /** 帧率总开关：files/ntegfx/fps_enabled = 1/0；缺文件按关闭（新版本默认关）。 */
    private fun readFpsEnabled(app: Application): Boolean = runCatching {
        val file = File(app.filesDir, "ntegfx/fps_enabled")
        file.isFile && file.readText().trim() == "1"
    }.getOrDefault(false)

    /** 目标渲染高度：1080 / 1440 / 2160；缺文件/非法值按 1440。 */
    private fun readResolutionHeight(app: Application): Int = runCatching {
        val file = File(app.filesDir, "ntegfx/resolution_height")
        val value = if (file.isFile) file.readText().trim().toIntOrNull() else null
        if (value in RESOLUTION_HEIGHTS) value!! else DEFAULT_RESOLUTION_HEIGHT
    }.getOrDefault(DEFAULT_RESOLUTION_HEIGHT)

    /** 渲染分辨率增强开关：files/ntegfx/resolution = 1/0；缺文件按关闭。 */
    private fun readResolutionBoost(app: Application): Boolean = runCatching {
        val file = File(app.filesDir, "ntegfx/resolution")
        file.isFile && file.readText().trim() == "1"
    }.getOrDefault(false)

    /**
     * 当前窗口的原生像素尺寸，按横屏排列。
     *
     * 蓝色星原是横屏游戏；后台时 App 可能把 display 转成竖屏，所以这里固定
     * max/min 取横屏，不跟随 App 的 Configuration.orientation。
     */
    @Suppress("DEPRECATION")
    private fun landscapeDisplaySize(app: Application): Pair<Int, Int> = runCatching {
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
        if (w <= 0 || h <= 0) 0 to 0 else maxOf(w, h) to minOf(w, h)
    }.getOrDefault(0 to 0)

    // ------------------------------------------------------------ 环境探测

    private fun awaitApplication(): Application? {
        // libxposed 的模块类加载器没有 AndroidAppHelper，直接反射 ActivityThread；
        // Application 在 onPackageReady 之后几十毫秒才创建，所以轮询等待。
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
     * 代码签名：1.0.1 (2645521) 的 setter / compute / notify 指令字。
     * 即使 libunity 是从 APK 直接映射、拿不到文件哈希，也能靠这段确认偏移正确。
     */
    private val SETTER_SIG = intArrayOf(0xB0007D48.toInt(), 0xB904AD00.toInt(), 0x14071C5E)
    private val COMPUTE_SIG = intArrayOf(0xF81F0FFE.toInt(), 0x97FFFFE7.toInt())
    private val NOTIFY_SIG = intArrayOf(0xF81E0FFE.toInt(), 0xA9014FF4.toInt())

    private fun verifyBuild(native: AzurNative, base: Long): Boolean = runCatching {
        SETTER_SIG.indices.all {
            native.readInt(base + SETTER_OFFSET + it * 4L) == SETTER_SIG[it]
        } && COMPUTE_SIG.indices.all {
            native.readInt(base + 0x9914FCL + it * 4L) == COMPUTE_SIG[it]
        } && NOTIFY_SIG.indices.all {
            native.readInt(base + 0x9915B8L + it * 4L) == NOTIFY_SIG[it]
        }
    }.getOrDefault(false)

    /**
     * 分辨率入口的硬门禁：
     * - GetScreenManager：adrp/ldr/ret；
     * - SetResolution 包装：函数头 + 写 Screen.width/height 的 `stp w22,w21,[x20,#0xe8]`。
     * 两段都匹配才允许调用，避免构建变化后写坏内存。
     */
    private val SM_GETTER_SIG = intArrayOf(
        0xD00082C8.toInt(), 0xF9463100.toInt(), 0xD65F03C0.toInt(),
    )
    private val SM_APPLY_HEAD_SIG = intArrayOf(
        0xF81F0FFE.toInt(), 0x3100047F, 0x54000041, 0xB9403003.toInt(),
    )
    private val SM_APPLY_STORE_WORD = 0x291D5696

    private fun verifyScreenSetResolution(native: AzurNative, base: Long): Boolean = runCatching {
        SM_GETTER_SIG.indices.all {
            native.readInt(base + 0x796AD4L + it * 4L) == SM_GETTER_SIG[it]
        } && SM_APPLY_HEAD_SIG.indices.all {
            native.readInt(base + 0x9B82B8L + it * 4L) == SM_APPLY_HEAD_SIG[it]
        } && native.readInt(base + 0x9B7CC0L) == SM_APPLY_STORE_WORD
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
        method: String,
        error: String?,
        mode: Int? = null,
        extra: String? = null,
    ) {
        runCatching {
            val dir = File(app.filesDir, "ntegfx").apply { mkdirs() }
            val target = File(dir, "azur120.txt")
            val temp = File(dir, "azur120.tmp")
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
