package com.yunxi.ntegfx

import com.yunxi.ntegfx.core.config.ConfigCodec
import com.yunxi.ntegfx.core.root.LumenFpsPatch
import com.yunxi.ntegfx.data.GfxParams
import com.yunxi.ntegfx.data.ParamKey
import com.yunxi.ntegfx.core.NteLibrary
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test

class LumenFpsTest {
    private val base = GfxParams(forceLumen = true)
    private val enabled = base.copy(unlockLumenFps = true)
    private val profiles = "[Android_A DeviceProfile]\r\n+CVars=t.MaxFPS=45\r\n" +
        "[Android_B DeviceProfile]\r\nCVars=other=1\r\n[Other]\r\nCVars=t.MaxFPS=75"

    private fun probe(bytes: (LumenFpsPatch.Site) -> String) =
        LumenFpsPatch.builds.flatMap { it.sites }.joinToString("\n") { "nte:${it.offset}:${bytes(it)}" }

    @Test fun disablingUnlockKeepsLightingAndRemovesStaleCap() {
        assertNull(LumenFpsPatch.parseProbe("su banner\nnte:absent\n"))
        val stale = ConfigCodec.buildDeviceProfiles(profiles, enabled)
        val clean = ConfigCodec.buildDeviceProfiles(stale, base, requiredProfiles = listOf("Android_A"))
        assertEquals("45", ConfigCodec.readProfileCvar(clean, "Android_A", "t.MaxFPS"))
        assertFalse(clean.contains("NteGfx.LumenFPS"))
        val parsed = ConfigCodec.parseParams(null, clean, null)
        assertTrue(parsed.forceLumen)
        assertFalse(parsed.unlockLumenFps)
        assertEquals("应用失败，Lumen补丁不支持", LumenFpsPatch.FAILURE)
    }

    @Test fun neverRetireReplacementWhenGameInstallsHotfix() {
        val dir = Files.createTempDirectory("lumen").toFile().canonicalFile
        try {
            val apk = dir.resolve("original")
            val copy = dir.resolve("private")
            val mark = dir.resolve("private" + NteLibrary.COPY_MARK)
            apk.writeBytes(ByteArray(900) { 1 })
            apk.copyTo(copy)
            Files.createLink(mark.toPath(), copy.toPath())
            NteLibrary.retireCopy(copy, apk)
            assertTrue(copy.exists() && mark.exists())
            assertTrue(copy.delete())
            copy.writeBytes(ByteArray(900) { 2 })
            NteLibrary.retireCopy(copy, apk)
            assertFalse(mark.exists())
            assertArrayEquals(ByteArray(900) { 2 }, copy.readBytes())
            Files.createLink(mark.toPath(), copy.toPath())
            copy.writeBytes(ByteArray(900) { 3 })
            NteLibrary.retireCopy(copy, apk)
            assertFalse(mark.exists())
            assertArrayEquals(ByteArray(900) { 3 }, copy.readBytes())
            assertArrayEquals(ByteArray(900) { 1 }, apk.readBytes())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun unavailablePatchPreservesLightingAndExistingCustomLimits() {
        val target = enabled.copy(frameRateLimit = 120, anfSr = true, renderScale = 0.5f)
        val staged = ConfigCodec.buildDeviceProfiles(profiles, target, requiredProfiles = listOf("Android_A"))
        val clean = ConfigCodec.buildDeviceProfiles(staged, target.copy(unlockLumenFps = false))
        val game = ConfigCodec.buildGameUserSettings(null, target, 2880, 1800)
        val parsed = ConfigCodec.parseParams(game, clean, null)
        assertTrue(parsed.forceLumen)
        assertTrue(parsed.anfSr)
        assertFalse(parsed.unlockLumenFps)
        assertEquals(120, parsed.frameRateLimit)
        assertEquals(0.5f, parsed.renderScale)
        assertEquals("45", ConfigCodec.readProfileCvar(clean, "Android_A", "t.MaxFPS"))
        assertEquals("应用失败，Lumen补丁不支持", LumenFpsPatch.Unavailable(Exception("reason")).message)
    }

    @Test fun missingPrivateLibraryStagesACopyWithoutChangingApk() {
        val source = LumenFpsPatch.Source("/data/app/game/lib/arm64", "/data/user/0/game", 10443)
        val script = LumenFpsPatch.copyScript("game", source, LumenFpsPatch.builds.last())
        assertTrue(script.contains("mktemp"))
        assertTrue(script.contains("cmp -s"))
        assertFalse(script.contains("chattr +i"))
        assertFalse(script.contains("of=\"\$src\""))
        assertTrue(script.indexOf("mktemp") < script.indexOf("dd of="))
        assertTrue(script.indexOf("ln \"\$lib\" \"\$dst\"") > script.lastIndexOf("dd of="))
    }

    @Test fun decemberHotfixMatchesBothRecordedWindows() {
        val windows = mapOf(
            0xae65334 to "f70b40f9fd7bc4a8c0035fd6c400009400d0271e20ff0737e00313aaf70b40f9f44f43a9",
            0xae66f3c to "01010054684640b91f050071ad000054f44f41a900d0271efd7bc2a8c0035fd6e00313aa",
        )
        val state = requireNotNull(LumenFpsPatch.parseProbe(probe { windows[it.offset].orEmpty() }))
        assertFalse(state.enabled)
        assertEquals(windows, state.build.sites.associate { it.offset to it.original })
        assertEquals(state, LumenFpsPatch.relocated(windows.entries.associate { it.value to it.key - 16 }))
    }

    @Test fun matchesBothWindowsWithoutSizeOrBuildId() {
        val script = LumenFpsPatch.probeScript("/path with spaces/libUnreal.so")
        assertFalse(script.contains("stat -c"))
        assertFalse(script.contains("readhex 792"))
        assertFalse(script.contains("of="))
        for (build in LumenFpsPatch.builds) {
            for (on in listOf(false, true)) {
                val output = probe { if (it in build.sites) it.bytes(on) else "00".repeat(36) }
                val state = LumenFpsPatch.parseProbe("su banner\n$output\n")
                assertEquals(LumenFpsPatch.State(build, on), state)
            }
        }
    }

    @Test fun unknownCodeIsSkippedButPartialOrAmbiguousWritesAreRejected() {
        val first = LumenFpsPatch.builds.first().sites.first()
        assertNull(LumenFpsPatch.parseProbe(probe { "00".repeat(36) }))
        assertNull(LumenFpsPatch.parseProbe(probe { if (it == first) it.original else "" }))
        assertThrows(IllegalStateException::class.java) {
            LumenFpsPatch.parseProbe(probe { if (it == first) it.patched else "" })
        }
        assertThrows(IllegalStateException::class.java) { LumenFpsPatch.parseProbe(probe { it.original }) }
        assertThrows(IllegalStateException::class.java) { LumenFpsPatch.parseProbe("") }
    }

    @Test fun onlyExplicitToggleChangesProfileCaps() {
        assertFalse(base.unlockLumenFps)
        assertEquals(ParamKey.UNLOCK_LUMEN_FPS, enabled.diffFrom(base).single().key)
        val off = ConfigCodec.buildDeviceProfiles(profiles, base)
        assertFalse(ConfigCodec.parseParams(null, off, null).unlockLumenFps)
        var current = off
        for (fps in listOf(60, 90, 120, 144, 87, 240)) {
            val target = enabled.copy(frameRateLimit = fps)
            current = ConfigCodec.buildDeviceProfiles(current, target)
            assertEquals(current, ConfigCodec.buildDeviceProfiles(current, target))
            assertEquals(3, ConfigCodec.countCvar(current, "t.MaxFPS"))
            assertTrue(current.contains("[Other]\r\nCVars=t.MaxFPS=75"))
            for (name in listOf("Android_A", "Android_B")) {
                assertEquals(fps.toString(), ConfigCodec.readProfileCvar(current, name, "t.MaxFPS"))
            }
            val game = ConfigCodec.buildGameUserSettings(null, target, 2880, 1800, updateFrameRate = false)
            val parsed = ConfigCodec.parseParams(game, current, null)
            assertEquals(fps, parsed.frameRateLimit)
            assertTrue(parsed.unlockLumenFps)
        }
        assertEquals(off, ConfigCodec.buildDeviceProfiles(current, base))
    }

    @Test fun missingDeviceGetsTargetOnInitialization() {
        val p = enabled.copy(frameRateLimit = 90)
        val (game, device, engine) = ConfigCodec.prepareTemplate(
            ConfigCodec.templateGameUserSettings(p, 2880, 1800), profiles, ConfigCodec.templateEngine(p),
            p, 2880, 1800, listOf("Android_New"),
        )
        assertEquals("90", ConfigCodec.readProfileCvar(device, "Android_New", "t.MaxFPS"))
        assertTrue(ConfigCodec.parseParams(game, device, engine).unlockLumenFps)
    }

    @Test fun allBuildsOnlyChangeOneInstructionPerBranch() {
        assertEquals(3, LumenFpsPatch.builds.size)
        for (build in LumenFpsPatch.builds) {
            assertEquals(2, build.sites.size)
            for (site in build.sites) {
                assertEquals(0, site.offset % 4)
                assertEquals(72, site.original.length)
                assertEquals(site.original.take(32), site.patched.take(32))
                assertEquals(site.original.drop(40), site.patched.drop(40))
                assertNotEquals(site.write(false), site.write(true))
            }
        }
    }
}
