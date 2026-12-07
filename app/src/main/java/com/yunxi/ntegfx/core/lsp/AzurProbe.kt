package com.yunxi.ntegfx.core.lsp

import com.yunxi.ntegfx.core.root.Shell

/**
 * 蓝色星原进程探测。
 *
 * 三个区服包名不同（官服 / B服 / 台服），所以这里所有函数都显式接收包名。
 */
object AzurProbe {

    /** 游戏主进程 pid；没运行返回 null。 */
    fun pid(pkg: String): Int? {
        val result = Shell.run("pidof $pkg 2>/dev/null", 5_000L)
        return result.stdout.trim().split(Regex("\\s+")).firstOrNull()?.toIntOrNull()
    }
}
