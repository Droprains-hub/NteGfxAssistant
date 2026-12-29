package com.yunxi.ntegfx.core.lsp

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.os.Process
import com.yunxi.ntegfx.core.log.Logx
import com.yunxi.ntegfx.core.root.Shell
import io.github.libxposed.service.XposedService
import java.io.File
import java.nio.file.Files

internal object LspActivation {
    private val databases = (listOf("/data/adb/lspd") + LspFramework.moduleIds.map { "/data/adb/modules/$it" })
        .map { "$it/config/modules_config.db" }

    data class State(
        val authorized: Boolean? = null,
        val service: XposedService? = null,
        val vectorDetected: Boolean = false,
    ) {
        val active get() = authorized == true && !vectorDetected
    }

    fun managerPresent(context: Context) = XposedServices.query()?.let { it.service != null }
        ?: runCatching { context.packageManager.getPackageInfo(LspFramework.MANAGER, 0) }.isSuccess

    /** For root-only control files and diagnostics, without consulting old scope records. */
    fun present(): Boolean {
        XposedServices.query()?.let { return it.service != null }
        val result = Shell.runPlain(LspFramework.moduleProbe, 4_000L)
        return result.ok && LspFramework.enabledModule(result.stdout.lines()) in LspFramework.moduleIds
    }

    fun active(context: Context, pkg: String): Boolean =
        runCatching { detect(context, pkg, root = true).active }.getOrDefault(false)

    fun detect(context: Context, pkg: String?, root: Boolean): State {
        // A live provider always takes precedence over files left by a previous installation.
        XposedServices.query(pkg)?.let { live ->
            return State(if (live.vectorDetected) false else live.scoped, live.service, live.vectorDetected)
        }
        if (!root) return State()
        val probe = Shell.runPlain(buildString {
            append(LspFramework.moduleProbe)
            for (db in databases) appendLine("if [ -f $db ]; then echo $db; fi")
        }, 4_000L)
        if (!probe.ok) return State()
        val lines = probe.stdout.lines()
        when (LspFramework.enabledModule(lines)) {
            LspFramework.VECTOR_ID -> return State(authorized = false, vectorDetected = true)
            null -> return State()
        }
        if (pkg == null) return State()
        val user = Process.myUid() / 100_000
        val db = databases.firstOrNull { it in lines } ?: return State()
        return State(authorized = readDb(context, db, pkg, user))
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
                val args = arrayOf(context.packageName, pkg, user.toString())
                db.rawQuery(PER_USER_SCOPE, args).use { it.moveToFirst() }
            }
        } finally {
            dir.deleteRecursively()
        }
    }.onFailure {
        Logx.w(Logx.Module.ROOT, "LSPosed 数据库读取失败", it.message ?: it.javaClass.simpleName)
    }.getOrNull()

    // LSPosed 2.x stores enablement per user.
    private const val PER_USER_SCOPE = """
        SELECT 1 FROM modules_state m JOIN scope s
        ON s.module_pkg_name=m.module_pkg_name AND s.user_id=m.user_id
        WHERE m.enabled!=0 AND m.module_pkg_name=? AND s.app_pkg_name=? AND s.user_id=? LIMIT 1
    """
}
