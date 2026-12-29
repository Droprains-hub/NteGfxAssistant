package com.yunxi.ntegfx.wuwa

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** keji237 / Shorekeeper 746950. Body, headpiece and veil share the
 * original face, eyes, fringe and hair. Component 5 is a zero-area draw. */
internal object PcSea {
    const val ARCHIVE="0b3a1337fd0298c5f3a542ee5758315d66e64eac886f1b6f6c326f649f22c575"
    const val MARKER="Shouanren|Sea"
    const val TITLE="守岸人 · 澄灵海色"
    // Also recognize the fingerprint produced by the original tablet import.
    const val IMPORT_ID="951b5b21bf86d747c5e2e1678ca5311d9324be25bb6499361ac53f5b5e782370"
    val selection=PcSelection("builtin-shorekeeper-sea",TITLE)

    fun prepare(stage:File, open:(String)->java.io.InputStream) {
        fun copy(name:String,target:String) {
            open("model-lab/shorekeeper/"+name).use { input ->
                stage.resolve(target).outputStream().use { output -> input.copyTo(output) }
            }
        }
        copy("sea.pbd",PcFiles.BODY)
        copy("atlas.png",PcFiles.BODY_TEX)
        stage.resolve(PcTarget.FILE).writeText(MARKER)
        check(PcFiles.fingerprint(stage)==IMPORT_ID) { "sea-integrity" }
    }

    private const val DATA="526e8f8052f498e1f2d44c4fcb33c7abfcc9506705a3fc51b00e6f2c90820dc4"

    // The original ZIP has a GBK directory name without the UTF-8 flag.
    // Only rewrap the exact release and only in the private import cache.
    fun normalize(file:File) {
        val tmp=File.createTempFile("sea-",".part",file.parentFile)
        try {
            ZipInputStream(file.inputStream().buffered(),charset("GBK")).use { zip ->
                ZipOutputStream(tmp.outputStream().buffered()).use { dst ->
                    dst.setLevel(1)
                    while(true) {
                        val entry=zip.nextEntry ?: break
                        if(entry.isDirectory) continue
                        val path=entry.name.replace('\\','/').substringAfter('/')
                        require(path.isNotBlank() && ".." !in path.split('/') && !path.startsWith('/'))
                        dst.putNextEntry(ZipEntry("Shorekeeper-Sea/"+path))
                        zip.copyTo(dst,65536)
                        dst.closeEntry()
                    }
                }
            }
            java.nio.file.Files.move(tmp.toPath(),file.toPath(),java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        } finally { tmp.delete() }
    }

    fun detect(source:PcSource):PcSource? {
        val ini=source.models.singleOrNull() ?: return null
        val root=ini.substringBeforeLast('/',"").let { if(it.isEmpty()) "" else "$it/" }
        fun texture(id:String)=source.textures.singleOrNull { it.startsWith(root) && "t=$id " in it }
        val hood=texture("58821a69") ?: return null
        val dress=texture("ff359cf9") ?: return null
        val md=MessageDigest.getInstance("SHA-256")
        ZipFile(source.zip).use { z ->
            val files=listOf("Index","Position","Blend","Vector","Color","TexCoord").map { root+"Meshes/"+it+".buf" }
            for(name in files+listOf(ini,hood,dress)) {
                val entry=z.getEntry(name) ?: return null
                if(entry.size !in 1..6000000L) return null
                md.update(WwmiMeshReader.read(z,entry,6000000,"sea").array())
            }
        }
        if(md.digest().joinToString("") { "%02x".format(it) }!=DATA) return null
        return source.copy(title=TITLE,ini=ini,choice=false,sea=true,parts=listOf("Headpiece","Dress","Veil"),
            clothing=setOf(3,4,7),textures=listOf(hood,dress))
    }

    fun materials(src:PcSource):PcMaterials {
        require(src.sea)
        return PcMaterials(src.clothing,mapOf(3 to src.textures[0],4 to src.textures[1],7 to src.textures[0]),true)
    }

    fun convert(src:PcSource,base:ByteArray,materials:PcMaterials):PcGarment.Result {
        require(src.sea && src.clothing==setOf(3,4,7))
        val mesh=WwmiMeshReader.Mesh().apply { load(src.zip,src.ini) }
        require(mesh.count==30373 && mesh.components==(0..7).toList())
        val result=PcGarment.convert(mesh,base,PcSlot.OUTFIT,PcAxes.IUNO_CM,src.clothing,materials)
        val n=result.vertices
        require(n==18844 && result.triangles==26726)
        val out=ByteBuffer.wrap(requireNotNull(result.body)).order(ByteOrder.LITTLE_ENDIAN)
        // Preserve the exact headpiece topology. In this profile only, anchor
        // zero is the live head and positions for it are relative centimetres.
        var index=0
        for(draw in listOf(3,4,7)) {
            val (count,start)=mesh.draws[draw]
            val seen=BooleanArray(mesh.count)
            for(k in start until start+count) {
                val v=mesh.buf[0].getInt(k*4)
                if(seen[v]) continue
                seen[v]=true
                if(draw!=4) {
                    val p=mesh.buf[1]
                    val pos=20+12*index
                    out.putFloat(pos,-p.getFloat(12*v))
                    out.putFloat(pos+4,p.getFloat(12*v+8)-134f)
                    out.putFloat(pos+8,p.getFloat(12*v+4)+2.4f)
                    out.putInt(20+28*n+4*index,0)
                    out.putInt(20+32*n+4*index,255)
                } else check(out.get(20+28*n+4*index).toInt()!=0)
                index++
            }
        }
        check(index==n)
        return result
    }
}
