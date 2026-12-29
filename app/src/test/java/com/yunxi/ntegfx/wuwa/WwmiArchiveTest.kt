package com.yunxi.ntegfx.wuwa

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class WwmiArchiveTest {
    @get:Rule val folder = TemporaryFolder()

    private fun archive(vararg files: Pair<String, ByteArray>): ByteArray {
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { zip ->
            for ((name, data) in files) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(data)
                zip.closeEntry()
            }
        }
        return bytes.toByteArray()
    }

    private fun dds(dx10: Boolean): ByteArray {
        val bytes = ByteBuffer.allocate(if (dx10) 180 else 144).order(ByteOrder.LITTLE_ENDIAN)
        bytes.putInt(0, 0x20534444).putInt(4, 124).putInt(12, 4).putInt(16, 7).putInt(76, 32)
        bytes.putInt(84, if (dx10) 0x30315844 else 0x31545844)
        if (dx10) bytes.putInt(128, 99).putInt(132, 3).putInt(140, 1)
        return bytes.array()
    }

    @Test fun importNestedModOnceAndCheckReferences() {
        val library = WwmiLibrary(folder.root)
        val ini = "[ResourceTexture]\nfilename = textures\\body.dds\n[ResourceIB]\nfilename=Missing.buf"
        val zip = archive("服装/mod.ini" to ini.toByteArray(), "服装/Textures/Body.DDS" to dds(true),
            "服装/Meshes/Body.buf" to byteArrayOf(1), "DISABLED-old/test.dds" to dds(false))
        val file = library.importZip("a.zip", zip.inputStream())
        assertEquals(file, library.importZip("b.zip", zip.inputStream()))
        assertEquals(1, library.archives().size)
        val result = library.inspect(file)
        assertEquals(listOf("Missing.buf"), result.missing)
        assertEquals(1, result.buffers)
        assertEquals(DdsFormat.BC7, library.texture(file, result.textures.single()).format)
    }

    @Test fun invalidArchivesLeaveNoFiles() {
        val library = WwmiLibrary(folder.root)
        val ini = "mod.ini" to "[TextureOverrideTest]".toByteArray()
        for (zip in listOf(archive(ini, "../bad.dds" to dds(false)), archive(ini),
            archive("test.ini" to "unrelated".toByteArray(), "a.dds" to dds(true)),
            archive(ini, "a.dds" to dds(true), "A.dds" to dds(false)))) {
            assertTrue(runCatching { library.importZip("test.zip", zip.inputStream()) }.isFailure)
        }
        assertTrue(folder.root.listFiles()!!.isEmpty())
    }

    @Test fun legacyBgraWithPitch() {
        val bytes = ByteBuffer.allocate(128 + 7 * 4 * 4).order(ByteOrder.LITTLE_ENDIAN)
        bytes.put(dds(false), 0, 128)
        bytes.putInt(8, 8).putInt(20, 28).putInt(80, 65).putInt(84, 0).putInt(88, 32)
        bytes.putInt(92, 0xff0000).putInt(96, 0xff00).putInt(100, 0xff).putInt(104, -16777216)
        assertEquals(DdsFormat.BGRA8, DdsTexture.read(bytes.array().inputStream()).format)
        bytes.putInt(20, 16)
        assertTrue(runCatching { DdsTexture.read(bytes.array().inputStream()) }.isFailure)
    }

    @Test fun ddsBoundsAndPartialBlocks() {
        assertEquals(16, DdsTexture.read(dds(false).inputStream()).blocks.size)
        assertEquals(32, DdsTexture.read(dds(true).inputStream()).blocks.size)
        val huge = dds(true)
        ByteBuffer.wrap(huge).order(ByteOrder.LITTLE_ENDIAN).putInt(16, Int.MAX_VALUE)
        for (bytes in listOf(huge, dds(false).copyOf(143), dds(true).copyOf(146))) {
            assertTrue(runCatching { DdsTexture.read(bytes.inputStream()) }.isFailure)
        }
    }
}
