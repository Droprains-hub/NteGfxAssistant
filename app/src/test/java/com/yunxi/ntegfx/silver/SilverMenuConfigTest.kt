package com.yunxi.ntegfx.silver

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SilverMenuConfigTest {
    private fun expanded(profile: Int) = SilverMenuConfig.withFeatures(profile, SilverMenuConfig.FRAME_OPTIONS)

    @Test fun shizukuCannotEditOrActivateStoredRootControls() {
        assertEquals("shizuku不支持，请授权root权限后重试", SilverMenuConfig.ROOT_REQUIRED)
        for (mask in 0..7) {
            assertEquals(0, SilverMenuConfig.activeFeatures(mask, directRoot = false))
            assertEquals(mask, SilverMenuConfig.activeFeatures(mask, directRoot = true))
            for (flag in listOf(1, 2, 4)) {
                for (enable in listOf(false, true)) {
                    assertNull(SilverMenuConfig.toggle(mask, flag, enable, directRoot = false))
                    val expected = if (enable) mask or flag else mask and flag.inv()
                    assertEquals(expected, SilverMenuConfig.toggle(mask, flag, enable, directRoot = true))
                }
            }
        }
        for (badFlag in listOf(-1, 0, 3, 5, 7, 8)) {
            assertNull(SilverMenuConfig.toggle(0, badFlag, true, directRoot = true))
        }
    }

    @Test fun allEightControlCombinationsAreIndependentOfManualGraphicsSettings() {
        val base = SilverMenuConfig.profile(listOf(
            "t.MaxFPS 0", "r.ScreenPercentage 350", "r.SecondaryScreenPercentage.GameViewport 350",
            "r.CustomScreenPercentage 720", "r.BaseHeightScreenPercentage 1080",
        ))
        for (mask in 0..7) {
            val profile = SilverMenuConfig.withFeatures(base, mask)
            assertTrue(profile >= 0)
            assertEquals(mask, profile ushr 28)
            assertEquals(base, SilverMenuConfig.withFeatures(profile, 0))
            val showFrames = mask and 1 != 0
            val controls = SilverControls.from(mask, manual = true, authorized = true)
            assertEquals(if (showFrames) 144 else 240, SilverMenuConfig.displayTarget(144 or 768, profile))
            assertEquals(if (showFrames) 0 else 255, controls.profile(base.toLong()).toInt() and 255)
            val commands = listOf("t.MaxFPS 0", "r.ScreenPercentage 100")
            assertEquals(if (showFrames) commands.drop(1) else commands, controls.replay(commands))
        }
        for (invalid in listOf(-1, 8, 9, Int.MAX_VALUE, Int.MIN_VALUE)) {
            assertEquals(base, SilverMenuConfig.withFeatures(expanded(base), invalid))
        }
    }

    @Test fun profilesPreserveTheAssistantScaleAndCustomHeightCommands() {
        val value = SilverMenuConfig.profile(listOf(
            "t.MaxFPS 120", " t.maxfps=91.0 ", "r.ScreenPercentage 350",
            "r.SecondaryScreenPercentage.GameViewport 85", "r.BaseHeightScreenPercentage 960",
            "r.CustomScreenPercentage 1440", "r.Mobile.DesiredResX 2880",
        ))
        assertEquals(91, value and 255)
        assertEquals(350, (value ushr 8) and 511)
        assertEquals(85, (value ushr 17) and 511)
        assertEquals(3, value ushr 26)
    }

    @Test fun onlyBoundedNumericCommandsReachMenu() {
        assertEquals(0, SilverMenuConfig.profile(emptyList()))
        assertEquals(0, SilverMenuConfig.profile(listOf(
            "t.MaxFPS 120 foo", "t.MaxFPS 99999", "t.MaxFPS nan", "t.MaxFPS 29.75",
            "r.ScreenPercentage 351", "r.SecondaryScreenPercentage.GameViewport 10",
            "r.ScreenPercentage 100|other", "t.MaxFPSOld 60",
        )))
        assertEquals(255, SilverMenuConfig.profile(listOf("t.MaxFPS 0")))
        assertEquals(35 shl 8, SilverMenuConfig.profile(listOf("r.ScreenPercentage 35")))
    }

    @Test fun manualFrameLimitAndExpandedChoicesLockEachOtherOnlyWhileActive() {
        for (mask in 0..7) {
            val menu = mask and SilverMenuConfig.FRAME_OPTIONS != 0
            val current = SilverControls.from(mask, manual = true, authorized = true)
            assertEquals(menu, current.frameOptionsEnabled)
            assertEquals(menu, current.canChangeFrameOptions(null))
            assertTrue(current.canChangeFrameOptions(0))
            for (fps in listOf(30, 60, 61, 80, 91, 120, 144, 165, 240)) {
                assertEquals(menu, current.canChangeFrameOptions(fps))
                assertEquals(if (menu) 0 else fps, current.activeFps(fps))
            }
            val cleared = if (menu) current.toggle(SilverMenuConfig.FRAME_OPTIONS, false, true)!!
                else current.selectManual(0)
            assertFalse(cleared.frameOptionsEnabled)
            assertEquals(mask and 6, cleared.mask)
            assertTrue(cleared.canChangeFrameOptions(120))
            assertEquals(0, cleared.activeFps(120))
        }
    }

    @Test fun old80FpsNeverCompetesWithAnExpanded120FpsChoice() {
        val saved = (80 shl 10) or 120 or 256 or 512
        val commands = listOf("t.MaxFPS 80", "r.Mobile.DesiredResX 3200", "r.ScreenPercentage 125")
        val base = SilverMenuConfig.nativeProfile(commands)
        val menu = SilverControls.from(7, manual = true, authorized = true)
        val profile = menu.profile(base)
        assertEquals(0, menu.activeFps(80))
        assertEquals(3200L, profile ushr 32)
        assertEquals(expanded(125 shl 8) or (6 shl 28), profile.toInt())
        assertEquals(120, SilverMenuConfig.displayTarget(saved, profile.toInt()))
        assertNull(SilverMenuConfig.displayTarget(-1, profile.toInt()))
        assertEquals(commands.drop(1), menu.replay(commands))
        val manual = menu.selectManual(80)
        assertEquals(6, manual.mask)
        assertEquals(80, manual.activeFps(80))
        assertEquals(commands, manual.replay(commands))
        assertEquals(80, SilverMenuConfig.displayTarget(saved, manual.profile(base).toInt()))
        val again = manual.toggle(SilverMenuConfig.FRAME_OPTIONS, true, true)!!
        assertEquals(7, again.mask)
        assertEquals(profile, again.profile(base))
        val stock = again.toggle(SilverMenuConfig.FRAME_OPTIONS, false, true)!!
        assertEquals(6, stock.mask)
        assertEquals(0, stock.activeFps(80))
        assertNull(SilverMenuConfig.displayTarget(saved, stock.profile(base).toInt()))
        assertEquals(commands.drop(1), stock.replay(commands))
        assertEquals(stock.profile(base), manual.selectManual(0).profile(base))
    }

    @Test fun missingPermissionsOrManualOptOutSuppressOnlyFrameCommands() {
        val commands = listOf(" T.MaxFPS=80", "t.maxfps 120", "t.MaxFPS 0", "t.MaxFPSOld 0", "r.VSync 0")
        for (mode in listOf(SilverControls.NONE, SilverControls.from(7, true, false),
            SilverControls.from(0, true, false), SilverControls.from(0, false, true),
            SilverControls.from(8, true, true))) {
            assertEquals(commands.takeLast(2), mode.replay(commands))
            assertEquals(0L, mode.profile(SilverMenuConfig.nativeProfile(commands)))
            assertNull(mode.toggle(SilverMenuConfig.FRAME_OPTIONS, true, false))
        }
        assertEquals(commands, SilverControls.FILE_ONLY.replay(commands))
    }

    @Test fun changingOtherOptionsKeepsManualOrStockMode() {
        for (fps in listOf(0, 61, 80, 91, 120, 144, 165, 240)) {
            val mode = SilverControls.NONE.selectManual(fps)
                .toggle(SilverMenuConfig.FIXED_RESOLUTION, true, true)!!
                .toggle(SilverMenuConfig.RUNNING_FPS, true, true)!!
            assertEquals(6, mode.mask)
            assertEquals(fps, mode.activeFps(fps))
            val profile = mode.profile(fps.toLong()).toInt()
            assertEquals(fps.takeIf { it != 0 }, SilverMenuConfig.displayTarget(-1, profile))
        }
    }

    @Test fun displayVotesAreLimitedToHighFrameRates() {
        val profile = expanded(0)
        for (fps in listOf(0, 30, 45, 60)) assertNull(SilverMenuConfig.displayTarget(fps or 768, profile))
        for (fps in listOf(90, 120, 144, 165)) assertEquals(fps, SilverMenuConfig.displayTarget(fps or 768, profile))
        assertEquals(240, SilverMenuConfig.displayTarget(255, profile))
        assertNull(SilverMenuConfig.displayTarget((91 shl 10) or 256, profile))
        assertNull(SilverMenuConfig.displayTarget((91 shl 10) or 60, profile))
        for (invalid in listOf(-2, -1, 4, 91, 250, 241 shl 10, 1 shl 18)) {
            assertFalse(SilverMenuConfig.valid(invalid))
            assertNull(SilverMenuConfig.displayTarget(invalid, profile))
        }
    }
}
