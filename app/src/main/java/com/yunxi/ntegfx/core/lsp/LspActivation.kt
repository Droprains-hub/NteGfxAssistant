package com.yunxi.ntegfx.core.lsp

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.os.Process
import com.yunxi.ntegfx.core.log.Logx
import com.yunxi.ntegfx.core.root.Shell
import io.github.libxposed.service.XposedService
import java.io.File
import java.nio.file.Files

/** libxposed is authoritative. Both frameworks can use the same /data/adb/lspd directory. */
internal object LspActivation {
    private val modules = listOf("zygisk_vector", "zygisk_lsposed", "lsposed", "riru_lsposed")
    private val databases = (listOf("/data/adb/lspd") + modules.map { "/data/adb/modules/$it" })
        .map { "$it/config/modules_config.db" }

    data class State(
        val framework: XposedFramework? = null,
        val authorized: Boolean? = null,
        val service: XposedService? = null,
    ) {
        val label get() = framework?.title ?: "Xposed"
        val active get() = authorized == true
    }

    internal fun managerPresent(context: Context) =
        XposedServices.bound.value.isNotEmpty() || XposedFramework.entries.any { framework ->
            runCatching { context.packageManager.getPackageInfo(framework.manager, 0) }.isSuccess
        }

    fun active(context: Context, pkg: String): Boolean =
        runCatching { detect(context, pkg, root = true).active }.getOrDefault(false)

    fun detect(context: Context, pkg: String, root: Boolean): State {
        val live = XposedServices.query(pkg)
        val state = State(XposedFramework.fromName(live?.name), live?.scoped, live?.service)
        if (state.authorized != null || !root) return state

        // Never identify a running framework by a manager APK, shared path or database schema.
        val probe = Shell.runPlain(buildString {
            for (id in modules) {
                val dir = "/data/adb/modules/$id"
                appendLine("if [ -f $dir/module.prop ]; then")
                appendLine("  if [ -e $dir/disable ] || [ -e $dir/remove ]; then echo disabled; else grep -m1 '^id=' $dir/module.prop; fi")
                appendLine("fi")
            }
            for (db in databases) appendLine("if [ -f $db ]; then echo $db; fi")
        }, 4_000L)
        if (!probe.ok) return state
        val lines = probe.stdout.lines()
        val installed = lines.filter { it.startsWith("id=") }
            .mapNotNull { XposedFramework.fromModule(it.substringAfter('=').trim()) }.distinct()
        // Uninstalling a framework can leave its shared database in place.
        if (live == null && installed.isEmpty()) {
            return if ("disabled" in lines) State(authorized = false) else state
        }
        if (installed.size > 1 || (live != null && installed.isNotEmpty() && state.framework !in installed)) {
            return state
        }
        val framework = if (live == null) installed.singleOrNull() else state.framework
        val user = Process.myUid() / 100_000
        val db = databases.firstOrNull { it in lines }
        val granted = db?.let { readDb(context, it, pkg, user) }
            ?: if (live == null && framework != null && heartbeat(pkg, user)) true else null
        return state.copy(framework = framework, authorized = granted)
    }

    /** Snapshot the database and WAL in private storage. SQLite rebuilds the shared-memory index. */
    private fun readDb(context: Context, path: String, pkg: String, user: Int): Boolean? = runCatching {
        val dir = Files.createTempDirectory(context.cacheDir.toPath(), "lsp-probe-").toFile()
        try {
            val main = File(dir, "modules_config.db")
            for (suffix in listOf("", "-wal")) {
                val source = Shell.quote(path + suffix)
                val file = File(dir, main.name + suffix)
                val copy = Shell.runToFile("if [ -f $source ]; then cat $source; fi", file, 4_000L)
                if (!copy.ok) return@runCatching null
                if (file.length() == 0L) file.delete()
            }
            if (!main.isFile) return@runCatching null
            SQLiteDatabase.openDatabase(main.path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
                val perUser = db.rawQuery(
                    "SELECT 1 FROM sqlite_master WHERE type='table' AND name='modules_state'", null,
                ).use { it.moveToFirst() }
                val args = arrayOf(context.packageName, pkg, user.toString())
                db.rawQuery(if (perUser) PER_USER_SCOPE else MODULE_SCOPE, args).use { it.moveToFirst() }
            }
        } finally {
            dir.deleteRecursively()
        }
    }.onFailure {
        Logx.w(Logx.Module.ROOT, "Xposed 数据库读取失败", it.message ?: it.javaClass.simpleName)
    }.getOrNull()

    // LSPosed 2.x stores enablement per user. Vector joins the module and scope through mid.
    private const val PER_USER_SCOPE = """
        SELECT 1 FROM modules_state m JOIN scope s
        ON s.module_pkg_name=m.module_pkg_name AND s.user_id=m.user_id
        WHERE m.enabled!=0 AND m.module_pkg_name=? AND s.app_pkg_name=? AND s.user_id=? LIMIT 1
    """
    private const val MODULE_SCOPE = """
        SELECT 1 FROM modules m JOIN scope s ON s.mid=m.mid
        WHERE m.enabled!=0 AND m.module_pkg_name=? AND s.app_pkg_name=? AND s.user_id=? LIMIT 1
    """

    private fun heartbeat(pkg: String, user: Int): Boolean {
        val path = Shell.quote("/data/user/$user/$pkg/files/ntegfx/module.txt")
        val result = Shell.run("cat $path 2>/dev/null && pidof ${Shell.quote(pkg)}", 4_000L)
        if (!result.ok) return false
        val lines = result.stdout.trim().lines()
        if ("pkg=$pkg" !in lines) return false
        val pid = lines.firstOrNull { it.startsWith("pid=") }?.substringAfter('=')
        if (pid != null) return pid in lines.last().split(' ')
        val time = lines.firstOrNull { it.startsWith("ts=") }?.substringAfter('=')?.toLongOrNull()
        return time != null && System.currentTimeMillis() - time in 0..8_000L
    }
}
