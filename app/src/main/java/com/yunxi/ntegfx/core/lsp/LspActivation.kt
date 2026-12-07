package com.yunxi.ntegfx.core.lsp

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import com.yunxi.ntegfx.core.log.Logx
import com.yunxi.ntegfx.core.root.Shell
import java.io.File

/**
 * LSPosed 是否已经真正接管本模块。
 *
 * 不同设备/不同 LSPosed 版本的落盘位置不一样，按可靠性从高到低探测：
 *  1. LSPosed 的 `modules_config.db`：`modules_state.enabled` + `scope` 表同时满足
 *     「模块启用」和「作用域包含目标包」，这是 manager 自己用的数据，最准确；
 *  2. 模块在游戏进程里写的 `files/ntegfx/module.txt` 心跳：模块至少被注入过一次，
 *     适合数据库路径不同、旧版 LSPosed 或非 Zygisk 版兜底；
 *  3. `/data/adb/lspd` 或 LSPosed Manager 只用于判断「装没装 LSPosed」，不能单独算已授权。
 *
 * 数据库是 root 600，App 自己读不了，所以先 root `cat` 到 cache 再用 SQLite 打开。
 * WAL 文件也要一起复制，否则刚改完的 enabled/scope 可能还没落进主库。
 */
object LspActivation {

    private val DB_CANDIDATES = listOf(
        "/data/adb/lspd/config/modules_config.db",
        "/data/adb/modules/zygisk_lsposed/config/modules_config.db",
        "/data/adb/modules/lsposed/config/modules_config.db",
        "/data/adb/modules/riru_lsposed/config/modules_config.db",
    )

    data class State(
        val installed: Boolean = false,
        val enabled: Boolean = false,
        val scoped: Boolean = false,
        val injected: Boolean = false,
        val viaDb: Boolean = false,
    ) {
        val active: Boolean
            get() = if (viaDb) installed && enabled && scoped else installed && injected
    }

    fun active(context: Context, pkg: String): Boolean =
        runCatching { detect(context, pkg).active }.getOrDefault(false)

    fun detect(context: Context, pkg: String): State {
        val lspdPresent = Shell.runPlain("ls -d /data/adb/lspd 2>/dev/null", 4_000L)
            .stdout.trim().isNotBlank()
        val managerPresent = runCatching {
            context.packageManager.getPackageInfo("org.lsposed.manager", 0)
        }.isSuccess
        val injected = heartbeat(pkg)

        val dbPath = DB_CANDIDATES.firstOrNull { path ->
            Shell.runPlain("test -f $path && echo ok", 3_000L).stdout.contains("ok")
        }

        if (dbPath != null) {
            readDb(context, dbPath, pkg)?.let { state ->
                Logx.d(
                    Logx.Module.ROOT,
                    "LSP 授权探测",
                    "db=$dbPath enabled=${state.enabled} scoped=${state.scoped} injected=$injected",
                )
                return state.copy(injected = injected)
            }
        }

        val installed = lspdPresent || managerPresent || dbPath != null
        Logx.d(
            Logx.Module.ROOT,
            "LSP 授权探测（心跳兜底）",
            "installed=$installed injected=$injected db=${dbPath ?: "none"}",
        )
        return State(installed = installed, injected = injected)
    }

    /** 复制数据库（含 WAL/SHM）到 cache 后查询；失败返回 null 交给心跳兜底。 */
    @Synchronized
    private fun readDb(context: Context, dbPath: String, pkg: String): State? {
        val dir = File(context.cacheDir, "lsp_probe")
        return runCatching {
            dir.deleteRecursively()
            dir.mkdirs()
            val main = File(dir, "modules_config.db")
            val copy = Shell.runToFile("cat $dbPath", main, 8_000L)
            if (!copy.ok || main.length() == 0L) return@runCatching null
            Shell.runToFile("cat $dbPath-wal 2>/dev/null", File(dir, "modules_config.db-wal"), 8_000L)
            Shell.runToFile("cat $dbPath-shm 2>/dev/null", File(dir, "modules_config.db-shm"), 8_000L)

            val db = SQLiteDatabase.openDatabase(main.path, null, SQLiteDatabase.OPEN_READWRITE)
            try {
                var enabled = false
                db.rawQuery(
                    "select enabled from modules_state where module_pkg_name=? and user_id=0",
                    arrayOf(context.packageName),
                ).use { c ->
                    if (c.moveToFirst()) enabled = c.getInt(0) != 0
                }
                var scoped = false
                db.rawQuery(
                    "select 1 from scope where module_pkg_name=? and app_pkg_name=? and user_id=0 limit 1",
                    arrayOf(context.packageName, pkg),
                ).use { c -> scoped = c.moveToFirst() }
                State(
                    installed = true,
                    enabled = enabled,
                    scoped = scoped,
                    injected = false,
                    viaDb = true,
                )
            } finally {
                db.close()
            }
        }.onFailure {
            Logx.w(Logx.Module.ROOT, "LSP 数据库读取失败", it.message ?: it.javaClass.simpleName)
        }.getOrNull().also { runCatching { dir.deleteRecursively() } }
    }

    /** 模块在游戏进程里写的心跳；只作为数据库读不到时的兜底。 */
    private fun heartbeat(pkg: String): Boolean {
        val text = Shell.run(
            "cat /data/user/0/$pkg/files/ntegfx/module.txt 2>/dev/null",
            5_000L,
        ).stdout
        return text.lineSequence().any { it.trim() == "pkg=$pkg" }
    }
}
