package com.yunxi.ntegfx.wuwa

import org.junit.Assert.*
import org.junit.Test
import org.junit.Assume.assumeTrue
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files

class PcIunoTest {
    @Test fun doNotTrustDisplayName() {
        assertFalse(PcIuno.matches("iuno_-_cross_edit_101.zip"))
        assertFalse(PcIuno.matches("0".repeat(64)+"_iuno_-_cross_edit_101.zip"))
    }
    @Test fun rejectUnrelatedSlots() {
        assertThrows(IllegalArgumentException::class.java) {
            PcMaterials(setOf(0,1),mapOf(0 to null,1 to null),true,gameSlots=intArrayOf(0,2))
        }
    }
    @Test fun cross101Roundtrip() {
        org.junit.Assume.assumeTrue("Optional asset omitted from public source", java.io.File("src/main/assets/model-lab/hanfu/NtePeachExtras.bin").isFile)
        val input=System.getenv("NTE_CROSS_ZIP")
        assumeTrue(input!=null)
        val root=Files.createTempDirectory("pc-iuno-test").toFile()
        try {
            val library=WwmiLibrary(root)
            val file=File(input).inputStream().use { library.importZip("renamed.zip",it) }
            assertTrue(PcIuno.matches(file.name))
            val textures=library.inspect(file).textures
            val face=PcIuno.makeup(textures.reversed())
            assertTrue(face.endsWith("8e0e454d.dds"))
            assertEquals(DdsFormat.BC7,library.texture(file,face).format)
            val mesh=WwmiMeshReader.Mesh().apply { load(file) }
            val base=File("src/main/assets/model-lab/hanfu/NtePeachExtras.bin").readBytes()
            val result=PcIuno.convert(mesh,base)
            val model=checkNotNull(result.body)
            val bytes=ByteBuffer.wrap(model).order(ByteOrder.LITTLE_ENDIAN)
            assertEquals(0x33444250,bytes.getInt(0))
            assertEquals(4,bytes.getInt(16))
            val n=bytes.getInt(4)
            val indices=bytes.getInt(8)
            val indexStart=20+36*n
            val uvStart=indexStart+4*indices
            var v=0
            var k=0
            for((s,slot) in listOf(3,4,5,7).withIndex()) {
                val offset=uvStart+8*n+s*12
                assertEquals(slot,bytes.getInt(offset))
                val vc=bytes.getInt(offset+4)
                val ic=bytes.getInt(offset+8)
                assertEquals(listOf(79872,113196,19578,4800)[s],ic)
                val first=listOf(85410,165282,278478,299520)[s]
                for (i in 0 until ic) {
                    val j=bytes.getInt(indexStart+4*(k+i))
                    check(j in v until v+vc)
                    val original=mesh.buf[0].getInt(4*(first+(i/3)*3+(3-i%3)%3))
                    check(bytes.getInt(20+24*n+4*j)==mesh.buf[4].getInt(original*4))
                    if (mesh.buf[1].getFloat(original*12+8)<6f) {
                        val foot=if(mesh.buf[1].getFloat(original*12)>0f) 9 else 15
                        check(bytes.getInt(20+28*n+4*j)==foot)
                        check(bytes.getInt(20+32*n+4*j)==255)
                    }
                    for(a in 0..1) check(bytes.getFloat(uvStart+8*j+4*a)==
                        WwmiMeshReader.half(mesh.buf[5].getShort(original*16+2*a)))
                }
                v+=vc
                k+=ic
            }
            assertEquals(n,v)
            assertEquals(indices,k)
            val dir=root.resolve("out").apply { mkdir() }
            val out=dir.resolve(PcFiles.BODY)
            out.writeBytes(model)
            assertThrows(IllegalStateException::class.java) { PcFiles.fingerprint(dir) }
            dir.resolve(PcFiles.BODY_TEX).writeBytes(byteArrayOf(1))
            val digest=PcFiles.fingerprint(dir)
            println("Cross 1.01 vertices=$n indices=$indices id=$digest")
            System.getenv("NTE_CROSS_CHECK")?.let { File(it).writeBytes(model) }
            out.writeBytes(model.copyOf().apply { this[3]='2'.code.toByte() })
            assertThrows(IllegalStateException::class.java) { PcFiles.fingerprint(dir) }
        } finally { root.deleteRecursively() }
    }
}
