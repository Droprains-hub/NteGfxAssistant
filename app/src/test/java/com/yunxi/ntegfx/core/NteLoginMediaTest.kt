package com.yunxi.ntegfx.core

import java.io.File
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test

class NteLoginMediaTest {
    @Test fun importAndRecovery() {
        val root = Files.createTempDirectory("nte-library").toFile()
        try {
            val lib = LoginLibrary(root) { _, data -> require(data.readText() != "invalid") }
            val a = lib.add(LoginKind.AUDIO, "雨夜.mp3", "audio".byteInputStream())
            assertEquals("雨夜", a.title)
            assertEquals(a, lib.add(LoginKind.AUDIO, "copy.mp3", "audio".byteInputStream()))
            val b = lib.add(LoginKind.VIDEO, "夜景.mp4", "video".byteInputStream())
            assertEquals(2, lib.items().size)
            for (bad in listOf("", "invalid")) {
                assertTrue(runCatching { lib.add(LoginKind.AUDIO, "bad", bad.byteInputStream()) }.isFailure)
            }
            assertEquals(setOf(a, b), lib.items().toSet())
            assertFalse(File(root,"audio/.pending").exists())
            for (audio in listOf("-", a.id)) {
                for (video in listOf("-", b.id)) {
                    val next = LoginSelection(audio, video)
                    assertEquals(next, LoginSelection.parse(next.text()))
                }
            }
        } finally { root.deleteRecursively() }
    }

    @Test fun removedPresetsKeepVideo() {
        val video = "a".repeat(64)
        for (old in 1..3) {
            assertEquals(LoginSelection(video = video), LoginSelection.parse("$old\n$video\n"))
            assertTrue(LoginSelection.parse("$old\n-\n").original)
        }
    }

    @Test fun noBundledMusic() {
        val root = Files.createTempDirectory("local-library").toFile()
        try {
            assertTrue(LoginLibrary(root) { _, _ -> }.items().isEmpty())
        } finally { root.deleteRecursively() }
    }

    @Test fun invalidSelections() {
        for (s in listOf("", "4\n-", "-\n1", "2\n../../data", "3\n-\n-","A".repeat(64)+"\n-")) {
            assertTrue(runCatching { LoginSelection.parse(s) }.isFailure)
        }
    }
}
