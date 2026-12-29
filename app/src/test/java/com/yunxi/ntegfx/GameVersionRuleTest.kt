package com.yunxi.ntegfx

import com.yunxi.ntegfx.data.Channel
import com.yunxi.ntegfx.data.PetitRegion
import com.yunxi.ntegfx.data.GameVersionRule
import com.yunxi.ntegfx.data.GameVersionRule.*
import com.yunxi.ntegfx.data.GenshinRegion
import com.yunxi.ntegfx.wuwa.GameServer
import org.junit.Assert.*
import org.junit.Test

class GameVersionRuleTest {
    @Test fun wuwaUsesOnlyTheCompleteVersionName() {
        listOf("4.0.0", "4.0.1", "4.0.8", "4.0.10", "4.0.128").forEach {
            assertTrue(WUWA.allows(it))
            assertTrue(WUWA.allows(it, "com.kurogame.mingchao.bilibili"))
        }
        listOf(null, "", "3.8.0", "3.8.1", "4.0", "4.0.", "4.0.X", "4.0.0.1", "4.0.1_beta",
            " 4.0.0", "4.0.0\n", "4.1.0", "14.0.0", "4.10.0", "4a0b9", "4.0.-1").forEach {
            assertFalse(it, WUWA.allows(it))
        }
        assertFalse(WUWA.allows("4.0.2", "other"))
    }

    @Test fun nteRequiresAnExplicitPatchOnTheThreeSupportedServers() {
        for (channel in listOf(Channel.OFFICIAL, Channel.BILI, Channel.INTL)) {
            assertEquals(NTE, GameVersionRule.forPackage(channel.pkg))
            for (version in listOf("1.6.0", "1.6.12", "1.6.101"))
                assertTrue("$channel $version", NTE.allows(version, channel.pkg))
            for (version in listOf(null, "", "1.6", "1.6.", "1.6.X", "1.60.0", "1.5.9", "1.7.0",
                    "1.6.1_beta", "1.6.1.1", "11.6.0", "1.6.-1", "1.6.0 ", " 1.6.1", "1.6.0\n"))
                assertFalse("$channel $version", NTE.allows(version, channel.pkg))
        }
        for (channel in listOf(Channel.GLOBAL, Channel.PW)) {
            assertEquals(NTE, GameVersionRule.forPackage(channel.pkg))
            assertFalse(NTE.allows("1.6.0", channel.pkg))
        }
    }

    @Test fun genshinAcceptsProductionBuildIdsAndOnlyTheTwoSupportedServers() {
        for (region in listOf(GenshinRegion.OFFICIAL, GenshinRegion.BILIBILI)) {
            assertEquals(GENSHIN, GameVersionRule.forPackage(region.pkg))
            for (version in listOf("7.3.0_49735282_49816948", "7.3.12", "7.3.1_123", "7.3.0"))
                assertTrue("$region $version", GENSHIN.allows(version, region.pkg))
            for (version in listOf(null, "", "7.3", "7.3.", "7.3.X", "7.30.0", "7.2.9", "7.4.0",
                    "7.4.0_49735282_49816948", "7.3.0_", "7.3.0_beta", "7.3.0.1", "7.3.0\n", "17.3.0"))
                assertFalse("$region $version", GENSHIN.allows(version, region.pkg))
        }
        assertEquals(GENSHIN, GameVersionRule.forPackage(GenshinRegion.GLOBAL.pkg))
        assertFalse(GENSHIN.allows("7.3.0_49735282_49816948", GenshinRegion.GLOBAL.pkg))
    }

    @Test fun wuwaUsesTheSameVersionCheckForAllThreeServers() {
        assertEquals(3, GameServer.values().size)
        for (server in GameServer.values()) {
            assertEquals(WUWA, GameVersionRule.forPackage(server.packageName))
            for (version in listOf("4.0.0", "4.0.10", "4.0.128", "4.0", "4.1.0", "4.0.1.2", null)) {
                assertEquals(GameServer.supportsModule(server.packageName, version),
                    WUWA.allows(version, server.packageName))
            }
        }
    }

    @Test fun petitRequiresACompleteOneZeroPatchVersionOnEveryServer() {
        for (region in PetitRegion.entries) {
            assertEquals(PETIT, GameVersionRule.forPackage(region.pkg))
            for (version in listOf("1.0.0", "1.0.1", "1.0.123"))
                assertTrue("$region $version", PETIT.allows(version, region.pkg))
            for (version in listOf(null, "", "1.0", "1.0.", "1.0.x", "1.1.0", "2.0.0", "11.0.1",
                    "1.0.0.1", "1.0.1_beta", "1.0.0_123", " 1.0.0", "1.0.0\n"))
                assertFalse("$region $version", PETIT.allows(version, region.pkg))
        }
    }

    @Test fun zenlessRequiresTheExactChineseBuild() {
        val pkg = "com.miHoYo.Nap"
        assertEquals(ZZZ, GameVersionRule.forPackage(pkg))
        assertTrue(ZZZ.allows("3.4.0"))
        assertTrue(ZZZ.allowsInstalled("3.4.0", pkg, 451L))
        for (code in listOf(0L, 450L, 452L, (1L shl 32) + 451L)) {
            assertFalse(ZZZ.allowsInstalled("3.4.0", pkg, code))
        }
        for (version in listOf(null, "", "3.4", "3.4.1", "3.4.0_451", "3.4.0-beta", " 3.4.0", "3.4.0\n")) {
            assertFalse(ZZZ.allowsInstalled(version, pkg, 451L))
        }
        for (other in listOf("com.miHoYo.Nap.bilibili", "com.HoYoverse.Nap")) {
            assertEquals(ZZZ, GameVersionRule.forPackage(other))
            assertFalse(ZZZ.allowsInstalled("3.4.0", other, 451L))
        }
        assertFalse(ZZZ.allowsInstalled("3.4.0", "$pkg:helper", 451L))
    }

    @Test fun unrelatedGamesAreNotSubjectToTheseChecks() {
        for (channel in Channel.entries.filterNot { it.usesIni || it == Channel.GENSHIN || it == Channel.PETIT || it == Channel.ZZZ })
            assertNull(GameVersionRule.forPackage(channel.pkg))
        assertNull(GameVersionRule.forPackage("com.example.other"))
        for (rule in GameVersionRule.entries) {
            for (version in listOf("7.3.0", "1.6.0", "4.0.0", "1.0.0", "3.4.0"))
                assertFalse(rule.allows(version, "com.example.other"))
        }
    }
}
