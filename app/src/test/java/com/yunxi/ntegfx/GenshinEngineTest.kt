package com.yunxi.ntegfx

import com.yunxi.ntegfx.data.EndfieldResolution
import com.yunxi.ntegfx.data.GenshinEngine
import com.yunxi.ntegfx.data.GenshinLevel
import com.yunxi.ntegfx.data.GenshinDistances
import com.yunxi.ntegfx.data.GenshinRenderSettings
import com.yunxi.ntegfx.data.GenshinResolution
import com.yunxi.ntegfx.data.GenshinRegion
import com.yunxi.ntegfx.data.Channel
import com.yunxi.ntegfx.ui.config.genshinFrameWarning
import androidx.compose.ui.text.font.FontWeight
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GenshinEngineTest {
    @Test fun starRailManualRatesStillDefaultToGameControlOutsideRange() {
        for (rate in 1..999) assertEquals(rate, GenshinEngine.rate(rate))
        for (rate in listOf(-1, 0, 1000, Int.MAX_VALUE)) assertEquals(0, GenshinEngine.rate(rate))
    }

    @Test fun frameMenuIgnoresLegacyRatesAndRequiresASupportedServer() {
        val legacy = mapOf(GenshinEngine.FPS to 121)
        val enabled = mapOf(GenshinEngine.FRAME_MENU to true)
        for (server in GenshinRegion.entries) {
            val supported = server == GenshinRegion.OFFICIAL || server == GenshinRegion.BILIBILI
            assertEquals(false, GenshinEngine.frameMenuEnabled(server, legacy))
            assertEquals(false, GenshinEngine.frameMenuEnabled(server, legacy + (GenshinEngine.FRAME_MENU to false)))
            assertEquals(supported, GenshinEngine.frameMenuEnabled(server, enabled))
            assertEquals(supported, GenshinEngine.frameMenuEnabled(server, legacy + enabled))
        }
    }

    @Test fun serversAreIsolated() {
        assertEquals(GenshinRegion.OFFICIAL, GenshinRegion.saved("GENSHIN"))
        assertEquals("genshin", GenshinRegion.OFFICIAL.prefs)
        assertEquals(listOf("com.miHoYo.Yuanshen", "com.miHoYo.ys.bilibili", "com.miHoYo.GenshinImpact"),
            GenshinRegion.entries.map { it.pkg })
        assertEquals(3, GenshinRegion.entries.map { it.prefs }.distinct().size)
        for (region in GenshinRegion.entries) {
            assertEquals(Channel.GENSHIN, Channel.ofPackage(region.pkg))
            assertEquals(region, GenshinRegion.ofPackage(region.pkg))
            val selectable = region.takeUnless { it == GenshinRegion.GLOBAL }
            assertEquals(selectable, GenshinRegion.supportedPackage(region.pkg))
            assertEquals(selectable, GenshinRegion.saved(region.name))
            assertNull(GenshinRegion.ofPackage(region.pkg + ":helper"))
        }
    }

    @Test fun graphicsExtrasFollowSupportedMainProcessesWithoutAPreference() {
        val enabled = GenshinRegion.entries.filter { it.hasGraphicsExtras }.map { it.pkg }
        assertEquals(listOf("com.miHoYo.Yuanshen", "com.miHoYo.ys.bilibili"), enabled)
        assertNull(GenshinRegion.ofPackage("com.miHoYo.Yuanshen:push"))
        assertNull(GenshinRegion.ofPackage("com.miHoYo.hkrpg"))
    }

    @Test fun warningEmphasizesOnlyTheThreeChallenges() {
        val warning = genshinFrameWarning(false)
        assertEquals("禁止使用本功能挑战深境螺旋、幻想真境剧诗和幽境危战", warning.text)
        assertEquals(listOf("深境螺旋", "幻想真境剧诗", "幽境危战"), warning.spanStyles.map {
            assertEquals(FontWeight.Bold, it.item.fontWeight)
            warning.text.substring(it.start, it.end)
        })
        assertEquals(3, genshinFrameWarning(true).spanStyles.size)
    }

    @Test fun oldDisabledTiersStayOffAndStarRailRemainsTwoWay() {
        for (name in listOf(null,"K1","K2","ORIGINAL","unknown")) {
            assertEquals(EndfieldResolution.ORIGINAL, GenshinEngine.resolution(name))
            assertEquals(GenshinResolution.ORIGINAL, GenshinResolution.read(name))
        }
        for (name in listOf("NATIVE","K3")) {
            assertEquals(EndfieldResolution.NATIVE, GenshinEngine.resolution(name))
            assertEquals(GenshinResolution.NATIVE, GenshinResolution.read(name))
        }
        for (tier in GenshinResolution.entries) assertEquals(tier, GenshinResolution.read(tier.stored))
        for (tier in listOf(GenshinResolution.K1, GenshinResolution.K2)) {
            assertEquals(EndfieldResolution.ORIGINAL, GenshinEngine.resolution(tier.stored))
        }
    }

    @Test fun landscapeTargetsAreCappedAndAdaptToTheShortEdge() {
        assertNull(GenshinResolution.ORIGINAL.dimensions(2880, 1800))
        assertEquals(1728 to 1080, GenshinResolution.K1.dimensions(1800, 2880))
        assertEquals(2304 to 1440, GenshinResolution.K2.dimensions(2880, 1800))
        assertEquals(2880 to 1800, GenshinResolution.NATIVE.dimensions(1800, 2880))
        assertEquals(1800 to 810, GenshinResolution.K1.dimensions(2400, 1080))
        assertEquals(2160 to 972, GenshinResolution.K2.dimensions(1080, 2400))
        for ((w, h) in listOf(1280 to 720, 2780 to 1264, 2399 to 1079, 3120 to 1440, 3840 to 2160)) {
            val low = checkNotNull(GenshinResolution.K1.dimensions(w, h))
            val mid = checkNotNull(GenshinResolution.K2.dimensions(w, h))
            assertTrue(low.second < mid.second && mid.second < h)
            assertTrue(low.second <= 1080 && mid.second <= 1440)
            assertEquals(w to h, GenshinResolution.NATIVE.dimensions(w, h))
            for ((x, y) in listOf(low, mid)) {
                assertTrue(x % 2 == 0 && y % 2 == 0)
                assertTrue(kotlin.math.abs(x - w.toDouble() * y / h) <= 1.0)
            }
        }
        for (tier in GenshinResolution.entries) {
            assertNull(tier.dimensions(0, 1080))
            assertNull(tier.dimensions(1920, -1))
            assertNull(tier.dimensions(9000, 3000))
        }
    }

    @Test fun invalidAndRetiredPreferencesFallBackToOriginal() {
        assertEquals(GenshinRenderSettings(), GenshinRenderSettings.read(emptyMap<String, Any>()))
        assertEquals(GenshinRenderSettings(), GenshinRenderSettings.read(mapOf(
            GenshinEngine.RES to 1, GenshinEngine.EFFECTS to "true",
            GenshinEngine.VEGETATION to -1, GenshinEngine.TERRAIN to 4,
            GenshinEngine.CHARACTERS to "7", GenshinEngine.BUILDINGS to 3,
            GenshinEngine.LIGHT to "2", GenshinEngine.TEXTURE to Int.MAX_VALUE,
        )))
        for (old in listOf(0, 1, 2, 3, 5, 7)) {
            assertEquals(GenshinRenderSettings(), GenshinRenderSettings.read(mapOf("scene_distance" to old)))
        }
    }

    @Test fun distanceLevelsKeepIndependentMultipliersAndNativeQualityIndices() {
        val levels = GenshinLevel.entries
        assertEquals(listOf(1, 2, 5, 7), levels.map { it.multiplier })
        assertEquals(listOf(0, 1, 2, 3), levels.map { it.index })
        for (v in levels) for (c in levels) for (scene in levels) {
            val settings = GenshinRenderSettings.read(mapOf(
                "scene_distance" to 3,
                GenshinEngine.VEGETATION to v.multiplier,
                GenshinEngine.CHARACTERS to c.multiplier,
                GenshinEngine.BUILDINGS to scene.multiplier,
            ))
            val expected = GenshinDistances(v, c, scene)
            assertEquals(expected != GenshinDistances(), settings.distanceEnabled)
            assertEquals(expected, settings.activeDistances)
        }
    }

    @Test fun legacyDistantScenePrefersBuildingsThenHighestQuality() {
        val mixed = mapOf(GenshinEngine.TERRAIN to 1, GenshinEngine.LIGHT to 3, GenshinEngine.TEXTURE to 2)
        fun scene(values: Map<String, Int>) = GenshinRenderSettings.read(values).activeDistances.distantScene
        assertEquals(GenshinLevel.LOW, scene(mixed + (GenshinEngine.BUILDINGS to 2)))
        assertEquals(GenshinLevel.HIGH, scene(mixed + (GenshinEngine.BUILDINGS to 1)))
        assertEquals(GenshinLevel.MEDIUM, scene(mixed - GenshinEngine.LIGHT))
        assertEquals(GenshinLevel.LOW, scene(mapOf(GenshinEngine.TERRAIN to 1)))
    }

    @Test fun distanceSwitchPreservesSelectionsAndLeavesResolutionAndEffectsAlone() {
        val off = GenshinRenderSettings.read(mapOf(
            GenshinEngine.RES to "GS_2K", GenshinEngine.EFFECTS to true,
            GenshinEngine.DISTANCE_ENABLED to false, GenshinEngine.VEGETATION to 7,
            GenshinEngine.CHARACTERS to 2, GenshinEngine.BUILDINGS to 5,
            GenshinEngine.TERRAIN to 2, GenshinEngine.LIGHT to 2, GenshinEngine.TEXTURE to 2,
        ))
        val selected = GenshinDistances(GenshinLevel.HIGH, GenshinLevel.LOW, GenshinLevel.MEDIUM)
        assertEquals(GenshinRenderSettings(GenshinResolution.K2, effects = true, distances = selected), off)
        assertEquals(GenshinDistances(), off.activeDistances)
        assertEquals(selected, off.copy(distanceEnabled = true).activeDistances)
        assertTrue(GenshinRenderSettings.read(mapOf(GenshinEngine.DISTANCE_ENABLED to true)).distanceEnabled)
    }
}
