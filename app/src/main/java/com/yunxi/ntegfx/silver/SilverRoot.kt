package com.yunxi.ntegfx.silver

import com.yunxi.ntegfx.core.root.Shell
import com.yunxi.ntegfx.core.root.ShellResult

/**
 * 白银之城的特权通道：只走本机 su，不依赖 Shizuku，失败时也不静默回退。
 * 交给界面判断 [authorized] 的结果，未授权就停止读写并提示，避免误以为已经改到游戏配置。
 */
internal object SilverRoot {

    /** 本应用是否真的拿到了 uid 0，而不是仅仅“Shizuku 已连接”。 */
    fun authorized(): Boolean {
        val probe = Shell.run("id -u", 15_000L)
        return probe.ok && probe.stdout.trim() == "0"
    }

    fun execute(command: String, stdin: String? = null, timeoutSeconds: Int = 15): ShellResult =
        Shell.runWithInput(command, stdin?.toByteArray(), timeoutSeconds * 1000L)
}
