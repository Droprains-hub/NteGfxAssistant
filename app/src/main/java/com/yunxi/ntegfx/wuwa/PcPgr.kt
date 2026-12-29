package com.yunxi.ntegfx.wuwa

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.zip.ZipFile

/** Unmodified full-character packages. A PC draw signature identifies the
 * author's target, not the name of an Android actor. Never infer a fallback. */
internal object PcPgr {
    enum class Edition(val label:String,val english:String,val iniHash:String,val tree:String,
                      val count:Int,val signature:String,val model:String) {
        LUCIA("秧秧·玄翎 → 露西亚·誓焰","Yangyang: Xuanling → Lucia: Pyroath",
            "b82ecff80a3156ef5b805bb1958a9f69e664306d209dad400d93462a35c35dda",
            "f15fc9843e0b61a6c9297ce5d14b51b14c7e129c2813933211abcf40721d308c",
            102,"efd45ce3","mod.ini"),
        LUNA("尤诺 → 露娜·终焉","Iuno → Luna: Oblivion",
            "d38d7296e8b8fda6738fe9a07cc227a1f2648e30b72db336a3407a96889072bd",
            "376b8290c4d274a1586800faff6e52c4f9c987957f3ca1fa80cc0f1e1e7918e0",
            54,"f8b55eeb","Luna/mod.ini");
    }

    data class FullModel(val edition:Edition,val ini:String,val parts:List<Part>,
                         val vertices:Int,val triangles:Int,val morphEntries:Int)
    data class Part(val component:Int,val offset:Int,val length:Int,val color:String)
    private fun ByteArray.hex()=joinToString("") { "%02x".format(it) }

    /** Hash every payload, including hair, morph targets, weapons, and
     * effects. ZIP compression level and an enclosing folder are irrelevant. */
    private fun verify(z:ZipFile,base:String,edition:Edition) {
        val entries=z.entries().asSequence().filterNot { it.isDirectory }.sortedBy { it.name }.toList()
        require(entries.size==edition.count) { "pgr-incomplete" }
        val total=MessageDigest.getInstance("SHA-256")
        val hash=MessageDigest.getInstance("SHA-256")
        val buf=ByteArray(65536)
        var budget=170000000L
        for (entry in entries) {
            require(entry.name.startsWith(base) && entry.size in 0..minOf(17000000L,budget)) { "pgr-incomplete" }
            budget-=entry.size
            total.update(entry.name.removePrefix(base).encodeToByteArray())
            total.update(0.toByte())
            z.getInputStream(entry).use { input ->
                var left=entry.size
                while(left>0) {
                    val n=input.read(buf,0,minOf(left,buf.size.toLong()).toInt())
                    require(n>0) { "pgr-incomplete" }
                    hash.update(buf,0,n)
                    left-=n
                }
                require(input.read()==-1)
            }
            total.update(hash.digest())
        }
        require(total.digest().hex()==edition.tree) { "pgr-incomplete" }
    }

    fun match(file:File,configs:List<String>):FullModel? = ZipFile(file).use { z ->
        val md=MessageDigest.getInstance("SHA-256")
        var candidate:Pair<Edition,String>?=null
        for (path in configs) {
            val entry=z.getEntry(path) ?: continue
            if (entry.size !in 1..2097152L) continue
            val bytes=WwmiMeshReader.read(z,entry,2097152,"ini").array()
            val digest=md.digest(bytes).hex()
            val edition=Edition.entries.singleOrNull { digest==it.iniHash }
            if (edition==null) {
                // Do not downgrade a modified Xuanling or PGR bundle to a
                // generic outfit picker, even when its INI has been renamed.
                val text=bytes.decodeToString()
                val known=Regex("""(?im)^\s*hash\s*=\s*efd45ce3\b""").containsMatchIn(text)
                require(!known && !path.contains("Iuno_LunaOblivion/Luna/",true) &&
                    !path.endsWith("Xuanling_Pyroath/mod.ini",true)) { "pgr-incomplete" }
                continue
            }
            require(candidate==null && path.endsWith(edition.model)) { "pgr-incomplete" }
            candidate=edition to path
        }
        val (edition,ini)=candidate ?: return null
        verify(z,ini.removeSuffix(edition.model),edition)
        val mesh=WwmiMeshReader.Mesh().apply { load(file,ini) }
        val root=ini.removeSuffix("mod.ini")
        val colors=mapOf(0 to "Bangs",1 to if(edition==Edition.LUNA) "Bangs" else "Hair",
            2 to "Face",3 to "Body",5 to "Alpha",6 to "Eye")
        val parts=mesh.draws.mapIndexed { i,d ->
            val c=mesh.components[i]
            val key=colors.getValue(c)
            Part(c,d[1],d[0],root+"Textures/"+key+"_D.dds")
        }
        require(parts.sumOf { it.length }==mesh.triangles*3)
        for (path in parts.map { it.color }.distinct()) {
            z.getInputStream(requireNotNull(z.getEntry(path))).use { DdsTexture.read(it) }
        }
        val ids=WwmiMeshReader.read(z,z.getEntry(root+"Meshes/ShapeKeyVertexId.buf"),2000000,"shape")
        require(ids.remaining()%4==0)
        val entries=ids.remaining()/4
        repeat(entries) { require(ids.int in 0 until mesh.count) }
        require(z.getEntry(root+"Meshes/ShapeKeyVertexOffset.buf").size==entries*12L)
        require(z.getEntry(root+"Meshes/BlendRemapVertexVG.buf").size==mesh.count*16L)
        FullModel(edition,ini,parts,mesh.count,mesh.triangles,entries)
    }

    /** Exact edition only. The original and any explicitly requested trial
     * outfit have independent storage and lifetimes. */
    class Trial(val source:PcSource,private val parts:Map<Int,String>) {
        val materials=PcMaterials(parts.keys,parts,true)
        fun garment(base:ByteArray):PcGarment.Result {
            require(source.pgr?.edition==Edition.LUCIA)
            val mesh=WwmiMeshReader.Mesh().apply { load(source.zip,source.ini) }
            return PcGarment.convert(mesh,base,PcSlot.OUTFIT,PcAxes.IUNO_CM,parts.keys,materials)
                .also { check(it.vertices==66624 && it.triangles==81838) }
        }
    }
    class Originals(private val folder:File) {
        private fun path(e:Edition)=folder.resolve(e.tree+".zip")
        fun installed()=Edition.entries.filter { path(it).isFile }
        private fun rig(e:Edition)=folder.resolve(e.tree+".xlr")
        @Synchronized fun remove(e:Edition) {
            for(f in listOf(rig(e),path(e))) check(!f.exists() || f.delete())
        }
        private fun valid(file:File):Boolean {
            if(file.length()!=7612795L) return false
            val sha=MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buffer=ByteArray(65536)
                while(true) {
                    val n=input.read(buffer)
                    if(n<0) break
                    sha.update(buffer,0,n)
                }
            }
            return sha.digest().hex()=="122b00bdedf80b9ef5063f15fec24ff95a9e76ece21dd6e322e99b2d5c9ea4f9"
        }
        private fun prepare(file:File,model:FullModel) {
            val derived=File.createTempFile("rig-", ".part",folder)
            try {
                derived.outputStream().buffered(65536).use { PcLuciaRig.write(file,model,it) }
                check(valid(derived))
                Files.move(derived.toPath(),rig(model.edition).toPath(),
                    StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING)
            } finally { derived.delete() }
        }
        private fun verifyLucia(original:File):FullModel {
            val configs=ZipFile(original).use { z ->
                require(z.size() in Edition.LUCIA.count..4096)
                z.entries().asSequence().map { it.name }.filter { it.endsWith("mod.ini") }.toList()
            }
            val model=requireNotNull(match(original,configs))
            require(model.edition==Edition.LUCIA)
            return model
        }
        @Synchronized fun upgradeLucia() {
            val original=path(Edition.LUCIA)
            if(!original.isFile || valid(rig(Edition.LUCIA))) return
            prepare(original,verifyLucia(original))
        }

        // No fallback in automatic detection. Only the explicit Iuno trial
        // can request this pair of draws from the verified main model.
        @Synchronized fun luciaTrial():Trial {
            val original=path(Edition.LUCIA)
            val model=verifyLucia(original)
            val parts=listOf(3,5).associate { component ->
                val draw=model.parts.indices.single { model.parts[it].component==component }
                draw to model.parts[draw].color
            }
            val source=PcSource(original,"Lucia",emptyList(),parts.values.toList(),false,
                emptyMap(),false,ini=model.ini,pgr=model)
            return Trial(source,parts)
        }

        @Synchronized fun retain(file:File,model:FullModel) {
            check(folder.isDirectory || folder.mkdirs())
            val dest=path(model.edition)
            val tmp=File.createTempFile("tmp-", ".part",folder)
            try {
                file.inputStream().use { input -> tmp.outputStream().use { out -> input.copyTo(out) } }
                check(tmp.length()==file.length())
                if(model.edition==Edition.LUCIA) prepare(tmp,model)
                try {
                    Files.move(tmp.toPath(),dest.toPath(),
                        StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING)
                } finally {
                    if(!dest.isFile) rig(model.edition).delete()
                }
            } finally { tmp.delete() }
        }
    }
}
