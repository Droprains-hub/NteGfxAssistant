package com.yunxi.ntegfx.wuwa

import java.io.File
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipFile

/** Lossless PC-space input for LuciaRig.cs. Only called for a verified release.
 * Texture paths stay relative to mod.ini so the archive remains the single
 * source for DDS/PNG bytes. No command lists are executed. */
internal object PcLuciaRig {
    private val ranges = intArrayOf(0,20,76,97,179,273,330,331)
    private val batches = intArrayOf(0,42716,58226)

    fun write(file:File, model:PcPgr.FullModel, output:OutputStream) = ZipFile(file).use { z ->
        require(model.edition==PcPgr.Edition.LUCIA)
        val mesh=WwmiMeshReader.Mesh().apply { load(file,model.ini) }
        val root=model.ini.removeSuffix("mod.ini")
        val ini=WwmiMeshReader.read(z,z.getEntry(model.ini),2097152,"ini").array().decodeToString()
        val sections=Regex("""(?m)^\[([^\]]+)]\s*$""").findAll(ini).toList()
        val blocks=sections.mapIndexed { i,m ->
            m.groupValues[1] to ini.substring(m.range.last+1,sections.getOrNull(i+1)?.range?.first ?: ini.length)
        }.toMap()
        val scratch=ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN)
        fun num(n:Int) { scratch.putInt(0,n); output.write(scratch.array()) }
        fun string(s:String) {
            val bytes=s.encodeToByteArray()
            require(bytes.size in 1..256)
            num(bytes.size)
            output.write(bytes)
        }
        fun buffer(name:String,size:Int):ByteBuffer {
            val entry=requireNotNull(z.getEntry(root+"Meshes/"+name+".buf"))
            require(entry.size==size.toLong())
            return WwmiMeshReader.read(z,entry,size,name)
        }
        require(mesh.influences==8 && mesh.count==75859 && mesh.triangles==93788)
        require(model.parts.map { it.component }==listOf(0,1,2,3,5,6))
        output.write("XLR1".encodeToByteArray())
        num(model.edition.signature.toLong(16).toInt())
        num(264117)
        num(mesh.count)
        num(mesh.triangles*3)
        num(model.morphEntries)
        ranges.forEach(::num)
        batches.forEach(::num)
        val owner=IntArray(mesh.count){-1}
        val bindings=Regex("""(?m)^(?:Resource\\RabbitFX\\(\w+)|(ps-t\d+)) *= *(?:ref )?(Resource\w+)\s*$""")
        for(part in model.parts) {
            num(part.component)
            num(part.offset)
            num(part.length)
            for(i in part.offset until part.offset+part.length) {
                val id=mesh.buf[0].getInt(4*i)
                require(owner[id]==-1 || owner[id]==part.component)
                owner[id]=part.component
            }
            val block=blocks.getValue("CommandListHandleComponent"+part.component)
            val maps=bindings.findAll(block).map { match ->
                val resource=blocks.getValue(match.groupValues[3])
                val path=Regex("""(?m)^filename *= *(Textures/\S+)""").find(resource)!!.groupValues[1]
                require(z.getEntry(root+path)!=null)
                (match.groupValues[1]+match.groupValues[2]) to path
            }.toMap()
            require(root+maps.getValue("Diffuse")==part.color)
            num(maps.size)
            for((slot,path) in maps) { string(slot); string(path) }
            // Original RabbitFX parameters for this exact package.
            num(if(part.component==3) 3 else 0)
            num(if(part.component==3) 1 else 0)
        }
        val groups=buffer("BlendRemapVertexVG",mesh.count*16)
        val forward=buffer("BlendRemapForward",1024)
        val reverse=buffer("BlendRemapReverse",1024)
        val weights=ByteArray(mesh.count*8)
        for(v in owner.indices) {
            require(owner[v]>=0)
            for(j in 0..7) {
                val i=8*v+j
                weights[i]=mesh.buf[2].get(v*16+8+j)
                if(weights[i].toInt()==0) continue
                val g=groups.getShort(2*i).toInt()
                require(g in 0 until ranges.last())
                require(g.toByte()==mesh.buf[2].get(v*16+j))
                if(owner[v]==3) {
                    val k=reverse.getShort(g*2).toInt()
                    require(k in 0..95 && forward.getShort(2*k).toInt()==g)
                }
            }
        }
        for(i in intArrayOf(0,1,3,4,5)) output.write(mesh.buf[i].array())
        output.write(groups.array())
        output.write(weights)
        val offsets=buffer("ShapeKeyOffset",1024)
        for(b in 0..1) {
            var last=0
            for(k in 0..127) {
                val n=offsets.getInt((b*128+k)*4)
                require(n>=last && (k!=0 || n==0))
                last=n
            }
            require(last==batches[b+1]-batches[b])
        }
        val ids=buffer("ShapeKeyVertexId",model.morphEntries*4)
        val deltas=buffer("ShapeKeyVertexOffset",model.morphEntries*12)
        output.write(offsets.array())
        output.write(ids.array())
        repeat(model.morphEntries) {
            val c=owner[ids.int]
            require(c==2 || c==6)
            repeat(6) { num(WwmiMeshReader.half(deltas.short).toRawBits()) }
        }
    }
}
