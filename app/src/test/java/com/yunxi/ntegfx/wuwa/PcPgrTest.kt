package com.yunxi.ntegfx.wuwa

import java.io.File
import java.util.zip.ZipFile
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.*
import org.junit.Test
import org.junit.Assume.assumeTrue

class PcPgrTest {
    @Test fun supportReportsRequireConversion() {
        val src=PcSource(File("x"),"test",emptyList(),emptyList(),false,emptyMap(),false)
        assertEquals(PcCheck.TARGET,PcCheck.inspect(src))
        assertEquals(PcCheck.PICK,PcCheck.inspect(src.copy(choice=true,models=listOf("a","b"))))
        assertEquals(PcCheck.SUPPORTED,PcCheck.inspect(src,true))
        assertEquals(PcCheck.MISSING,PcCheck.inspect(src.copy(missing=true),true))
        assertEquals(PcCheck.SHADER,PcCheck.inspect(src.copy(customShader=true),true))
        assertEquals(PcCheck.TEXTURE,PcCheck.inspect(src.copy(models=listOf("a")),true,true))
        assertTrue(PcCheck.failure(IllegalArgumentException("draw-range"),false).startsWith("不支持"))
    }

    @Test fun emptyDrawStillChecksOffset() {
        val dir=System.getenv("NTE_PGR")
        assumeTrue(dir!=null)
        val input=File(dir,"xuanling_pyroath.zip")
        val tmp=File.createTempFile("pgr-reject",".zip")
        try {
            val ini="Xuanling_Pyroath/mod.ini"
            ZipFile(input).use { z ->
                ZipOutputStream(tmp.outputStream()).use { out ->
                    for(entry in z.entries().asSequence()) {
                        if(entry.name!=ini && !entry.name.startsWith("Xuanling_Pyroath/Meshes/")) continue
                        out.putNextEntry(ZipEntry(entry.name))
                        z.getInputStream(entry).use { stream ->
                            if(entry.name==ini) {
                                val text=stream.readBytes().decodeToString()
                                out.write(text.replace("0, 278988, 0","0, 278987, 0").encodeToByteArray())
                            } else stream.copyTo(out)
                        }
                        out.closeEntry()
                    }
                }
            }
            assertEquals("pgr-incomplete",runCatching { PcPgr.match(tmp,listOf(ini)) }.exceptionOrNull()?.message)
            val error=runCatching { WwmiMeshReader.Mesh().load(tmp) }.exceptionOrNull()
            assertEquals("draw-range",error?.message)
        } finally { tmp.delete() }
    }
    @Test fun incompleteOriginalHasNoGarmentFallback() {
        val dir=System.getenv("NTE_PGR")
        assumeTrue(dir!=null)
        val temp=File.createTempFile("lucia-only",".zip")
        try {
            val ini="Xuanling_Pyroath/mod.ini"
            ZipFile(File(dir,"xuanling_pyroath.zip")).use { z ->
                ZipOutputStream(temp.outputStream()).use { out ->
                    out.putNextEntry(ZipEntry(ini))
                    z.getInputStream(z.getEntry(ini)).use { it.copyTo(out) }
                    out.closeEntry()
                }
            }
            val e=runCatching { PcPgr.match(temp,listOf(ini)) }.exceptionOrNull()
            assertEquals("pgr-incomplete",e?.message)
        } finally { temp.delete() }
    }

    @Test fun luciaTrialUsesOnlyVerifiedBodyAndAlpha() {
        org.junit.Assume.assumeTrue("Optional asset omitted from public source", java.io.File("src/main/assets/model-lab/hanfu/NtePeachExtras.bin").isFile)
        val dir=System.getenv("NTE_PGR")
        assumeTrue(dir!=null)
        val source=File(dir,"xuanling_pyroath.zip")
        val tmp=java.nio.file.Files.createTempDirectory("pgr-trial").toFile()
        val archive=PcPgr.Originals(tmp)
        val original=tmp.resolve(PcPgr.Edition.LUCIA.tree+".zip")
        try {
            source.copyTo(original)
            val trial=archive.luciaTrial()
            assertEquals(PcCheck.PGR,PcCheck.inspect(trial.source,true))
            assertNull(PcAuto.outfit(trial.source))
            assertEquals(listOf("Body_D.dds","Alpha_D.dds"),trial.materials.paths.map { it!!.substringAfterLast('/') })
            val converted=trial.garment(File("src/main/assets/model-lab/hanfu/NtePeachExtras.bin").readBytes())
            val body=requireNotNull(converted.body)
            assertEquals("PBD2",body.copyOfRange(0,4).decodeToString())
            val hash=java.security.MessageDigest.getInstance("SHA-256").digest(body)
                .joinToString("") { "%02x".format(it) }
            println("Lucia trial "+hash)
            assertEquals("7e533cd473b0c31d2a079e2173dd80e44bd5912185df9b51eb98132e3c24699d",hash)
            assertTrue(original.isFile)
            File(dir,"iuno_lunaoblivion.zip").copyTo(original,overwrite=true)
            assertTrue(runCatching { archive.luciaTrial() }.isFailure)
        } finally { archive.remove(PcPgr.Edition.LUCIA); assertTrue(tmp.delete()) }
    }

    @Test fun packages() {
        val dir=System.getenv("NTE_PGR")
        assumeTrue(dir!=null)
        val root=File(dir!!)
        val library=WwmiLibrary(root)
        val dest=java.nio.file.Files.createTempDirectory("pgr-original").toFile()
        val archive=PcPgr.Originals(dest)
        for (stem in listOf("xuanling_pyroath","iuno_lunaoblivion")) {
            val f=File(root,stem+".zip")
            val index=library.inspect(f)
            val models=PcTarget.models(f,index)
            val preset=requireNotNull(PcPgr.match(f,models))
            val luna=stem.startsWith("iuno")
            assertEquals(if(luna) PcPgr.Edition.LUNA else PcPgr.Edition.LUCIA,preset.edition)
            assertEquals(if(luna) 4 else 8,models.size)
            assertEquals(if(luna) 79218 else 75859,preset.vertices)
            assertEquals(if(luna) 101447 else 93788,preset.triangles)
            assertEquals(if(luna) 40466 else 58226,preset.morphEntries)
            assertEquals(if(luna) listOf(0,1,2,3,3,3,3,3,3,6) else listOf(0,1,2,3,5,6),preset.parts.map { it.component })
            assertEquals(preset.triangles*3,preset.parts.sumOf { it.length })
            assertEquals(if(luna) 4 else 6,preset.parts.map { it.color }.distinct().size)
            archive.retain(f,preset)
            assertEquals(listOf(preset.edition),archive.installed())
            fun digest(path:File):ByteArray {
                val h=java.security.MessageDigest.getInstance("SHA-256")
                path.inputStream().use { stream ->
                    val buffer=ByteArray(65536)
                    while(true) {
                        val n=stream.read(buffer)
                        if(n<0) break
                        h.update(buffer,0,n)
                    }
                }
                return h.digest()
            }
            assertArrayEquals(digest(f),digest(dest.listFiles()!!.single { it.extension=="zip" }))
            val rig=dest.resolve(preset.edition.tree+".xlr")
            assertEquals(!luna,rig.exists())
            if(!luna) {
                println("XLR1 "+rig.length()+" "+digest(rig).joinToString("") { "%02x".format(it) })
                val expected=digest(rig)
                archive.retain(f,preset)
                assertArrayEquals(expected,digest(rig))
                System.getenv("NTE_XLR_OUT")?.let { rig.copyTo(File(it),overwrite=true) }
                assertTrue(rig.delete())
                archive.upgradeLucia()
                assertArrayEquals(expected,digest(rig))
                java.io.RandomAccessFile(rig,"rw").use { it.write(0) }
                archive.upgradeLucia()
                assertArrayEquals(expected,digest(rig))
                assertArrayEquals(digest(f),digest(dest.listFiles()!!.single { it.extension=="zip" }))
            }
            archive.remove(preset.edition)
            assertTrue(archive.installed().isEmpty())
            println("Exact original ${preset.edition} ${preset.vertices} vertices, ${preset.triangles} triangles, ${preset.morphEntries} morph entries")
            val source=PcSource(f,stem,emptyList(),index.textures,false,emptyMap(),false,pgr=preset)
            assertEquals(PcCheck.PGR,PcCheck.inspect(source,true))
            println("$stem ${index.textures.size} textures, unresolved ${index.missing}")
            for(ini in models) {
                val m=WwmiMeshReader.Mesh().apply { load(f,ini) }
                assertEquals(m.draws.size,m.components.size)
                assertEquals(m.draws.size,m.labels.size)
                assertTrue(m.draws.all { it[0]>0 })
                println("$ini ${m.count} ${m.triangles} ${m.components}")
                if(ini!=preset.ini) continue
                val id=PcIdentity.inspect(f,ini,PcTarget.roles(emptyList()))
                assertFalse(id.conflict)
                if(luna) assertEquals("Younuo",id.role) else assertNotEquals("Younuo",id.role)
                assertNull(PcAuto.outfit(source.copy(identity=id)))
            }
        }
        assertTrue(dest.delete())
    }
}
