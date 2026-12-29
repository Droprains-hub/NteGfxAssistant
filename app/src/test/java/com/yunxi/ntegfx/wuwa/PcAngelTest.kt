package com.yunxi.ntegfx.wuwa

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.util.zip.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.Assume.assumeTrue

class PcAngelTest {
    @Test fun wingOnly() {
        assertEquals(0xffefab45.toInt(),PcAngel.pixel(0x2245abef,0xffffff,false))
        val shade=PcAngel.pixel(0x224568ff,0x88aaff,true)
        assertTrue((shade and 255)>(shade ushr 16 and 255))
        val left=floatArrayOf(-90f,150f,-137f)
        val right=floatArrayOf(90f,150f,-137f)
        PcAngel.openWing(left,0,-1f,true)
        PcAngel.openWing(right,0,1f,true)
        assertEquals(-left[0],right[0],1e-5f)
        assertEquals(left[2],right[2],1e-5f)
        assertTrue(right[0]>140f && right[2]>-80f)
    }
    @Test fun rejectNameAlone() {
        val file=File.createTempFile("angel",".zip")
        try {
            ZipOutputStream(file.outputStream()).use {
                it.putNextEntry(ZipEntry(PcAngel.INI))
                it.write("unknown".toByteArray())
            }
            assertFalse(PcAngel.matches(file))
        } finally { file.delete() }
    }
    @Test fun realClothing() {
        org.junit.Assume.assumeTrue("Optional asset omitted from public source", java.io.File("src/main/assets/model-lab/hanfu/NtePeachExtras.bin").isFile)
        val input=System.getenv("NTE_ANGEL_ZIP")
        assumeTrue(input!=null)
        val root=Files.createTempDirectory("angel-check").toFile()
        try {
            val library=WwmiLibrary(root)
            val file=File(requireNotNull(input)).inputStream().use { library.importZip("renamed.zip",it) }
            assertTrue(PcAngel.INI in library.inspect(file).configs)
            assertTrue(PcAngel.matches(file))
            val mesh=WwmiMeshReader.Mesh().apply { load(file,PcAngel.INI) }
            val result=PcAngel.convert(mesh,File("src/main/assets/model-lab/hanfu/NtePeachExtras.bin").readBytes())
            val data=checkNotNull(result.body)
            val b=ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
            assertEquals(0x34444250,b.getInt(0))
            val n=b.getInt(4)
            val indices=b.getInt(8)
            assertEquals(361878-85410+4800,indices)
            val wings=mutableSetOf<Int>()
            for(k in 183372 until 253524) {
                val j=b.getInt(20+36*n+(k-85410)*4)
                check(j in 0 until n)
                check(b.getInt(20+28*n+j*4)==3 && b.getInt(20+32*n+j*4)==255)
                check(b.getFloat(20+36*n+indices*4+j*8)<=.501f)
                wings.add(j)
            }
            assertEquals(20548,wings.size)
            println("Golden Angel v=$n triangles=${indices/3} wings=${wings.size}")
            System.getenv("NTE_ANGEL_CHECK")?.let { File(it).writeBytes(data) }
        } finally { root.deleteRecursively() }
    }
}
