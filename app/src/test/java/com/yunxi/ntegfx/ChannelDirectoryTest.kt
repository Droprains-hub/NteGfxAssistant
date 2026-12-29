package com.yunxi.ntegfx

import com.yunxi.ntegfx.core.root.RootFileOperator
import com.yunxi.ntegfx.core.root.ShellResult
import com.yunxi.ntegfx.data.Channel
import org.junit.Assert.*
import org.junit.Test

class ChannelDirectoryTest {
    private val ops = RootFileOperator()
    @Test fun channelsUseSelectedPathForBothOperations() {
        for (channel in listOf(Channel.BILI, Channel.INTL, Channel.OFFICIAL)) {
            val pkg = channel.pkg
            val alias = "/data/data/$pkg"
            val path = ops.resolveBase(pkg, 10421, "/data/user/0/$pkg") { script ->
                assertTrue(script.contains("/data/user/0/$pkg $alias"))
                assertFalse(script.contains("stat "))
                ShellResult(script, 0, "$alias\n", "")
            }
            assertEquals(alias, path)
            for (create in listOf(true, false)) {
                assertTrue(ops.prepareGameFiles(pkg, 10421, create, false, path!!) {
                    assertTrue(it.contains("base=$alias"))
                    assertFalse(it.contains("stat -c %u "))
                    ShellResult(it, 0, "", "")
                }.success)
            }
        }
    }
    @Test fun retriesOnlyDirectoryProbeAndKeepsWorkingMode() {
        val pkg = Channel.OFFICIAL.pkg
        val base = "/data/user/0/$pkg"
        for (initial in listOf(false, true)) {
            val modes = mutableListOf<Boolean>()
            val files = RootFileOperator({ initial }) { script, _, mode ->
                modes += mode
                if (mode != initial && script.startsWith("for base"))
                    ShellResult(script, 0, base, "")
                else ShellResult(script, 32, "", "")
            }
            assertEquals(base, files.resolveBase(pkg, 10421, base))
            assertFalse(files.prepareGameFiles(pkg, 10421, true, false).success)
            assertEquals(listOf(initial, !initial, !initial), modes)
        }
    }

    @Test fun rejectsOtherPackagesAndUsers() {
        val pkg = Channel.BILI.pkg
        assertNull(ops.resolveBase(pkg, 10421, null) { ShellResult(it, 0, "/data/data/${Channel.INTL.pkg}", "") })
        assertNull(ops.resolveBase(pkg, 10421, null) { ShellResult(it, 32, "/data/data/$pkg", "") })
        assertNull(ops.resolveBase(pkg, 110421, null) { error("wrong user") })
    }
}
