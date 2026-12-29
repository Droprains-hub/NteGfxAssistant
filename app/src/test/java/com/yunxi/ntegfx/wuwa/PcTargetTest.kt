package com.yunxi.ntegfx.wuwa

import org.junit.Assert.*
import org.junit.Test
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class PcTargetTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun roleMatchIsExplicit() {
        val roles=PcTarget.roles(listOf("BP_AnotherRole_C","BP_Aimisi_C","BP_../_C","-"))
        assertEquals("Shouanren",PcTarget.suggest("Shorekeeper v2/Mod.ini",roles))
        assertEquals("Aogusita",PcTarget.suggest("奥古斯塔/mod.ini",roles))
        assertEquals("AnotherRole",PcTarget.suggest("anotherrole-mod",roles))
        assertNull(PcTarget.suggest("shorekeeper_iuno.zip",roles))
        assertNull(PcTarget.suggest("iunosomething",roles))
        assertFalse("../" in roles)
        assertTrue(runCatching { PcTarget.encode("test|a","Up") }.isFailure)
        assertTrue(runCatching { PcTarget.encode("Test","Unknown") }.isFailure)
    }

    @Test fun identityIncludesDestination() {
        val dir=folder.newFolder()
        dir.resolve(PcFiles.BODY_TEX).writeText("image")
        val target=dir.resolve(PcTarget.FILE)
        target.writeText("Shouanren|Up")
        val a=PcFiles.fingerprint(dir)
        target.writeText("Aogusita|Up")
        assertNotEquals(a,PcFiles.fingerprint(dir))
        target.writeText("Shouanren|Body")
        assertTrue(runCatching { PcFiles.fingerprint(dir) }.isFailure)
        dir.resolve(PcFiles.BODY).writeText("PBD4")
        assertTrue(runCatching { PcFiles.fingerprint(dir) }.isFailure)
        dir.resolve(PcFiles.BODY).writeText("PBD2")
        assertNotEquals(a,PcFiles.fingerprint(dir))
    }

    @Test fun multipleConfigsAndTextureOnly() {
        val lib=WwmiLibrary(folder.root)
        for (n in 0..2) {
            val f=folder.newFile("$n.zip")
            ZipOutputStream(f.outputStream()).use { z ->
                fun entry(name:String,data:String) {
                    z.putNextEntry(ZipEntry(name))
                    z.write(data.toByteArray())
                    z.closeEntry()
                }
                entry("Color.ini","[ResourceDiffuse]\nfilename=body.dds")
                entry("body.dds","dummy")
                val model=WwmiMeshReader.names.joinToString("\r\n") { "[Resource"+it+"Buffer] ; part" }
                entry("DISABLED/mod.ini",model)
                for (i in 0 until n) entry("$i/mod.ini",model)
            }
            assertEquals(List(n) { "$it/mod.ini" },PcTarget.models(f,lib.inspect(f)))
        }
    }

    @Test fun objectIndexCountAloneIsNotAnIdentity() {
        val guid="[Constants]\nglobal \$object_guid = 252186\n"
        val component="[TextureOverrideComponent1]\nhash = c7aae00c\n"
        val roles=PcTarget.roles(emptyList())
        fun parse(s:String)=PcIdentity.parse(s,roles)
        assertNull(parse(guid).role)
        assertNull(parse(component).role)
        assertEquals("Aogusita",parse(guid+component).role)
        assertNull(parse(guid+component+"[ResourceModName]\ndata = Iuno").role)
        assertNull(parse(guid+component+"hash = f8b55eeb").role)
        assertNull(parse(guid+";"+component).role)
        assertEquals("Shouanren",parse("[ResourceModName]\ndata = \"Shorekeeper Makeup\"").role)
    }

    @Test fun catalogPairs() {
        val roles=PcTarget.roles(emptyList())
        assertEquals(58,PcCatalog.assets.size)
        assertEquals(8,PcCatalog.assets.values.count { it.weapon })
        for ((key,entry) in PcCatalog.assets) {
            val text="[Constants]\nglobal \$object_guid = "+key.first+"\n[TextureOverrideComponent0]\nhash = "+key.second
            assertEquals(entry,PcIdentity.parse(text,roles).asset)
            assertTrue(entry.key in roles)
            assertNull(PcIdentity.parse(text+"0",roles).role)
        }
        assertEquals("XiangLiYao",PcTarget.suggest("Xiangli Yao",roles))
        assertEquals("Jinxi",PcTarget.suggest("Jinhsi",roles))
        assertEquals("PlayerFemale",PcTarget.suggest("Rover Female",roles))
    }

    @Test fun faceDetectionOnActualIniAndDds() {
        val f=System.getenv("NTE_FACE_ZIP")?.let { java.io.File(it) } ?: return
        val lib=WwmiLibrary(folder.root)
        val ini=lib.inspect(f).configs.single()
        val info=PcIdentity.inspect(f,ini,PcTarget.roles(emptyList()))
        assertEquals("Aogusita",info.role)
        assertEquals("Augusta Makeup",info.title)
        val dds=lib.texture(f,requireNotNull(info.face))
        assertEquals(DdsFormat.BC7,dds.format)
        assertEquals(2048,dds.width)
    }

    @Test fun bladeAndMotionAtlas() {
        val f=System.getenv("NTE_BLADE_ZIP")?.let { java.io.File(it) } ?: return
        val lib=WwmiLibrary(folder.root)
        val ini=PcTarget.models(f,lib.inspect(f)).single()
        val id=PcIdentity.inspect(f,ini,PcTarget.roles(emptyList()))
        assertEquals("AugustaSword",id.asset?.objectName)
        assertEquals(75f,PcFx.read(f).hue,0f)
        assertEquals(8,lib.texture(f,"Diffuse.dds").width)
        val m=WwmiMeshReader.Mesh().apply { load(f,ini) }
        val data=PcWeapon.convert(m,id.asset!!.objectName,true)
        val bb=java.nio.ByteBuffer.wrap(data).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        assertEquals(202,bb.getInt(4))
        assertEquals(924,bb.getInt(8))
        System.getenv("NTE_BLADE_CHECK")?.let { java.io.File(it).writeBytes(data) }
    }

    @Test fun augustaOutfit() {
        org.junit.Assume.assumeTrue("Optional asset omitted from public source", java.io.File("src/main/assets/model-lab/hanfu/NtePeachExtras.bin").isFile)
        val f=System.getenv("NTE_AUGUSTA_ZIP")?.let { java.io.File(it) } ?: return
        val ini=PcTarget.models(f,WwmiLibrary(folder.root).inspect(f)).single()
        val m=WwmiMeshReader.Mesh().apply { load(f,ini) }
        val draws=PcTarget.outfit(m)
        assertEquals(setOf(3,4,5,6),draws)
        val base=java.io.File("src/main/assets/model-lab/hanfu/NtePeachExtras.bin").readBytes()
        val result=PcGarment.convert(m,base,PcSlot.OUTFIT,PcAxes.IUNO_CM,draws,
            PcMaterials(draws,draws.associateWith { null },true,gameSlots=intArrayOf(3,4,5,7)))
        assertEquals(result.vertices,PcGarment.convert(m,base,PcSlot.OUTFIT,PcAxes.IUNO_CM,draws,true).vertices)
        assertEquals(60418,result.triangles)
        println("Augusta v="+result.vertices+" triangles="+result.triangles)
        System.getenv("NTE_AUGUSTA_CHECK")?.let { java.io.File(it).writeBytes(result.body!!) }
    }

    @Test fun packagedWwmi() {
        val f=System.getenv("NTE_CROSS_ZIP")?.let { java.io.File(it) } ?: return
        val index=WwmiLibrary(folder.root).inspect(f)
        val path=PcTarget.models(f,index).single()
        assertEquals("Younuo",PcIdentity.inspect(f,path,PcTarget.roles(emptyList())).role)
        assertEquals(78720,WwmiMeshReader.Mesh().apply { load(f,path) }.count)
    }
}
