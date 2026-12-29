package com.yunxi.ntegfx.wuwa

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class PcAutoTest {
    private val roles=PcTarget.roles(listOf("BP_FutureRole_C","BP_Nvzhu_C","BP_Kmola_C"))
    private fun sample(name:String,hash:String,guid:Int=630) = buildString {
        append("[Constants]\nglobal \$object_guid = $guid\n[ResourceModName]\ndata = $name\n")
        repeat(6) {
            append("[TextureOverrideComponent$it]\nhash=$hash\nmatch_first_index=${105*it}\nmatch_index_count=105\n")
        }
    }
    @Test fun pairMustBeTwoDistinctPartsOfOneDefaultMesh() {
        val dir=java.nio.file.Files.createTempDirectory("pc-pair").toFile()
        try {
            val zip=File(dir,"source.zip")
            fun detect(b:String,a:String="T_R2T1YounuoMd10011Hair_D.dds",title:String="Iuno"):List<PcAuto.Color>? {
                val files=listOf(a,b)
                val text=files.mapIndexed { i,path ->
                    "[TextureOverride$i]\nhash=1122334$i\nthis=Resource$i\n[Resource$i]\nfilename=$path\n"
                }.joinToString("")
                java.util.zip.ZipOutputStream(zip.outputStream()).use { z ->
                    z.putNextEntry(java.util.zip.ZipEntry("mod.ini"))
                    z.write(text.toByteArray())
                    for (path in files.distinct()) z.putNextEntry(java.util.zip.ZipEntry(path))
                }
                val index=WwmiLibrary(dir).inspect(zip)
                val ini=index.configs.single()
                val src=PcSource(zip,title,emptyList(),index.textures,false,emptyMap(),false,ini=ini,
                    models=PcTarget.models(zip,index),choice=true,missing=index.missing.isNotEmpty(),
                    identity=PcIdentity.inspect(zip,ini,roles))
                return PcAuto.pair(src,roles)
            }
            val bangs="T_R2T1YounuoMd10011Bangs_D.dds"
            assertEquals(listOf("Bangs","Hair"),detect(bangs)?.map { it.part })
            assertNull(detect(bangs,title="Augusta"))
            assertNull(detect(bangs.replace("Younuo","Aogusita")))
            assertNull(detect(bangs.replace("R2","R1")))
            assertNull(detect(bangs.replace("10011","20011")))
            assertNull(detect("sub/"+bangs,a=bangs))
            assertTrue(zip.delete())
            val marker=File(dir,PcTarget.FILE)
            marker.writeText(PcTarget.encodePair("Younuo","Hair","Bangs"))
            File(dir,PcFiles.BODY_TEX).writeText("A")
            val second=File(dir,PcFiles.EXTRA_TEX)
            assertTrue(runCatching { PcFiles.fingerprint(dir) }.isFailure)
            second.writeText("B")
            val old=PcFiles.fingerprint(dir)
            second.writeText("C")
            assertNotEquals(old,PcFiles.fingerprint(dir))
            for (bad in listOf("Hair+Hair","Body+Hair","Up+Weapon","Up+Down+Eye","Up+")) {
                marker.writeText("Younuo|"+bad)
                assertTrue(runCatching { PcFiles.fingerprint(dir) }.isFailure)
            }
        } finally { dir.deleteRecursively() }
    }
    @Test fun combineIndependentImports() {
        val root=java.nio.file.Files.createTempDirectory("combo").toFile()
        try {
            fun mod(name:String,marker:String)=root.resolve(name).apply {
                mkdir()
                resolve(PcTarget.FILE).writeText(marker)
                resolve(PcFiles.BODY_TEX).writeText(name)
            }
            val a=mod("a","Younuo|Hair")
            val out=root.resolve("out").apply { mkdir() }
            assertFalse(PcTarget.combine(a,mod("b","Younuo|Hair"),out))
            val cross=root.resolve("cross").apply { mkdir() }
            assertTrue(PcTarget.combine(a,mod("c","Aogusita|Bangs"),cross))
            assertEquals("Younuo|Hair;Aogusita|Bangs",cross.resolve(PcTarget.FILE).readText())
            assertEquals(64,PcFiles.fingerprint(cross).length)
            val body=mod("clothing","Shouanren|Sea")
            body.resolve(PcFiles.BODY).writeText("PBD2")
            val both=root.resolve("both").apply { mkdir() }
            assertTrue(PcTarget.combine(a,body,both))
            assertEquals("PBD2",both.resolve(PcFiles.EXTRA).readText())
            assertEquals(64,PcFiles.fingerprint(both).length)
            assertFalse(PcTarget.combine(a,mod("d","Younuo|Body"),out))
            assertTrue(out.list()!!.isEmpty())
            assertTrue(PcTarget.combine(a,mod("e","Younuo|Bangs"),out))
            assertEquals("Younuo|Hair+Bangs",out.resolve(PcTarget.FILE).readText())
            assertEquals("a",out.resolve(PcFiles.BODY_TEX).readText())
            assertEquals("e",out.resolve(PcFiles.EXTRA_TEX).readText())
            assertEquals(64,PcFiles.fingerprint(out).length)
        } finally { root.deleteRecursively() }
    }

    @Test fun expandedProfiles() {
        val known=PcCatalog.assets.values.filterNot { it.weapon }.map { it.key }.toSet()
        assertEquals(39,known.size)
        assertEquals(45,(known+PcProfiles.profiles.values.map { it.key }).size)
        for ((hash,profile) in PcProfiles.profiles) {
            val pair=PcCatalog.assets.keys.singleOrNull { it.second==hash }
            val text=sample(profile.name,hash,pair?.first?.toInt() ?: 630)
            val info=PcIdentity.parse(text,roles)
            assertEquals(profile.name,profile.key,info.asset?.key)
            assertEquals(profile,info.profile)
            assertNull(PcIdentity.parse(text.replace(profile.name,"Danjin"),roles).asset)
        }
    }
    @Test fun nameAndHashMustAgree() {
        val text=sample("Chisa","afa1587c")
        assertNull(PcIdentity.parse(text.substringBefore("[TextureOverrideComponent1]"),roles).asset)
        assertNull(PcIdentity.parse(text.replaceFirst("afa1587c","1234aaaa"),roles).asset)
        assertNull(PcIdentity.parse(text.replace("Chisa","Other"),roles).asset)
        assertNull(PcIdentity.parse(text.replace("630","252186"),roles).asset)
        assertNull(PcIdentity.parse(text+"[TextureOverrideComponent0]\nhash=afa1587c",roles).asset)
    }
    @Test fun dynamicRoleRequiresCompleteLayoutAndTwoNames() {
        val text=sample("FutureRole","aabbccdd")
        fun role(s:String,archive:String="FutureRole Version2")=PcIdentity.parse(s,roles,archive).asset?.key
        assertEquals("FutureRole",role(text))
        assertNull(role(text,"Lynae"))
        assertNull(role(text.replace("630","631")))
        assertNull(role(text.replace("index=105","index=106")))
        assertNull(role(text.replace("aabbccdd","f8b55eeb")))
        assertNull(role(text.replace("aabbccdd","00000000")))
        assertNull(role(text.replace("FutureRole","Unseen"),"Unseen"))
        assertEquals("PlayerFemale",PcTarget.suggest("Female Rover",roles))
        assertEquals("PlayerMale",PcTarget.suggest("Rover M",roles))
        assertEquals("PlayerFemale",PcTarget.suggest("Nvzhu",roles))
        assertEquals("Kamola",PcTarget.suggest("Kmola",roles))
    }
    @Test fun staticBindingIsScopedAndUnique() {
        val text="[TextureOverrideTexture0]\nhash=d2f2fe3e\nthis = ResourceDiffuse\n[ResourceDiffuse]\nfilename=\"tex\\A.dds\" ; note"
        val paths=listOf("Other/tex/A.dds","A/tex/a.dds")
        fun read(s:String)=PcAuto.references(s,"A/Mod.ini",paths)
        assertEquals(mapOf("d2f2fe3e" to paths.last()),read(text))
        assertTrue(read(text+"\n"+text).isEmpty())
        assertTrue(read(text.replace("tex","../tex")).isEmpty())
        assertTrue(read(text.replace("this",";this")).isEmpty())
    }
    @Test fun materialAliasesAreStaticAndScoped() {
        val path="A/Tex/A.dds"
        val ini="[TextureOverrideA]\nhash=aabbccdd\nrun=CommandListOne\n"+
            "[CommandListOne]\nrun=CommandListTwo\n[CommandListTwo]\nthis=ref ResourceA\n"+
            "[ResourceA]\nfilename=.\\Tex\\a.dds"
        fun resolve(text:String)=PcAuto.references(text,"A/mod.ini",listOf(path))
        assertEquals(mapOf("aabbccdd" to path),resolve(ini))
        assertTrue(resolve(ini.replace("this=ref ResourceA","run=CommandListOne")).isEmpty())
        assertTrue(resolve(ini.replace("this=ref ResourceA","if toggle\nthis=ResourceA\nendif")).isEmpty())
        assertTrue(resolve(ini.replace("run=CommandListOne","run=CommandListOne\nthis=ResourceA")).isEmpty())
        assertTrue(resolve(ini.replace(".\\Tex","..\\Tex")).isEmpty())
        assertTrue(resolve(ini.replace("ref ResourceA","ResourceUnknown")).isEmpty())
        assertTrue(PcAuto.references(ini,"A/mod.ini",listOf(path,path.lowercase())).isEmpty())
    }

    @Test fun optionalMakeupDoesNotDiscardStaticClothing() {
        val text="[TextureOverrideUp]\nhash=11223344\nif \$object_detected\nthis=ResourceTop\nendif\n"+
            "[ResourceTop]\nfilename=top.dds\n[TextureOverrideFace]\nhash=1234abcd\n"+
            "if \$makeup == 1\nthis=ResourceFaceA\nelse\nthis=ResourceFaceB\nendif\n"+
            "[ResourceFaceA]\nfilename=a.dds\n[ResourceFaceB]\nfilename=b.dds"
        assertEquals(mapOf("11223344" to "top.dds"),
            PcAuto.references(text,"mod.ini",listOf("top.dds","a.dds","b.dds")))
    }

    @Test fun partialAtlasNeedsManualReview() {
        val role=PcIdentity.parse(sample("Chisa","afa1587c"),roles)
        val mesh=WwmiMeshReader.Mesh()
        mesh.components.addAll(listOf(3,3,4))
        val textures=listOf("up.dds","down.dds")
        val hints=PcAuto.hints(mesh,role.profile!!,mapOf("662f126a" to textures[0],"e783ca72" to textures[1]),textures)
        val src=PcSource(File("unused"),"Chisa",emptyList(),textures,false,hints,false,
            clothing=setOf(0,1,2),identity=role)
        assertEquals(mapOf(0 to "up.dds",1 to "up.dds",2 to "down.dds"),PcAuto.outfit(src))
        assertNull(PcAuto.outfit(src.copy(suggested=hints-1)))
        assertNull(PcAuto.outfit(src.copy(customShader=true)))
        assertNull(PcAuto.outfit(src.copy(choice=true)))
        assertNull(PcAuto.outfit(src.copy(identity=role.copy(conflict=true))))
    }
    @Test fun singleTextureZip() {
        val file=System.getenv("NTE_SHORE_ZIP")?.let { File(it) } ?: return
        val lib=WwmiLibrary(requireNotNull(file.parentFile))
        val index=lib.inspect(file)
        val ini=index.configs.single()
        val info=PcIdentity.inspect(file,ini,roles)
        val src=PcSource(file,"Shorekeeper",emptyList(),index.textures,false,emptyMap(),false,ini=ini,identity=info)
        assertEquals(PcAuto.Color("Shouanren","Hair",index.textures.single()),PcAuto.single(src,roles))
        assertNull(PcAuto.single(src.copy(title="Iuno"),roles))
        assertNull(PcAuto.single(src.copy(models=listOf(ini)),roles))
        assertEquals(512,lib.texture(file,index.textures.single()).width)
        println("Shorekeeper static ZIP -> Shouanren|Hair")
    }

    @Test fun allCatalogTargetsRoundTrip() {
        val targets=PcCatalog.assets.values.filterNot { it.weapon }.map { it.key }.toSet() +
            PcProfiles.profiles.values.map { it.key }
        val mesh=System.getenv("NTE_AUGUSTA_ZIP")?.let { File(it) } ?: return
        val ini=PcTarget.models(mesh,WwmiLibrary(requireNotNull(mesh.parentFile)).inspect(mesh)).single()
        val reader=WwmiMeshReader.Mesh().apply { load(mesh,ini) }
        assertEquals((0..7).toList(),reader.components)
        val draws=PcTarget.outfit(reader)
        assertEquals(setOf(3,4,5,6),draws)
        // Same geometry fixture across identities: checks dispatch, NOT in-game skeletons.
        for (target in targets) {
            val sig=PcCatalog.assets.entries.firstOrNull { it.value.key==target && !it.value.weapon }?.key
            val hash=sig?.second ?: PcProfiles.profiles.entries.firstOrNull { it.value.key==target }?.key
            val identity=PcIdentity.parse(sample(PcTarget.label(target),requireNotNull(hash),sig?.first?.toInt() ?: 630),roles)
            assertEquals(target,identity.role)
            assertEquals(target+"|Body",PcTarget.encode(requireNotNull(identity.role),"Body"))
            val src=PcSource(mesh,target,reader.labels,emptyList(),false,emptyMap(),false,ini=ini,
                clothing=draws,identity=identity)
            if (target=="Zanni") assertNull(PcAuto.outfit(src)) // Archive only.
            else assertEquals(target,draws,PcAuto.outfit(src)?.keys)
        }
    }
}
