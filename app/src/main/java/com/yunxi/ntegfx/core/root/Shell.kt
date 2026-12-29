package com.yunxi.ntegfx.core.root

import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * 一次 root shell 执行的完整结果。
 * 规格 8.3：所有命令通过 su -c 执行时必须设置超时、捕获 stderr、对路径做引号转义。
 */
data class ShellResult(
    val command: String,
    val code: Int,
    val stdout: String,
    val stderr: String,
    val timedOut: Boolean = false,
    val durationMs: Long = 0L,
) {
    val ok: Boolean get() = !timedOut && code == 0
    val message: String
        get() = when {
            timedOut -> "执行超时"
            code != 0 -> stderr.ifBlank { stdout }.trim().ifBlank { "退出码 $code" }
            else -> stdout.trim()
        }
}

object Shell {

    /**
     * KernelSU / Magisk 的 `su -M` 会把进程切到全局 mount namespace。
     * 部分 ColorOS 版本按应用隔离了 /data/user 的挂载视图，普通 su 只能看到自身目录，
     * 表现为"其他应用的 data 目录不存在"。探测一次并缓存。
     */
    @Volatile
    private var mountMasterSupported: Boolean? = null

    /** 单引号转义，路径含中文、空格、$ 时均安全。 */
    fun quote(value: String): String = "'" + value.replace("'", "'\\''") + "'"

    fun run(command: String, timeoutMs: Long = 10_000L): ShellResult {
        val useMountMaster = supportsMountMaster()
        return execute(command, timeoutMs, useMountMaster)
    }

    /**
     * 与 [run] 相同，但先把 [stdin] 写入子进程标准输入再关闭。
     * 配置写入依赖 `cat > 文件` 从 stdin 读正文，避免命令行长度和转义问题。
     */
    fun runWithInput(command: String, stdin: ByteArray?, timeoutMs: Long = 10_000L): ShellResult {
        val started = System.currentTimeMillis()
        var process: Process? = null
        try {
            val wrapped = "sh -c " + quote(command)
            val argv = if (supportsMountMaster()) {
                arrayOf("su", "-M", "-c", wrapped)
            } else {
                arrayOf("su", "-c", wrapped)
            }
            process = ProcessBuilder(*argv)
                .redirectErrorStream(false)
                .start()

            // 先起读线程再写 stdin，避免子进程输出把管道写满造成死锁。
            // stdout 必须按原始字节取回：配置正文要参与 SHA-256 比对，按行重组会补出
            // 文件本身没有的行尾换行，导致哈希永远对不上。
            val out = ByteArrayOutputStream()
            val err = StringBuilder()
            val outThread = thread(isDaemon = true, name = "su-in-out") {
                runCatching { process.inputStream.use { it.copyTo(out) } }
            }
            val errThread = thread(isDaemon = true, name = "su-in-err") {
                runCatching {
                    process.errorStream.bufferedReader().useLines { lines ->
                        lines.forEach { err.append(it).append('\n') }
                    }
                }
            }

            runCatching {
                process.outputStream.use { output ->
                    if (stdin != null && stdin.isNotEmpty()) output.write(stdin)
                    output.flush()
                }
            }

            val finished = process.waitFor(timeoutMs, TimeUnit.MILLISECONDS)
            if (!finished) {
                process.destroyForcibly()
                outThread.join(500)
                errThread.join(500)
                return ShellResult(
                    command = command,
                    code = -1,
                    stdout = out.toString(Charsets.UTF_8.name()),
                    stderr = err.toString(),
                    timedOut = true,
                    durationMs = System.currentTimeMillis() - started,
                )
            }
            outThread.join(1_000)
            errThread.join(1_000)
            return ShellResult(
                command = command,
                code = process.exitValue(),
                stdout = out.toString(Charsets.UTF_8.name()),
                stderr = err.toString(),
                durationMs = System.currentTimeMillis() - started,
            )
        } catch (t: Throwable) {
            process?.destroyForcibly()
            return ShellResult(
                command = command,
                code = -1,
                stdout = "",
                stderr = t.message ?: t.javaClass.simpleName,
                durationMs = System.currentTimeMillis() - started,
            )
        }
    }

    /** 强制在全局 namespace 下执行，用于跨应用数据目录的诊断。 */
    fun runGlobal(command: String, timeoutMs: Long = 15_000L): ShellResult =
        execute(command, timeoutMs, supportsMountMaster())

    /**
     * 不走 `su -M`。LSPosed 的 lspctl 依赖只有默认 namespace 才可见的 daemon socket，
     * 在 `-M` 下会直接失败，所以 LSP 探测必须用这一条。
     */
    fun runPlain(command: String, timeoutMs: Long = 10_000L): ShellResult =
        execute(command, timeoutMs, useMountMaster = false)

    /**
     * 把命令的 stdout 原样写到文件，用于复制 SQLite 等二进制文件。
     * 不能用 [run]，那条会把 stdout 当 UTF-8 文本拼接，二进制会直接损坏。
     */
    fun runToFile(
        command: String,
        outFile: File,
        timeoutMs: Long = 10_000L,
        useMountMaster: Boolean = false,
    ): ShellResult {
        val started = System.currentTimeMillis()
        var process: Process? = null
        try {
            outFile.parentFile?.mkdirs()
            val wrapped = "sh -c " + quote(command)
            val argv = if (useMountMaster) arrayOf("su", "-M", "-c", wrapped) else arrayOf("su", "-c", wrapped)
            process = ProcessBuilder(*argv)
                .redirectErrorStream(false)
                .start()

            val err = StringBuilder()
            val errThread = thread(isDaemon = true, name = "su-file-err") {
                runCatching {
                    process.errorStream.bufferedReader().useLines { lines ->
                        lines.forEach { err.append(it).append('\n') }
                    }
                }
            }
            outFile.outputStream().use { output ->
                process.inputStream.copyTo(output, bufferSize = 64 * 1024)
            }
            val finished = process.waitFor(timeoutMs, TimeUnit.MILLISECONDS)
            if (!finished) process.destroy()
            errThread.join(400)
            val code = runCatching { process.exitValue() }.getOrDefault(-1)
            return ShellResult(
                command = command,
                code = if (finished) code else -1,
                stdout = "",
                stderr = err.toString(),
                timedOut = !finished,
                durationMs = System.currentTimeMillis() - started,
            )
        } catch (t: Throwable) {
            runCatching { process?.destroy() }
            return ShellResult(
                command = command,
                code = -1,
                stdout = "",
                stderr = t.message ?: t.javaClass.simpleName,
                durationMs = System.currentTimeMillis() - started,
            )
        }
    }

    internal fun supportsMountMaster(): Boolean {
        mountMasterSupported?.let { return it }
        val probe = execute("id", 15_000L, useMountMaster = true)
        val supported = !probe.timedOut && probe.code == 0 && probe.stdout.contains("uid=0")
        mountMasterSupported = supported
        return supported
    }

    internal fun execute(command: String, timeoutMs: Long, useMountMaster: Boolean): ShellResult {
        val started = System.currentTimeMillis()
        var process: Process? = null
        try {
            // 显式套一层 sh -c：部分 ROM 的 su 只 exec 单个命令而不启动 shell，
            // 直接传脚本会导致 if/for 静默失败，表现为"文件不存在"。
            val wrapped = "sh -c " + quote(command)
            val argv = if (useMountMaster) arrayOf("su", "-M", "-c", wrapped) else arrayOf("su", "-c", wrapped)
            process = ProcessBuilder(*argv)
                .redirectErrorStream(false)
                .start()

            val out = StringBuilder()
            val err = StringBuilder()
            val outThread = thread(isDaemon = true, name = "su-out") {
                runCatching {
                    process.inputStream.bufferedReader().useLines { lines ->
                        lines.forEach { out.append(it).append('\n') }
                    }
                }
            }
            val errThread = thread(isDaemon = true, name = "su-err") {
                runCatching {
                    process.errorStream.bufferedReader().useLines { lines ->
                        lines.forEach { err.append(it).append('\n') }
                    }
                }
            }

            val finished = process.waitFor(timeoutMs, TimeUnit.MILLISECONDS)
            if (!finished) {
                process.destroyForcibly()
                outThread.join(500)
                errThread.join(500)
                return ShellResult(
                    command = command,
                    code = -1,
                    stdout = out.toString(),
                    stderr = err.toString(),
                    timedOut = true,
                    durationMs = System.currentTimeMillis() - started,
                )
            }
            outThread.join(1_000)
            errThread.join(1_000)
            return ShellResult(
                command = command,
                code = process.exitValue(),
                stdout = out.toString(),
                stderr = err.toString(),
                durationMs = System.currentTimeMillis() - started,
            )
        } catch (t: Throwable) {
            process?.destroyForcibly()
            return ShellResult(
                command = command,
                code = -1,
                stdout = "",
                stderr = t.message ?: t.javaClass.simpleName,
                durationMs = System.currentTimeMillis() - started,
            )
        }
    }

    /** 不经 root，直接读取本应用可访问的文件（用于日志、偏好等私有目录）。 */
    fun readLocal(file: File): String = runCatching {
        if (file.exists() && file.length() <= MAX_TEXT_BYTES) file.readText() else ""
    }.getOrDefault("")

    /**
     * 二进制流式执行：把子进程 stdout 按块交给 [onChunk]，回调返回 false 可提前终止。
     *
     * 用于在设备上扫描几百 MB 的 `.so`（ANF 特征码定位），文本方式读不了。
     * 不把内容累积到内存，避免 260MB 撑爆堆。
     */
    fun runBinary(command: String, timeoutMs: Long, onChunk: (ByteArray, Int) -> Boolean): Boolean {
        var process: Process? = null
        try {
            val wrapped = "sh -c " + quote(command)
            val argv = if (supportsMountMaster()) {
                arrayOf("su", "-M", "-c", wrapped)
            } else {
                arrayOf("su", "-c", wrapped)
            }
            val proc = ProcessBuilder(*argv).redirectErrorStream(false).start()
            process = proc

            // stderr 必须排空，否则管道写满会把子进程卡死
            val errDrain = thread(isDaemon = true, name = "su-bin-err") {
                runCatching { proc.errorStream.use { it.readBytes() } }
            }
            val reader = thread(isDaemon = true, name = "su-bin-out") {
                runCatching {
                    proc.inputStream.use { input ->
                        val buf = ByteArray(1 shl 20)
                        while (true) {
                            val n = input.read(buf)
                            if (n <= 0) break
                            if (!onChunk(buf, n)) {
                                // 调用方已经拿到结果，不用再读剩下的字节
                                proc.destroyForcibly()
                                break
                            }
                        }
                    }
                }
            }

            val finished = proc.waitFor(timeoutMs, TimeUnit.MILLISECONDS)
            if (!finished) {
                proc.destroyForcibly()
                reader.join(1_000)
                errDrain.join(500)
                return false
            }
            reader.join(2_000)
            errDrain.join(500)
            return true
        } catch (t: Throwable) {
            process?.destroyForcibly()
            return false
        }
    }

    const val MAX_TEXT_BYTES = 4L * 1024 * 1024
}
