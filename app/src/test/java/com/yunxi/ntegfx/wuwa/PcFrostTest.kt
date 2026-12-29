package com.yunxi.ntegfx.wuwa

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.security.MessageDigest
import org.junit.Assert.*
import org.junit.Test

class PcFrostTest {
    private val assets = File("src/main/assets")
    private fun temporary(test: (File) -> Unit) {
        org.junit.Assume.assumeTrue("Optional asset omitted from public source", assets.resolve("model-lab/feixue/outfit.pbd").isFile)
        val folder = Files.createTempDirectory("frost-builtin").toFile()
        try { test(folder) } finally { folder.deleteRecursively() }
    }

    @Test fun finalOutfitIsStandaloneAndCanBeRestoredWithoutAnImport() = temporary { stage ->
        PcFrost.prepare(stage) { assets.resolve(it).inputStream() }
        assertEquals("绯雪-绯提梦雪", PcFrost.selection.title)
        assertEquals("Feixue|Body", stage.resolve(PcTarget.FILE).readText())
        assertEquals(PcFrost.IMPORT_ID, PcFiles.fingerprint(stage))
        val bytes = ByteBuffer.wrap(stage.resolve(PcFiles.BODY).readBytes()).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(60240, bytes.getInt(4))
        assertEquals(572976, bytes.getInt(8))
        assertEquals(PcFrost.selection, PcBuiltIns.restore(PcFrost.selection.id, emptyList()))
        assertEquals(PcFrost.selection, PcBuiltIns.restore(PcFrost.IMPORT_ID, emptyList()))
        assertTrue(PcBuiltIns.imports(listOf(PcFrost.selection)).isEmpty())
    }

    @Test fun incompleteAtlasFailsBeforePublication() = temporary { stage ->
        assertTrue(runCatching {
            PcFrost.prepare(stage) {
                if (it.endsWith("atlas.png")) byteArrayOf(1).inputStream() else assets.resolve(it).inputStream()
            }
        }.isFailure)
    }

    @Test fun bothRoleOrdersPreserveTheMeshAndTexture() = temporary { root ->
        val frost = root.resolve("frost").apply { mkdir() }
        val sea = root.resolve("sea").apply { mkdir() }
        PcFrost.prepare(frost) { assets.resolve(it).inputStream() }
        PcSea.prepare(sea) { assets.resolve(it).inputStream() }
        for ((a, b) in listOf(sea to frost, frost to sea)) {
            val pair = root.resolve("pair-" + a.name).apply { mkdir() }
            assertTrue(PcTarget.combine(a,b,pair))
            assertTrue(HanfuPreset.usesFrost(pair.resolve(PcTarget.FILE).readText()))
            assertEquals(64, PcFiles.fingerprint(pair).length)
            assertArrayEquals(a.resolve(PcFiles.BODY).readBytes(), pair.resolve(PcFiles.BODY).readBytes())
            assertArrayEquals(b.resolve(PcFiles.BODY).readBytes(), pair.resolve(PcFiles.EXTRA).readBytes())
            assertArrayEquals(a.resolve(PcFiles.BODY_TEX).readBytes(), pair.resolve(PcFiles.BODY_TEX).readBytes())
            assertArrayEquals(b.resolve(PcFiles.BODY_TEX).readBytes(), pair.resolve(PcFiles.EXTRA_TEX).readBytes())
        }
        assertFalse(PcTarget.combine(frost, frost, root))
    }

    @Test fun maskIsPackagedAndPublishedOnlyForFrost() = temporary { cache ->
        val name = HanfuPreset.FROST_ID
        val bytes = assets.resolve(HanfuPreset.assetPath(name)).readBytes()
        val sha = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        assertEquals("626820eaf84472d64ef9ee664701af53afcaaa91e0145c4ae52d2c58cc0d74e9", sha)
        for (marker in listOf(PcFrost.MARKER, "Taidaonv|Body", "Shouanren|SeaWings;Feixue|Body", "Feixue|Body;Shouanren|Sea"))
            assertTrue(HanfuPreset.usesFrost(marker))
        for (marker in listOf("1", "Shouanren|SeaWings", "Feixue|Hair", "NotFeixue|Body", "Feixue|BodyOther"))
            assertFalse(HanfuPreset.usesFrost(marker))
        fun models() = HanfuPreset.install(cache, "/my folder/", true).lineSequence().single { it.startsWith("models=") }
        assertFalse(name in models())
        cache.resolve(name).writeBytes(bytes)
        assertTrue(name in models())
        assertTrue(name in HanfuPreset.status("/my folder/"))
        assertTrue(name in HanfuPreset.clear("/my folder/"))
    }
}
