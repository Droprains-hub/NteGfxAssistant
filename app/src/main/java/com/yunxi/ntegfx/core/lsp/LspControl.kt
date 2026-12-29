package com.yunxi.ntegfx.core.lsp

import com.yunxi.ntegfx.core.root.Shell
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors

/**
 * LSPosed 注入方案的开关文件（按区服包名区分）。
 *
 * 模块在对应游戏进程里每 1 秒读一次 `/data/user/0/<包名>/files/ntegfx/enabled`：
 * `0` = 还原游戏默认帧率并暂停写入，`1` 或文件不存在 = 持续写目标帧率。
 * 文件由本应用通过 root 创建（0777 目录 / 0666 文件），游戏进程才有权限读。
 */
object LspControl {

    /**
     * 单线程串行执行控制文件写入：快速连点 60 → 120 时，后一次一定覆盖前一次，
     * 不会出现两个 root shell 并发、旧值最后落盘的情况。
     */
    private val controlDispatcher = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "lsp-control").apply { isDaemon = true }
    }.asCoroutineDispatcher()

    private fun dir(pkg: String) = "/data/user/0/$pkg/files/ntegfx"

    /** null = 读不到（没 root 或游戏从没启动过）；缺文件按开启处理。 */
    fun read(pkg: String): Boolean? {
        val file = "${dir(pkg)}/enabled"
        val result = Shell.run("cat $file 2>/dev/null", 5_000L)
        val text = result.stdout.trim()
        if (text.isEmpty()) return null
        return text != "0"
    }

    /** 先发布目标帧率，再启用星布谷地的运行时设置。 */
    suspend fun syncSerialized(pkg: String, fps: Int): Boolean =
        withContext(controlDispatcher) { writeFiles(pkg, "target_fps" to fps, "enabled" to 1) }

    suspend fun syncResolutionSerialized(pkg: String, enabled: Boolean): Boolean =
        withContext(controlDispatcher) { writeFiles(pkg, "resolution" to if (enabled) 1 else 0) }

    /**
     * 星布谷地帧率总开关。
     *
     * fps_enabled=0 时模块恢复启动时的原帧率；enabled 保持 1，
     * 模块要继续处理分辨率增强和心跳。
     */
    suspend fun syncPetitFps(pkg: String, fps: Int, fpsEnabled: Boolean): Boolean =
        withContext(controlDispatcher) {
            writeFiles(
                pkg,
                "target_fps" to fps,
                "fps_enabled" to if (fpsEnabled) 1 else 0,
                "enabled" to 1,
            )
        }

    /** 星布谷地分辨率增强：总闸门 + 目标高度（1080/1440/2160，0=设备原生）。 */
    suspend fun syncPetitResolution(pkg: String, enabled: Boolean, height: Int): Boolean =
        withContext(controlDispatcher) {
            writeFiles(
                pkg,
                "resolution" to if (enabled) 1 else 0,
                "resolution_height" to height,
            )
        }

    /** 蓝色星原分辨率增强：开关 + 目标高度（1080/1440/2160）。 */
    suspend fun syncResolutionSerialized(pkg: String, enabled: Boolean, height: Int): Boolean =
        withContext(controlDispatcher) {
            writeFiles(
                pkg,
                "resolution" to if (enabled) 1 else 0,
                "resolution_height" to height,
            )
        }

    suspend fun writeTargetFps(pkg: String, fps: Int): Boolean =
        withContext(controlDispatcher) { writeFiles(pkg, "target_fps" to fps) }

    suspend fun syncAzur(pkg: String, fps: Int, enabled: Boolean): Boolean =
        withContext(controlDispatcher) {
            writeFiles(pkg, "target_fps" to fps, "enabled" to if (enabled) 1 else 0)
        }

    /**
     * 蓝色星原帧率总开关。
     *
     * `fps_enabled=0` 时模块完全不写帧率（不还原 60，保持当时的运行值）；
     * `enabled` 仍然保持 1，模块要活着才能处理分辨率增强和心跳。
     */
    suspend fun syncAzurFps(pkg: String, fps: Int, fpsEnabled: Boolean): Boolean =
        withContext(controlDispatcher) {
            writeFiles(
                pkg,
                "target_fps" to fps,
                "fps_enabled" to if (fpsEnabled) 1 else 0,
                "enabled" to 1,
            )
        }

    /**
     * 继承游戏私有目录的 SELinux 标签，原子发布后逐项校验。
     * Root 回读成功只能证明值落盘，游戏进程的读取结果由帧率心跳确认。
     */
    private fun writeFiles(pkg: String, vararg files: Pair<String, Int>): Boolean {
        if (!LspActivation.present()) return false
        val command = buildString {
            appendLine("dir=${Shell.quote(dir(pkg))}")
            appendLine("mkdir -p \"\$dir\" && chmod 0777 \"\$dir\" || exit 1")
            appendLine("chcon --reference=\"\$dir/..\" \"\$dir\" 2>/dev/null || restorecon \"\$dir\" 2>/dev/null || true")
            appendLine("tmp=; trap 'if [ -n \"\$tmp\" ]; then rm -f \"\$tmp\"; fi' EXIT")
            for ((name, value) in files) {
                appendLine("tmp=\$(mktemp \"\$dir/$name.XXXXXX\") || exit 1")
                appendLine("printf '%s' '$value' > \"\$tmp\" && chmod 0666 \"\$tmp\" || exit 1")
                appendLine("chcon --reference=\"\$dir\" \"\$tmp\" 2>/dev/null || restorecon \"\$tmp\" 2>/dev/null || true")
                appendLine("mv -f \"\$tmp\" \"\$dir/$name\" || exit 1")
                appendLine("tmp=")
                appendLine("[ \"\$(cat \"\$dir/$name\")\" = '$value' ] || exit 1")
            }
        }
        return Shell.run(command, 10_000L).ok
    }
}
