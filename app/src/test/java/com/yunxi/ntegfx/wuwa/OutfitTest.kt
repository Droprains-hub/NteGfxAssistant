package com.yunxi.ntegfx.wuwa

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class OutfitTest {
    @get:Rule val folder = TemporaryFolder()

    private fun fixture(index: Int = 2, weight: Int = 255, texLength: Int = 48, ref: String = "Index.buf"): File {
        fun data(n: Int) = ByteBuffer.allocate(n).order(ByteOrder.LITTLE_ENDIAN)
        val file = folder.newFile()
        ZipOutputStream(file.outputStream()).use { zip ->
            val ini = StringBuilder("[OfflineTest]\ndrawindexed = 3,0,0\n")
            fun put(name: String, content: ByteArray) {
                zip.putNextEntry(ZipEntry("outer/$name"))
                zip.write(content)
                zip.closeEntry()
            }
            fun mesh(name: String, format: String, stride: Int, bytes: ByteArray) {
                val path = if (name == "Index") ref else "$name.buf"
                ini.append("[Resource${name}Buffer]\nstride=$stride\nformat=$format\nfilename=$path\n")
                put("$name.buf",bytes)
            }
            mesh("Index","R32_UINT",12,data(12).putInt(0).putInt(1).putInt(index).array())
            mesh("Position","R32G32B32_FLOAT",12,data(36).putFloat(12,1f).putFloat(28,1f).array())
            mesh("Blend","R8_UINT",8,ByteArray(24){ if (it % 8 == 4) weight.toByte() else 0 })
            mesh("Vector","R8G8B8A8_SNORM",8,ByteArray(24))
            mesh("Color","R8G8B8A8_UNORM",4,ByteArray(12))
            mesh("TexCoord","R16G16_FLOAT",16,ByteArray(texLength))
            put("mod.ini",ini.toString().toByteArray())
        }
        return file
    }

    @Test fun triangle() {
        val result = OutfitMesh.read(fixture())
        assertEquals(1,result.triangles)
        assertEquals(3,result.vertices)
        assertEquals(1,result.frames)
        assertEquals(1,result.partCount)
        assertEquals(.5f,result.origin[0],.0001f)
    }

    private val extraFile = File("src/main/assets/model-lab/hanfu/NtePeachExtras.bin")

    private fun checkMesh(bytes: ByteArray, extra: Boolean, slot: PcSlot? = null) {
        val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val h = if (extra) 36 else 20
        assertEquals(if (extra) "PBA2" else "PBD2",String(bytes,0,4))
        val n = b.getInt(4)
        val ic = b.getInt(8)
        val motion = if (extra) 42*8+432*21*48 else 0
        assertEquals(h+n*44+4*ic+motion,bytes.size)
        assertEquals(0,ic%3)
        val used = BooleanArray(n)
        for (i in 0 until ic) used[b.getInt(h+36*n+4*i)]=true
        assertTrue(used.all { it })
        for (i in 0 until n) {
            var sum = 0
            for (a in 0..3) {
                val joint = b.get(h+28*n+4*i+a).toInt() and 255
                check(joint < if (extra) 42 else 16)
                sum += b.get(h+32*n+4*i+a).toInt() and 255
            }
            check(sum==255)
            for (a in 0..1) check(b.getFloat(bytes.size-8*n+8*i+4*a) in 0f..1f)
        }
        if (extra) {
            val base = extraFile.readBytes()
            val old = ByteBuffer.wrap(base).order(ByteOrder.LITTLE_ENDIAN)
            val p = base.size-8*old.getInt(4)
            val src=p-motion
            val dst=bytes.size-8*n-motion
            assertArrayEquals(base.copyOfRange(src,src+336),bytes.copyOfRange(dst,dst+336))
            val changed=when(slot) {
                PcSlot.SKIRT -> setOf(2)
                PcSlot.WINGS -> setOf(4,8)
                else -> emptySet()
            }
            val found=mutableSetOf<Int>()
            for (k in 0 until 432*21*12) {
                val a=old.getFloat(src+336+4*k)
                val c=b.getFloat(dst+336+4*k)
                if (a!=c) {
                    check(kotlin.math.abs(a-c)<.12f)
                    found.add(k/12%21)
                }
            }
            assertEquals(changed,found)
            if (slot==PcSlot.PARTICLES) {
                for (i in 0..9) assertEquals(8+i,b.get(36+28*n+4*(n-30+i*3)).toInt())
            }
        }
    }

    @Test fun pcGarmentsRoundTrip() {
        org.junit.Assume.assumeTrue("Optional asset omitted from public source", java.io.File("src/main/assets/model-lab/hanfu/NtePeachExtras.bin").isFile)
        val m = WwmiMeshReader.Mesh().apply { load(fixture()) }
        val base = extraFile.readBytes()
        for (slot in PcSlot.entries) {
            val result = PcGarment.convert(m,base,slot,PcAxes.Y_UP,setOf(0),true)
            checkMesh(result.extras,true,slot)
            assertEquals(slot==PcSlot.OUTFIT,result.body!=null)
            result.body?.let { checkMesh(it,false) }
        }
        for (parts in listOf(emptySet(),setOf(-1),setOf(1))) {
            assertThrows(IllegalArgumentException::class.java) {
                PcGarment.convert(m,base,PcSlot.WINGS,PcAxes.Y_UP,parts,false)
            }
        }
        m.buf[5].putShort(0,0x4000) // u=2, two tiles
        val repeated=PcMaterials(setOf(0),mapOf(0 to "tile.dds"),true)
        checkMesh(requireNotNull(PcGarment.convert(m,base,PcSlot.OUTFIT,PcAxes.Y_UP,setOf(0),repeated).body),false)
        assertEquals(2,repeated.copies(0,0))
        m.buf[5].putShort(0,0x4600) // u=6, outside the atlas budget
        assertThrows(IllegalArgumentException::class.java) {
            PcGarment.convert(m,base,PcSlot.OUTFIT,PcAxes.Y_UP,setOf(0),true)
        }
    }

    @Test fun materialSeamsSplitOnlyWhenNeeded() {
        org.junit.Assume.assumeTrue("Optional asset omitted from public source", java.io.File("src/main/assets/model-lab/hanfu/NtePeachExtras.bin").isFile)
        val m=WwmiMeshReader.Mesh().apply { load(fixture()) }
        m.draws.add(intArrayOf(3,3))
        m.buf[0]=ByteBuffer.wrap(m.buf[0].array()+m.buf[0].array()).order(ByteOrder.LITTLE_ENDIAN)
        val parts=setOf(0,1)
        fun colors(a: String,b: String): ByteBuffer {
            val mats=PcMaterials(parts,mapOf(0 to a,1 to b),true)
            val out=PcGarment.convert(m,extraFile.readBytes(),PcSlot.OUTFIT,PcAxes.Y_UP,parts,mats)
            return ByteBuffer.wrap(out.body!!).order(ByteOrder.LITTLE_ENDIAN)
        }
        assertEquals(3,colors("a","a").getInt(4))
        val b=colors("a","b")
        assertEquals(6,b.getInt(4))
        for (i in 0..5) {
            val u=b.getFloat(b.capacity()-48+8*i)
            assertEquals(i>=3,u>.5f)
        }
        val many=(0..16).toSet()
        assertThrows(IllegalArgumentException::class.java) {
            PcMaterials(many,many.associateWith { it.toString() },true)
        }
    }

    @Test fun eightToFourAndMergeWrist() {
        val m=WwmiMeshReader.Mesh().apply {
            load(fixture())
            influences=8
            jointNames=arrayOf("chest","hips","spine","hand.l","wrist.l","upperarm.r","foot.l","foot.r")
            buf[2]=ByteBuffer.wrap(byteArrayOf(0,1,2,3,4,5,6,7,10,20,30,45,35,65,40,10))
        }
        val skin=PcSkin(m)
        skin.bind(0,null,1)
        val ids=(0..3).map { (skin.ids ushr (it*8)) and 255 }
        val weights=(0..3).map { (skin.bytes ushr (it*8)) and 255 }
        assertEquals(listOf(12,4,15,2),ids)
        assertEquals(255,weights.sum())
        assertEquals(95,weights.first())
    }

    @Test fun rebindSplitTPose() {
        val xyz = floatArrayOf(
            -.4f,.38f,0f, .4f,1.25f,0f,
            -.96f,.97f,0f, -.1f,1.24f,0f,
            .96f,.97f,0f, .1f,1.24f,0f,
            -.28f,0f,0f, -.05f,.53f,0f,
            .28f,0f,0f, .05f,.53f,0f)
        val indices = IntArray(10) { it }
        val counts = List(5) { 2 }
        assertNull(PcRestPose.align(xyz,indices.clone().apply { this[2]=0 },counts))
        val tags = requireNotNull(PcRestPose.align(xyz,indices,counts))
        assertArrayEquals(intArrayOf(3,3,4,4,10,10,7,7,13,13),tags)
        assertTrue(xyz[7]<0f && xyz[13]<0f)
        assertEquals(-xyz[6],xyz[12],.0001f)
        assertEquals(-1.108f,xyz[19],.0001f)
    }

    @Test fun pcFileIntegrity() {
        val parent = folder.newFolder()
        val tmp = parent.resolve("tmp").apply { mkdir() }
        tmp.resolve(PcFiles.EXTRA).writeBytes(byteArrayOf(4, 5, 6))
        tmp.resolve(PcFiles.EXTRA_TEX).writeBytes(byteArrayOf(1,2,3))
        val id = PcFiles.fingerprint(tmp)
        check(tmp.renameTo(parent.resolve(id)))
        val chosen = PcFiles.checked(parent,id)
        PcFiles.retain(parent,id)
        chosen.resolve(PcFiles.EXTRA_TEX).appendBytes(byteArrayOf(4))
        assertThrows(IllegalStateException::class.java) { PcFiles.checked(parent,id) }
        assertThrows(IllegalArgumentException::class.java) { PcFiles.checked(parent,"../tmp") }
        PcFiles.retain(parent)
        assertFalse(chosen.exists())
    }

    @Test fun importedBodiesDoNotInheritPeachColors() {
        val legacy=folder.newFolder()
        assertFalse(HanfuPreset.standaloneIuno(null))
        legacy.resolve(PcFiles.EXTRA).writeText("extra")
        legacy.resolve(PcFiles.EXTRA_TEX).writeText("tex")
        assertFalse(HanfuPreset.standaloneIuno(legacy))
        legacy.resolve(PcFiles.EXTRA_TEX).delete()
        legacy.resolve(PcFiles.BODY_TEX).writeText("tex")
        for (version in 2..4) {
            legacy.resolve(PcFiles.BODY).writeText("PBD$version")
            assertEquals(version==2,HanfuPreset.standaloneIuno(legacy))
        }
        legacy.resolve(PcFiles.BODY).writeText("PBD2")
        legacy.resolve(PcTarget.FILE).writeText("Younuo|Body")
        assertFalse(HanfuPreset.standaloneIuno(legacy))
        assertTrue(legacy.resolve(PcFiles.EXTRA).delete())
        assertEquals(3,PcTarget.files(legacy).size)
    }

    @Test fun rejectBadBuffers() {
        for (file in listOf(fixture(index=3),fixture(index=-1),fixture(weight=0),fixture(texLength=47),fixture(ref="../Index.buf"))) {
            assertThrows(IllegalArgumentException::class.java) { OutfitMesh.read(file) }
        }
    }

    @Test fun iunoIsIndependentOfLoginScene() {
        val normal = WuwaOptions()
        assertFalse(normal.active)
        val outfit = normal.copy(iunoMod = true)
        assertEquals(GameServer.MODS_AVAILABLE, outfit.active)
        assertFalse(outfit.loginRoles)
        val login = normal.copy(loginRoles = true)
        assertTrue(login.active)
        assertFalse(login.iunoMod)
        assertTrue(outfit.copy(loginRoles = true).copy(loginRoles = false).iunoMod)
        val path = "/my dir/"
        val status = HanfuPreset.status(path)
        val clear = HanfuPreset.clear(path)
        val install = HanfuPreset.install(File("my cache"), path)
        assertTrue("printf slow >" in install)
        assertFalse("reactive" in install)
        val imported=HanfuPreset.install(File("my cache"),path,true)
        assertEquals(install.replace("printf slow >", "printf reactive >"),imported)
        for (script in listOf(install, clear, status)) {
            assertFalse(script.contains("login_roles"))
            assertTrue(script.contains("NtePeachBody.enable"))
            for (name in HanfuPreset.ASSETS) assertTrue(script.contains(name))
        }
        for (legacy in listOf("JADE", "ROSE", "JADE_TRIM", "ROSE_TRIM")) {
            assertTrue(clear.contains("NteIuno381_$legacy"))
            assertTrue(install.contains("NteIuno381_$legacy"))
            assertFalse(status.contains(legacy))
        }
    }

    @Test fun bundledAppearancesIncludeWinterAndShorekeeper() {
        org.junit.Assume.assumeTrue("Optional asset omitted from public source", java.io.File("src/main/assets/model-lab/hanfu/NtePeachExtras.bin").isFile)
        val folder = File("src/main/assets/model-lab")
        assertEquals(setOf("Peach.png", "PeachMoon.bin", "hanfu", "winter", "shorekeeper", "feixue"), folder.listFiles()!!.map { it.name }.toSet())
        for (name in HanfuPreset.ASSETS) {
            assertTrue(File("src/main/assets", HanfuPreset.assetPath(name)).length() > 0)
        }
        java.io.DataInputStream(File(folder, "Peach.png").inputStream()).use { png ->
            assertEquals(0x89504e47.toInt(), png.readInt())
            assertEquals(0x0d0a1a0a, png.readInt())
            assertEquals(13, png.readInt())
            assertEquals(0x49484452, png.readInt())
            assertEquals(1024, png.readInt())
            assertEquals(1024, png.readInt())
            assertEquals(8, png.readUnsignedByte())
            assertEquals(6, png.readUnsignedByte())
        }
    }
}
