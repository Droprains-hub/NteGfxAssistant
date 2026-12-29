package com.yunxi.ntegfx.xposed

import android.app.Application
import com.yunxi.ntegfx.data.Channel
import com.yunxi.ntegfx.core.NteLibrary
import android.os.Build
import android.util.Log
import com.yunxi.ntegfx.BuildConfig
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipFile

/** 在游戏主进程内记录模块心跳、显示免费提示，并按需加载 native 增强载荷。 */
internal object NteGuard {

    private const val TAG = "NteGfxGuard"

    /** 载荷资产路径（打包在模块 APK 内）。 */
    private const val PAYLOAD_ASSET = "assets/hook/arm64-v8a/libnte_hook.so"

    /** 解到 codeCacheDir 里的文件名。 */
    private const val PAYLOAD_NAME = "ntegfx_libnte_hook.so"

    /** 帧率 hook 的目标值（App 写，载荷读；与游戏配置文件无关）。 */
    private const val FPS_FILE = "ntegfx_hook/fps"

    val PACKAGES = Channel.entries.filter { it.supportedNte }.map { it.pkg }.toSet()

    @Volatile
    private var payloadLoaded = false

    fun run(app: Application) {
        val pkg = app.packageName
        if (pkg !in PACKAGES || !isMainProcess(pkg)) return
        runCatching { NteLibrary.beforeLoad(app.applicationInfo) }

        val files = File("/data/user/0/$pkg/files")
        val dir = File(files, "ntegfx").apply { mkdirs() }
        heartbeat(dir, pkg)

        if (Build.SUPPORTED_ABIS.firstOrNull() == "arm64-v8a") {
            Thread({
                runCatching {
                    val media = File("/sdcard/Android/data/$pkg/files/ntegfx_hook/login")
                    if (!media.resolve("active").isFile) return@runCatching
                    val apk = moduleApk(app) ?: return@runCatching
                    val lib = File(app.codeCacheDir, "ntegfx_login.so")
                    if (lib.exists() && !lib.delete()) return@runCatching
                    extract(apk, "assets/hook/arm64-v8a/libnte_login.so", lib)
                    check(lib.setReadOnly())
                    System.load(lib.absolutePath)
                    NteLoginPlayer().run(app, media)
                }.onFailure { log("login media unavailable: ${it.javaClass.simpleName}") }
            }, "nte-login").apply { isDaemon = true }.start()
            val display = UnityDisplayRate(TAG, strictFrameRate = true, preferSupportedTarget = true)
            display.register(app)
            loadPayload(app, display)
        }
    }

    // 手动接管和游戏菜单互斥。只向当前游戏窗口请求刷新率。
    private fun pushFrameRate(pkg: String, display: UnityDisplayRate) {
        Thread({
            var last = -1
            while (true) {
                val fps = readFrameRate(pkg) ?: 0
                if (fps != last && runCatching { NteNative.setMaxFps(fps) }.isSuccess) {
                    last = fps
                    log("fps target=$fps")
                }
                try {
                    val choice = NteNative.menuFrameRate()
                    display.request(when (choice) {
                        -1 -> 240 // strict 模式回落到设备支持的最高刷新率
                        in 30..165 -> choice
                        else -> null
                    })
                    Thread.sleep(500L)
                } catch (_: InterruptedException) {
                    return@Thread
                }
            }
        }, "ntegfx-fps").apply { isDaemon = true }.start()
    }

    private fun readFrameRate(pkg: String): Int? {
        val file = File("/sdcard/Android/data/$pkg/files/$FPS_FILE")
        if (!file.isFile) return null
        val raw = runCatching { file.readText() }.getOrNull()?.trim() ?: return null
        val value = raw.toIntOrNull() ?: raw.toFloatOrNull()?.toInt() ?: return null
        return value.takeIf { it in 30..240 }
    }

    /** 解出 libnte_hook.so 并调用 JNI 启动；失败只记日志，绝不影响游戏启动。 */
    private fun loadPayload(app: Application, display: UnityDisplayRate) {
        if (payloadLoaded) return
        val pkg = app.packageName
        Thread({
            runCatching {
                // 注入后提供独立的娱乐行，帧率菜单仍由用户开关控制。
                File("/sdcard/Android/data/$pkg/files/ntegfx_hook").mkdirs()
                val moduleApk = moduleApk(app) ?: run {
                    log("payload skipped: module apk not found")
                    return@runCatching
                }
                val target = File(app.codeCacheDir, PAYLOAD_NAME)
                if (target.exists() && !target.delete()) {
                    log("payload skipped: cannot replace cached lib")
                    return@runCatching
                }
                extract(moduleApk, PAYLOAD_ASSET, target)
                check(target.setReadOnly())
                System.load(target.absolutePath)
                val code = NteNative.start(pkg)
                log("payload started: code=$code path=${target.absolutePath}")
                payloadLoaded = code == 0
                if (code == 0) {
                    pushFrameRate(pkg, display)
                }
            }.onFailure { log("payload failed: $it") }
        }, "ntegfx-payload").apply { isDaemon = true }.start()
    }

    /**
     * 定位模块 APK。游戏进程看不到模块包（Android 11+ 包可见性），所以按
     * PackageManager → CodeSource → META-INF 资源 URL 的顺序退化。
     */
    private fun moduleApk(app: Application): File? {
        runCatching {
            val info = app.packageManager.getApplicationInfo(BuildConfig.APPLICATION_ID, 0)
            val file = File(info.sourceDir)
            if (file.isFile) return file
        }
        runCatching {
            val domain = NteGuard::class.java.protectionDomain
            val source = domain?.codeSource
            if (source != null) {
                val file = File(source.location.toURI())
                if (file.isFile) return file
            }
        }
        return runCatching {
            val resource = NteGuard::class.java.classLoader
                ?.getResource("META-INF/xposed/java_init.list")
            if (resource != null && resource.protocol == "jar") {
                var path = resource.path
                val separator = path.indexOf("!/")
                if (separator > 0) {
                    path = path.substring(0, separator)
                    if (path.startsWith("file:")) path = path.substring(5)
                    val file = File(path)
                    if (file.isFile) return file
                }
            }
            null
        }.getOrNull()
    }

    private fun extract(apk: File, assetPath: String, destination: File) {
        ZipFile(apk).use { zip ->
            val entry = zip.getEntry(assetPath)
                ?: error("payload asset missing: $assetPath")
            zip.getInputStream(entry).use { input ->
                FileOutputStream(destination).use { output -> input.copyTo(output) }
            }
        }
    }

    private fun heartbeat(dir: File, pkg: String) {
        runCatching {
            File(dir, "module.txt").writeText(
                buildString {
                    appendLine("ts=${System.currentTimeMillis()}")
                    appendLine("pid=${android.os.Process.myPid()}")
                    appendLine("pkg=$pkg")
                    appendLine("versionCode=${BuildConfig.VERSION_CODE}")
                    appendLine("versionName=${BuildConfig.VERSION_NAME}")
                },
            )
        }
    }

    private fun isMainProcess(pkg: String): Boolean = runCatching {
        val raw = File("/proc/self/cmdline").readBytes().toString(Charsets.UTF_8)
        raw.substringBefore('\u0000') == pkg
    }.getOrDefault(false)

    fun log(message: String) {
        runCatching { Log.i(TAG, message) }
    }
}
