package com.yunxi.ntegfx.wuwa

import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipFile

/** Golden Angel Iuno. Check the selected clothing payload, independent of ZIP
 * compression, optional weapon folders and PC-only scripts. */
internal object PcAngel {
    const val ROOT="Iuno angel edited gold/"
    const val INI=ROOT+"mod.ini"
    const val UPPER=ROOT+"Textures/Components-2-3 t=5815b5b3.dds"
    const val LOWER=ROOT+"Textures/Components-0-2-3-4-6-7 t=eb65da67.dds"
    const val GLOW=ROOT+"Textures/C4FX.dds"
    private val buffers=listOf("Blend","Color","Index","Position","TexCoord","Vector")
        .map { "Meshes/"+it+".buf" }
    private const val HASH="ad976e2583467a83c15794930cdff454057444a1323c5f79cbc84bafb6e07362"
    private const val CROSS="01531d0b7f83e5374720d73dee377c478716920cc92b96c1661b11bda12a8fb3"
    private const val FACE="Textures/Components-2 t=8e0e454d.dds"

    // Match the actual resources in one directory. Never combine meshes and
    // textures from siblings, or guess between two matching editions.
    data class Edition(val ini:String,val angel:Boolean,val textures:List<String>)
    fun edition(zip:File, models:List<String>):Edition? = ZipFile(zip).use { z ->
        val paths=z.entries().asSequence().filterNot { it.isDirectory }
            .associateBy { WwmiMeshReader.path(it.name) }
        val buf=ByteArray(65536)
        var budget=96L*1024*1024
        val hits=mutableListOf<Edition>()
        for (ini in models) {
            if (z.getEntry(ini)==null) continue
            val root=WwmiMeshReader.path(ini).substringBeforeLast('/',"").let { if (it.isEmpty()) "" else "$it/" }
            val count=paths[root+"meshes/position.buf"]?.size
            val angel=when(count) { 1176420L -> true; 944640L -> false; else -> continue }
            if (paths.containsKey(root+"joints.txt")) continue
            val textures=if (angel) listOf(GLOW,LOWER,UPPER).map { it.removePrefix(ROOT) } else listOf(FACE)
            val resources=(buffers+textures).mapNotNull { paths[root+it.lowercase()] }
            if (resources.size!=buffers.size+textures.size) continue
            val all=resources+requireNotNull(z.getEntry(ini))
            if (all.any { it.size !in 1L..8388756L }) continue
            budget-=all.sumOf { it.size }
            if (budget<0) return null
            val md=MessageDigest.getInstance("SHA-256")
            for (entry in all) z.getInputStream(entry).use { input ->
                var remaining=entry.size
                while (remaining>0) {
                    val n=input.read(buf,0,minOf(buf.size.toLong(),remaining).toInt())
                    if (n<=0) return null
                    md.update(buf,0,n)
                    remaining-=n
                }
                if (input.read()!=-1) return null
            }
            if (md.digest().joinToString("") { "%02x".format(it) }==(if (angel) HASH else CROSS))
                hits+=Edition(ini,angel,resources.drop(buffers.size).map { it.name })
        }
        hits.singleOrNull()
    }
    fun matches(zip:File)=edition(zip,listOf(INI))?.angel==true

    fun convert(mesh: WwmiMeshReader.Mesh,base: ByteArray): PcGarment.Result {
        require(mesh.count==98035 && mesh.triangles==122714 && mesh.draws.size==14)
        val groups=linkedMapOf(3 to 3..4,4 to 5..9,5 to 10..11,7 to 13..13)
        val draws=groups.values.flatten().toSet()
        val slots=groups.flatMap { (slot, range) -> range.map { slot } }.toIntArray()
        val materials=PcMaterials(draws,draws.associateWith { null },true,
            gameSlots=slots,wingDraws=setOf(7,8))
        return PcGarment.convert(mesh,base,PcSlot.OUTFIT,PcAxes.IUNO_CM,draws,materials)
    }

    // Open each side 30 degrees around the back seam. Normals use the same
    // rotation without translation. The source has no triangles across sides.
    fun openWing(p: FloatArray, i: Int, side: Float, point: Boolean) {
        val pivot=if(point) -7f else 0f
        val x=p[i]
        val z=p[i+2]-pivot
        p[i]=.8660254f*x-.5f*side*z
        p[i+2]=.5f*side*x+.8660254f*z+pivot
    }

    // The PC glow mask is static on mobile. Only the wing half of the lower
    // texture gets a warm ramp. Return the channel order used by the atlas.
    fun pixel(rgb: Int, mask: Int, wing: Boolean): Int {
        var r=(rgb ushr 16) and 255
        var g=(rgb ushr 8) and 255
        var b=rgb and 255
        if(wing) {
            val glow=maxOf((mask ushr 16) and 255,(mask ushr 8) and 255,mask and 255)
            val light=(maxOf(r,g,b)*3+g+glow*2)/4
            r=(light*2+37).coerceAtMost(255)
            g=(light+17).coerceAtMost(249)
            b=(light/3+(light-175).coerceAtLeast(0)).coerceAtMost(218)
        }
        return -0x1000000 or (b shl 16) or (g shl 8) or r
    }
}
