package com.yunxi.ntegfx.wuwa

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class PcWingsTest {
    private val ids = listOf("builtin-gold-wings","builtin-wings-pearl","builtin-wings-aurora","builtin-wings-dawn")

    @Test fun retiredAccessoriesAreNotSelectableOrPackaged() {
        assertFalse(File("src/main/assets/model-lab/wings").exists())
        ids.forEach { id ->
            assertNull(PcBuiltIns.find(id))
            assertNull(PcBuiltIns.restore(id, emptyList()))
            assertTrue(PcBuiltIns.imports(listOf(PcSelection(id, "old"))).isEmpty())
            assertEquals(emptyList<PcSelection>(), PcMods.decode(id, emptyList()))
            assertEquals(emptyList<PcSelection>(), PcMods.legacy(PcSelection(id, "old"), true, emptyList()))
        }
    }

    @Test fun oldMixedPreferencesPreserveOrderIndependentOutfitsOnRestart() {
        val pair = listOf(PcSea.selection, PcFrost.selection)
        for (id in ids) {
            val migrated = PcMods.decode(id + "," + PcMods.encode(pair), emptyList())
            assertEquals(pair, migrated)
            assertEquals(pair, PcMods.decode(PcMods.encode(migrated!!), emptyList()))
        }
        assertNull(PcMods.decode("unknown", emptyList()))
        assertEquals(emptyList<PcSelection>(), PcMods.migrate("Universal|Wings", listOf(PcMods.peach)))
    }

    @Test fun unrelatedImportWithSimilarTitleIsPreserved() {
        val userItem = PcSelection("b".repeat(64), "通用 · 月白流光四翼（测试）")
        assertEquals(userItem, PcBuiltIns.restore(userItem.id, listOf(userItem)))
        assertEquals(listOf(userItem), PcBuiltIns.imports(listOf(userItem)))
        assertNull(PcBuiltIns.restore(null, listOf(userItem)))
        assertNull(PcBuiltIns.restore("removed", listOf(userItem)))
    }

    @Test fun removedMarkersCannotCreateAnAccessory() {
        val stage = java.nio.file.Files.createTempDirectory("no-wing").toFile()
        try {
            stage.resolve(PcFiles.BODY).writeBytes("PBD2".toByteArray())
            stage.resolve(PcFiles.BODY_TEX).writeText("fixture")
            for (key in listOf("Universal|Wings","Shouanren|SeaWings","Younuo|WingBody","Younuo|Wings")) {
                stage.resolve(PcTarget.FILE).writeText(key)
                assertTrue(runCatching { PcFiles.fingerprint(stage) }.isFailure)
            }
        } finally { stage.deleteRecursively() }
    }
}
