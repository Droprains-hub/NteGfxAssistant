package com.yunxi.ntegfx.wuwa

import java.io.File
import java.nio.ByteBuffer
import java.util.zip.ZipFile
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.*
import org.junit.Test
import org.junit.Rule
import org.junit.rules.TemporaryFolder

class PcFitTest {
    @get:Rule val tmp=TemporaryFolder()

    @Test fun repackedArchives() {
        org.junit.Assume.assumeTrue("Optional asset omitted from public source", java.io.File("src/main/assets/model-lab/hanfu/NtePeachExtras.bin").isFile)
        for (angel in listOf(true,false)) {
            val file=File(System.getenv(if(angel) "NTE_ANGEL_ZIP" else "NTE_CROSS_ZIP") ?: return)
            fun edition(f:File):PcAngel.Edition? {
                val index=WwmiLibrary(tmp.root).inspect(f)
                return PcAngel.edition(f,PcTarget.models(f,index))
            }
            assertEquals(angel,edition(file)?.angel)
            val repacked=tmp.newFile()
            ZipOutputStream(repacked.outputStream()).use { out ->
                out.setLevel(1)
                ZipFile(file).use { z ->
                    for (item in z.entries().asSequence().filterNot { it.isDirectory }) {
                        out.putNextEntry(ZipEntry("Bundle/Alternate/"+item.name.substringAfter('/')))
                        z.getInputStream(item).use { it.copyTo(out) }
                        out.closeEntry()
                    }
                }
                out.putNextEntry(ZipEntry("Extras/notes.txt"))
                out.write("optional".toByteArray())
                out.closeEntry()
            }
            val hit=requireNotNull(edition(repacked))
            assertEquals(angel,hit.angel)
            assertEquals("Bundle/Alternate/mod.ini",hit.ini)
            assertTrue(hit.textures.all { it.startsWith("Bundle/Alternate/") })
            val mesh=WwmiMeshReader.Mesh().apply { load(repacked,hit.ini) }
            val base=File("src/main/assets/model-lab/hanfu/NtePeachExtras.bin").readBytes()
            val body=if(angel) PcAngel.convert(mesh,base) else PcIuno.convert(mesh,base)
            assertEquals(if(angel) 71281 else 51966,body.vertices)
            println("Repacked "+hit.ini+" vertices="+body.vertices)
        }
    }

    @Test fun sourceStature() {
        val f=File(System.getenv("NTE_AUGUSTA_ZIP") ?: return)
        val mesh=WwmiMeshReader.Mesh().apply { load(f) }
        val chosen=PcTarget.outfit(mesh)
        val factor=PcTarget.referenceScale(mesh,chosen)
        assertEquals(.9595f,factor,.001f)
        val pos=mesh.buf[1]
        for(i in 0 until mesh.count) for(a in 0..2) {
            val k=12*i+4*a
            pos.putFloat(k,.9f*pos.getFloat(k))
        }
        assertEquals(factor/.9f,PcTarget.referenceScale(mesh,chosen),.0001f)
        assertEquals(1f,PcTarget.referenceScale(mesh,setOf(2)),0f)
    }

    @Test fun aliases() {
        val names=arrayOf("mixamorig:LeftArm","RightHand","upperarm_l","Bip001 R Forearm","thigh_r",
            "spine_03","mixamorig:LeftUpLeg","foot_l","armature:Hand.R","lowerarm_r")
        val m=WwmiMeshReader.Mesh()
        m.jointNames=names
        m.buf[2]=ByteBuffer.allocate(8*names.size)
        val skin=PcSkin(m)
        val ids=listOf(10,6,10,5,7,3,13,15,6,5)
        for ((v,expected) in ids.withIndex()) {
            m.buf[2].put(v*8,v.toByte()).put(v*8+4,255.toByte())
            skin.bind(v,null,1)
            assertEquals(names[v],expected,skin.ids)
            assertEquals(255,skin.bytes)
        }
    }
    @Test fun repeatIsContinuous() {
        val m=PcMaterials(setOf(0,1),mapOf(0 to "a",1 to "b"),true)
        m.fitUv(0,0,-.4f,1.4f)
        assertEquals(3,m.copies(0,0))
        assertEquals(1,m.copies(1,0))
        assertEquals(m.uv(0,0,1f)-m.uv(0,0,0f),m.uv(0,0,0f)-m.uv(0,0,-1f),.0001f)
        assertTrue(m.uv(0,0,1.4f)<m.uv(1,0,0f))
        assertTrue(runCatching { m.fitUv(0,1,-1f,4.5f) }.isFailure)
    }
}