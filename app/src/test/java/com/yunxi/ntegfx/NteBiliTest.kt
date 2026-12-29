package com.yunxi.ntegfx

import com.yunxi.ntegfx.core.NteLibrary
import com.yunxi.ntegfx.core.root.*
import com.yunxi.ntegfx.data.Channel
import java.io.RandomAccessFile
import org.junit.Assert.*
import org.junit.Test

class NteBiliTest {
    @Test fun recoveryUsesOnlySelectedGame() {
        val channels = listOf(Channel.OFFICIAL, Channel.BILI, Channel.INTL)
        for (channel in channels) {
            val pkg = channel.pkg
            val others = channels.filter { it != channel }.map { it.pkg }
            assertTrue(NteLibrary.supportsHotUpdate(pkg))
            for (base in listOf("/data/data/$pkg", "/data/user/0/$pkg")) {
                assertTrue(RootFileOperator().prepareGameFiles(pkg,10443,false,true,base) { script ->
                    assertTrue(script.contains("current=$base/${NteLibrary.RELATIVE}"))
                    assertTrue(script.contains("incoming=/sdcard/Android/data/$pkg/files/HT/So/"))
                    assertTrue(script.contains(NteLibrary.OLD_ID))
                    assertTrue(script.contains("pidof $pkg"))
                    assertTrue(script.contains("chattr -i"))
                    others.forEach { assertFalse(script.contains(it)) }
                    ShellResult(script,0,"","")
                }.success)
            }
            for (other in others) {
                assertThrows(IllegalArgumentException::class.java) { NteUpdate.probe(pkg,"/data/data/$other") }
            }
        }
        assertEquals("false", NteUpdate.probe(Channel.GLOBAL.pkg))
        assertEquals("false", NteUpdate.probe(Channel.BILI.pkg + ".clone"))
    }

    @Test fun biliBaseLibrary() {
        val path = System.getProperty("nte.bili.library")
        org.junit.Assume.assumeNotNull(path)
        RandomAccessFile(path,"r").use { file ->
            fun read(offset: Int, count: Int): String {
                file.seek(offset.toLong())
                return ByteArray(count).also { file.readFully(it) }.joinToString("") { "%02x".format(it) }
            }
            assertEquals(274267072L,file.length())
            assertEquals("82bb1fde3edb9aa73d7b8c51b42019508301ed7e",read(792,20))
            assertTrue(read(0x87ce374 - 0x4000 + 8,40) in AnfPatcher.fingerprints)
            val lines = LumenFpsPatch.builds.flatMap { it.sites }.joinToString("\n") {
                "nte:${it.offset}:${read(it.offset - 16,36)}"
            }
            val state = requireNotNull(LumenFpsPatch.parseProbe(lines))
            assertFalse(state.enabled)
            assertEquals(listOf(0xae59788,0xae5b428),state.build.sites.map { it.offset })
        }
    }
}
