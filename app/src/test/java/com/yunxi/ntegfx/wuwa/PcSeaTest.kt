package com.yunxi.ntegfx.wuwa
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.*
import org.junit.Test
import org.junit.Assume.assumeTrue

class PcSeaTest {
    @Test fun builtInWorksWithoutImportsAndDeduplicatesOnlyExactMatches() {
        org.junit.Assume.assumeTrue("Optional asset omitted from public source", java.io.File("src/main/assets/model-lab/shorekeeper/sea.pbd").isFile)
        val stage=java.nio.file.Files.createTempDirectory("sea-builtin").toFile()
        try {
            PcSea.prepare(stage) { File("src/main/assets",it).inputStream() }
            assertEquals(PcSea.IMPORT_ID,PcFiles.fingerprint(stage))
            assertEquals(PcSea.MARKER,stage.resolve(PcTarget.FILE).readText())
            val old=PcSelection(PcSea.IMPORT_ID,PcSea.TITLE)
            val different=PcSelection("different",PcSea.TITLE)
            assertEquals(PcSea.selection,PcBuiltIns.restore(old.id,emptyList()))
            assertEquals(PcSea.selection,PcBuiltIns.restore(PcSea.selection.id,emptyList()))
            assertEquals(listOf(different),PcBuiltIns.imports(listOf(old,different,PcSea.selection)))
        } finally { stage.deleteRecursively() }
    }

    @Test fun formerCombinedSelectionRestoresOnlyShorekeeper() {
        val item = PcMods.oldSea
        assertEquals(PcSea.selection, PcBuiltIns.restore(item.id, emptyList()))
        assertTrue(PcBuiltIns.imports(listOf(item)).isEmpty())
        assertEquals(listOf(PcSea.selection), PcMods.decode(item.id, emptyList()))
        assertEquals(listOf(PcSea.selection), PcMods.migrate("Shouanren|SeaWings", listOf(PcMods.peach)))
        assertTrue(PcMods.oldMarker("Shouanren|SeaWings;Feixue|Body"))
        assertFalse(PcMods.oldMarker("Shouanren|Sea;Feixue|Body"))
    }

    @Test fun originalZipUsesOnlyShorekeeper() {
        org.junit.Assume.assumeTrue("Optional asset omitted from public source", java.io.File("src/main/assets/model-lab/hanfu/NtePeachExtras.bin").isFile)
        val root=System.getenv("NTE_SEA")
        assumeTrue(root!=null)
        val tmp=java.nio.file.Files.createTempDirectory("sea-original").toFile()
        try {
            val library=WwmiLibrary(tmp)
            val file=File(root,"shore.zip").inputStream().use { library.importZip("original.zip",it) }
            val index=library.inspect(file)
            val models=PcTarget.models(file,index)
            val src=PcSource(file,"test",emptyList(),index.textures,false,emptyMap(),false,models=models)
            val item=requireNotNull(PcSea.detect(src))
            assertNull(PcSea.detect(src.copy(textures=item.textures.take(1))))
            assertNull(PcSea.detect(src.copy(models=emptyList())))
            val mesh=PcSea.convert(item,File("src/main/assets/model-lab/hanfu/NtePeachExtras.bin").readBytes(),PcSea.materials(item))
            val body=checkNotNull(mesh.body)
            val b=ByteBuffer.wrap(body).order(ByteOrder.LITTLE_ENDIAN)
            val n=mesh.vertices
            assertEquals(6958,(0 until n).count { b.getInt(20+28*n+4*it)==0 })
            val stage=File(tmp,"target").apply { mkdir() }
            stage.resolve(PcFiles.BODY).writeBytes(body)
            stage.resolve(PcFiles.BODY_TEX).writeText("fixture")
            stage.resolve(PcTarget.FILE).writeText(PcSea.MARKER)
            assertEquals(64,PcFiles.fingerprint(stage).length)
            File(root,"sea-test.pbd").writeBytes(body)
            println("Shorekeeper Sea: "+n+" vertices, "+mesh.triangles+" triangles")
        } finally { tmp.deleteRecursively() }
    }
}
