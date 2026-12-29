package com.yunxi.ntegfx.core

import com.yunxi.ntegfx.core.root.FileOpResult
import com.yunxi.ntegfx.core.root.RootFileOperator
import com.yunxi.ntegfx.core.root.ShellResult
import com.yunxi.ntegfx.data.Channel
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class GameFilePreparationTest {
    @get:Rule val temp = TemporaryFolder()
    private val ops = RootFileOperator()
    private val pkg = Channel.OFFICIAL.pkg

    @Test fun invalidTargetsNeverReachShell() {
        for ((name, uid) in listOf(".." to 10332, pkg to 110332, pkg to 0)) {
            val result = ops.prepareGameFiles(name, uid, true, false) { error("unexpected shell") }
            assertFalse(result.success)
            assertTrue(result.message.isNotBlank())
        }
    }

    @Test fun failuresRetainDiagnosticsWithoutShowingRawShellOutput() {
        fun failure(code: Int, error: String, timeout: Boolean = false) =
            ops.prepareGameFiles(pkg, 10332, true, false) { ShellResult(it, code, "", error, timeout) }

        val error = "prepare=40 path=/private/Saved/VulkanPSO.cache.test"
        val result = failure(40, error)
        assertEquals(error, result.failedStep()?.stderr)
        assertTrue(result.message.contains("缓存"))
        assertFalse(result.message.contains("/private"))
        assertTrue(failure(37, "No space left on device").message.contains("空间不足"))
        assertTrue(failure(37, "Read-only file system").message.contains("只读"))
        assertTrue(failure(-1, "", true).message.contains("超时"))
        assertTrue(failure(RootFileOperator.GAME_RUNNING, "").message.contains("退出游戏"))
    }

    // 在临时目录运行实际脚本，用模拟 stat 区分属主和属组，不需要 su。
    private fun prepare(mode: String, create: Boolean = true): FileOpResult {
        val shell = if (File.separatorChar == '/') "sh" else "sh.exe"
        assumeTrue(System.getenv("PATH").orEmpty().split(File.pathSeparator).any { File(it, shell).isFile })
        return ops.prepareGameFiles(pkg, 10332, create, false) { script ->
            // The update probe uses absolute paths for both the installed and incoming files.
            val local = script.replace("/data/user/0/$pkg", "./game")
                .replace("/sdcard/Android/data/$pkg", "./external")
            require("/data/user/" !in local && "/data/data/" !in local && "/sdcard/" !in local)
            val mocks = """
                stat() {
                    case "${'$'}2" in
                        %u) echo 10332 ;;
                        %u:%a) case "$mode" in
                            unavailable) return 1 ;;
                            foreign) echo 9999:700 ;;
                            root) echo 0:700 ;;
                            *) echo 10332:$mode ;;
                        esac ;;
                        %u:%g:%a) echo 10332:2000:$mode ;;
                        *) return 1 ;;
                    esac
                }
                pidof() { return 1; }
                chown() { [ "$mode" != root ]; }
                chmod() { echo changed >> changes; }
                restorecon() { :; }
            """.trimIndent()
            val process = ProcessBuilder(shell, "-s")
                .directory(temp.root).redirectErrorStream(true).start()
            process.outputStream.bufferedWriter().use { it.write("$mocks\n$local\n") }
            val output = process.inputStream.bufferedReader().use { it.readText() }
            val code = process.waitFor()
            assertTrue("exit=$code $output", code == 0 || code == 36)
            ShellResult(script, code, "", output)
        }
    }

    @Test fun differentGroupDoesNotRequireChown() {
        val game = temp.newFolder("game")
        val config = game.resolve("files/UnrealGame/HT/HT/Saved/Config/Android")
        assertTrue(prepare("700", create = false).success)
        assertFalse(config.exists())
        assertTrue(prepare("700").success)
        assertTrue(config.isDirectory)
        assertFalse(temp.root.resolve("changes").exists())
        assertTrue(prepare("500").success)
        assertTrue(temp.root.resolve("changes").isFile)
    }

    @Test fun existingDirectoriesAndCachesDoNotRequireMetadataOrRepair() {
        val saved = temp.newFolder("game", "files", "UnrealGame", "HT", "HT", "Saved")
        saved.resolve("Config/Android").mkdirs()
        saved.resolve("VulkanPSO.cache").writeText("original")
        for (mode in listOf("foreign", "unavailable", "root")) {
            assertTrue(prepare(mode).success)
        }
        assertEquals("original", saved.resolve("VulkanPSO.cache").readText())
        assertFalse(temp.root.resolve("changes").exists())
    }

    @Test fun conflictingFileIsPreserved() {
        val file = temp.newFolder("game").resolve("files")
        file.writeText("original")
        assertTrue(prepare("700").message.contains("同名文件"))
        assertEquals("original", file.readText())
    }
}
