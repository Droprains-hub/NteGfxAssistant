package com.yunxi.ntegfx.core.lsp

import android.content.Context
import com.yunxi.ntegfx.core.log.Logx
import com.yunxi.ntegfx.core.root.Shell

/**
 * LSPosed 注入状态探测。
 *
 * 模块注入游戏进程后，每 1 秒往游戏私有目录写一份心跳
 * （蓝色星原 `azur120.txt`、星布谷地 `petit120.txt`）；本应用用 root 读这份文件。
 *
 * 注意：游戏退到后台后进程会被系统冻结，心跳随之停止更新，但目标帧率仍然写在该进程里。
 * 所以「是否注入」不能只看心跳新不新鲜，而是看：心跳里的 pid == 当前游戏 pid，且 value == target。
 * [heartbeatFresh] 只表示模块线程此刻是否还在跑。
 */
object LspStatus {

    private const val FRESH_MS = 8_000L

    private fun heartbeatPath(pkg: String, name: String) = "/data/user/0/$pkg/files/ntegfx/$name"

    data class Snapshot(
        val lsposedPresent: Boolean,
        val injected: Boolean,
        val heartbeatFresh: Boolean,
        val gamePid: Int? = null,
        val heartbeatPid: Int? = null,
        val lastSeenAt: Long? = null,
        val value: Int? = null,
        /** notify 的 s_LastTargetFrameRate 缓存；正常生效时应为 target。 */
        val cached: Int? = null,
        /** 模块当前目标帧率。 */
        val target: Int? = null,
        val effectiveTarget: Int? = null,
        /** setter 或 none。旧版心跳可能仍包含 direct。 */
        val method: String? = null,
        /** 游戏 libunity.so 大小，用于识别未适配构建。 */
        val libSize: Long? = null,
        /** 屏幕支持的最高刷新率。 */
        val maxHz: Float? = null,
        /** 当前屏幕刷新率。 */
        val hz: Float? = null,
        /** 模块写下的错误码：unsupported_build / engine_not_ready / no_lib / bad_value / disabled … */
        val error: String? = null,
        val mode: Int? = null,
        /** 渲染分辨率增强开关是否打开。 */
        val resEnabled: Boolean? = null,
        /** 设备原生横屏尺寸，例如 2880x1800。 */
        val resScreen: String? = null,
        /** Unity 当前 Screen.width/height，例如 2304x1440。 */
        val resCurrent: String? = null,
        /** 最近一次 Screen.SetResolution 是否调用成功。 */
        val resCall: Boolean? = null,
    ) {
        fun capApplied(fps: Int): Boolean {
            val appliedTarget = effectiveTarget ?: target
            return injected && error == null && method == "setter" && target == fps &&
                value == appliedTarget && cached == appliedTarget
        }
    }

    fun probe(
        context: Context,
        pkg: String,
        gamePid: Int?,
        heartbeat: String = "azur120.txt",
        defaultTarget: Int = 120,
    ): Snapshot {
        val lspDir = Shell.run("ls -d /data/adb/lspd 2>/dev/null", 6_000L).stdout.trim()
        val managerInstalled = runCatching {
            context.packageManager.getPackageInfo("org.lsposed.manager", 0)
        }.isSuccess
        val lsposed = lspDir.isNotBlank() || managerInstalled

        val text = Shell.run("cat ${heartbeatPath(pkg, heartbeat)} 2>/dev/null", 6_000L).stdout
        val fields = text.lineSequence()
            .mapNotNull { line ->
                val index = line.indexOf('=')
                if (index <= 0) null else line.substring(0, index).trim() to line.substring(index + 1).trim()
            }
            .toMap()

        val seenAt = fields["ts"]?.toLongOrNull()
        val fresh = seenAt != null && System.currentTimeMillis() - seenAt in 0..FRESH_MS
        val heartbeatPid = fields["pid"]?.toIntOrNull()
        val value = fields["value"]?.toIntOrNull()
        val target = fields["target"]?.toIntOrNull() ?: defaultTarget
        // 进程被冻结时心跳会过期，但 pid 仍是同一个游戏进程；是否已经改成目标帧率由 value/cached 判断。
        val injected = gamePid != null && heartbeatPid == gamePid && fields["pkg"] == pkg
        Logx.d(
            Logx.Module.ROOT,
            "LSP 状态",
            "gamePid=$gamePid hbPid=$heartbeatPid value=$value target=$target cached=${fields["cached"]} " +
                "mode=${fields["mode"]} method=${fields["method"]} maxhz=${fields["maxhz"]} hz=${fields["hz"]} error=${fields["error"]} fresh=$fresh",
        )
        return Snapshot(
            lsposedPresent = lsposed,
            injected = injected,
            heartbeatFresh = fresh,
            gamePid = gamePid,
            heartbeatPid = heartbeatPid,
            lastSeenAt = seenAt?.takeIf { it > 0 },
            value = value,
            cached = fields["cached"]?.toIntOrNull(),
            target = target,
            effectiveTarget = fields["effective"]?.toIntOrNull(),
            method = fields["method"]?.takeIf { it.isNotBlank() },
            libSize = fields["libsize"]?.toLongOrNull(),
            maxHz = fields["maxhz"]?.toFloatOrNull(),
            hz = fields["hz"]?.toFloatOrNull(),
            error = fields["error"]?.takeIf { it.isNotBlank() },
            mode = fields["mode"]?.toIntOrNull(),
            resEnabled = fields["res"]?.let { it == "on" },
            resScreen = fields["resscreen"]?.takeIf { it.contains('x') },
            resCurrent = fields["rescur"]?.takeIf { it.contains('x') && !it.startsWith("-1") },
            resCall = fields["rescall"]?.let { it == "1" },
        )
    }
}
