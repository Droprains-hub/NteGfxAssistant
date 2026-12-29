package com.yunxi.ntegfx.core

import com.yunxi.ntegfx.core.root.Shell
import com.yunxi.ntegfx.core.root.ShellResult

/**
 * 异环增强开关的落盘与回读。
 *
 * 载荷 libnte_hook.so 在游戏进程里读 /sdcard/Android/data/<pkg>/files/ntegfx_hook/
 * 下的小文件；这里只负责写这些文件并把当前状态读回来给界面用。
 */
object NteEnhance {

    private fun directory(pkg: String): String {
        require(com.yunxi.ntegfx.data.Channel.ofPackage(pkg)?.usesIni == true)
        return "/sdcard/Android/data/$pkg/files/ntegfx_hook"
    }


    data class State(
        val antiFade: Boolean = false,
        val uidOn: Boolean = false,
        val uidDigits: String = "",
    ) {
        /** 任一功能开启就需要让模块加载载荷。 */
        val payloadEnabled: Boolean get() = antiFade || uidOn
    }

    fun read(pkg: String): State {
        val script = buildString {
            append("D=").append(Shell.quote(directory(pkg))).append('\n')
            append("for f in anti_fade uid_on uid_digits; do\n")
            append("  echo \"==\$f\"\n")
            append("  cat \"\$D/\$f\" 2>/dev/null\n")
            append("  echo\n")
            append("done\n")
        }
        val result = Shell.run(script, 8_000L)
        if (!result.ok) return State()
        val values = HashMap<String, String>()
        var current: String? = null
        var builder = StringBuilder()
        for (line in result.stdout.lines()) {
            if (line in setOf("==anti_fade", "==uid_on", "==uid_digits")) {
                current?.let { values[it] = builder.toString().trim() }
                current = line.removePrefix("==").trim()
                builder = StringBuilder()
            } else {
                builder.append(line).append('\n')
            }
        }
        current?.let { values[it] = builder.toString().trim() }
        return State(
            antiFade = values["anti_fade"]?.trim() == "1",
            uidOn = values["uid_on"]?.trim() == "1",
            uidDigits = values["uid_digits"]?.trim().orEmpty(),
        )
    }

    fun frameMenuEnabled(pkg: String) =
        Shell.run("test -f " + Shell.quote(directory(pkg) + "/frame-menu"), 8000L).ok

    fun setFrameMenu(pkg: String, enabled: Boolean): ShellResult {
        val dir = Shell.quote(directory(pkg))
        return Shell.run(if (enabled)
            "mkdir -p $dir && test ! -f $dir/fps && touch $dir/frame-menu && test -f $dir/frame-menu"
        else "rm -f $dir/frame-menu", 8000L)
    }

    fun readFps(pkg: String, saved: Boolean = false): Int? {
        val name = if (saved) "/fps.saved" else "/fps"
        val result = Shell.run("cat " + Shell.quote(directory(pkg) + name), 8_000L)
        return result.stdout.trim().toFloatOrNull()?.toInt()?.takeIf { result.ok && it in 30..240 }
    }

    fun fpsDiagnostic(pkg: String): String {
        val target = readFps(pkg)
        val status = Shell.run("pidof " + Shell.quote(pkg) + " || echo stopped\ncat " +
            Shell.quote(directory(pkg) + "/status.txt"), 8_000L)
        val lines = status.stdout.lines()
        val fields = lines.drop(1).associate { it.substringBefore('=') to it.substringAfter('=', "") }
        val pid = fields["pid"]?.toIntOrNull()
        val current = status.ok && pid != null && pid > 0 && pid.toString() in lines.first().split(' ')
        val runtime = fields["fps_target"]?.toIntOrNull()?.takeIf { current && it in 30..240 }
        val last = fields["fps_last"]?.toFloatOrNull()?.takeIf { runtime != null && it in 30f..240f }
        return "Hook 目标（ntegfx_hook/fps）：" + (target ?: "未读取到") +
            if (current) "；进程目标：" + (runtime ?: "未知") + "；上次写入回读（非实测 FPS）：" + (last ?: "未知")
            else "；无当前游戏进程的有效回读"
    }

    fun pauseFps(pkg: String): ShellResult {
        val dir = Shell.quote(directory(pkg))
        return Shell.run("if [ -f $dir/fps ]; then mv -f $dir/fps $dir/fps.saved; fi", 8_000L)
    }

    fun writeFps(pkg: String, fps: Int): ShellResult {
        val script = buildString {
            append("D=").append(Shell.quote(directory(pkg))).append('\n')
            append("mkdir -p \"\$D\" || exit 90\n")
            append("test ! -f \"\$D/frame-menu\" || exit 92\n")
            append("chmod 0755 \"\$D\" || exit 90\n")
            append("printf '%s' '").append(fps.coerceIn(30, 240)).append("' > \"\$D/fps\" || exit 91\n")
            // 游戏进程是 untrusted_app，读不到 root 建的 0644 文件。
            append("chmod 0666 \"\$D/fps\" 2>/dev/null || true\n")
        }
        return Shell.run(script + "test \"\$(cat \"\$D/fps\")\" = '${fps.coerceIn(30, 240)}'\n", 8_000L)
    }

    fun write(pkg: String, state: State): ShellResult {
        val digits = state.uidDigits.filter { it.isDigit() }
        val script = buildString {
            append("D=").append(Shell.quote(directory(pkg))).append('\n')
            append("mkdir -p \"\$D\" || exit 90\n")
            append("printf '%s' '").append(if (state.payloadEnabled) "1" else "0")
            append("' > \"\$D/enabled\" || exit 91\n")
            append("printf '%s' '").append(if (state.antiFade) "1" else "0")
            append("' > \"\$D/anti_fade\" || exit 91\n")
            append("printf '%s' '").append(if (state.uidOn) "1" else "0")
            append("' > \"\$D/uid_on\" || exit 91\n")
            // 没有已知数字时保留旧文件；载荷会自己找 9-12 位的 UID 文本
            if (digits.isNotEmpty()) {
                append("printf '%s' ").append(Shell.quote(digits))
                append(" > \"\$D/uid_digits\" || exit 91\n")
            }
            append("rm -f \"\$D/diagnose\"\n")
            // 游戏进程是 untrusted_app，root 写出来的 0644 文件它读不到，
            // 不放开权限的话开关会「点了没反应」。
            append("chmod 0666 \"\$D\"/* 2>/dev/null || true\n")
            append("chmod 0777 \"\$D\" 2>/dev/null || true\n")
            append("cat \"\$D/enabled\" \"\$D/anti_fade\" \"\$D/uid_on\"\n")
        }
        return Shell.run(script, 15_000L)
    }
}
