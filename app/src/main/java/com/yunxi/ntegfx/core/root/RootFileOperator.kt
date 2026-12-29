package com.yunxi.ntegfx.core.root

import android.util.Base64
import com.yunxi.ntegfx.core.NteLibrary
import com.yunxi.ntegfx.core.config.ConfigSchema
import java.util.UUID

data class FileProbe(
    val exists: Boolean = false,
    val permissionText: String = "",
    val mode: String = "",
    val owner: String = "",
    val group: String = "",
    val size: Long = 0,
    val raw: String = "",
)

data class OpStep(
    val name: String,
    val command: String,
    val code: Int,
    val stderr: String,
    val durationMs: Long,
) {
    val ok: Boolean get() = code == 0
}

data class FileOpResult(
    val success: Boolean,
    val steps: List<OpStep>,
    val message: String = "",
) {
    fun failedStep(): OpStep? = steps.firstOrNull { !it.ok }
}

/** 一次 su 会话读到的配置目录全貌，用于降低多次提权带来的超时与不确定性。 */
data class ConfigDirSnapshot(
    val dirExists: Boolean = false,
    val files: Map<String, String?> = emptyMap(),
    val listing: String = "",
    val raw: String = "",
    val error: String? = null,
) {
    fun content(name: String): String? = files[name]
    fun present(name: String): Boolean = files.containsKey(name) && files[name] != null
}

/**
 * 规格 8.3：所有文件操作收敛于此。
 *
 * 存在性判断统一使用 POSIX `test` 内建（`[ -e ]` / `[ -d ]` / `[ -f ]`）与命令退出码，
 * 不再依赖 `ls -Z` 或文本标记，避免不同 ROM 的 toybox 裁剪导致误判为"文件不存在"。
 */
class RootFileOperator(
    private val defaultMode: () -> Boolean = Shell::supportsMountMaster,
    private val executeShell: (String, Long, Boolean) -> ShellResult = Shell::execute,
) {
    // 只重试只读探测，后续文件操作沿用可见的挂载视图，不改变其他模块的 su 模式。
    @Volatile private var directoryMode: Boolean? = null

    private fun runFileCommand(command: String, timeoutMs: Long = 10_000L): ShellResult =
        executeShell(command, timeoutMs, directoryMode ?: defaultMode())

    private fun probeGameDirectory(script: String): ShellResult {
        val mode = directoryMode ?: defaultMode()
        val first = executeShell(script, 10_000L, mode)
        if (first.ok) return first
        val retry = executeShell(script, 10_000L, !mode)
        if (retry.ok) directoryMode = !mode
        return retry
    }

    internal companion object {
        const val GAME_RUNNING = 35
    }

    // ------------------------------------------------------------ 探测

    fun probe(path: String): FileProbe {
        val q = Shell.quote(path)
        val script = "if [ -e $q ]; then echo '@@EXISTS'; " +
            "(stat -c '%a|%U|%G|%s' $q 2>/dev/null) || true; " +
            "(ls -ld $q 2>/dev/null) || true; " +
            "else echo '@@ABSENT'; fi"
        val result = runFileCommand(script, timeoutMs = 20_000)
        val out = result.stdout
        if (!out.contains("@@EXISTS")) {
            return FileProbe(exists = false, raw = (out + result.stderr).trim())
        }

        val lines = out.lines().map { it.trim() }.filter { it.isNotEmpty() }
        var mode = ""
        var owner = ""
        var group = ""
        var size = 0L

        val statLine = lines.firstOrNull { line ->
            val parts = line.split('|')
            parts.size >= 4 && parts[0].toIntOrNull(8) != null
        }
        if (statLine != null) {
            val parts = statLine.split('|')
            mode = parts[0]
            owner = parts.getOrElse(1) { "" }
            group = parts.getOrElse(2) { "" }
            size = parts.getOrElse(3) { "0" }.toLongOrNull() ?: 0L
        }

        if (owner.isEmpty()) {
            val lsLine = lines.firstOrNull { it.startsWith("-") || it.startsWith("d") }
            if (lsLine != null) {
                val tokens = lsLine.split(Regex("\\s+"))
                if (tokens.size >= 5) {
                    mode = permissionToMode(tokens[0])
                    owner = tokens[2]
                    group = tokens[3]
                }
            }
        }

        return FileProbe(
            exists = true,
            permissionText = if (mode.isNotEmpty()) "-" + mode else "",
            mode = mode,
            owner = owner,
            group = group,
            size = size,
            raw = lines.joinToString("\n"),
        )
    }

    /**
     * 目标应用是否正在运行。
     *
     * UE 游戏只在启动时读配置、退出时可能把内存值写回，
     * 运行中改文件会被覆盖，必须要求用户先关闭游戏。
     */
    fun isProcessRunning(pkg: String): Boolean {
        val q = Shell.quote(pkg)
        // pidof 对超长进程名可能截断，再用 ps 兜底匹配命令行
        val result = runFileCommand(
            "if pidof $q >/dev/null 2>&1 || ps -A 2>/dev/null | grep -qF $q; then echo 1; else echo 0; fi",
            timeoutMs = 20_000,
        )
        return result.stdout.trim().startsWith("1")
    }

    fun isDirectory(path: String): Boolean {
        val q = Shell.quote(path)
        val result = runFileCommand("if [ -d $q ]; then echo 1; else echo 0; fi", timeoutMs = 20_000)
        return result.stdout.trim().startsWith("1")
    }

    fun readText(path: String): String? {
        val q = Shell.quote(path)
        val result = runFileCommand(
            "if [ -f $q ]; then cat $q 2>/dev/null; else exit 7; fi",
            timeoutMs = 20_000,
        )
        if (result.timedOut) return null
        if (result.code != 0) return null
        return result.stdout
    }

    /**
     * 单次提权读取整份配置目录。返回每个文件的内容（null 表示存在但读取失败）、
     * 目录列表与原始输出，便于在日志中定位失败环节。
     */
    fun readConfigDir(dir: String): ConfigDirSnapshot {
        val q = Shell.quote(dir)
        val script = buildString {
            appendLine("if [ -d $q ]; then echo '@@DIR:1'; else echo '@@DIR:0'; fi")
            appendLine("for f in ${ConfigSchema.FILE_GAME_USER} ${ConfigSchema.FILE_DEVICE} ${ConfigSchema.FILE_ENGINE}; do")
            appendLine("  echo \"@@FILE:${'$'}f\"")
            appendLine("  p=\"$dir/${'$'}f\"")
            appendLine("  if [ -f \"${'$'}p\" ]; then")
            appendLine("    echo \"@@SZ:${'$'}(stat -c %s \"${'$'}p\" 2>/dev/null)\"")
            appendLine("    echo '@@B'")
            appendLine("    if cat \"${'$'}p\" 2>/dev/null; then")
            appendLine("      echo ''; echo '@@E'")
            appendLine("    else")
            appendLine("      echo ''; echo '@@READ_ERROR'")
            appendLine("    fi")
            appendLine("  else")
            appendLine("    echo '@@NA'")
            appendLine("  fi")
            appendLine("done")
            appendLine("echo '@@LIST'")
            appendLine("ls -la $q 2>/dev/null")
        }

        val result = runFileCommand(script, timeoutMs = 25_000)
        val raw = result.stdout

        if (result.timedOut) {
            return ConfigDirSnapshot(error = "读取文件超时")
        }
        if (raw.isBlank()) {
            val err = result.stderr.trim().ifBlank { "退出码 ${result.code}" }
            return ConfigDirSnapshot(error = "无法执行命令：$err")
        }

        val dirExists = raw.contains("@@DIR:1")
        val files = mutableMapOf<String, String?>()
        val content = StringBuilder()
        var currentFile: String? = null
        var collecting = false
        val readErrors = mutableListOf<String>()

        raw.lineSequence().forEach { line ->
            when {
                line.startsWith("@@FILE:") -> {
                    currentFile = line.removePrefix("@@FILE:").trim()
                    collecting = false
                    content.clear()
                }
                line.startsWith("@@SZ:") -> Unit
                line == "@@NA" -> {
                    currentFile?.let { files.putIfAbsent(it, null) }
                    collecting = false
                }
                line == "@@B" -> {
                    collecting = true
                    content.clear()
                }
                line == "@@READ_ERROR" -> {
                    collecting = false
                    currentFile?.let { readErrors += it }
                }
                line == "@@E" -> {
                    collecting = false
                    currentFile?.let { name ->
                        if (!files.containsKey(name)) files[name] = content.toString()
                    }
                }
                line == "@@LIST" -> collecting = false
                collecting -> {
                    if (content.isNotEmpty()) content.append('\n')
                    content.append(line)
                }
            }
        }

        val listing = raw.substringAfter("@@LIST", "").trim()
        return ConfigDirSnapshot(
            dirExists = dirExists,
            files = files,
            listing = listing,
            raw = raw.take(4_000),
            error = readErrors.takeIf { it.isNotEmpty() }?.joinToString("、", prefix = "无法读取原配置："),
        )
    }

    // ------------------------------------------------------------ 写入

    // 只接受本区服主空间的系统路径。某些 ROM 的两个入口在 su 下可见性不同。
    internal fun resolveBase(pkg: String, uid: Int, dataDir: String?,
        run: (String) -> ShellResult = ::probeGameDirectory,
    ): String? {
        if (uid !in 10000..99999 || !pkg.matches(Regex("[a-zA-Z0-9_]+(\\.[a-zA-Z0-9_]+)+"))) return null
        val roots = listOf("/data/user/0/$pkg", "/data/data/$pkg")
        val candidates = roots.sortedByDescending { it == dataDir }
        val script = """
            for base in ${candidates.joinToString(" ")}; do
                [ -d "${'$'}base" ] && [ ! -L "${'$'}base" ] || continue
                echo "${'$'}base"
                exit 0
            done
            exit 32
        """.trimIndent()
        val result = run(script)
        return result.stdout.lineSequence().firstOrNull { result.ok && it in roots }
    }

    // 保留 ini 的 root:root 0444 锁。仅修复目录和 Vulkan PSO 缓存，不递归改游戏数据。
    internal fun prepareGameFiles(
        pkg: String,
        uid: Int,
        create: Boolean,
        checkLegacy: Boolean,
        baseDir: String = "/data/user/0/$pkg",
        run: (String) -> ShellResult = { runFileCommand(it, timeoutMs = 20_000) },
    ): FileOpResult {
        if (uid !in 10000..99999) {
            return FileOpResult(false, emptyList(), "数据异常，操作失败")
        }
        if (!pkg.matches(Regex("[a-zA-Z0-9_]+(\\.[a-zA-Z0-9_]+)+"))) {
            return FileOpResult(false, emptyList(), "游戏包名无效，请重新选择区服")
        }
        require(baseDir == "/data/user/0/$pkg" || baseDir == "/data/data/$pkg")
        // 目录属组可能与游戏 UID 不同。只按属主权限判断，避免无意义的 chown。
        val script = """
            fail() {
                echo "prepare=${'$'}1 path=${'$'}2" >&2
                exit "${'$'}1"
            }
            base=$baseDir
            [ ! -L "${'$'}base" ] || fail 31 "${'$'}base"
            [ -d "${'$'}base" ] || fail 32 "${'$'}base"
            pidof $pkg >/dev/null 2>&1 && fail $GAME_RUNNING "${'$'}base"
            umask 077
            repair() {
                meta=${'$'}(stat -c '%u:%a' "${'$'}1") || return 1
                case "${'$'}2:${'$'}meta" in
                    u+rwx:$uid:*7??|u+rw:$uid:*[67]??) return 0 ;;
                esac
                if [ "${'$'}2" = u+rw ]; then
                    [ "${'$'}(stat -c %h "${'$'}1")" = 1 ] || return 1
                fi
                case "${'$'}meta" in
                    0:*) chown $uid:$uid "${'$'}1" || return 1 ;;
                    $uid:*) ;;
                    *) return 1 ;;
                esac
                case "${'$'}2:${'$'}meta" in
                    u+rwx:*:*7??|u+rw:*:*[67]??) ;;
                    *) chmod "${'$'}2" "${'$'}1" || return 1 ;;
                esac
                restorecon "${'$'}1" 2>/dev/null || :
            }
            dir=${'$'}base
            for part in files UnrealGame HT HT Saved Config Android; do
                dir="${'$'}dir/${'$'}part"
                [ ! -L "${'$'}dir" ] || fail 31 "${'$'}dir"
                if [ ! -d "${'$'}dir" ]; then
                    [ ! -e "${'$'}dir" ] || fail 36 "${'$'}dir"
                    [ "$create" = true ] || break
                    mkdir "${'$'}dir" || fail 37 "${'$'}dir"
                    # 新建目录为 0700，须交给游戏，否则游戏无法进入。
                    chown $uid:$uid "${'$'}dir" || fail 39 "${'$'}dir"
                    restorecon "${'$'}dir" 2>/dev/null || :
                else
                    # 已有目录和缓存仅尝试修复，以实际配置读写和锁定结果为准。
                    repair "${'$'}dir" u+rwx || :
                fi
                if [ "${'$'}part" = Saved ]; then
                    for cache in "${'$'}dir"/VulkanPSO.cache*; do
                        [ -f "${'$'}cache" ] && [ ! -L "${'$'}cache" ] || continue
                        repair "${'$'}cache" u+rw || :
                    done
                fi
            done
        """.trimIndent()
        val legacy = if (checkLegacy && NteLibrary.supportsHotUpdate(pkg)) """
            lib="${'$'}base/${NteLibrary.RELATIVE}"
            [ -f "${'$'}lib" ] && [ "${'$'}(readlink -f "${'$'}lib")" = "${'$'}lib" ] || exit 0
            [ "${'$'}(stat -c %s "${'$'}lib")" = "${NteLibrary.OLD_SIZE}" ] || exit 0
            id=${'$'}(dd if="${'$'}lib" bs=1 skip=${NteLibrary.ID_OFFSET} count=20 2>/dev/null | od -An -tx1 -v | tr -d '[:space:]')
            [ "${'$'}id" = "${NteLibrary.OLD_ID}" ] || exit 0
            bak="${'$'}lib${NteLibrary.BACKUP}"
            [ ! -e "${'$'}bak" ] && [ ! -L "${'$'}bak" ] || exit 0
            pidof $pkg >/dev/null 2>&1 && fail $GAME_RUNNING "${'$'}base"
            chattr -i "${'$'}lib" 2>/dev/null || :
            mv -n "${'$'}lib" "${'$'}bak" || fail 41 "${'$'}lib"
        """.trimIndent() else ""
        val update = if (NteLibrary.supportsHotUpdate(pkg)) """
            if
                ${NteUpdate.probe(pkg, baseDir)}
            then
                pidof $pkg >/dev/null 2>&1 && fail $GAME_RUNNING "${'$'}base"
                chattr -i "${'$'}current" || fail 42 "${'$'}current"
            fi
        """.trimIndent() else ""
        val result = run(script + "\n" + update + "\n" + legacy)
        if (result.ok) return FileOpResult(true, emptyList())
        val code = if (result.timedOut) -2 else result.code
        val step = OpStep("准备游戏目录", result.command, code, result.stderr.trim(), result.durationMs)
        val target = if ("/VulkanPSO.cache" in step.stderr) "游戏缓存" else "游戏目录"
        val message = when {
            result.timedOut -> "准备游戏目录超时，请检查 Root 授权后重试"
            "No space left on device" in step.stderr -> "存储空间不足，请清理空间后重试"
            "Read-only file system" in step.stderr -> "游戏所在存储为只读，无法写入配置"
            else -> when (code) {
                31 -> "游戏目录含符号链接，已停止写入"
                32 -> "无法访问游戏数据目录，请先启动游戏再完全退出"
                GAME_RUNNING -> "请先完全退出游戏再执行"
                36 -> "游戏配置目录被同名文件占用"
                37 -> "无法创建游戏配置目录，请检查 Root 权限"
                39, 40 -> "无法修复${target}权限，请检查 Root 授权"
                41 -> "无法备份旧版游戏库，已取消写入"
                42 -> "无法解除旧版游戏库锁定，请检查 Root 权限"
                else -> "准备游戏目录失败（$code），请检查目录和文件访问权限"
            }
        }
        return FileOpResult(false, listOf(step), message)
    }

    private val configNames = listOf(ConfigSchema.FILE_GAME_USER, ConfigSchema.FILE_DEVICE, ConfigSchema.FILE_ENGINE)

    internal data class ConfigBackup(val dir: String, val backupDir: String)

    /** 同目录硬链接保留原始字节、属主、权限及 SELinux 标签。 */
    internal fun backupConfigs(dir: String): Result<ConfigBackup> {
        val backup = ConfigBackup(dir, "$dir/.ntegfx-backup-${UUID.randomUUID()}")
        val script = buildString {
            appendLine("dir=${Shell.quote(dir)}")
            appendLine("backup=${Shell.quote(backup.backupDir)}")
            appendLine("umask 077")
            appendLine("mkdir \"\$backup\" || exit 1")
            appendLine("for name in ${configNames.joinToString(" ")}; do")
            appendLine("  target=\"\$dir/\$name\"")
            appendLine("  if [ -e \"\$target\" ] || [ -L \"\$target\" ]; then")
            appendLine("    [ -f \"\$target\" ] && [ ! -L \"\$target\" ] && ln \"\$target\" \"\$backup/\$name\" || exit 1")
            appendLine("  fi")
            appendLine("done")
        }
        val step = exec("备份原配置", script)
        return if (step.ok) Result.success(backup) else {
            finishConfigBackup(backup, restore = false)
            Result.failure(IllegalStateException("无法备份原配置，已取消写入"))
        }
    }

    internal fun finishConfigBackup(backup: ConfigBackup, restore: Boolean): FileOpResult {
        val script = buildString {
            appendLine("dir=${Shell.quote(backup.dir)}")
            appendLine("backup=${Shell.quote(backup.backupDir)}")
            if (restore) {
                appendLine("[ -d \"\$backup\" ] || exit 1")
                appendLine("status=0")
                appendLine("for name in ${configNames.asReversed().joinToString(" ")}; do")
                appendLine("  original=\"\$backup/\$name\"")
                appendLine("  target=\"\$dir/\$name\"")
                appendLine("  if [ -f \"\$original\" ]; then")
                // 保留备份链接直至全部恢复完成，部分恢复失败时仍能重试。
                appendLine("    if [ ! \"\$original\" -ef \"\$target\" ]; then")
                appendLine("      link=\"\$backup/.restore-\$name\"")
                appendLine("      (rm -f \"\$link\" && ln \"\$original\" \"\$link\" && mv -f \"\$link\" \"\$target\") || status=1")
                appendLine("    fi")
                appendLine("  else")
                appendLine("    rm -f \"\$target\" || status=1")
                appendLine("  fi")
                appendLine("done")
                appendLine("[ \"\$status\" -eq 0 ] || exit 1")
            }
            appendLine("for name in ${configNames.joinToString(" ")}; do")
            appendLine("  rm -f \"\$backup/\$name\" \"\$backup/.restore-\$name\" || exit 1")
            appendLine("done")
            appendLine("if [ -d \"\$backup\" ]; then rmdir \"\$backup\"; fi")
        }
        val step = exec(if (restore) "恢复原配置" else "清理配置备份", script)
        return FileOpResult(step.ok, listOf(step), if (step.ok) "" else backup.backupDir)
    }

    fun writeAtomic(
        target: String,
        content: String,
        finalMode: Int = ConfigSchema.LOCK_MODE,
        owner: String = "root:root",
    ): FileOpResult {
        val steps = mutableListOf<OpStep>()
        val dir = target.substringBeforeLast('/')
        val tmp = "$target.tmp-${UUID.randomUUID()}"

        val mkdir = exec("检查目录", "test -d ${Shell.quote(dir)}")
        steps += mkdir
        if (!mkdir.ok) return FileOpResult(false, steps, "无法创建配置文件")

        val existing = probe(target)
        val contextRef = if (existing.exists) target else "$dir/${ConfigSchema.FILE_GAME_USER}"

        val encoded = Base64.encodeToString(content.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
        // 按四字符对齐的块传输文本，避免超过 shell 的单参数长度上限。
        val chunks = encoded.chunked(24_000)
        var write: OpStep
        if (chunks.isEmpty()) {
            write = exec("写入文件", "printf '' > ${Shell.quote(tmp)}", timeoutMs = 25_000)
        } else {
            chunks.forEachIndexed { index, chunk ->
                val redirect = if (index == 0) ">" else ">>"
                val step = exec(
                    "写入临时文件",
                    "printf '%s' '$chunk' | base64 -d $redirect ${Shell.quote(tmp)}",
                    timeoutMs = 25_000,
                )
                steps += step
                if (!step.ok) {
                    exec("清理文件", "rm -f ${Shell.quote(tmp)}")
                    return FileOpResult(false, steps, "写入文件失败")
                }
            }
            write = steps.last()
        }
        if (chunks.isEmpty()) steps += write
        if (!write.ok) {
            exec("清理临时文件", "rm -f ${Shell.quote(tmp)}")
            return FileOpResult(false, steps, "写入临时文件失败")
        }

        // 必须在 rename 之前复制上下文，否则目标已被覆盖，参考对象消失。
        // 部分 ROM 的 toybox 不支持 --reference，失败后由同目录 mv 继承父目录上下文兜底。
        val chcon = exec(
            "复制 SELinux 上下文",
            "chcon --reference=${Shell.quote(contextRef)} ${Shell.quote(tmp)} 2>/dev/null || " +
                "chcon \$(stat -c %C ${Shell.quote(contextRef)} 2>/dev/null) ${Shell.quote(tmp)} 2>/dev/null || true",
        )
        steps += chcon

        val chown = exec("修改属主", "chown $owner ${Shell.quote(tmp)}")
        val chmod = exec("设置只读权限", "chmod $finalMode ${Shell.quote(tmp)}")
        steps += listOf(chown, chmod)
        if (!chown.ok || !chmod.ok) {
            exec("清理临时文件", "rm -f ${Shell.quote(tmp)}")
            return FileOpResult(false, steps, "无法锁定临时配置")
        }

        val sync = exec("落盘", "sync")
        steps += sync
        if (!sync.ok) {
            exec("清理临时文件", "rm -f ${Shell.quote(tmp)}")
            return FileOpResult(false, steps, "无法落盘")
        }

        val move = exec("替换", "mv -f ${Shell.quote(tmp)} ${Shell.quote(target)}")
        steps += move
        if (!move.ok) {
            exec("清理临时文件", "rm -f ${Shell.quote(tmp)}")
            return FileOpResult(false, steps, "替换失败，配置文件可能被占用")
        }
        return FileOpResult(true, steps, "已写入")
    }

    fun lock(path: String): FileOpResult {
        val quoted = Shell.quote(path)
        val steps = listOf(
            exec("修改属主", "chown root:root $quoted"),
            exec("设置只读权限", "chmod ${ConfigSchema.LOCK_MODE} $quoted"),
        )
        return FileOpResult(steps.all { it.ok }, steps, if (steps.all { it.ok }) "已锁定" else "锁定失败")
    }

    fun unlock(path: String, uid: Int): FileOpResult {
        val quoted = Shell.quote(path)
        val steps = listOf(
            exec("恢复属主", "chown $uid:$uid $quoted"),
            exec("恢复权限", "chmod 600 $quoted"),
        )
        return FileOpResult(steps.all { it.ok }, steps, if (steps.all { it.ok }) "已解锁" else "解锁失败")
    }

    fun chownTo(path: String, uid: Int): FileOpResult {
        val step = exec("恢复属主", "chown $uid:$uid ${Shell.quote(path)}")
        return FileOpResult(step.ok, listOf(step))
    }

    /** Only unlink top-level INIs. Never follow links through a game-writable directory. */
    internal fun clearNteIni(base: String): FileOpResult {
        val script = """
            cd ${Shell.quote(base)} || exit 31
            for part in files UnrealGame HT HT Saved Config Android; do
                [ ! -L "./${'$'}part" ] && cd "./${'$'}part" || exit 32
            done
            find . -maxdepth 1 -type f -iname '*.ini' -exec rm -f {} + || exit 33
            left=${'$'}(find . -maxdepth 1 -type f -iname '*.ini' -print) || exit 34
            [ -z "${'$'}left" ] || exit 35
        """.trimIndent()
        val step = exec("清除异常配置", script, timeoutMs = 25_000)
        return FileOpResult(step.ok && step.stderr.isBlank(), listOf(step))
    }

    fun clearDir(dir: String): FileOpResult {
        val quoted = Shell.quote(dir)
        val step = exec(
            "清空配置目录",
            "if [ -d $quoted ]; then cd $quoted && find . -mindepth 1 -maxdepth 1 -exec rm -rf {} + 2>&1; fi",
            timeoutMs = 25_000,
        )
        val stderr = step.stderr.trim()
        return FileOpResult(
            step.ok && stderr.isEmpty(),
            listOf(step),
            when {
                !step.ok -> "清空失败"
                stderr.isNotEmpty() -> stderr
                else -> "已清空"
            },
        )
    }

    fun listFiles(dir: String): List<String> {
        val result = runFileCommand(
            "if [ -d ${Shell.quote(dir)} ]; then ls -1A ${Shell.quote(dir)} 2>/dev/null; fi",
            timeoutMs = 20_000,
        )
        return result.stdout.lines().map { it.trim() }.filter { it.isNotEmpty() }
    }

    /**
     * 目录结构与配置文件位置诊断。仅在预期目录不存在时调用，
     * 用于确认真实路径（不同版本/渠道的 UnrealGame 层级可能不同）。
     */
    fun diagnose(packageName: String): List<String> {
        val script = buildString {
            appendLine("echo '@@COUNT'")
            appendLine("ls /data/user/0 2>/dev/null | wc -l")
            appendLine("echo '@@PKG_LIST_0'")
            appendLine("ls /data/user/0 2>/dev/null | grep -iE 'hottagames|iwplay|yh\\.' | head -10")
            appendLine("echo '@@PKG_LIST_999'")
            appendLine("ls /data/user/999 2>/dev/null | grep -iE 'hottagames|iwplay|yh\\.' | head -10")
            appendLine("echo '@@FIND_UG'")
            appendLine("find /data/user -maxdepth 6 -type d -name 'UnrealGame' 2>/dev/null | head -10")
            appendLine("echo '@@FIND_INI'")
            appendLine("find /data/user -maxdepth 9 -name 'GameUserSettings.ini' 2>/dev/null | head -10")
            appendLine("echo '@@PKGINFO'")
            appendLine("dumpsys package $packageName 2>/dev/null | grep -E 'userId=|versionName=' | head -4")
        }
        val result = runFileCommand(script, timeoutMs = 60_000)
        val merged = (result.stdout + "\n" + result.stderr)
        return merged.lines().map { it.trim() }.filter { it.isNotEmpty() }
    }

    private fun exec(name: String, command: String, timeoutMs: Long = 20_000): OpStep {
        val result = runFileCommand(command, timeoutMs)
        return OpStep(
            name = name,
            command = command,
            code = if (result.timedOut) -2 else result.code,
            stderr = if (result.timedOut) "timeout" else result.stderr.trim(),
            durationMs = result.durationMs,
        )
    }

    private fun permissionToMode(permission: String): String {
        if (permission.length < 10) return ""
        val bits = intArrayOf(400, 200, 100, 40, 20, 10, 4, 2, 1)
        var mode = 0
        for (i in 0 until 9) {
            val c = permission[i + 1]
            if (c != '-') mode += bits[i]
        }
        return mode.toString()
    }
}
