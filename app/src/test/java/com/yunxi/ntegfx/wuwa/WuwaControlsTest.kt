package com.yunxi.ntegfx.wuwa

import org.junit.Assert.*
import org.junit.Test

class WuwaControlsTest {
    @Test fun resolutionBoostLevels() {
        assertEquals(0, WuwaOptions().resolutionBoost)
        listOf("1.5", "2.0", "3.0").forEachIndexed { index, scale ->
            val level = index + 1
            assertEquals("../../../Client/Client.uproject -mcsf=$scale\n", ConfigRepository.resolutionCommand(level))
            assertTrue(WuwaOptions(force = true, resolutionBoost = level).precisionAvailable)
        }
    }

    private val precision = QualityParameter.find("perf_render_precision")
    private val distance = QualityParameter.find("render_distance")

    @Test fun detailRecordsRoundTripAndPreserveUnrelatedDraftChanges() {
        val original = WuwaOptions(force = true, values = mapOf(
            QualityParameter.RENDER_DISTANCE to "2",
            QualityParameter.COMBINED_REFLECTION to "1",
            "r.Color.Max" to "1.7"
        ))
        val draft = original.copy(plotEnabled = true)
        val menu = QualityParameter.ENTRIES.filter { it.isTierSwitch }
        assertEquals(listOf("combined_reflection", "static_mesh_detail", "distant_textures",
            "vegetation_detail", "texture_pool", "mesh_pool"), menu.map { it.key })
        assertEquals(QualityParameter.DETAIL_SELECTORS, menu.drop(1).map { it.cvarKeys.single() })
        assertEquals("00000", original.detailLevels)
        for (state in 0..1023) {
            val levels = (0..4).joinToString("") { ((state shr (it * 2)) and 3).toString() }
            assertTrue(WuwaDetails.valid(levels))
            val next = draft.withDetailLevels(levels, original)
            assertEquals(levels, next.detailLevels)
            assertTrue(next.plotEnabled)
            assertEquals(draft, next.withDetailLevels("00000"))
            assertEquals(original.appliedGraphics(false), next.appliedGraphics(false))
            for ((slot, entry) in menu.drop(1).withIndex()) {
                val edited = draft.update(entry, entry.valuesOf(3))
                assertEquals(levels.replaceRange(slot, slot + 1, "3"),
                    edited.withDetailLevels(levels, original).detailLevels)
                assertEquals(next, edited.withDetailLevels(levels, original, slot))
            }
        }
        for (invalid in listOf(null, "", "1", "123", "123100", "1234", "1\n20", "１２３０", "122 ")) {
            assertFalse(WuwaDetails.valid(invalid))
            assertSame(draft, draft.withDetailLevels(invalid))
        }
    }

    @Test fun detailControlsAreIndependentAndOnlyPublishedForSupportedAdvancedMode() {
        val controls = listOf("static_mesh_detail", "distant_textures", "vegetation_detail", "texture_pool", "mesh_pool")
            .map { QualityParameter.find(it) }
        val keys = listOf("Nte.StaticMeshDetail", "Nte.DistantTextures", "Nte.VegetationDetail", "Nte.TexturePool", "Nte.MeshPool")
        val base = WuwaOptions(force = true, values = mapOf(
            QualityParameter.COMBINED_REFLECTION to "2",
            QualityParameter.RENDER_DISTANCE to "1",
            "r.Color.Max" to "1.5",
        ))
        assertEquals(keys, controls.map { it.cvarKeys.single() })
        for (entry in controls) {
            assertTrue(entry.isTierSwitch)
            assertEquals(QualityParameter.Group.ADVANCED, entry.group)
            assertEquals(listOf("关", "低", "中", "高"), entry.tiers.map { it.label })
            assertTrue(entry.valuesOf(0).isEmpty())
            assertEquals(0, entry.defaultTier)
            for (invalid in listOf("0", "-1", "01", "2.0", "4", "x", "")) {
                val key = entry.cvarKeys.single()
                val bad = base.update(entry, mapOf(key to invalid))
                assertEquals(0, bad.tierFor(key))
                assertEquals(base.appliedGraphics(), bad.appliedGraphics())
            }
        }
        for (state in 0..1023) {
            var draft = base
            val expected = base.appliedGraphics().toMutableMap()
            controls.forEachIndexed { i, entry ->
                val tier = (state shr (2 * i)) and 3
                draft = draft.update(entry, entry.valuesOf(tier))
                if (tier > 0) expected[keys[i]] = tier.toString()
                assertEquals(tier, draft.tierFor(keys[i]))
            }
            assertEquals(expected, draft.appliedGraphics())
            assertEquals(expected - QualityParameter.RENDER_DISTANCE,
                draft.update(distance, distance.valuesOf(0)).appliedGraphics())
            assertEquals(base.appliedGraphics(false), draft.appliedGraphics(false))
            assertEquals(mapOf("r.Color.Max" to "1.5"), draft.copy(force = false).appliedGraphics())
            controls.forEachIndexed { i, entry ->
                assertEquals(expected - keys[i], draft.update(entry, entry.valuesOf(0)).appliedGraphics())
            }
        }
    }

    @Test fun combinedReflectionIsIndependentOfDistanceAndPreservesSeparateControls() {
        val old = QualityParameter.find("reflection_quality")
        val terrain = QualityParameter.find("terrain_reflection")
        val combined = QualityParameter.find("combined_reflection")
        val rows = QualityParameter.ENTRIES
        assertEquals(rows.indexOf(terrain) + 1, rows.indexOf(combined))
        assertEquals(listOf("关", "低", "中", "高"), combined.tiers.map { it.label })
        val draft = WuwaOptions(force = true)
            .update(old, old.valuesOf(3))
            .update(terrain, terrain.valuesOf(1))
            .update(distance, distance.valuesOf(1))
        for (tier in 1..3) {
            val next = draft.update(combined, combined.valuesOf(tier))
            assertEquals(tier, next.reflectionTier)
            assertEquals(mapOf(
                QualityParameter.COMBINED_REFLECTION to tier.toString(),
                QualityParameter.RENDER_DISTANCE to "1",
            ), next.appliedGraphics())
            assertEquals(draft.appliedGraphics(false), next.appliedGraphics(false))
            assertTrue(next.copy(force = false).appliedGraphics().isEmpty())
            assertEquals(draft, next.update(combined, combined.valuesOf(0)))
            assertEquals(draft.appliedGraphics(), next.update(combined, combined.valuesOf(0)).appliedGraphics())
        }
        for (invalid in listOf("0", "4", "01", "1.0", "1\n", "-2")) {
            val candidate = draft.update(combined, mapOf(QualityParameter.COMBINED_REFLECTION to invalid))
            assertEquals(0, candidate.reflectionTier)
            assertEquals(draft.appliedGraphics(), candidate.appliedGraphics())
        }
    }

    @Test fun separateDistancesReplaceManualViewOnlyOnSupportedVersions() {
        val view = QualityParameter.find("view_distance")
        val base = WuwaOptions(force = true, resolutionBoost = 3, values = precision.valuesOfSlider(1.3f))
            .update(view, view.valuesOf(2))
        assertFalse(distance.isExperimental)
        assertEquals(listOf("关", "开"), distance.tiers.map { it.label })
        assertEquals(-1, distance.tierOf(base.values))
        assertFalse(base.distanceSelected)
        assertTrue(distance.valuesOf(0).isEmpty())
        assertEquals(mapOf(QualityParameter.RENDER_DISTANCE to "1"), distance.valuesOf(1))
        for (mode in 1..2) {
            val opt = base.update(distance, mapOf(QualityParameter.RENDER_DISTANCE to mode.toString()))
            assertTrue(opt.distanceEnabled)
            assertTrue(opt.distanceSelected)
            assertTrue(opt.copy(force = false).distanceSelected)
            assertEquals(base.appliedGraphics() + (QualityParameter.RENDER_DISTANCE to mode.toString()),
                opt.appliedGraphics(true))
            assertEquals(base.appliedGraphics(false), opt.appliedGraphics(false))
            assertFalse(opt.appliedGraphics(true).containsKey("r.ViewDistanceScale"))
            assertEquals("4.0", opt.appliedGraphics(false)["r.ViewDistanceScale"])
            assertEquals(base, opt.update(distance, distance.valuesOf(0)))
            val automatic = opt.update(view, emptyMap())
            assertFalse(automatic.appliedGraphics().containsKey("r.ViewDistanceScale"))
            assertTrue(automatic.distanceEnabled)
            assertEquals(mapOf("r.ScreenPercentage" to "130"), opt.copy(force = false).appliedGraphics())
            assertFalse(opt.copy(force = false).distanceEnabled)
            assertEquals(mode.toString(), opt.copy(resolutionBoost = 0)
                .appliedGraphics()[QualityParameter.RENDER_DISTANCE])
        }
    }

    @Test fun distanceRecordsExpandOnceAndRejectInvalidOrMissingLevels() {
        assertEquals("11111", WuwaDistances.decode(null, false))
        assertEquals("33333", WuwaDistances.decode("", true))
        for (level in 1..3) {
            val text = level.toString()
            assertEquals(text.repeat(5), WuwaDistances.decode(text, false))
        }
        for (bad in listOf("0", "42222", "123", "12121x", "12312\n", "12x13", "222222")) {
            assertEquals("11111", WuwaDistances.decode(bad, false))
        }
        for (n in 0 until 243) {
            val record = n.toString(3).padStart(5, '0').map { it + 1 }.joinToString("")
            assertEquals(record, WuwaDistances.decode(record, false))
        }
    }

    @Test fun unsupportedDistanceChoicesAreNotPublished() {
        for (bad in listOf("", "0", "01", "1.5", "3", "10", "NaN", "1\nextra")) {
            val opt = WuwaOptions(force = true, values = mapOf(QualityParameter.RENDER_DISTANCE to bad))
            assertFalse(opt.distanceEnabled)
            assertTrue(opt.appliedGraphics().isEmpty())
        }
        assertFalse(QualityParameter.isExperimentalOverride(QualityParameter.RENDER_DISTANCE))
        assertTrue(QualityParameter.isExperimentalOverride("__far_render"))
    }

    @Test fun savedModsOnlyActivateTheModuleWhenEnabled() {
        assertFalse(GameServer.MODS_AVAILABLE)
        val saved = WuwaOptions(pc = listOf(PcMods.peach))
        assertFalse(saved.active)
        assertFalse(saved.copy(iunoMod = true).active)
        assertTrue(WuwaOptions(loginRoles = true).active)
        assertTrue(WuwaOptions(firstPerson = true).active)
    }

    @Test fun precisionOnlyRequiresResolutionBoost() {
        for (force in listOf(false, true)) for (boost in listOf(false, true)) {
            val options = WuwaOptions(force = force, resolutionBoost = if (boost) 3 else 0,
                values = precision.valuesOfSlider(1.3f) + ("r.Tonemapper.Sharpen" to "0.2"))
            val current = options.appliedGraphics()
            assertEquals(boost, options.precisionAvailable)
            assertEquals(if (boost) "130" else null, current["r.ScreenPercentage"])
            assertFalse(current.containsKey("r.MobileContentScaleFactor"))
            assertEquals("0.2", current["r.Tonemapper.Sharpen"])
            assertTrue(options.values.containsKey("r.MobileContentScaleFactor"))
        }
    }

    @Test fun collapsedAdvancedSettingsCannotLeakAnyOfTheirValues() {
        val advanced = QualityParameter.ENTRIES.filter { it.group == QualityParameter.Group.ADVANCED }
        val everyKey = advanced.flatMap { it.cvarKeys.asIterable() }.associateWith { "1" } +
            mapOf("r.SSR.Quality" to "4", "Nte.ObsoleteFeature" to "1")
        val disabled = WuwaOptions(values = everyKey)
        assertFalse(disabled.active)
        assertFalse(disabled.distanceEnabled)
        assertTrue(disabled.distanceSelected)
        val basic = mapOf(
            "r.ScreenPercentage" to "150", "r.Tonemapper.Sharpen" to "0.2",
            "r.Color.Min" to "0.1", "r.Color.Max" to "1.5",
            "r.Android.VulkanSetting" to "1"
        ) + QualityParameter.find("perf_frame_interpolation").valuesOf(1)
        for (supported in listOf(false, true)) {
            assertTrue(disabled.appliedGraphics(supported).isEmpty())
            val saved = disabled.copy(force = true, resolutionBoost = 2, values = everyKey + basic)
            val folded = saved.copy(force = false)
            assertEquals(basic, folded.appliedGraphics(supported))
            assertEquals(basic - "r.ScreenPercentage", folded.copy(resolutionBoost = 0).appliedGraphics(supported))
            assertEquals(saved, folded.copy(force = true))
            assertEquals(saved.appliedGraphics(supported), folded.copy(force = true).appliedGraphics(supported))
        }
    }

    @Test fun independentGroupsCanActivateTheModuleAlone() {
        val basic = QualityParameter.ENTRIES.filter {
            it.group == QualityParameter.Group.PERFORMANCE || it.group == QualityParameter.Group.PICTURE
        }
        for (entry in basic) {
            val values = entry.slider?.let { entry.valuesOfSlider(it.defaultValue) } ?: entry.valuesOf(1)
            val state = WuwaOptions(values = values)
            if (entry.key == "perf_render_precision") {
                assertFalse(state.active)
                assertTrue(state.copy(resolutionBoost = 1).active)
            } else {
                assertTrue(entry.key, state.active)
                assertEquals(values, state.appliedGraphics())
            }
            assertFalse(state.update(entry, emptyMap()).active)
        }
    }

    @Test fun sliderChangesAndResetsNeverChangeStartupResolution() {
        val active = WuwaOptions(force = true, resolutionBoost = 3)
        for (scale in 5..35) {
            val options = active.update(precision, precision.valuesOfSlider(scale / 10f))
            assertEquals(mapOf("r.ScreenPercentage" to (scale * 10).toString()), options.appliedGraphics())
            assertEquals("../../../Client/Client.uproject -mcsf=3.0\n", ConfigRepository.resolutionCommand(3))
            assertTrue(options.copy(resolutionBoost = 0).appliedGraphics().isEmpty())
            assertEquals(options, options.copy(resolutionBoost = 0).copy(resolutionBoost = 3))
            assertEquals(active, options.update(precision, emptyMap()))
        }
    }

    @Test fun legacyScaleDoesNotLeakIntoFrameMenuOrOtherOverrides() {
        val preferences = precision.valuesOfSlider(2f) + ("r.Android.VulkanSetting" to "1")
        val options = WuwaOptions(force = true, menu120 = true, values = preferences)
        val actual = options.appliedGraphics()
        assertFalse(actual.containsKey("r.ScreenPercentage"))
        assertFalse(actual.containsKey("r.MobileContentScaleFactor"))
        assertEquals("1", actual["r.Android.VulkanSetting"])
        assertFalse(actual.containsKey("r.AFME.Enable"))
        assertEquals(preferences, options.values)
        assertEquals("200", options.copy(resolutionBoost = 3).appliedGraphics()["r.ScreenPercentage"])
    }
}
