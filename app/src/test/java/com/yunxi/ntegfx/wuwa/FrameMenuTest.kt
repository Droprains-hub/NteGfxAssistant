package com.yunxi.ntegfx.wuwa

import org.junit.Assert.*
import org.junit.Test

class FrameMenuTest {
    @Test fun officialPatchReleasesUseTheSameRuleForEveryFeature() {
        val cn = GameServer.CHINA_OFFICIAL.packageName
        val valid = listOf("4.0.0", "4.0.1", "4.0.8", "4.0.12", "4.0.101")
        for (version in valid + listOf(null, "", "3.8.0", "3.8.1", "4.0", "4.0.0_beta", "4.0.1.2", "4.1.0")) {
            val accept = version in valid
            assertEquals(accept, GameServer.supportsConfiguration(cn, version))
            assertEquals(accept, GameServer.supportsModule(cn, version))
            assertEquals(accept, GameServer.supportsFrameMenu(cn, version))
            assertEquals(accept, GameServer.supportsLoginMedia(cn, version))
            assertEquals(accept, GameServer.supportsLoginTextures(cn, version))
        }
    }

    @Test fun versionChecksAreIndependentOfChannelSpecificFeaturesAndHotfixFiles() {
        for (pkg in listOf(GameServer.CHINA_BILIBILI.packageName, GameServer.GLOBAL.packageName, "other")) {
            assertEquals(pkg != "other", GameServer.supportsConfiguration(pkg, "4.0.15"))
            assertEquals(pkg != "other", GameServer.supportsModule(pkg, "4.0.15"))
            assertEquals(pkg != "other", GameServer.supportsFrameMenu(pkg, "4.0.15"))
            assertEquals(pkg != "other", GameServer.supportsLoginMedia(pkg, "4.0.15"))
            assertEquals(pkg != "other", GameServer.supportsLoginTextures(pkg, "4.0.15"))
        }
        val script = LoginTexture.statusScript("/test")
        assertTrue(script.contains(LoginTexture.roleStatusScript("/test")))
        assertFalse(script.contains("Manifest"))
        assertFalse(script.contains("Resources/"))
    }

    @Test fun menuAndOverrideExcludeEachOtherAndKeepCustomTarget() {
        val forced = WuwaOptions(frameOverride = true, fps = 138)
        val menu = forced.withFrameMenu(true)
        assertTrue(menu.active && menu.menu120 && !menu.frameOverride)
        assertEquals(forced, menu.withFrameOverride(true))
        assertFalse(menu.withFrameMenu(false).active)
        assertFalse(forced.withFrameOverride(false).active)
    }

    @Test fun frameGenerationIsIndependentOfBothFrameModes() {
        val keys = QualityParameter.find("perf_frame_interpolation").cvarKeys
        assertEquals(5, keys.size)
        for (forceInterpolation in listOf(true, false)) {
            val chosen = if (forceInterpolation) keys.associateWith { "1" } else emptyMap()
            val preferences = chosen + ("r.ScreenPercentage" to "150")
            val base = WuwaOptions(force = true, resolutionBoost = 3, values = preferences)
            val menu = base.withFrameMenu(true)
            val override = base.withFrameOverride(true)
            for (state in listOf(base, menu, override, menu.withFrameOverride(true), override.withFrameMenu(true))) {
                assertEquals(preferences, state.appliedGraphics())
                assertEquals(chosen, state.copy(resolutionBoost = 0).appliedGraphics())
                assertEquals(preferences, state.copy(force = false).appliedGraphics())
                assertEquals(chosen, state.copy(force = false, resolutionBoost = 0).appliedGraphics())
            }
        }
    }

    @Test fun conflictsAreRejectedAndTheOldModeIsAlwaysClearedFirst() {
        assertThrows(IllegalArgumentException::class.java) { WuwaOptions(menu120 = true, frameOverride = true) }
        for (menu in listOf(false, true)) {
            val writes = ConfigRepository.frameRateSettingsScript("/test", !menu, 120, menu)
                .lines().filter { it.startsWith("write_setting ") }
            assertEquals(if (menu) "write_setting native120 0" else "write_setting menu120 0", writes[1])
            assertEquals("write_setting targetfps 120", writes[2])
            assertEquals(if (menu) "write_setting menu120 1" else "write_setting native120 1", writes[3])
        }
    }

    @Test fun higherPresetIsIndependentOfBothFrameModes() {
        val quality = WuwaOptions(qualityMenu = true)
        assertTrue(quality.active)
        assertTrue(quality.withFrameMenu(true).qualityMenu)
        assertTrue(quality.withFrameOverride(true).qualityMenu)
        assertFalse(quality.copy(qualityMenu = false).active)
        val script = ConfigRepository.frameRateSettingsScript("/test", false, 120, false, true)
        assertTrue(script.contains("write_setting menu_quality 1"))
        assertTrue(script.contains("write_setting menu120 0"))
        assertTrue(script.contains("write_setting native120 0"))
        assertTrue(ConfigRepository.frameRateSettingsScript("/test", false, 120, true)
            .contains("write_setting menu_quality 0"))
    }

    @Test fun cutsceneTargetIsIndependentAndUnlimitedIsDistinctFromOff() {
        val off = WuwaOptions()
        assertFalse(off.active)
        assertNull(off.plotFps)
        val sixty = off.copy(plotEnabled = true)
        assertTrue(sixty.active)
        assertEquals(60, sixty.plotFps)
        val unlimited = sixty.copy(plotUnlimited = true)
        assertEquals(0, unlimited.plotFps)
        val remembered = unlimited.copy(plotEnabled = false)
        assertFalse(remembered.active)
        assertNull(remembered.plotFps)
        assertEquals(unlimited, remembered.copy(plotEnabled = true))
        for (plot in listOf(off, sixty, unlimited, remembered)) {
            for (state in listOf(plot, plot.withFrameMenu(true), plot.withFrameOverride(true))) {
                assertEquals(plot.plotFps, state.plotFps)
                val script = ConfigRepository.frameRateSettingsScript("/test", state.frameOverride, 144,
                    state.menu120, false, state.plotFps)
                assertEquals("write_setting plot_fps " + (plot.plotFps ?: "off"),
                    script.lines().single { it.startsWith("write_setting plot_fps ") })
                assertTrue(script.contains("write_setting targetfps 144"))
                assertFalse(script.contains("FrameRateLimit"))
            }
        }
        assertThrows(IllegalArgumentException::class.java) {
            ConfigRepository.frameRateSettingsScript("/test", false, 120, false, false, 30)
        }
    }

    @Test fun foldedFrameChoicesKeepBothRatesIndependentAndDiscardRevertedEdits() {
        val rates = listOf(null, 60, 0)
        for (remembered in listOf(false, true)) {
            val saved = WuwaOptions(force = true, menu120 = true,
                plotUnlimited = remembered, effectUnlimited = !remembered)
            for (plot in rates) for (effect in rates) {
                val draft = saved.withPlotFps(plot, saved).withEffectFps(effect, saved)
                assertEquals(plot, draft.plotFps)
                assertEquals(effect, draft.effectFps)
                assertEquals(draft, saved.withEffectFps(effect, saved).withPlotFps(plot, saved))
                assertEquals(saved, draft.withEffectFps(null, saved).withPlotFps(null, saved))
                assertEquals(plot == null && effect != null, draft.onlyEffectRateChanged(saved, true))
            }
        }
    }

    @Test fun foldedFrameChoicesRestoreTheAppliedRatesWithoutAHiddenDraft() {
        val saved = WuwaOptions(plotEnabled = true, plotUnlimited = true, effectEnabled = true)
        val off = saved.withPlotFps(null, saved).withEffectFps(null, saved)
        assertNull(off.plotFps)
        assertNull(off.effectFps)
        assertFalse(off.needsPayload)
        assertEquals(saved, off.withPlotFps(0, saved).withEffectFps(60, saved))
    }

    @Test fun effectRateSupportsOffSixtyAndUnlimitedIndependently() {
        val base = WuwaOptions()
        val sixty = base.copy(effectEnabled = true)
        val unlimited = sixty.copy(effectUnlimited = true)
        assertNull(base.effectFps)
        assertEquals(60, sixty.effectFps)
        assertEquals(0, unlimited.effectFps)
        assertTrue(sixty.needsPayload && unlimited.active)
        assertFalse(unlimited.copy(effectEnabled = false).active)
        assertNull(unlimited.copy(effectEnabled = false).effectFps)
        for (effects in listOf(base, sixty, unlimited)) {
            for (plot in listOf(null, 60, 0)) {
                val mixed = effects.copy(plotEnabled = plot != null, plotUnlimited = plot == 0)
                for (mode in listOf(mixed, mixed.withFrameMenu(true), mixed.withFrameOverride(true))) {
                    val script = ConfigRepository.frameRateSettingsScript("/test", mode.frameOverride,
                        120, mode.menu120, false, mode.plotFps, mode.effectFps)
                    assertTrue(script.contains("write_setting plot_fps " + (plot ?: "off")))
                    assertTrue(script.endsWith(ConfigRepository.effectFrameRateScript("/test", effects.effectFps)))
                    assertEquals(effects.effectFps, mode.effectFps)
                }
            }
        }
    }

    @Test fun effectOnlyUpdateDoesNotTouchTheGameOrOtherSelections() {
        val original = WuwaOptions(force = true, menu120 = true, plotEnabled = true)
        val enabled = original.copy(effectEnabled = true)
        assertTrue(enabled.onlyEffectRateChanged(original, true))
        assertTrue(original.onlyEffectRateChanged(enabled, true))
        assertFalse(enabled.onlyEffectRateChanged(original, false))
        assertFalse(enabled.copy(plotUnlimited = true).onlyEffectRateChanged(original, true))
        assertFalse(enabled.copy(menu120 = false).onlyEffectRateChanged(original, true))
        assertFalse(WuwaOptions(effectEnabled = true).onlyEffectRateChanged(WuwaOptions(), true))
        val noAdvanced = WuwaOptions(menu120 = true)
        val effectsOnly = WuwaOptions(effectEnabled = true)
        assertTrue(noAdvanced.copy(effectEnabled = true).onlyEffectRateChanged(noAdvanced, true))
        assertTrue(noAdvanced.onlyEffectRateChanged(noAdvanced.copy(effectEnabled = true), true))
        assertTrue(effectsOnly.copy(effectUnlimited = true).onlyEffectRateChanged(effectsOnly, true))
        assertFalse(WuwaOptions().onlyEffectRateChanged(effectsOnly, true))
        assertFalse(enabled.copy(force = false).onlyEffectRateChanged(original, true))
        for (target in listOf(null, 60, 0)) {
            val script = ConfigRepository.effectFrameRateScript("/test dir", target)
            assertTrue(script.contains("effect_fps"))
            if (target != null) assertTrue(script.contains("printf '%s' '$target'"))
            else assertTrue(script.contains("rm -f --"))
            for (key in listOf("plot_fps", "targetfps", "menu120", "fps_on",
                "force-stop", "params.txt", "GameUserSettings.ini")) assertFalse(script.contains(key))
        }
        for (bad in listOf(-1, 30, 90, 120, 165)) assertThrows(IllegalArgumentException::class.java) {
            ConfigRepository.effectFrameRateScript("/test", bad)
        }
    }

    @Test fun runtimeOwnerCheckIsRestrictedToTheGameOutput() {
        val script = ConfigRepository.runtimeOwnerScript("/app/files")
        assertTrue(script.contains("ntegfx_wuwa"))
        assertTrue(script.contains("! -L"))
        assertTrue(script.contains("chown"))
        assertFalse(script.contains("chmod"))
        assertFalse(script.contains(" -R"))
        assertFalse(script.contains("wuwa_hook"))
    }

    @Test fun menuDoesNotWriteAForcedLimit() {
        val script = ConfigRepository.frameRateSettingsScript("/test", false, 144, true)
        assertTrue(script.contains("write_setting menu120 1"))
        assertTrue(script.contains("write_setting native120 0"))
        assertFalse(script.contains("FrameRateLimit"))
        assertTrue(ConfigRepository.frameRateSettingsScript("/test", false, 120).contains("write_setting menu120 0"))
        assertThrows(IllegalArgumentException::class.java) {
            ConfigRepository.frameRateSettingsScript("/test", true, 120, true)
        }
    }
}
