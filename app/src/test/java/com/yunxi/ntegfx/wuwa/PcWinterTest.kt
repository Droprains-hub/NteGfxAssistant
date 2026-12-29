package com.yunxi.ntegfx.wuwa

import java.io.File
import java.nio.ByteBuffer
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PcWinterTest {
    @get:Rule val folder = TemporaryFolder()
    private fun archive(entries: Map<String, ByteArray>): File {
        val file = folder.newFile()
        ZipOutputStream(file.outputStream()).use { zip ->
            for ((name, bytes) in entries) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
        return file
    }

    private val sample = mapOf(
        PcTarget.FILE to "Linnai|Body".toByteArray(),
        PcFiles.BODY to "PBD2".toByteArray(),
        PcFiles.BODY_TEX to ByteBuffer.allocate(24).putLong(0x89504e470d0a1a0aUL.toLong())
            .putInt(13).putInt(0x49484452).putInt(2048).putInt(2048).array(),
    )

    @Test fun atlasMaskFollowsEitherOutfitInBothSlots() {
        for (marker in listOf("Linnai|Body", "PlayerFemale|Body", "Linnai|Body;PlayerFemale|Body",
            "Shouanren|Sea;Linnai|Body", "Feixue|Body")) assertTrue(HanfuPreset.needsAtlasMask(marker))
        for (marker in listOf("PlayerFemale|Hair","TestLinnai|Body","Linnai|BodyX","Shouanren|Sea"))
            assertTrue(!HanfuPreset.needsAtlasMask(marker))
    }

    @Test fun normalWwmiUsesTheExistingInspector() {
        val lib = WwmiLibrary(folder.newFolder())
        val file = archive(mapOf("mod.ini" to "[ResourceBody]".toByteArray(), "Body.buf" to byteArrayOf(1)))
        val zip = file.inputStream().use { src ->
            lib.importZip("original.zip", src) { _, _ -> fail("Unexpected outfit") }
        }
        assertEquals(listOf("mod.ini"), lib.inspect(zip).configs)
        assertThrows(IllegalArgumentException::class.java) {
            archive(sample).inputStream().use { lib.importZip("ordinary.zip", it) }
        }
    }

    @Test fun rejectsMissingExtraNestedAndUnrecognizedFiles() {
        for (entries in listOf(
            sample - PcFiles.BODY,
            sample + ("other" to byteArrayOf(1)),
            (sample - PcFiles.BODY) + ("nested/" + PcFiles.BODY to byteArrayOf(1)),
            sample + (PcTarget.FILE to "Linnai|Body\n".toByteArray()),
            sample + (PcTarget.FILE to "PlayerMale|Body".toByteArray()),
            sample + (PcTarget.FILE to ByteArray(65)),
            sample + (PcFiles.BODY_TEX to ByteArray(0)),
        )) {
            assertThrows(IllegalArgumentException::class.java) { PcWinter.candidate(archive(entries)) }
        }
    }

    @Test fun rejectsUntrustedContentsEvenWithCorrectNamesAndHeaders() {
        val lib = WwmiLibrary(folder.newFolder())
        for ((marker, id) in mapOf("Linnai|Body" to PcWinter.LYNAE_ID, "PlayerFemale|Body" to PcWinter.ROVER_ID)) {
            val file = archive(sample + (PcTarget.FILE to marker.toByteArray()))
            val error = assertThrows(IllegalArgumentException::class.java) {
                file.inputStream().use { input ->
                    lib.importZip("anything.zip", input) { temp, item ->
                        assertEquals(id, item.id)
                        PcWinter.prepare(temp, folder.newFolder(), item)
                    }
                }
            }
            assertEquals("winter-integrity", error.message)
            assertTrue(lib.archives().isEmpty())
        }
    }

    @Test fun checkedOutfitsRetainTheirOwnTargetsAndCombine() {
        val first = System.getenv("NTE_WINTER_LYNAE")
        val second = System.getenv("NTE_WINTER_ROVER")
        assumeTrue(first != null && second != null)
        val lib = WwmiLibrary(folder.newFolder())
        fun importPackage(path: String, expected: PcSelection): File {
            val stage = folder.newFolder()
            val file = File(path).inputStream().use { src ->
                lib.importZip("renamed.zip", src) { zip, item ->
                    assertEquals(expected, item)
                    PcWinter.prepare(zip, stage, item)
                }
            }
            assertEquals(expected.id, PcFiles.fingerprint(stage))
            val source = PcSource(file, expected.title, emptyList(), emptyList(), false, emptyMap(), false, prepared = expected)
            assertEquals(PcCheck.PREPARED, PcCheck.inspect(source, converted = true, textureOnly = true))
            return stage
        }
        val lynae = importPackage(first!!, PcSelection(PcWinter.LYNAE_ID, "琳奈 · 圣诞全套（白色连裤袜）"))
        val rover = importPackage(second!!, PcSelection(PcWinter.ROVER_ID, "女漂泊者 · 女侦探"))
        val both = folder.newFolder()
        assertTrue(PcTarget.combine(lynae, rover, both))
        assertEquals("Linnai|Body;PlayerFemale|Body", both.resolve(PcTarget.FILE).readText())
        assertEquals(64, PcFiles.fingerprint(both).length)
    }

    @Test fun variantsReplaceOnlyTheirMatchingRole() {
        val oldL = PcSelection(PcWinter.LYNAE_ID, "white")
        val oldR = PcSelection(PcWinter.ROVER_ID, "classic")
        val fresh = PcMods.toggle(PcMods.toggle(listOf(oldL, oldR), PcWinter.silver), PcWinter.xmas)
        assertEquals(setOf(PcWinter.xmas, PcWinter.silver), fresh.toSet())
        assertNull(PcMods.conflict(fresh))
        assertEquals(PcMods.Conflict.IMPORT, PcMods.conflict(listOf(oldR, PcWinter.silver)))
        assertEquals(PcMods.Conflict.IMPORT, PcMods.conflict(listOf(PcWinter.xmas, oldL)))
        assertEquals(fresh, PcMods.decode(PcMods.encode(fresh), listOf(oldL, oldR) + fresh))
        assertEquals(listOf(PcWinter.silver), PcMods.toggle(fresh, PcWinter.xmas))
        assertEquals(setOf(oldL, PcWinter.silver), PcMods.toggle(fresh, oldL).toSet())
        assertEquals(2, PcMods.toggle(listOf(oldL), PcSelection("other", "white")).size)
    }

    @Test fun referencePackagesMatchTheirProfilesInEitherRendererSlot() {
        val files = listOf("NTE_WINTER_XMAS" to PcWinter.xmas, "NTE_WINTER_SILVER" to PcWinter.silver)
        assumeTrue(files.all { System.getenv(it.first) != null })
        val lib = WwmiLibrary(folder.newFolder())
        val stages = files.map { (key, selection) ->
            val stage = folder.newFolder()
            val file = File(System.getenv(key)!!).inputStream().use { stream ->
                lib.importZip("renamed.zip", stream) { zip, candidate ->
                    assertEquals(selection, candidate)
                    PcWinter.prepare(zip, stage, candidate)
                }
            }
            val source = PcSource(file, selection.title, emptyList(), emptyList(), false,
                emptyMap(), false, prepared = selection)
            assertEquals(if (selection == PcWinter.silver) PcCheck.SILVER else PcCheck.PREPARED,
                PcCheck.inspect(source, converted = true, textureOnly = true))
            assertEquals(selection.id, PcFiles.fingerprint(stage))
            val mismatch = if (selection == PcWinter.silver) PcWinter.xmas else PcWinter.silver
            assertThrows(IllegalArgumentException::class.java) {
                PcWinter.prepare(file, folder.newFolder(), mismatch)
            }
            stage
        }
        for ((a, b) in listOf(0 to 1, 1 to 0)) {
            val pair = folder.newFolder()
            assertTrue(PcTarget.combine(stages[a], stages[b], pair))
            assertTrue(pair.resolve(PcFiles.BODY).readBytes().contentEquals(stages[a].resolve(PcFiles.BODY).readBytes()))
            assertTrue(pair.resolve(PcFiles.EXTRA).readBytes().contentEquals(stages[b].resolve(PcFiles.BODY).readBytes()))
            assertEquals(64, PcFiles.fingerprint(pair).length)
        }
    }

    @Test fun whiteBootsReplaceOnlyLynaeAndPreserveRover() {
        val path = System.getenv("NTE_WINTER_SNOW")
        assumeTrue(path != null)
        val file = File(path!!)
        assertEquals(PcWinter.snow, PcWinter.candidate(file))
        val stage = folder.newFolder()
        PcWinter.prepare(file, stage, PcWinter.snow)
        assertEquals(PcWinter.SNOW_ID, PcFiles.fingerprint(stage))
        val original = listOf(PcWinter.silver, PcWinter.xmas)
        val selected = PcMods.toggle(original, PcWinter.snow)
        assertEquals(setOf(PcWinter.silver, PcWinter.snow), selected.toSet())
        assertEquals(original.toSet(), PcMods.toggle(selected, PcWinter.xmas).toSet())
        assertNull(PcMods.conflict(selected))
        assertEquals(PcMods.Conflict.IMPORT, PcMods.conflict(listOf(PcWinter.xmas, PcWinter.snow)))
    }

    @Test fun changedReferenceMeshCannotPassFingerprintCheck() {
        val path = System.getenv("NTE_WINTER_XMAS")
        assumeTrue(path != null)
        val entries = java.util.zip.ZipFile(File(path!!)).use { zip ->
            zip.entries().asSequence().associate { e -> e.name to zip.getInputStream(e).use { it.readBytes() } }
        }
        val body = entries.getValue(PcFiles.BODY)
        body[65] = (body[65].toInt() xor 1).toByte()
        val changed = archive(entries)
        val candidate = PcWinter.candidate(changed)!!
        assertEquals(PcWinter.xmas, candidate)
        val error = assertThrows(IllegalArgumentException::class.java) {
            PcWinter.prepare(changed, folder.newFolder(), candidate)
        }
        assertEquals("winter-integrity", error.message)
    }

    @Test fun sixOfflineChoicesForFiveRolesDoNotRepeatInImports() {
        val presets = PcMods.builtIns
        assertEquals(listOf(PcMods.peach, PcSea.selection, PcFrost.selection, PcWinter.silver,
            PcWinter.xmas, PcWinter.snow), presets)
        assertEquals(6, presets.map { it.id }.distinct().size)
        assertEquals("女漂泊者 · 银发侦探", PcWinter.silver.title)
        assertEquals(PcWinter.silver, PcBuiltIns.restore(PcWinter.ROVER_ID, emptyList()))
        assertEquals(PcWinter.snow, PcBuiltIns.restore(PcWinter.LYNAE_ID, emptyList()))
        val other = PcSelection("c".repeat(64), PcWinter.silver.title)
        assertEquals(listOf(other), PcBuiltIns.imports(PcWinter.builtIns + other +
            listOf(PcSelection(PcWinter.ROVER_ID,"original"),PcSelection(PcWinter.LYNAE_ID,"v1"))))
        val picks = listOf(PcWinter.silver, PcWinter.snow)
        assertEquals(picks, PcMods.decode(PcWinter.ROVER_ID + "," + PcWinter.SNOW_ID, emptyList()))
        assertEquals(picks, PcMods.decode(PcMods.encode(picks.reversed()), emptyList()))
    }

    @Test fun bundledOutfitsStandAloneAndCombineWithoutAnImportedArchive() {
        org.junit.Assume.assumeTrue("Optional asset omitted from public source", java.io.File("src/main/assets/model-lab/winter/detective/NtePeachBody.bin").isFile)
        val packages = PcWinter.builtIns.associateWith { item ->
            val stage = folder.newFolder()
            PcWinter.prepareBuiltIn(item,stage) { File("src/main/assets",it).inputStream() }
            assertEquals(item.id, PcFiles.fingerprint(stage))
            stage
        }
        for (l in listOf(PcWinter.xmas,PcWinter.snow)) {
            val r = PcWinter.silver
            val pair = listOf(r,l)
            assertEquals(pair, PcMods.decode(PcMods.encode(pair),emptyList()))
            for (order in listOf(pair,pair.reversed())) {
                val result = folder.newFolder()
                assertTrue(PcTarget.combine(packages.getValue(order.first()),packages.getValue(order.last()),result))
                assertEquals(64,PcFiles.fingerprint(result).length)
                assertEquals(setOf("Linnai|Body","PlayerFemale|Body"),
                    result.resolve(PcTarget.FILE).readText().split(';').toSet())
            }
        }
        assertFalse(PcTarget.combine(packages.getValue(PcWinter.snow),
            packages.getValue(PcWinter.xmas), folder.newFolder()))
    }

    @Test fun sixSmallPreviewResourcesArePresent() {
        org.junit.Assume.assumeTrue("Optional asset omitted from public source", java.io.File("src/main/res/drawable-nodpi/mod_peach.webp").isFile)
        val dir = File("src/main/res/drawable-nodpi")
        val shots = listOf("peach","sea","frost","detective","christmas_short","christmas_long")
        for (key in shots) {
            val f = dir.resolve("mod_" + key + ".webp")
            assertTrue(f.length() in 2048..180000)
            assertEquals("WEBP", String(f.readBytes(),8,4, Charsets.US_ASCII))
        }
        assertEquals(shots.size,PcMods.builtIns.size)
    }
}
