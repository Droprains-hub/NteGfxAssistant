package com.yunxi.ntegfx

import com.yunxi.ntegfx.core.config.ConfigCodec
import com.yunxi.ntegfx.core.config.ConfigSchema
import com.yunxi.ntegfx.core.config.DeviceProfileProbe
import com.yunxi.ntegfx.data.Channel
import com.yunxi.ntegfx.data.ChannelKind
import com.yunxi.ntegfx.data.GenshinRegion
import com.yunxi.ntegfx.data.StarRailRegion
import com.yunxi.ntegfx.data.ZenlessRegion
import com.yunxi.ntegfx.data.GfxParams
import com.yunxi.ntegfx.data.PetitFpsOptions
import com.yunxi.ntegfx.data.SilverRegion
import com.yunxi.ntegfx.silver.SilverPaths
import com.yunxi.ntegfx.silver.SilverFps
import androidx.compose.ui.unit.dp
import com.yunxi.ntegfx.ui.components.configColumnCount
import com.yunxi.ntegfx.ui.config.installedFirst
import com.yunxi.ntegfx.ui.config.pickerGames
import com.yunxi.ntegfx.ui.text.UiStrings
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class GameSupportTest {
    private val zenlessDisplayOnly = listOf("com.miHoYo.Nap.bilibili", "com.HoYoverse.Nap")

    @Test fun silverGlobalUsesItsOwnPackageAndBackups() {
        val pkg = "com.elementagames.silverpalace.google"
        for (english in listOf(false, true)) {
            val strings = UiStrings(english)
            val game = pickerGames(strings).single { it.title == strings.silverGame }
            assertTrue(game.installed(setOf(pkg)))
            assertEquals(if (english) "Global" else "国际服", game.servers.single { it.pkg == pkg }.label)
        }
        val paths = SilverPaths(requireNotNull(SilverRegion.ofPackage(pkg)))
        assertEquals("/sdcard/Android/data/$pkg/files", paths.filesDir)
        assertEquals(SilverRegion.entries.size, SilverRegion.entries.map { SilverPaths(it).backupDir }.distinct().size)
    }

    @Test fun tabletColumnsRespectAvailableSpaceAndFontSize() {
        assertEquals(3, configColumnCount(1040.dp, 1f, true))
        assertEquals(2, configColumnCount(1040.dp, 1.3f, true))
        assertEquals(2, configColumnCount(720.dp, 1f, true))
        assertEquals(1, configColumnCount(590.dp, 1f, true))
        assertEquals(1, configColumnCount(1040.dp, 1f, false))
    }

    @Test fun everySelectableServerHasALabelAndPackage() {
        val games = pickerGames(UiStrings(false))
        assertEquals(9, games.count { it.supported })
        games.forEach { game ->
            assertFalse(game.title.contains("测试"))
            game.servers.filterNot { it.pkg in zenlessDisplayOnly }.forEach { server ->
                assertTrue(server.label.isNotBlank())
                assertTrue(server.pkg.isNotBlank())
            }
        }
    }

    @Test fun installationIsCheckedAcrossAllRegions() {
        val packages = setOf("com.kurogame.mingchao.bilibili", "com.happyelements.silverpalace", "com.miHoYo.Yuanshen", "com.miHoYo.hkrpg.bilibili")
        val sorted = pickerGames(UiStrings(false)).reversed().installedFirst(packages)
        assertEquals(setOf("鸣潮", "白银之城", "原神", "崩坏：星穹铁道"), sorted.take(4).map { it.title }.toSet())
        assertTrue(sorted.drop(4).all { it.supported && !it.installed(packages) })
        assertEquals(3, sorted.single { it.title == "崩坏：星穹铁道" }.servers.size)
    }

    @Test fun zenlessOnlyConfiguresTheOfficialChineseClient() {
        val pkg = "com.miHoYo.Nap"
        assertEquals(pkg, ZenlessRegion.pkg)
        assertEquals(Channel.ZZZ, Channel.ofPackage(pkg))
        assertEquals(ChannelKind.ZZZ, Channel.ZZZ.kind)
        assertFalse(Channel.ZZZ.usesIni)
        assertEquals("zenless", ZenlessRegion.prefs)
        assertTrue((GenshinRegion.entries + StarRailRegion.entries).none { it.prefs == ZenlessRegion.prefs })
        val scope = File("src/main/resources/META-INF/xposed/scope.list").readLines()
        assertEquals(1, scope.count { it == pkg })
        for (other in zenlessDisplayOnly + "$pkg:helper") {
            assertNull(Channel.ofPackage(other))
            assertFalse(other in scope)
        }
    }

    @Test fun zenlessPickerUsesTheSameRegionLabelsAndUnavailableHintsAsGenshin() {
        val pkg = "com.miHoYo.Nap"
        val clients = listOf(pkg) + zenlessDisplayOnly
        for (english in listOf(false, true)) {
            val strings = UiStrings(english)
            val games = pickerGames(strings)
            val game = games.single { it.title == if (english) "Zenless Zone Zero" else "绝区零" }
            assertEquals(R.drawable.game_zzz_icon, game.icon)
            assertNull(game.unavailableMessage)
            val genshin = games.single { it.title == strings.channelName(Channel.GENSHIN) }
            assertEquals(clients, game.servers.map { it.pkg })
            assertEquals(genshin.servers.map { it.label }, game.servers.map { it.label })
            assertTrue(game.servers.all { it.showDetails })
            val unsupported = genshin.servers.single { !it.supported }.unavailableMessage
            game.servers.drop(1).forEach {
                assertFalse(it.supported)
                assertEquals(unsupported, it.unavailableMessage)
                assertFalse(it.selectable(clients.toSet()))
                assertEquals(game, games.installedFirst(setOf(it.pkg)).first())
            }
            val server = game.servers.single { it.supported }
            assertEquals(pkg, server.pkg)
            assertEquals(if (english) "CN" else "官服", server.label)
            assertNull(server.unavailableMessage)
            assertTrue(server.selectable(setOf(pkg)))
            assertFalse(server.selectable(clients.drop(1).toSet()))
            assertEquals(game, games.installedFirst(setOf(pkg)).first())
        }
    }

    @Test fun unsupportedServersStayUnavailableEvenWhenInstalled() {
        val disabled = setOf("com.miHoYo.hkrpg.bilibili", "com.HoYoverse.hkrpgoversea",
            "com.miHoYo.GenshinImpact", "tw.com.iwplay.nte", "com.pwrd.yh.laohu") + zenlessDisplayOnly
        for (english in listOf(false, true)) {
            val strings = UiStrings(english)
            val games = pickerGames(strings)
            val all = games.flatMap { it.servers }
            val installed = all.map { it.pkg }.toSet()
            val global = all.single { it.pkg == "com.miHoYo.GenshinImpact" }
            assertEquals(if (english) "Not supported" else "未适配", global.unavailableMessage)
            assertFalse(global.selectable(installed))
            for (pkg in listOf("com.miHoYo.Yuanshen", "com.miHoYo.ys.bilibili")) {
                val region = all.single { it.pkg == pkg }
                assertTrue(region.selectable(installed))
                assertNull(region.unavailableMessage)
            }
            val rail = games.single { game -> game.servers.any { it.pkg == "com.miHoYo.hkrpg" } }
            assertEquals(if (english) listOf("CN", "Bilibili", "Global") else listOf("官服", "B服", "国际服"),
                rail.servers.map { it.label })
            val unsupported = if (english) "This game version isn't supported yet. Please wait for a future update."
                else "尚未支持该游戏版本，请等待后续适配"
            listOf(strings.unsupportedGameVersion, strings.serverNotSupportedYet,
                strings.anfPatchMissing, strings.anfPatchUnsupported, strings.azurLspUnsupportedBuild,
                strings.petitLspUnsupportedBuild, strings.unityFpsError("unsupported_build:123"))
                .forEach { assertEquals(unsupported, it) }
            assertNotEquals(unsupported, strings.unityFpsError("no_lib"))
            assertNotEquals(unsupported, strings.petitPrefsNoBlob)
            assertEquals(disabled, all.filterNot { it.supported }.map { it.pkg }.toSet())
            assertEquals(disabled, all.filterNot { it.selectable(installed) }.map { it.pkg }.toSet())
            assertTrue(all.none { it.selectable(emptySet()) })
        }
    }

    @Test fun silverLimitPreservesOtherCommands() {
        assertEquals(listOf(0, 91, 120, 144, 165), SilverFps.options)
        val original = "cmd=r.ScreenPercentage 100\r\n"
        for (target in listOf(61, 91, 120, 144, 165, 173, 240)) {
            val applied = SilverFps.update(original + "fps=60\r\n", target)
            assertEquals(original + "fps=$target\r\n", applied)
            assertEquals(target, SilverFps.current(applied))
            assertEquals(original, SilverFps.update(applied, 0))
        }
        for (invalid in listOf(-1, 1, 30, 60, 241)) {
            assertThrows(IllegalArgumentException::class.java) { SilverFps.update("", invalid) }
        }
        assertThrows(IllegalStateException::class.java) { SilverFps.update("cmd=t.MaxFPS 90", 120) }
    }

    @Test fun sixtyFpsWithoutBoostDoesNotNeedTheNativeLibrary() {
        assertFalse(PetitFpsOptions.needsNative(60, false))
        assertFalse(PetitFpsOptions.needsNative(null, false))
        assertTrue(PetitFpsOptions.needsNative(null, true))
        assertTrue(PetitFpsOptions.needsNative(60, true))
        assertTrue(PetitFpsOptions.needsNative(120, false))
    }

    @Test fun missingMaliProfileIsRepairedEvenWithoutTheLog() {
        val profile = "Android_Mali_G1_Ultra_MC12"
        val log = "LogAndroid: Selected Device Profile: [Android_Mali_G1_Ultra_MC12]"
        assertEquals(profile, DeviceProfileProbe.parse(log))
        val template = "[$profile DeviceProfile]\nCVars=r.MobileContentScaleFactor=1\n"
        val old = "[Android_Default DeviceProfile]\nCVars=r.MobileContentScaleFactor=2\n"
        val updated = ConfigCodec.buildDeviceProfiles(old, GfxParams(renderScale = 2.5f), template)
        assertEquals("2.5", ConfigCodec.readProfileCvar(updated, profile, ConfigSchema.KEY_CONTENT_SCALE))
        assertEquals("100", ConfigCodec.readProfileCvar(updated, profile, ConfigSchema.KEY_R_SCREEN_PERCENT))
        assertEquals("0", ConfigCodec.readProfileCvar(updated, profile, ConfigSchema.KEY_LARGE_DEVIATION))
        val second = ConfigCodec.buildDeviceProfiles(updated, GfxParams(renderScale = 3f), template, listOf(profile))
        assertEquals(1, second.lines().count { it == "[$profile DeviceProfile]" })
        assertEquals("3", ConfigCodec.readProfileCvar(second, profile, ConfigSchema.KEY_CONTENT_SCALE))
    }
}
