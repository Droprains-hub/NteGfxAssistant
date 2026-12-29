package com.yunxi.ntegfx

import com.yunxi.ntegfx.data.Channel
import com.yunxi.ntegfx.data.GenshinCaption
import com.yunxi.ntegfx.data.GenshinEngine
import com.yunxi.ntegfx.data.StarRailProfile
import com.yunxi.ntegfx.data.StarRailRateOverride
import com.yunxi.ntegfx.data.StarRailEngine
import com.yunxi.ntegfx.data.StarRailFrameMenu
import com.yunxi.ntegfx.data.StarRailRegion
import com.yunxi.ntegfx.data.StarRailSessionProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StarRailEngineTest {
    private val layout = mapOf(
        0x1c4a928L to 0xd00085a8.toInt(), 0x1c4a930L to 0xbd4b2d00.toInt(),
        0x245721cL to 0xb0004553.toInt(), 0x2457230L to 0xb94b2e69.toInt(),
        0x245722cL to 0xf00059a8.toInt(), 0x2457234L to 0xb9437d0a.toInt(),
        0x2456ff8L to 0x900059d6.toInt(), 0x2457000L to 0xb942dec8.toInt(),
    )

    @Test fun retainsAllThreePackageIdentitiesAndPreferenceGroups() {
        assertEquals(listOf("com.miHoYo.hkrpg", "com.miHoYo.hkrpg.bilibili", "com.HoYoverse.hkrpgoversea"),
            StarRailRegion.entries.map { it.pkg })
        assertEquals(listOf("star_rail", "star_rail_bili", "star_rail_global"),
            StarRailRegion.entries.map { it.prefs })
        for (region in StarRailRegion.entries) {
            assertEquals(Channel.STAR_RAIL, Channel.ofPackage(region.pkg))
            assertNull(StarRailRegion.ofPackage(region.pkg + ":push"))
        }
        assertNull(StarRailRegion.ofPackage("com.miHoYo.Yuanshen"))
        assertNull(StarRailRegion.ofPackage(null))
    }

    @Test fun onlyOfficialCanBeRestoredOrActivated() {
        for (region in StarRailRegion.entries) {
            val expected = region.takeIf { it == StarRailRegion.OFFICIAL }
            assertEquals(expected, StarRailRegion.saved(region.name))
            assertEquals(expected, StarRailRegion.supportedPackage(region.pkg))
            assertNull(StarRailRegion.supportedPackage(region.pkg + ":push"))
        }
        assertNull(StarRailRegion.saved(null))
        assertNull(StarRailRegion.saved("UNKNOWN"))
        assertNull(StarRailRegion.supportedPackage("com.miHoYo.ys.bilibili"))
    }

    @Test fun waitAndPacingMustAgree() {
        assertTrue(StarRailEngine.hasFrameFields(layout::getValue))
        for (field in layout.keys) {
            assertFalse(StarRailEngine.hasFrameFields { if (it == field) 0 else layout.getValue(it) })
        }
        assertFalse(StarRailEngine.hasFrameFields { if (it == 0x2457230L) layout.getValue(it) + 1024 else layout.getValue(it) })
        // Target register allocation may change without changing the actual setting.
        assertTrue(StarRailEngine.hasFrameFields { if (it == 0x2457230L) layout.getValue(it) + 1 else layout.getValue(it) })
    }

    @Test fun scopedUiHasAProfileBeforePreferencesExistAndWithAllOptionsOff() {
        val session = StarRailSessionProfile()
        val empty = StarRailProfile.read(emptyMap<String, Any>())
        val disabled = StarRailProfile.read(mapOf(
            GenshinEngine.FPS to 0, GenshinEngine.RES to "ORIGINAL",
            GenshinEngine.PC_UI to false, GenshinEngine.ANTI_FADE to false,
            GenshinCaption.ENABLED to false,
        ))
        assertEquals(empty, session.active)
        assertEquals(disabled, session.active)
        assertTrue(session.update(empty))
        assertFalse(session.update(disabled))
        assertEquals(disabled, session.active)
    }

    @Test fun gameMenuOnlyAcceptsConfirmedChoicesAndPreservesUnlistedTargets() {
        val menu = StarRailFrameMenu
        for (value in 0..999) {
            val listed = value in listOf(30, 60, 90, 120)
            assertEquals(listed, menu.canConfirm(true, 121, 121, value))
            assertFalse(menu.canConfirm(false, 121, 121, value))
            assertFalse(menu.canConfirm(true, 165, 121, value))
            assertEquals(menu.DISABLED, menu.selection(false, value, 90))
            val expected = if (listed) value else if (value == 0) 0 else 90
            assertEquals(expected, menu.selection(true, value, 90))
        }
        assertEquals(0, menu.selection(true, 121, 165))
    }

    @Test fun presetsAreExactAndOnlyLegacyOffsetsAreMigrated() {
        assertEquals(listOf(90, 120, 144, 165), StarRailEngine.rates)
        for (fps in 0..999) {
            val prefs = mapOf(GenshinEngine.FPS to fps)
            val expected = if (fps == 91 || fps == 121) fps - 1 else fps
            assertEquals(expected, StarRailProfile.read(prefs).fps)
            assertEquals(fps, StarRailProfile.read(prefs + (StarRailEngine.EXACT_FPS to true)).fps)
        }
    }

    @Test fun bothGameAndAssistantUseTheSameLiveFps() {
        val session = StarRailSessionProfile()
        val prefs = mutableMapOf<String, Any>(GenshinEngine.FPS to 121, StarRailEngine.EXACT_FPS to true)
        assertTrue(session.update(StarRailProfile.read(prefs)))
        assertEquals(StarRailFrameMenu.DISABLED, session.active.menuRate)
        prefs[StarRailFrameMenu.ENABLED] = true
        for (fps in listOf(120, 90, 60, 30)) {
            prefs[GenshinEngine.FPS] = fps
            prefs[StarRailFrameMenu.LAST_CHOICE] = fps
            assertTrue(session.update(StarRailProfile.read(prefs)))
            assertEquals(fps, session.active.menuRate)
            assertEquals(fps, session.active.fps)
            prefs[GenshinEngine.FPS] = 121
            assertTrue(session.update(StarRailProfile.read(prefs)))
            assertEquals(121, session.active.fps)
            assertEquals(fps, session.active.menuRate)
        }
        prefs[StarRailFrameMenu.ENABLED] = false
        assertTrue(session.update(StarRailProfile.read(prefs)))
        assertEquals(StarRailFrameMenu.DISABLED, session.active.menuRate)
    }

    @Test fun firstSuccessfulReadAfterStartupStillPicksUpTheSavedLayout() {
        val session = StarRailSessionProfile()
        val initial = session.active
        val saved = initial.copy(fps = 121, pcUi = true, antiFade = true, hideUid = true)
        assertTrue(session.update(saved))
        assertEquals(saved, session.active)
        assertFalse(session.update(saved.copy(pcUi = false, antiFade = false)))
        assertTrue(session.update(initial))
        assertEquals(initial.copy(pcUi = true, antiFade = true), session.active)
    }

    @Test fun onlyChangesAValidNonDefaultTarget() {
        for (mode in 0..2) {
            assertTrue(StarRailEngine.shouldSetRate(121, 30, mode))
            assertTrue(StarRailEngine.shouldSetRate(137, -1, mode))
            assertFalse(StarRailEngine.shouldSetRate(0, 60, mode))
            assertFalse(StarRailEngine.shouldSetRate(121, 121, mode))
            assertFalse(StarRailEngine.shouldSetRate(1000, 60, mode))
            assertFalse(StarRailEngine.shouldSetRate(120, -2, mode))
        }
        assertFalse(StarRailEngine.shouldSetRate(120, 60, 3))
    }

    @Test fun readWhenPlayerStartsAndKeepTheActiveLayout() {
        val prefs = mutableMapOf<String, Any>()
        val original = StarRailProfile.read(prefs)
        assertEquals(0, original.fps)
        assertFalse(original.nativeResolution)
        assertFalse(original.pcUi)
        prefs[GenshinEngine.RES] = "NATIVE"
        prefs[GenshinEngine.FPS] = 121
        prefs[GenshinEngine.PC_UI] = true
        prefs[GenshinEngine.ANTI_FADE] = true
        prefs[GenshinCaption.ENABLED] = true
        val launch = StarRailProfile.read(prefs)
        assertTrue(launch.hideUid)
        assertTrue(launch.nativeResolution && launch.pcUi && launch.antiFade)
        assertEquals(120, launch.fps)
        prefs.clear()
        val returned = launch.withLiveSettings(StarRailProfile.read(prefs))
        assertTrue(returned.antiFade && returned.pcUi)
        assertFalse(returned.hideUid)
        assertFalse(returned.nativeResolution)
        assertEquals(0, returned.fps)
        assertEquals(launch, returned.withLiveSettings(launch))
        assertEquals(original, StarRailProfile.read(mapOf(
            GenshinEngine.RES to 99, GenshinEngine.FPS to 1000,
            GenshinEngine.PC_UI to 1, GenshinEngine.ANTI_FADE to "true",
        )))
    }

    @Test fun preserveTheLastTargetSetByTheGame() {
        val rate = StarRailRateOverride()
        assertNull(rate.target(0, 60, 1))
        assertEquals(121, rate.target(121, -1, 1))
        assertEquals(121, rate.target(121, 60, 1))
        assertNull(rate.target(121, 121, 1))
        assertEquals(91, rate.target(91, 121, 1))
        assertNull(rate.target(0, 91, 4))
        assertTrue(rate.pending)
        assertEquals(60, rate.target(0, 91, 1))
        assertFalse(rate.pending)
        assertNull(rate.target(0, 60, 1))
        assertEquals(121, rate.target(121, 60, 1))
        assertNull(rate.target(0, 30, 1))
        assertNull(rate.target(0, 121, 1))
        assertNull(rate.target(121, 121, 1))
        assertFalse(rate.pending)
    }
}
