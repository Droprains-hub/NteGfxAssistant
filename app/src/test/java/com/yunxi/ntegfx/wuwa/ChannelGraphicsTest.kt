package com.yunxi.ntegfx.wuwa

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ChannelGraphicsTest {
    @get:Rule val temp = TemporaryFolder()
    private val renderer = "[/Script/Engine.RendererSettings]"
    private val vulkan = "r.Android.VulkanSetting"

    @Test fun vulkanStartupRestoresDifferentIniLayoutsExactly() {
        for (nl in listOf("\n", "\r\n")) for (raw in listOf(
            "", "[Core.System]", "[Core.System]\nPaths=foo\n", renderer, "$renderer\n",
            "$renderer\nr.MaxAnisotropy=16\n\n",
            "\uFEFF$renderer\n$vulkan=-1\n[Other]\n$vulkan=0\n",
            "$renderer\n $vulkan = 0 ; original\nx=1\n",
            "$renderer\n$vulkan=0", "$renderer\n$vulkan=1\n",
            "$renderer\n; $vulkan=0\n[Other]\n$vulkan=0\n",
            "$renderer\n$vulkan=0\n$vulkan=-1\n[Other]\n"
        )) {
            val ini = raw.replace("\n", nl)
            val on = VulkanStartup.edit(ini, true, null)
            assertTrue(on.content.contains("$vulkan=1"))
            val again = VulkanStartup.edit(on.content, true, on.previous)
            assertEquals(on.content, again.content)
            assertEquals(on.previous, again.previous)
            val off = VulkanStartup.edit(again.content, false, again.previous)
            assertEquals(ini, off.content)
            assertNull(off.previous)
        }
    }

    @Test fun vulkanDisablePreservesSubsequentChangesAndUnownedSettings() {
        val original = "$renderer\nr.MaxAnisotropy=16\n$vulkan=0\n"
        val on = VulkanStartup.edit(original, true, null)
        val changed = on.content.replace("=16", "=8")
        assertEquals(original.replace("=16", "=8"), VulkanStartup.edit(changed, false, on.previous).content)
        val gameOverride = changed.replace("$vulkan=1", "$vulkan=-1")
        assertEquals(gameOverride, VulkanStartup.edit(gameOverride, false, on.previous).content)
        assertEquals(on.content, VulkanStartup.edit(on.content, false, null).content)
        val created = VulkanStartup.edit("", true, null)
        val extra = created.content + "r.MaxAnisotropy=8\n"
        assertEquals("$renderer\nr.MaxAnisotropy=8\n", VulkanStartup.edit(extra, false, created.previous).content)
    }

    private val channels = mapOf(
        GameServer.CHINA_OFFICIAL to "com.kurogame.mingchao",
        GameServer.CHINA_BILIBILI to "com.kurogame.mingchao.bilibili",
        GameServer.GLOBAL to "com.kurogame.wutheringwaves.global",
    )

    @Test fun allChannelsUseTheirOwnExactPaths() {
        for ((server, pkg) in channels) {
            assertSame(server, GameServer.fromPackageName(pkg))
            val files = "/storage/emulated/0/Android/data/$pkg/files"
            assertEquals(files, server.filesDirectory)
            assertEquals("$files/UE4Game/Client", server.clientDirectory)
            assertEquals("$files/UE4Game/Client/Client/Saved/Config/Android", server.configDirectory)
            val dir = "$files/wuwa_hook"
            val commands = listOf(
                ConfigRepository.frameRateSettingsScript(dir, true, 90, false, true, 60, 0),
                ConfigRepository.antiFadeScript(dir, true),
                ConfigRepository.uidHideScript(dir, "1"),
                WuwaDistances.writeScript(files, 4, 2, false),
                WuwaDetails.publishScript(files, "11302"),
                WuwaDetails.changeScript(files, 2, 1, "11302")
            )
            for (command in commands) {
                assertTrue(command.contains("$files/"))
                for (other in channels.keys - server) assertFalse(command.contains("${other.filesDirectory}/"))
            }
            for (v in listOf("4.0.0", "4.0.12")) {
                assertTrue(GameServer.supportsModule(pkg, v))
                assertTrue(GameServer.supportsFrameMenu(pkg, v))
                assertTrue(GameServer.supportsLoginMedia(pkg, v))
                assertTrue(GameServer.supportsLoginTextures(pkg, v))
            }
            assertTrue(GameServer.supportsLoginCustomization(pkg))
            assertFalse(GameServer.supportsLoginCustomization("$pkg:service"))
            assertFalse(GameServer.supportsModule(pkg, "4.1.0"))
            assertFalse(GameServer.supportsConfiguration("$pkg:service", "4.0.0"))
            assertFalse(GameServer.supportsModule("$pkg.fake", "4.0.0"))
        }
    }

    @Test fun modProfilesRetainTheOriginalSettingsAndOnlyTargetTheSelectedServer() {
        assertFalse(GameServer.MODS_AVAILABLE)
        val cache = temp.newFolder("mod cache")
        for ((server, pkg) in channels) {
            val settings = if (server == GameServer.CHINA_OFFICIAL) "wuwa_presets" else "wuwa_$pkg"
            assertEquals(settings, server.settingsName)
            for (name in listOf("wuwa-pc-v1", "wuwa-originals")) {
                val expected = if (server == GameServer.CHINA_OFFICIAL) name else "$name-$pkg"
                assertEquals(expected, server.modStorageName(name))
            }
            val saved = "/storage/emulated/0/Android/data/$pkg/files/UE4Game/Client/Client/Saved/"
            assertEquals(saved, server.modDirectory)
            val scripts = listOf(
                HanfuPreset.install(cache, server.modDirectory),
                HanfuPreset.install(cache, server.modDirectory, true),
                HanfuPreset.status(server.modDirectory),
                HanfuPreset.clear(server.modDirectory)
            )
            for (script in scripts) {
                assertTrue(saved in script)
                assertTrue(HanfuPreset.ENABLE in script)
                for (other in channels.keys - server) assertFalse("${other.filesDirectory}/" in script)
            }
        }
    }

    @Test fun modActivationRequiresBothFilesInTheSameGameDirectory() {
        val roots = channels.mapValues { (_, pkg) -> temp.newFolder(pkg, "files") }
        for ((selected, files) in roots) {
            val saved = files.resolve("UE4Game/Client/Client/Saved")
            assertTrue(saved.mkdirs())
            val marker = saved.resolve(HanfuPreset.ENABLE)
            marker.writeText(PcFrost.MARKER)
            assertFalse(ConfigRepository.iunoEnabled(files))
            saved.resolve(HanfuPreset.PRINT).writeBytes(byteArrayOf(1))
            for ((server, root) in roots) {
                assertEquals(server.name, server == selected, ConfigRepository.iunoEnabled(root))
            }
            assertTrue(marker.delete())
            assertFalse(ConfigRepository.iunoEnabled(files))
        }
    }

    @Test fun precisionRetainsTheEntireSliderRangeAtEveryBoostLevel() {
        val row = QualityParameter.find("perf_render_precision")
        for (level in 0..3) for (tick in 5..35) {
            val saved = WuwaOptions(force = true, resolutionBoost = level)
                .update(row, row.valuesOfSlider(tick / 10f))
            val values = saved.appliedGraphics()
            assertEquals(if (level == 0) null else (tick * 10).toString(), values["r.ScreenPercentage"])
            assertFalse(values.containsKey("r.MobileContentScaleFactor"))
            assertEquals(values, saved.copy(force = false).appliedGraphics())
        }
    }

    @Test fun legacyFadeModesBecomeOneGlobalSwitchAndFirstPersonSuspendsIt() {
        for (mode in listOf(-1, 0, 1, 2, 3)) {
            val enabled = mode in 1..2
            val previous = WuwaOptions(antiFade = WuwaOptions.antiFadeFromStored(mode))
            assertEquals(enabled, previous.active)
            assertEquals(enabled, previous.effectiveAntiFade)
            assertEquals(if (enabled) 2 else 0, previous.storedFade)
            val camera = previous.copy(firstPerson = true)
            assertTrue(camera.active)
            assertFalse(camera.effectiveAntiFade)
            assertEquals(previous.storedFade, camera.storedFade)
            assertEquals(previous, camera.copy(firstPerson = false))
            assertTrue(previous.copy(hideUid = true).copy(antiFade = !enabled).hideUid)
        }
    }

    @Test fun allChannelsClearLegacyCharacterFlagsOnEveryToggle() {
        for (server in channels.keys) for (enabled in listOf(false, true)) {
            val lines = ConfigRepository.antiFadeScript(server.filesDirectory + "/wuwa_hook", enabled)
                .lineSequence().filter { it.startsWith("write_flag ") }.toList()
            assertEquals(listOf("write_flag anti_fade 0", "write_flag anti_fade_char -",
                "write_flag anti_fade_global " + if (enabled) "1" else "0"), lines)
        }
    }

    @Test fun standaloneReflectionTiersAndTerrainReturnAfterCombinedMode() {
        val quality = QualityParameter.find("reflection_quality")
        val landscape = QualityParameter.find("terrain_reflection")
        val group = QualityParameter.find("combined_reflection")
        for (i in quality.tiers.indices) for (j in landscape.tiers.indices) {
            val individual = quality.valuesOf(i) + landscape.valuesOf(j)
            val base = WuwaOptions(force = true, values = individual)
            val published = individual - setOf("r.Water.SingleLayer.RTR", "r.Roughness.Max",
                "r.SSGI.Enable", "r.SSGI.HalfRes")
            assertEquals(published, base.appliedGraphics())
            assertEquals(published, base.appliedGraphics(false))
            assertEquals(individual, base.values)
            if (i > 0) assertEquals(i, quality.tierOf(base.values))
            for (tier in 1..3) {
                val combined = base.update(group, group.valuesOf(tier))
                assertEquals(group.valuesOf(tier), combined.appliedGraphics())
                val restored = combined.update(group, group.valuesOf(0))
                assertEquals(individual, restored.values)
                assertEquals(published, restored.appliedGraphics())
            }
        }
    }
}
