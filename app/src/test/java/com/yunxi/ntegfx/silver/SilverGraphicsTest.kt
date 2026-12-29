package com.yunxi.ntegfx.silver

import com.yunxi.ntegfx.data.TonePreset
import com.yunxi.ntegfx.silver.SilverOption.*
import org.junit.Assert.*
import org.junit.Test

class SilverGraphicsTest {
    @Test fun nonRootModeLocksModuleSettings() {
        assertEquals(setOf(SATURATION, CONTRAST, WORLD), SilverOption.entries.filter { it.needsRoot }.toSet())
        val old = mapOf(VIEW to 1, CONTRAST to 115)
        val draft = mapOf(SCALE to 350, SATURATION to 130, CONTRAST to 150, WORLD to WORLD.tiers.size)
        assertEquals(mapOf(SCALE to 350, CONTRAST to 115), draft.withSilverAccess(old, false))
        assertEquals(draft, draft.withSilverAccess(old, true))
        assertEquals(mapOf(CONTRAST to 115), emptyMap<SilverOption, Int>().withSilverAccess(old, false))
        assertEquals(mapOf(SCALE to 350), draft.withSilverAccess(emptyMap(), false))
    }

    @Test fun gridRangeIsOnlyReplayedByTheModule() {
        val original = "[SystemSettings]\nr.Fog=1\n"
        val name = "wp.Runtime.OverrideRuntimeSpatialHashLoadingRange"
        for (index in WORLD.range) {
            val choice = mapOf(WORLD to index)
            val raw = SilverGraphics.render(original, choice)!!
            assertFalse(raw.contains(name))
            assertTrue(raw.contains("; NteGfx.Silver.Grid5=" + WORLD.tiers[index - 1]))
            val parsed = SilverGraphics.parse(raw)
            assertEquals(choice, parsed.selected)
            assertEquals(listOf("$name -grid=5 -range=" + WORLD.tiers[index - 1]), parsed.startupCommands(emptyList()))
            val manual = listOf("$name -grid=5 -range=24000")
            assertEquals(manual, parsed.startupCommands(manual))
            assertEquals(original, SilverGraphics.render(parsed.original, emptyMap()))
            assertEquals(choice, emptyMap<SilverOption,Int>().withSilverAccess(choice, false))
        }
        val raw = SilverGraphics.render(null, mapOf(WORLD to WORLD.tiers.size))!!
        assertThrows(IllegalStateException::class.java) { SilverGraphics.parse(raw.replace("24000", "12345")) }
        assertEquals(emptyList<String>(), SilverGraphics.parse(null).startupCommands(emptyList()))
    }

    @Test fun repairLegacyOwnerWhenBytesAreUnchanged() {
        val raw = SilverGraphics.render(null, mapOf(WORLD to 1))!!
        val hash = java.security.MessageDigest.getInstance("SHA-256").digest(raw.toByteArray())
            .joinToString("") { "%02x".format(it) }
        var owner = "0:600"
        val paths = SilverPaths(com.yunxi.ntegfx.data.SilverRegion.OFFICIAL)
        val store = SilverGraphicsStore(paths) { script, bytes ->
            if (bytes == null) "$owner\n$hash  UserEngine.ini\n$raw" else {
                assertEquals(raw, bytes.decodeToString())
                assertTrue(script.contains("chmod 660"))
                assertTrue(script.contains("chown"))
                assertTrue(script.contains(paths.saved))
                owner = "10338:660"
                ""
            }
        }
        val existing = store.load()
        assertTrue(existing.needsAccessRepair)
        val fixed = store.save(existing, existing.selected)
        assertFalse(fixed.needsAccessRepair)
        assertEquals(existing.raw, fixed.raw)
        assertEquals(existing.selected, fixed.selected)
    }

    @Test fun sliderWritesAllThreeFields() {
        for (percent in 35..350 step 5) {
            val map = mapOf(SCALE to percent)
            val raw = SilverGraphics.render(null, map)!!
            assertTrue(raw.contains("\nr.ScreenPercentage=$percent\n"))
            assertTrue(raw.contains("\nr.SecondaryScreenPercentage.GameViewport=$percent\n"))
            assertTrue(raw.contains("\nr.MobileContentScaleFactor=${percent / 100f}\n"))
            val saved = SilverGraphics.parse(raw)
            assertEquals(map, saved.selected)
            assertNull(SilverGraphics.render(saved.original, emptyMap()))
        }
        assertEquals(listOf("150", "150", "1.5"), SCALE.values(150))
    }

    @Test fun distanceAndColorOptions() {
        assertEquals(listOf("2","4","6","8"), VIEW.tiers)
        assertEquals(VIEW.tiers, FOLIAGE.tiers)
        assertEquals(listOf("8", "8"), FOLIAGE.values(4))
        assertEquals(listOf("10","10"), CULL.values(5))
        assertEquals(listOf("0.72","1"), DENSITY.values(1))
        assertEquals(listOf("0.1"), MESH.values(5))
        for (key in SilverOption.entries) {
            for (i in key.range step if (key.tiers.isEmpty()) 5 else 1) {
                val choice = mapOf(key to i)
                assertEquals(choice, SilverGraphics.parse(SilverGraphics.render("", choice)).selected)
            }
        }
        for (preset in TonePreset.entries) {
            val settings = preset.silverCurve() + mapOf(SATURATION to 105, CONTRAST to 90)
            assertEquals(settings, SilverGraphics.parse(SilverGraphics.render(null, settings)).selected)
        }
    }

    @Test fun restoreOriginalExactlyAndKeepOtherSettings() {
        val base = "\uFEFF[Other]\r\nr.ScreenPercentage=60\r\n[SystemSettings]\r\n  R.screenPercentage = 77 ; old\r\nr.Fog=1\r\n[Extra]\r\nr.ScreenPercentage=50"
        for (raw in listOf(base, base.replace("\r\n","\n"), "", ";; only", "[SystemSettings]", "\uFEFF[Hello]\nq=9", "[SystemSettings]\nr.ScreenPercentage=1\nr.ScreenPercentage=2")) {
            val updated = SilverGraphics.render(raw, mapOf(SCALE to 150, VIEW to 2))!!
            val parsed = SilverGraphics.parse(updated)
            assertEquals(raw, parsed.original)
            val reduced = SilverGraphics.render(parsed.original, mapOf(VIEW to 2))
            assertEquals(raw, SilverGraphics.parse(reduced).original)
            assertEquals(raw, SilverGraphics.render(parsed.original, emptyMap()))
            if (raw == base) {
                assertTrue(updated.contains("\r\nr.Fog=1\r\n"))
                assertTrue(updated.contains("\r\n; NteGfx.Silver.original   R.screenPercentage = 77 ; old"))
                assertTrue(updated.endsWith("[Extra]\r\nr.ScreenPercentage=50"))
                assertTrue(reduced!!.contains("\r\n  R.screenPercentage = 77 ; old\r\n"))
            }
        }
    }

    @Test fun nativeWidthIsReversibleAndOldConfigsCanBeReapplied() {
        val original = "[SystemSettings]\r\nr.Mobile.DesiredResX=1920\r\nr.Fog=1"
        val selected = mapOf(SCALE to 350, VIEW to 4)
        val old = SilverGraphics.parse(SilverGraphics.render(original, selected))
        assertTrue(old.needsWidth)
        val saved = SilverGraphics.parse(SilverGraphics.render(old.original, old.selected, 2880))
        assertFalse(saved.needsWidth)
        assertEquals(2880, saved.requestedWidth)
        assertTrue(saved.raw!!.contains("\r\nr.Mobile.DesiredResX=2880\r\n"))
        assertEquals(original, saved.original)
        val reduced = SilverGraphics.render(saved.original, mapOf(VIEW to 4))!!
        assertTrue(reduced.contains("\r\nr.Mobile.DesiredResX=1920\r\n"))
        assertFalse(reduced.contains("=2880"))
        assertThrows(IllegalArgumentException::class.java) {
            SilverGraphics.render(null, mapOf(SCALE to 85), 2880)
        }
    }

    @Test fun displayOverrideAndOrientation() {
        assertEquals(2880, silverDisplayWidth("Physical size: 1800x2880\n"))
        assertEquals(2560, silverDisplayWidth("Physical size: 1800x2880\nOverride size: 2560x1600"))
        assertNull(silverDisplayWidth("wm failed"))
        assertNull(silverDisplayWidth("Physical size: 0x1440"))
    }

    @Test fun startupReplaysOnlySelectedOverridesAndRespectsManualCommands() {
        val raw = SilverGraphics.render(null, mapOf(SCALE to 350, MESH to 5, SATURATION to 0, CONTRAST to 200), 2880)
        val data = SilverGraphics.parse(raw)
        assertEquals(listOf("r.Mobile.DesiredResX 2880", "r.ScreenPercentage 350",
            "r.SecondaryScreenPercentage.GameViewport 350", "r.Color.OutputSaturation 0.0", "r.Color.OutputContrast 2.0"),
            data.startupCommands(emptyList()))
        val explicit = listOf("t.MaxFPS 60", "r.screenPercentage=85", "R.Color.OutputContrast 1.1")
        assertEquals(explicit + "r.Color.OutputSaturation 0.0", data.startupCommands(explicit))
        assertEquals(explicit, SilverGraphics.parse("[SystemSettings]\nr.Color.OutputContrast=2").startupCommands(explicit))
    }

    @Test fun rejectUnrecognizedOrInconsistentData() {
        val raw = SilverGraphics.render(null, mapOf(SCALE to 150))!!
        assertThrows(IllegalStateException::class.java) { SilverGraphics.parse(raw.replace("Viewport=150","Viewport=130")) }
        assertThrows(IllegalStateException::class.java) { SilverGraphics.parse(raw.dropLast(5)) }
        assertThrows(IllegalArgumentException::class.java) { SCALE.values(355) }
        assertThrows(IllegalArgumentException::class.java) { SCALE.values(151) }
        assertThrows(IllegalStateException::class.java) {
            SilverGraphics.render("[SystemSettings]\n[SystemSettings]\n", mapOf(VIEW to 2))
        }
    }
}
