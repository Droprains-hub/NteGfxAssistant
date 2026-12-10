package com.yunxi.ntegfx.core.diagnostics

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Process
import android.provider.MediaStore
import android.util.Log
import android.widget.Toast
import androidx.core.app.NotificationCompat
import com.yunxi.ntegfx.BuildConfig
import com.yunxi.ntegfx.NteMainActivity
import com.yunxi.ntegfx.core.config.ConfigClassifier
import com.yunxi.ntegfx.core.config.ConfigCodec
import com.yunxi.ntegfx.core.config.ConfigSchema
import com.yunxi.ntegfx.core.config.DeviceProfileProbe
import com.yunxi.ntegfx.core.config.GameIniCipher
import com.yunxi.ntegfx.core.device.DeviceInfo
import com.yunxi.ntegfx.core.log.Logx
import com.yunxi.ntegfx.core.lsp.AzurProbe
import com.yunxi.ntegfx.core.lsp.EndfieldPreferences
import com.yunxi.ntegfx.core.lsp.LspActivation
import com.yunxi.ntegfx.core.lsp.LspStatus
import com.yunxi.ntegfx.core.prefs.PetitPrefs
import com.yunxi.ntegfx.core.root.AnfPatcher
import com.yunxi.ntegfx.core.root.RootDetector
import com.yunxi.ntegfx.core.root.RootFileOperator
import com.yunxi.ntegfx.core.root.Shell
import com.yunxi.ntegfx.data.AzurRegion
import com.yunxi.ntegfx.data.Channel
import com.yunxi.ntegfx.data.ChannelKind
import com.yunxi.ntegfx.data.EndfieldGraphics
import com.yunxi.ntegfx.data.EndfieldRegion
import com.yunxi.ntegfx.data.PetitRegion
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * 隐藏诊断日志抓取。
 *
 * 用户提交问题反馈后启动，按选中的游戏和区服采集。
 * 从通知栏或设置页停止后，将反馈和日志打包到公共 Download 目录。
 */
class DiagnosticCaptureService : Service() {

    enum class Status { IDLE, RECORDING, EXPORTING }

    companion object {
        private const val ACTION_START = "com.yunxi.ntegfx.DIAG_START"
        private const val ACTION_STOP = "com.yunxi.ntegfx.DIAG_STOP"
        private const val EXTRA_TARGET_PKG = "target_pkg"
        private const val EXTRA_APP_STATE = "app_state"
        private const val EXTRA_FEEDBACK = "feedback"

        private const val TAG = "NteDiagnostic"
        private const val CHANNEL_ID = "nte_diagnostics"
        private const val NOTIFICATION_ID = 9102
        private const val DIAG_DIR_NAME = "诊断"
        private const val FEEDBACK_FILE = "问题反馈.txt"

        private const val LOGCAT_BUFFERS = "main,system,crash,events"
        private const val ENDFIELD_TAG = EndfieldGraphics.DIAGNOSTIC_TAG


        private val _status = MutableStateFlow(Status.IDLE)
        val status = _status.asStateFlow()

        fun start(context: Context, targetPkg: String, appState: String, feedback: String) {
            val intent = Intent(context, DiagnosticCaptureService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_TARGET_PKG, targetPkg)
                putExtra(EXTRA_APP_STATE, appState)
                putExtra(EXTRA_FEEDBACK, feedback)
            }
            context.startForegroundService(intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, DiagnosticCaptureService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }
    }

    private val worker: ExecutorService = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "nte-diagnostic").apply { isDaemon = true }
    }
    private val mainHandler = Handler(Looper.getMainLooper())

    private var sessionDir: File? = null
    private lateinit var targetPkg: String
    private lateinit var targetChannel: Channel
    private lateinit var targetRegion: String
    private lateinit var sessionStartedAt: Date
    private var appState: String = ""
    private var feedback: String = ""
    private var feedbackSaved = false
    private var rootReady: Boolean = false
    private var rootDetail: String = ""
    private var logcatPid: Int? = null

    @Volatile
    private var stopRequested = false

    override fun onCreate() {
        super.onCreate()
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                if (status.value == Status.IDLE) stopSelf() else stopCapture()
            }
            ACTION_START -> {
                if (status.value != Status.IDLE) return START_NOT_STICKY
                val pkg = intent.getStringExtra(EXTRA_TARGET_PKG)
                val channel = Channel.ofPackage(pkg)
                val description = intent.getStringExtra(EXTRA_FEEDBACK).orEmpty()
                if (pkg == null || channel == null || description.isBlank()) {
                    toast("启动诊断失败：缺少游戏或问题描述")
                    stopSelf()
                    return START_NOT_STICKY
                }
                targetPkg = pkg
                targetChannel = channel
                targetRegion = AzurRegion.ofPackage(pkg)?.labelZh
                    ?: PetitRegion.ofPackage(pkg)?.labelZh
                    ?: EndfieldRegion.ofPackage(pkg)?.labelZh ?: channel.fullNameZh
                sessionStartedAt = Date()
                appState = intent.getStringExtra(EXTRA_APP_STATE).orEmpty()
                feedback = description
                try {
                    startForegroundCompat(buildNotification("正在记录诊断日志", "复现问题后点“停止并导出”"))
                } catch (error: RuntimeException) {
                    Log.e(TAG, "could not enter foreground", error)
                    toast("无法开始抓取日志")
                    stopSelf()
                    return START_NOT_STICKY
                }
                _status.value = Status.RECORDING
                toast("日志记录已开始，可从通知栏或设置页停止并导出")
                worker.execute { startSession() }
            }
            else -> if (status.value == Status.IDLE) stopSelf()
        }
        return START_NOT_STICKY
    }

    // ---------------------------------------------------------------- 采集

    private fun startSession() {
        try {
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(sessionStartedAt)
            val base = File(filesDir, "diagnostics")
            if (!base.isDirectory && !base.mkdirs()) throw IOException("无法创建诊断目录")
            val dir = Files.createTempDirectory(base.toPath(), "${DIAG_DIR_NAME}_${stamp}_").toFile()
            sessionDir = dir
            pruneOldSessions(base)

            File(dir, FEEDBACK_FILE).writeText(feedback, Charsets.UTF_8)
            feedbackSaved = true
            writeText("device.txt", deviceInfo())
            writeText("app_state.txt", appState.ifBlank { "（未获取到当前业务状态）" })
            writeText(
                "privacy.txt",
                "本诊断包只保存在本机，不会自动上传或分享。\n" +
                    "完整诊断包含问题描述、助手日志和设置。获得 Root 时还包含系统日志、" +
                    "崩溃记录、LSPosed 配置和所选游戏的诊断文件。\n" +
                    "日志可能含有设备信息、游戏账号标识及其他应用记录，请先检查内容再分享。\n",
            )
            copyAppData()
            collectPrivilege()
            if (stopRequested) return
            if (rootReady) startLogcat()
            snapshot("start")
            updateNotification(
                "正在记录诊断日志",
                if (rootReady) {
                    "已开始采集，复现问题后点“停止并导出”"
                } else {
                    "未获得 Root，记录助手日志及可读取的设置"
                },
            )
        } catch (error: Throwable) {
            Log.e(TAG, "start failed", error)
            writeText("error.txt", "启动诊断失败：${error.javaClass.simpleName}")
            if (!stopRequested) {
                if (!feedbackSaved) {
                    toast("启动诊断失败：无法保存问题反馈")
                    finishCapture()
                } else {
                    updateNotification("诊断记录启动失败", "点“停止并导出”查看错误信息")
                }
            }
        }
    }

    private fun stopCapture() {
        if (stopRequested) return
        stopRequested = true
        _status.value = Status.EXPORTING
        updateNotification("正在导出诊断包", "完成后会提示保存位置")
        worker.execute {
            try {
                if (!feedbackSaved) throw IOException("问题反馈尚未保存")
                if (rootReady) stopLogcat(exportTail = true)
                snapshot("stop")
                copyAppData()
                if (rootReady) prepareSessionForExport()
                writeSummary()
                val saved = exportZip()
                toast("诊断包已保存到：$saved")
            } catch (error: Throwable) {
                Log.e(TAG, "stop/export failed", error)
                writeText("error.txt", "导出失败：${error.javaClass.simpleName}")
                toast("诊断包导出失败：${error.message}")
            } finally {
                sessionDir?.deleteRecursively()
                finishCapture()
            }
        }
    }

    private fun finishCapture() {
        mainHandler.post {
            stopForegroundCompat()
            stopSelf()
        }
    }

    /** 清理旧会话暂存目录，已导出的 ZIP 由用户管理。 */
    private fun pruneOldSessions(base: File) {
        base.listFiles { f -> f != sessionDir && f.isDirectory && f.name.startsWith("${DIAG_DIR_NAME}_") }
            ?.forEach { runCatching { it.deleteRecursively() } }
    }

    /** 等 Root 授权；最多约 15 秒。没有授权也继续，只是不采深层日志。 */
    private fun collectPrivilege() {
        repeat(20) {
            if (stopRequested) {
                writeText("privilege.txt", "ready=false\n已停止采集，尚未取得 Root 授权。\n$rootDetail")
                return
            }
            val status = RootDetector.detect()
            rootDetail = "granted=${status.granted}, manager=${status.manager.displayName}, " +
                "version=${status.version ?: "-"}, selinux=${status.selinux ?: "-"}"
            if (status.granted) {
                rootReady = true
                writeText("privilege.txt", "ready=true\n$rootDetail\n")
                return
            }
            // 首次调用会弹授权窗，给用户一点时间
            Thread.sleep(500L)
        }
        writeText("privilege.txt", "ready=false\n$rootDetail\n未获得 Root，深度日志未采集。\n")
    }

    private fun snapshot(phase: String) {
        if (rootReady) runCatching { captureRootSnapshot(phase) }.onFailure {
            writeText("snapshot_error.txt", "$phase：${it.javaClass.simpleName}")
        }
        val summary = buildString {
            appendLine("游戏版本：${gameVersion()}")
            if (rootReady) appendScope()
            runCatching {
                when (targetChannel.kind) {
                    ChannelKind.UE_INI -> if (rootReady) appendUnrealState()
                    ChannelKind.UNITY_FPS, ChannelKind.UNITY_PREFS -> if (rootReady) appendUnityState()
                    ChannelKind.ENDFIELD -> appendEndfieldSettings()
                }
            }.onFailure { appendLine("部分游戏状态不可读取") }
        }
        writeText("snapshot_$phase.txt", summary)
    }

    private fun gameVersion(): String = runCatching {
        val info = packageManager.getPackageInfo(targetPkg, 0)
        "${info.versionName ?: "未知"}（${info.longVersionCode}）"
    }.getOrDefault("当前用户下未读取到")

    private fun StringBuilder.appendScope() {
        runCatching { LspActivation.detect(this@DiagnosticCaptureService, targetPkg) }.onSuccess {
            appendLine("LSPosed 已安装：${it.installed}")
            if (it.viaDb) {
                appendLine("助手模块已启用：${it.enabled}")
                appendLine("作用域包含当前区服：${it.scoped}")
            } else {
                appendLine("未能从 LSPosed 确认模块启用及作用域")
                if (it.injected) appendLine("已找到既往注入记录")
            }
        }.onFailure { appendLine("无法读取 LSPosed 作用域") }
    }

    private fun StringBuilder.appendEndfieldSettings() {
        val region = EndfieldRegion.ofPackage(targetPkg) ?: return
        val connected = EndfieldPreferences.service.value
        appendLine("LSPosed 设置服务已连接：${connected != null}")
        if (connected != null) {
            runCatching { EndfieldPreferences.read(connected, region) }.onSuccess { (fps, resolution, liveFps) ->
                appendLine("终末地已保存帧率：${if (fps == 0) "跟随游戏" else fps}")
                appendLine("终末地已保存分辨率选项：${resolution.label}")
                appendLine("终末地实时帧率悬浮窗：$liveFps")
            }.onFailure { appendLine("无法读取当前区服的终末地设置") }
        }
        appendLine("终末地引擎读回表示帧率设置值，渲染回调频率表示引擎侧提交节奏。")
        appendLine("当前版本未启用终末地分辨率修改。")
    }

    private fun StringBuilder.appendUnityState() {
        val isPetit = targetChannel.kind == ChannelKind.UNITY_PREFS
        runCatching {
            LspStatus.probe(
                context = this@DiagnosticCaptureService,
                pkg = targetPkg,
                gamePid = AzurProbe.pid(targetPkg),
                heartbeat = if (isPetit) "petit120.txt" else "azur120.txt",
                defaultTarget = if (isPetit) 60 else 120,
            )
        }.onSuccess {
            appendLine("游戏进程可见：${it.gamePid != null}")
            appendLine("当前进程有模块心跳：${it.injected}")
            if (it.injected) {
                appendLine("心跳最近有更新：${it.heartbeatFresh}")
                appendLine("目标帧率：${it.target}；刷新率适配后：${it.effectiveTarget ?: "未知"}；引擎读回：${it.value ?: "未知"}")
                appendLine("当前刷新率：${it.hz ?: "未知"}；最高刷新率：${it.maxHz ?: "未知"}")
                appendLine("分辨率增强：${it.resEnabled ?: "未知"}；原生尺寸：${it.resScreen ?: "未知"}；引擎读回：${it.resCurrent ?: "未知"}")
                appendLine("分辨率设置调用：${it.resCall ?: "未知"}；模块状态：${it.error ?: "正常"}")
            }
        }.onFailure { appendLine("无法读取模块心跳") }
        if (isPetit) {
            runCatching { PetitPrefs(this@DiagnosticCaptureService).state(targetPkg) }.onSuccess {
                appendLine("游戏内帧率选项：${it.fps ?: "未读取到"}")
                if (it.error != null) appendLine("游戏内帧率选项读取状态：${it.error}")
            }.onFailure { appendLine("无法读取游戏内帧率选项") }
        }
    }

    private fun StringBuilder.appendUnrealState() {
        val ops = RootFileOperator()
        val config = ops.readConfigDir(targetChannel.configDir)
        appendLine("异环配置目录存在：${config.dirExists}")
        if (config.error != null) appendLine("部分配置无法读取")
        val profile = DeviceProfileProbe.probe(targetChannel.logDir)
        appendLine("游戏匹配的机型档案：${profile ?: "未读取到"}")
        val game = GameIniCipher.decodeIfNeeded(config.content(ConfigSchema.FILE_GAME_USER))
        val device = GameIniCipher.decodeIfNeeded(config.content(ConfigSchema.FILE_DEVICE))
        val engine = GameIniCipher.decodeIfNeeded(config.content(ConfigSchema.FILE_ENGINE))
        if (game != null && ConfigClassifier.isPlainText(game)) {
            val settings = ConfigCodec.parseParams(game, device, engine)
            appendLine("配置帧率：${settings.frameRateLimit}；画质档位：${settings.qualityPreset}；抗锯齿：${settings.antiAliasing}")
            appendLine("渲染倍率：${settings.renderScale}；ANF 超分：${settings.anfSr}；ANF 插帧：${settings.anfFrc}")
        } else {
            appendLine("游戏配置帧率及画质值不可用")
        }
        if (profile != null && device != null) {
            val scale = ConfigCodec.readProfileCvar(device, profile, ConfigSchema.KEY_CONTENT_SCALE)?.toFloatOrNull()
            appendLine("匹配档案内的渲染倍率：${scale ?: "未读取到"}")
        }
        appendLine("ANF 补丁状态：${AnfPatcher.status(targetPkg).state}")
    }

    private fun startLogcat() {
        val dir = sessionDir ?: return
        val log = dir.resolve("logcat.txt")
        val errors = dir.resolve("logcat_capture_status.txt")
        log.createNewFile()
        errors.createNewFile()
        val result = Shell.run(
            """
            nohup logcat -b $LOGCAT_BUFFERS -v threadtime -f ${Shell.quote(log.absolutePath)} </dev/null >/dev/null 2>${Shell.quote(errors.absolutePath)} &
            pid=${'$'}!
            sleep 0.2
            kill -0 "${'$'}pid" 2>/dev/null && echo "${'$'}pid"
            """.trimIndent(),
            20_000L,
        )
        logcatPid = result.stdout.trim().toIntOrNull()?.takeIf { result.ok && it > 0 }
        if (logcatPid == null) writeText("logcat_error.txt", "实时 logcat 未启动：${result.message}")
    }

    private fun stopLogcat(exportTail: Boolean) {
        val dir = sessionDir ?: return
        val pid = logcatPid
        logcatPid = null
        if (pid != null) {
            // 确认 PID 仍属于本次录制，避免进程退出后 PID 被复用。
            val log = Shell.quote(dir.resolve("logcat.txt").absolutePath)
            val command = "if tr '\\000' '\\n' < /proc/$pid/cmdline 2>/dev/null | grep -Fxq $log; then kill $pid; fi"
            val stopped = Shell.run(command, 8_000L)
            if (!stopped.ok) writeText("logcat_error.txt", "停止实时 logcat 失败：${stopped.message}")
        }
        if (exportTail) {
            val out = dir.resolve("logcat_tail.txt")
            val result = Shell.runToFile("logcat -d -b $LOGCAT_BUFFERS -v threadtime", out, 20_000L)
            if (!result.ok) writeText("logcat_error.txt", "导出 logcat 快照失败：${result.message}")
        }
    }

    private fun captureRootSnapshot(phase: String) {
        val dir = sessionDir ?: return
        val kind = targetChannel.kind
        val libraries = if (kind == ChannelKind.UE_INI) "libUnreal|libMTP|libc[.]so"
        else "libunity|libil2cpp|libendfieldgfx|libvulkan|libEGL|libGLES|libc[.]so"
        val info = runCatching { packageManager.getApplicationInfo(targetPkg, 0) }.getOrNull()
        val script = buildString {
            appendLine("umask 022")
            appendLine("S=${Shell.quote(dir.absolutePath)}")
            appendLine("PKG=${Shell.quote(targetPkg)}")
            appendLine("mkdir -p \"\$S/process/$phase\" \"\$S/crash\" \"\$S/module\" || exit 1")
            appendLine("PID=\$(pidof \"\$PKG\" | awk '{print \$1}')")
            appendLine("if [ -n \"\$PID\" ]; then")
            appendLine("  echo \"\$PID\" > \"\$S/process/$phase/pid.txt\"")
            appendLine("  cat /proc/\$PID/status > \"\$S/process/$phase/status.txt\" 2>/dev/null")
            appendLine("  cat /proc/\$PID/cmdline > \"\$S/process/$phase/cmdline.txt\" 2>/dev/null")
            appendLine("  grep -E '$libraries' /proc/\$PID/maps > \"\$S/process/$phase/maps.txt\" 2>/dev/null")
            appendLine("else echo '目标游戏未运行或进程不可见' > \"\$S/process/$phase/unavailable.txt\"; fi")
            when (kind) {
                ChannelKind.UE_INI -> appendUnrealFiles()
                ChannelKind.UNITY_FPS -> appendUnityModuleLogs(phase, "NteGfxAzur")
                ChannelKind.UNITY_PREFS -> appendUnityModuleLogs(phase, "NteGfxPetit")
                ChannelKind.ENDFIELD -> {
                    appendUnityModuleLogs(phase, ENDFIELD_TAG)
                    appendEndfieldFiles(phase, info?.uid, info?.dataDir)
                }
            }
            appendLine("for f in \$(ls -t /data/tombstones/tombstone_* 2>/dev/null | head -3); do cp -f \"\$f\" \"\$S/crash/\" 2>/dev/null; done")
            appendLine("true")
        }
        val result = Shell.run(script, 90_000L)
        if (!result.ok) writeText("snapshot_error.txt", "$phase：${result.message}")
    }

    private fun StringBuilder.appendUnityModuleLogs(phase: String, tag: String) {
        appendLine("out=\"\$S/module/lsposed_$phase.txt\"")
        appendLine("if [ -d /data/adb/lspd/log ]; then")
        appendLine("  for f in /data/adb/lspd/log/*; do")
        appendLine("    [ -f \"\$f\" ] || continue")
        appendLine("    tail -c 4194304 \"\$f\" 2>/dev/null | grep -F -e \"\$PKG\" -e ${Shell.quote(tag)}")
        appendLine("  done > \"\$out\"")
        appendLine("  [ -s \"\$out\" ] || echo '最近的 LSPosed 日志中未匹配到当前游戏或模块标签' > \"\$out\"")
        appendLine("else echo 'LSPosed 日志目录不存在或不可读' > \"\$out\"; fi")
    }

    private fun StringBuilder.appendEndfieldFiles(phase: String, uid: Int?, dataDir: String?) {
        appendLine("D=\"\$S/endfield/$phase\"")
        appendLine("mkdir -p \"\$D\" || exit 1")
        appendLine("captured=0")
        if (uid != null) {
            // 优先使用 UID，保留启动、崩溃和重启期间旧 PID 的日志。
            appendLine("logcat -d -b $LOGCAT_BUFFERS -v threadtime --uid=$uid > \"\$D/game_logcat.txt\" 2> \"\$D/logcat_status.txt\" && captured=1")
        }
        appendLine("if [ \"\$captured\" -eq 0 ] && [ -n \"\$PID\" ]; then")
        appendLine("  logcat -d -b $LOGCAT_BUFFERS -v threadtime --pid=\"\$PID\" > \"\$D/game_logcat.txt\" 2>> \"\$D/logcat_status.txt\"")
        appendLine("elif [ \"\$captured\" -eq 0 ]; then")
        appendLine("  echo '当前无法按 UID 或 PID 导出，完整日志仍在 logcat.txt。' >> \"\$D/logcat_status.txt\"")
        appendLine("fi")
        appendLine("if [ -s \"\$D/game_logcat.txt\" ]; then")
        appendLine("  grep -E ' [VDIWEF] $ENDFIELD_TAG[[:space:]]*:' \"\$D/game_logcat.txt\" > \"\$D/module_log.txt\"")
        appendLine("fi")
        appendLine("dumpsys -t 5 display > \"\$D/display.txt\" 2>&1")
        appendLine("dumpsys -t 5 activity exit-info \"\$PKG\" > \"\$D/exit_info.txt\" 2>&1")
        appendLine("if [ -n \"\$PID\" ]; then dumpsys -t 5 meminfo \"\$PID\" > \"\$D/meminfo.txt\" 2>&1; fi")
        appendLine("dumpsys -t 5 SurfaceFlinger --list | grep -F \"\$PKG\" > \"\$D/surface_layers.txt\"")
        val gameLogDirs = listOfNotNull(dataDir?.let { "$it/files" }) + getExternalFilesDirs(null)
            .mapNotNull { it?.parentFile?.parentFile?.resolve("$targetPkg/files")?.absolutePath }
        gameLogDirs.distinct().forEachIndexed { index, path ->
            appendLine("source=${Shell.quote(path)}")
            appendLine("dest=\"\$D/game_logs/storage_$index\"")
            appendLine("if [ -d \"\$source\" ]; then")
            appendLine("  find \"\$source\" -maxdepth 5 -type f \\( -iname '*.log' -o -iname '*.log.*' -o -iname 'Player*.txt' \\) -print |")
            appendLine("  while IFS= read -r file; do")
            appendLine("    relative=${'$'}{file#\"\$source\"/}")
            appendLine("    target=\"\$dest/\$relative\"")
            appendLine("    mkdir -p \"\$(dirname \"\$target\")\" && cp -f \"\$file\" \"\$target\"")
            appendLine("  done 2>> \"\$D/game_file_status.txt\"")
            appendLine("fi")
        }
    }

    private fun StringBuilder.appendUnrealFiles() {
        val gameData = "/data/data/$targetPkg"
        val gameExt = "/storage/emulated/0/Android/data/$targetPkg"
        val saved = "$gameData/files/UnrealGame/HT/HT/Saved"
        val savedExt = "$gameExt/files/UnrealGame/HT/HT/Saved"
        val config = Shell.quote("$saved/Config/Android")
        val lib = Shell.quote("$gameData/app_libs/HT/So/arm64-v8a/libUnreal.so")
        appendLine("mkdir -p \"\$S/config\" \"\$S/game_logs\" \"\$S/anf\"")
        // 保留游戏配置原文件。
        appendLine("cp -f $config/*.ini \"\$S/config/\" 2>/dev/null || true")

        // 游戏日志 / 崩溃
        appendLine("find $savedExt/Logs -maxdepth 1 -type f -exec cp -pf {} \"\$S/game_logs/\" \\; 2>/dev/null || true")
        appendLine("find $saved/Logs -maxdepth 1 -type f -exec cp -pf {} \"\$S/game_logs/\" \\; 2>/dev/null || true")
        appendLine("find $savedExt/Crashes -maxdepth 2 -type f -exec cp -pf {} \"\$S/game_logs/\" \\; 2>/dev/null || true")

        // ANF 补丁状态：缓存偏移 + 原始 8 字节 + 当前库文件信息
        appendLine("cp -f /data/local/tmp/ntegfx_anf_offset.txt \"\$S/anf/\" 2>/dev/null || true")
        appendLine("cp -f /data/local/tmp/ntegfx_anf_orig.bin \"\$S/anf/\" 2>/dev/null || true")
        appendLine("(stat -c 'libUnreal %s bytes  mtime=%y' $lib 2>/dev/null || true) > \"\$S/anf/lib_info.txt\"")
        appendLine("(lsattr $lib 2>/dev/null || true) >> \"\$S/anf/lib_info.txt\"")
        appendLine("(ls -l \"\$S/anf\" 2>/dev/null || true) >> \"\$S/anf/lib_info.txt\"")

        // 模块日志（蓝色星原走 LSPosed；没有就静默跳过）
        appendLine("if [ -d /data/adb/lspd/log ]; then for f in /data/adb/lspd/log/*; do [ -f \"\$f\" ] && tail -c 4194304 \"\$f\" > \"\$S/module/\$(basename \"\$f\")\" 2>/dev/null; done; fi")
        appendLine("cp -f /data/adb/lspd/config/modules_config.db* \"\$S/module/\" 2>/dev/null || true")
        appendLine("if [ -d /data/adb/ksu/log ]; then for f in /data/adb/ksu/log/*; do [ -f \"\$f\" ] && tail -c 1048576 \"\$f\" > \"\$S/module/ksu_\$(basename \"\$f\")\" 2>/dev/null; done; fi")

    }

    /** 把 App 自己的日志、偏好、DataStore 复制进会话目录（不需要 root）。 */
    private fun copyAppData() {
        val dir = sessionDir ?: return
        try {
            val logsOut = File(dir, "app_logs").apply { mkdirs() }
            Logx.logDir()?.listFiles()?.forEach { file ->
                if (file.isFile) file.copyTo(File(logsOut, file.name), overwrite = true)
            }
            val prefs = File(filesDir, "datastore")
            if (prefs.isDirectory) {
                val out = File(dir, "app_prefs").apply { mkdirs() }
                prefs.listFiles()?.forEach { file ->
                    if (file.isFile) file.copyTo(File(out, file.name), overwrite = true)
                }
            }
            val shared = File(filesDir.parentFile ?: filesDir, "shared_prefs")
            if (shared.isDirectory) {
                val out = File(dir, "shared_prefs").apply { mkdirs() }
                shared.listFiles()?.forEach { file ->
                    if (file.isFile) file.copyTo(File(out, file.name), overwrite = true)
                }
            }
        } catch (error: Throwable) {
            writeText("app_logs_error.txt", error.stackTraceToString())
        }
    }

    /** 将 Root 生成的临时文件交回助手，导出后即可清理整个私有会话目录。 */
    private fun prepareSessionForExport() {
        val dir = sessionDir ?: return
        val quoted = Shell.quote(dir.absolutePath)
        val uid = Process.myUid()
        val result = Shell.run(
            "if chown -hR $uid:$uid $quoted; then chmod -R u+rwX $quoted; " +
                "else chmod -R a+rX $quoted; exit 1; fi",
            20_000L,
        )
        if (!result.ok) writeText("session_access_error.txt", "部分临时文件的权限或清理状态未确认。")
    }

    // ---------------------------------------------------------------- 摘要 / 打包 / 导出

    private fun writeSummary() {
        val dir = sessionDir ?: return
        val out = StringBuilder()
        val game = when (targetChannel.kind) {
            ChannelKind.UE_INI -> "异环"
            ChannelKind.UNITY_FPS -> "蓝色星原"
            ChannelKind.UNITY_PREFS -> "星布谷地"
            ChannelKind.ENDFIELD -> "明日方舟：终末地"
        }
        out.append("异环画质助手诊断摘要\n")
        out.appendLine("游戏：$game")
        out.appendLine("区服：$targetRegion（$targetPkg）")
        out.appendLine("开始时间：$sessionStartedAt")
        out.appendLine("导出时间：${Date()}")
        out.appendLine()
        out.appendLine("问题反馈")
        out.appendLine(feedback)
        out.appendLine()
        out.append(deviceInfo()).append('\n')
        appendIfExists(out, "app_state.txt")
        appendIfExists(out, "privilege.txt")
        appendIfExists(out, "snapshot_start.txt")
        appendIfExists(out, "snapshot_stop.txt")
        appendIfExists(out, "logcat_error.txt")
        appendIfExists(out, "snapshot_error.txt")
        if (targetChannel.usesIni && rootReady) appendIfExists(out, "anf/lib_info.txt")
        if (targetChannel.kind == ChannelKind.ENDFIELD && rootReady) {
            val observation = listOf("start", "stop").flatMap { phase ->
                val file = dir.resolve("endfield/$phase/module_log.txt")
                if (!file.isFile) emptyList() else file.useLines { lines ->
                    lines.filter {
                        "Target frame rate requested=" in it || "renderCallbacksPerSecond=" in it ||
                            "FPS display request target=" in it || "could not start" in it
                    }.toList().takeLast(5)
                }
            }.distinct()
            if (observation.isEmpty()) out.appendLine("终末地帧率采样未出现在当前日志缓冲区，完整记录见 logcat.txt。")
            else observation.forEach { out.appendLine(it) }
            out.appendLine("终末地分区日志、刷新率和退出原因见 endfield/。")
        }
        out.append("\n文件清单：\n")
        appendFileList(out, dir, "")
        dir.resolve("summary.txt").writeText(out.toString(), Charsets.UTF_8)
    }

    private fun appendIfExists(out: StringBuilder, relative: String) {
        val file = File(sessionDir, relative)
        if (!file.isFile) return
        out.append("\n--- ").append(relative).append(" ---\n")
        runCatching {
            val text = file.readText()
            out.append(if (text.length <= 200_000) text else text.take(200_000))
        }
        out.append('\n')
    }

    private fun appendFileList(out: StringBuilder, dir: File, prefix: String) {
        dir.listFiles()?.forEach { file ->
            if (file.isDirectory) {
                appendFileList(out, file, "$prefix${file.name}/")
            } else {
                out.append(prefix).append(file.name).append(" (").append(file.length()).append("B)\n")
            }
        }
    }

    private fun exportZip(): String {
        val dir = sessionDir ?: throw IOException("未找到诊断会话目录")
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(sessionStartedAt)
        val deviceName = DeviceInfo.manufacturerModel()
            .replace(Regex("""[\\/:*?"<>|\p{Cntrl}]"""), "_")
            .trim()
            .take(80)
            .trimEnd('.', ' ')
            .ifBlank { "Android" }
        val name = "$deviceName+$stamp.zip"
        val zip = File.createTempFile("diagnostic-", ".zip", cacheDir)
        try {
            ZipOutputStream(FileOutputStream(zip)).use { output -> zipDirectory(dir, "", output) }
            return try {
                publishToDownloads(zip, name)
            } catch (error: Exception) {
                Log.e(TAG, "publish to Downloads failed", error)
                publishToAppExternal(zip, name)
            }
        } finally {
            zip.delete()
        }
    }

    private fun zipDirectory(dir: File, prefix: String, output: ZipOutputStream) {
        dir.listFiles()?.forEach { file ->
            val name = prefix + file.name
            if (file.isDirectory) {
                zipDirectory(file, "$name/", output)
            } else {
                val input = try {
                    FileInputStream(file)
                } catch (error: IOException) {
                    if (name == FEEDBACK_FILE || name == "summary.txt") throw error
                    Log.w(TAG, "skip unreadable diagnostic file: $file", error)
                    return@forEach
                }
                input.use {
                    output.putNextEntry(ZipEntry(name))
                    it.copyTo(output)
                    output.closeEntry()
                }
            }
        }
    }

    private fun publishToDownloads(zip: File, name: String): String {
        val resolver = contentResolver
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, "application/zip")
            put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val downloads = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val uri = resolver.insert(downloads, values)
            ?: throw IOException("无法创建 Download 条目")
        try {
            FileInputStream(zip).use { input ->
                val output = resolver.openOutputStream(uri) ?: throw IOException("无法写入 Download")
                output.use { input.copyTo(it) }
            }
            val published = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
            if (resolver.update(uri, published, null, null) != 1) throw IOException("无法发布 Download 条目")
        } catch (error: Exception) {
            runCatching { resolver.delete(uri, null, null) }
            throw error
        }
        val savedName = runCatching {
            resolver.query(uri, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) it.getString(0) else null
            }
        }.getOrNull() ?: name
        return "${Environment.DIRECTORY_DOWNLOADS}/$savedName"
    }

    private fun publishToAppExternal(zip: File, name: String): String {
        val base = getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: File(filesDir, "Download")
        val dir = File(base, "异环画质助手/Diagnostic")
        if (!dir.isDirectory && !dir.mkdirs()) throw IOException("无法创建应用外部 Download 目录")
        var target = File(dir, name)
        var suffix = 1
        while (!target.createNewFile()) {
            target = File(dir, "${name.removeSuffix(".zip")} ($suffix).zip")
            suffix++
        }
        try {
            zip.copyTo(target, overwrite = true)
        } catch (error: Exception) {
            target.delete()
            throw error
        }
        return target.absolutePath
    }

    // ---------------------------------------------------------------- 通知

    private fun createChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "诊断日志",
            NotificationManager.IMPORTANCE_LOW,
        ).apply { description = "用于记录异环画质助手的诊断日志" }
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(title: String, text: String): Notification {
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, DiagnosticCaptureService::class.java).setAction(ACTION_STOP),
            flags,
        )
        val openIntent = PendingIntent.getActivity(
            this,
            2,
            Intent(this, NteMainActivity::class.java),
            flags,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setContentIntent(openIntent)
            .addAction(0, "停止并导出", stopIntent)
            .build()
    }

    private fun updateNotification(title: String, text: String) {
        runCatching {
            val manager = getSystemService(NotificationManager::class.java) ?: return
            manager.notify(NOTIFICATION_ID, buildNotification(title, text))
        }
    }

    private fun startForegroundCompat(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun stopForegroundCompat() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
    }

    // ---------------------------------------------------------------- 工具

    private fun deviceInfo(): String = buildString {
        appendLine("型号：${Build.MANUFACTURER} ${Build.MODEL}")
        appendLine("Android：${Build.VERSION.RELEASE}（SDK ${Build.VERSION.SDK_INT}）")
        appendLine("ABI：${DeviceInfo.abi()}")
        appendLine("处理器：${DeviceInfo.processor()}")
        appendLine("内核：${DeviceInfo.kernel()}")
        appendLine("屏幕：${DeviceInfo.display(this@DiagnosticCaptureService)}")
        val (used, total) = DeviceInfo.memory(this@DiagnosticCaptureService)
        appendLine("已用内存 / 总内存：${DeviceInfo.formatBytes(used)} / ${DeviceInfo.formatBytes(total)}")
        appendLine("App：${packageName} ${BuildConfig.VERSION_NAME}（${BuildConfig.VERSION_CODE}）")
    }

    private fun writeText(relative: String, text: String) {
        val dir = sessionDir ?: return
        runCatching {
            val file = File(dir, relative)
            file.parentFile?.mkdirs()
            FileOutputStream(file, true).use { output ->
                output.write(text.toByteArray(StandardCharsets.UTF_8))
                output.write('\n'.code)
            }
        }
    }

    private fun toast(text: String) {
        mainHandler.post { Toast.makeText(this, text, Toast.LENGTH_LONG).show() }
    }

    override fun onDestroy() {
        stopRequested = true
        worker.execute { stopLogcat(exportTail = false) }
        worker.shutdown()
        _status.value = Status.IDLE
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
