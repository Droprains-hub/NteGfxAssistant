package com.yunxi.ntegfx.wuwa

import org.junit.Assert.*
import org.junit.Test

class PcModsTest {
    private val frost = PcFrost.selection
    private val sea = PcSea.selection
    private val wing = PcSelection("builtin-wings-pearl", "通用 · 月白流光四翼（测试）")
    private val pad = listOf(sea, frost)
    private val custom = PcSelection("a".repeat(64), "衣装 A")
    private val other = PcSelection("b".repeat(64), "衣装 B")

    @Test fun tabletMigrationAndRestartKeepBothOutfits() {
        for (flags in listOf("Shouanren|SeaWings;Feixue|Body","Feixue|Body;Shouanren|SeaWings")) {
            val migrated = PcMods.migrate(flags, listOf(PcMods.peach))
            assertEquals(pad, migrated)
            assertEquals(pad, PcMods.decode(PcMods.encode(migrated), emptyList()))
        }
        assertEquals(listOf(frost), PcMods.migrate(PcFrost.MARKER, listOf(sea)))
        assertEquals(listOf(custom), PcMods.migrate("Other|Body;Feixue|Body", listOf(custom)))
        assertEquals(listOf(sea), PcMods.legacy(PcMods.oldSea, true, emptyList()))
        assertEquals(listOf(PcMods.peach), PcMods.legacy(null, true, emptyList()))
        assertEquals(emptyList<PcSelection>(), PcMods.legacy(null, false, emptyList()))
    }

    @Test fun olderNamedPairsSplitOnlyWhenBothItemsAreUnambiguous() {
        val item = PcSelection("f".repeat(64), custom.title + " + " + frost.title)
        assertEquals(listOf(frost, custom), PcMods.legacy(item, true, listOf(item, custom)))
        assertEquals(listOf(item), PcMods.legacy(item, true, emptyList()))
        assertEquals(listOf(item), PcMods.legacy(item, true, listOf(custom, other.copy(title = custom.title))))
        val triple = item.copy(title = PcMods.oldSea.title + " + " + frost.title)
        assertEquals(pad, PcMods.legacy(triple, true, emptyList()))
    }

    @Test fun checkboxesAreIndependentDraftsAndOrderDoesNotChangeSlots() {
        val original = PcMods.encode(pad)
        val toggled = PcMods.toggle(pad, sea)
        assertEquals(listOf(frost), toggled)
        assertEquals(original, PcMods.encode(pad))
        assertEquals(original, PcMods.encode(PcMods.toggle(toggled, sea)))
        assertEquals(original, PcMods.encode(pad.reversed()))
        assertEquals(emptyList<PcSelection>(), PcMods.toggle(listOf(frost), frost))
        assertEquals(emptyList<PcSelection>(), PcMods.decode("", listOf(custom)))
        val imported = wing.id + "," + custom.id
        assertEquals(listOf(custom), PcMods.decode(imported, listOf(custom)))
        assertNull(PcMods.decode(imported, emptyList()))
        assertNull(PcMods.decode(wing.id + "," + wing.id, emptyList()))
    }

    @Test fun olderWingReplacementsKeepOnlyOutfitsAndUnrelatedImports() {
        for (style in listOf("月白流光", "极光星羽", "绯霞花羽")) {
            val prior = custom.copy(title = PcMods.oldSea.title + " + 通用 · " + style + "四翼（测试）")
            val rows = PcMods.legacy(prior, true, listOf(prior))
            assertEquals(listOf(sea), rows)
            assertEquals(pad, PcMods.migrate("Shouanren|SeaWings;Feixue|Body", rows))
            val joined = other.copy(title = prior.title + " + " + frost.title)
            assertEquals(pad, PcMods.legacy(joined, true, listOf(prior, joined)))
            assertEquals(pad, PcMods.decode(PcMods.encode(pad), emptyList()))
        }
        assertEquals(listOf(custom), PcMods.migrate("Feixue|Body", listOf(custom)))
    }

    @Test fun oneSaveBuildsOnlyTheTwoChosenOutfits() {
        val calls = mutableListOf<Pair<PcSelection, PcSelection>>()
        val packed = PcMods.pack(pad.reversed()) { a,b -> calls += a to b; custom }
        assertEquals(custom, packed)
        assertEquals(listOf(sea to frost), calls)
        assertEquals(frost, PcMods.pack(listOf(frost)) { _, _ -> error("unexpected merge") })
        assertNull(PcMods.pack(listOf(wing)) { _, _ -> error("unexpected merge") })
        assertNull(PcMods.pack(listOf(custom, other)) { _, _ -> null })
    }

    @Test fun knownConflictsCannotReachTheWriter() {
        val invalid = listOf(listOf(PcMods.peach, sea), listOf(frost, wing),
            listOf(wing), listOf(sea, frost, custom), listOf(PcWinter.xmas,PcWinter.snow),
            listOf(frost, custom, wing), listOf(custom, other, wing))
        for (items in invalid) {
            assertNotNull(PcMods.conflict(items))
            assertNull(PcMods.pack(items) { _, _ -> error("should not pack") })
        }
        for (items in listOf(emptyList(), listOf(frost), pad, listOf(PcWinter.silver, PcWinter.snow),
            listOf(PcWinter.xmas, PcWinter.silver), listOf(custom, other))) assertNull(PcMods.conflict(items))
    }
}
