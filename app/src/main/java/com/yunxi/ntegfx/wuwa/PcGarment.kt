package com.yunxi.ntegfx.wuwa

import java.nio.ByteBuffer
import java.nio.ByteOrder.LITTLE_ENDIAN
import kotlin.math.*

internal enum class PcSlot { SKIRT, WINGS, OUTFIT, PARTICLES }
internal enum class PcAxes { Y_UP, Z_UP, Z_UP_REVERSE, Y_UP_REVERSE, IUNO_CM }

/** Converts selected draw ranges into the two mesh formats accepted by the installed wardrobe.
 * PC bone numbers are local to the source draw. Rebind in the target reference pose instead.
 */
internal object PcGarment {
    private const val MOTION = 42*8 + 432*21*48
    private fun buffer(size: Int) = ByteBuffer.allocate(size).order(LITTLE_ENDIAN)
    private fun ByteBuffer.byte(i: Int) = get(i).toInt() and 255
    private fun blend(t: Float): Int {
        val u = t.coerceIn(0f,1f)
        return (255*u*u*(3-2*u)).roundToInt()
    }
    // Little endian anchor ids in the first two bytes, second weight in the third.
    private fun skin(slot: PcSlot, x: Float, y: Float, tag: Int): Int {
        fun mix(a: Int,b: Int,t: Float) = a or (b shl 8) or (blend(t) shl 16)
        val r = abs(x)
        if (slot == PcSlot.SKIRT) return mix(20,19,(-y-.17f)/.64f)
        if (slot == PcSlot.WINGS) {
            val base = if (x > 0) 0 else 2
            return mix(base+1,base,(r-.58f)/.59f)
        }
        val arm = if (x > 0) 10 else 4
        val leg = arm + 3
        if (tag==4 || tag==10 || (tag<0 && y > -.16f && r > .17f + (.40f-y).coerceAtLeast(0f)*.34f)) {
            val t = (r-.186f)*.99f+(.416f-y)*1.36f
            return when {
                t < .18f -> mix(3,arm,(t+.06f)/.24f)
                t < .82f -> mix(arm,arm+1,(t-.29f)/.32f)
                else -> mix(arm+1,arm+2,(t-.82f)/.14f)
            }
        }
        return when {
            y < -.90f -> mix(leg+1,leg+2,(-y-.90f)/.15f)
            y < -.36f -> mix(leg,leg+1,(-y-.508f)/.147f)
            y < -.08f -> mix(1,leg,(-y-.08f)/.23f)
            y < .21f -> mix(1,2,(y-.11f)/.10f)
            else -> mix(2,3,(y-.21f)/.14f)
        }
    }

    data class Result(val vertices: Int, val triangles: Int, val body: ByteArray?,
                      val extras: ByteArray, val color: Int)

    fun convert(mesh: WwmiMeshReader.Mesh, base: ByteArray, slot: PcSlot, axes: PcAxes,
                draws: Set<Int>, textured: Boolean): Result =
        convert(mesh,base,slot,axes,draws,PcMaterials(draws,draws.associateWith {
            if (textured) "diffuse" else null
        },slot==PcSlot.OUTFIT))

    fun convert(mesh: WwmiMeshReader.Mesh, base: ByteArray, slot: PcSlot, axes: PcAxes,
                draws: Set<Int>, materials: PcMaterials): Result {
        require(draws.isNotEmpty() && draws.all { it in mesh.draws.indices })
        val src = mesh.buf
        val calibrated = axes==PcAxes.IUNO_CM
        require(!calibrated || slot==PcSlot.OUTFIT)
        val ordered=draws.sorted()
        val gameSlots=materials.gameSlots
        require(gameSlots==null || calibrated)
        // WWMI toggles within a component share its palette and vertex pool.
        val layout=gameSlots ?: if (calibrated && mesh.components.size==mesh.draws.size)
            ordered.map { mesh.components[it] }.takeIf { it.first()>=0 && it==it.sorted() }?.toIntArray()
            else null
        val group=layout?.let { ids ->
            val distinct=ids.distinct()
            IntArray(ids.size) { distinct.indexOf(ids[it]) }
        }
        val counts=if(group==null) ordered.map { mesh.draws[it][0] } else {
            val totals=IntArray(group.last()+1)
            ordered.forEachIndexed { i,draw -> totals[group[i]]+=mesh.draws[draw][0] }
            totals.toList()
        }
        val sizes=IntArray(counts.size)
        val indices=IntArray(counts.sum())
        require(indices.size<=900000) { "mesh-budget" }
        val capacity=min(indices.size,120000)
        val source=IntArray(capacity)
        val tile=IntArray(capacity)
        val part=IntArray(capacity)
        val wings=if(materials.wingDraws.isEmpty()) null else BooleanArray(capacity)

        val heads=IntArray(mesh.count) { -1 }
        val next=IntArray(capacity)
        var size = 0
        var count = 0
        for ((d,draw) in ordered.withIndex()) {
            val mat=materials.tile(draw)
            val component=group?.get(d) ?: d
            val wing=draw in materials.wingDraws
            val (length, start) = mesh.draws[draw]
            for (k in start until start+length) {
                val j = src[0].getInt(k*4)
                var id=heads[j]
                while (id>=0 && (tile[id]!=mat || (calibrated && part[id]!=component) ||
                        (wings!=null && wings[id]!=wing))) id=next[id]
                if (id<0) {
                    require(size<capacity) { "mesh-budget" }
                    id=size++
                    next[id]=heads[j]
                    heads[j]=id
                    source[id]=j
                    tile[id]=mat
                    part[id]=component
                    if(wings!=null) wings[id]=wing
                    sizes[component]++
                }
                indices[count++] = id
            }
        }
        require(size in 3..120000 && count <= 900000) { "mesh-budget" }
        val xyz = FloatArray(3*size)
        val lo = FloatArray(3) { Float.POSITIVE_INFINITY }
        val hi = FloatArray(3) { Float.NEGATIVE_INFINITY }
        val axis = when (axes) {
            PcAxes.Y_UP -> intArrayOf(1,2,3)
            PcAxes.Z_UP -> intArrayOf(1,3,-2)
            PcAxes.Z_UP_REVERSE, PcAxes.IUNO_CM -> intArrayOf(-1,3,2)
            PcAxes.Y_UP_REVERSE -> intArrayOf(-1,2,-3)
        }
        for (i in 0 until size) {
            val j=source[i]
            for (a in 0..2) {
                val v = src[1].getFloat(12*j+4*(abs(axis[a])-1)) * axis[a].sign
                xyz[3*i+a] = v
                lo[a] = min(lo[a],v)
                hi[a] = max(hi[a],v)
            }
        }
        if (calibrated) {
            val correction=PcTarget.referenceScale(mesh,draws)
            if (correction!=1f) for (i in xyz.indices) xyz[i]*=correction
        }
        val width = hi[0]-lo[0]
        val height = hi[1]-lo[1]
        require(width > 1e-6f && height > 1e-6f) { "check-up-axis" }
        val particles=slot==PcSlot.PARTICLES
        if (particles) require(size<=12000 && count<=90000) { "飘花模型最多 12000 顶点、30000 个三角形" }
        val copies=if (particles) 10 else 1
        val sx = when(slot) {
            PcSlot.PARTICLES -> .072f/maxOf(width,height,hi[2]-lo[2])
            PcSlot.WINGS -> min(2.60f / width,1.72f / height)
            PcSlot.SKIRT -> .98f / width
            PcSlot.OUTFIT -> 1.08f / width
        }
        val sy = when(slot) {
            PcSlot.WINGS, PcSlot.PARTICLES -> sx
            PcSlot.SKIRT -> 1.14f / height
            PcSlot.OUTFIT -> 1.56f / height
        }
        val body = slot == PcSlot.OUTFIT
        val sz = if (body) min(sy,sx*1.25f) else sx
        val rig = PcSkin(mesh)
        val tags = if (body && !calibrated) PcRestPose.align(xyz,indices,counts) else null
        val palettes=if (calibrated) rig.palettes(xyz,indices,source,counts,wings) else null
        val old = ByteBuffer.wrap(base).order(LITTLE_ENDIAN)
        val n = old.getInt(4)
        val ic = old.getInt(8)
        check(old.getInt(0) == 0x32414250 && n in 1..150000 && ic in 3..1000000 &&
            base.size == 36 + n*44 + ic*4 + MOTION)
        val start = 36 + n*36
        val keep = IntArray(n) { -1 }
        val oldIndices = IntArray(ic)
        var kept = 0
        var oldCount = 0
        for (k in 0 until ic step 3) {
            val first = old.getInt(start+k*4)
            val joint = old.byte(36+n*28+first*4 + if (old.byte(36+n*32+first*4)>0) 0 else 1)
            val skip = when(slot) {
                PcSlot.WINGS -> joint in 0..3
                PcSlot.PARTICLES -> joint in 8..17
                PcSlot.SKIRT -> joint in 19..20
                PcSlot.OUTFIT -> joint !in 8..17
            }
            if (skip) continue
            for (a in 0..2) {
                val j = old.getInt(start+(k+a)*4)
                if (keep[j] == -1) keep[j] = kept++
                oldIndices[oldCount++] = keep[j]
            }
        }
        check(oldCount > 0)
        val total = kept + if (body) 0 else size*copies
        val numIndices = oldCount + if (body) 0 else count*copies
        val extra = buffer(36+44*total+4*numIndices+MOTION)
        extra.put(base,0,36).putInt(4,total).putInt(8,numIndices)
        if (materials.effect!=null) {
            require(particles)
            // PBA2 flag 1. Imported particle UVs use the second row on a pulse.
            extra.putInt(32,1)
        }
        val motion = 36+36*total+4*numIndices
        extra.position(motion)
        extra.put(base,start+4*ic,MOTION)
        PcMotion.bake(extra,motion,slot)
        for ((j,i) in keep.withIndex()) if (i >= 0) {
            for (k in 0..2) {
                extra.putInt(36+12*i+4*k, old.getInt(36+12*j+4*k))
                extra.putInt(36+12*total+12*i+4*k,old.getInt(36+12*n+12*j+4*k))
                extra.putInt(36+(24+4*k)*total+4*i,old.getInt(36+(24+4*k)*n+4*j))
            }
            val p = base.size-n*8+8*j
            extra.putFloat(motion+MOTION+8*i,old.getFloat(p) * if (body) 1f else .5f)
            extra.putFloat(motion+MOTION+8*i+4,old.getFloat(p+4))
        }
        for (k in 0 until oldCount) extra.putInt(36+36*total+4*k,oldIndices[k])
        val dst = if (body) buffer(20+44*size+4*count).apply {
            putInt(0x32444250).putInt(size).putInt(count).putInt(16).putInt(0)
        } else extra
        val h = if (body) 20 else 36
        val offset = if (body) 0 else kept
        val v = offset+size*copies
        val uv = dst.capacity()-8*size*copies
        val sums = IntArray(3)
        val normal = FloatArray(3)
        if (body && gameSlots==null && materials.paths.any { it!=null }) {
            val low=FloatArray(2*materials.paths.size) { Float.POSITIVE_INFINITY }
            val high=FloatArray(low.size) { Float.NEGATIVE_INFINITY }
            for (i in 0 until size) if (materials.paths[tile[i]]!=null) for (a in 0..1) {
                val key=tile[i]*2+a
                val coord=WwmiMeshReader.half(src[5].getShort(16*source[i]+2*a))
                low[key]=min(low[key],coord)
                high[key]=max(high[key],coord)
            }
            for (key in low.indices) if (low[key]<=high[key])
                materials.fitUv(key/2,key%2,low[key],high[key])
        }
        for (i in 0 until size) {
            val j=source[i]
            val tag = tags?.get(i) ?: -1
            val wingSide=if(wings?.get(i)==true) xyz[3*i].sign else 0f
            if (calibrated) {
                // On the verified layout a toe group shares its palette index with
                // an upper-body accessory. Keep the sole below the ankle rigid.
                if (wingSide!=0f) {
                    PcAngel.openWing(xyz,3*i,wingSide,true)
                    rig.rigid(3)
                } else if (gameSlots!=null && xyz[3*i+1]<6f) rig.rigid(if(xyz[3*i]<0f) 9 else 15)
                else rig.bind(j,palettes!![part[i]],1)
                for (a in 0..2) xyz[3*i+a]=rig.local(xyz[3*i+a],a)
            }
            val x = if (tags!=null || calibrated) xyz[3*i] else (xyz[3*i]-lo[0]-width/2)*sx
            val y = if (tags!=null || calibrated) xyz[3*i+1] else when(slot) {
                PcSlot.WINGS -> (xyz[3*i+1]-lo[1]-height/2)*sy+.36f
                PcSlot.SKIRT -> (xyz[3*i+1]-hi[1])*sy+.11f
                PcSlot.PARTICLES -> (xyz[3*i+1]-lo[1]-height/2)*sy
                PcSlot.OUTFIT -> (xyz[3*i+1]-hi[1])*sy+.46f
            }
            val z = if (tags!=null || calibrated) xyz[3*i+2] else
                (xyz[3*i+2]-lo[2]-(hi[2]-lo[2])/2)*sz - if (slot==PcSlot.WINGS) .28f else 0f
            val limit=if(wingSide!=0f) 2.3f else 1.65f
            require(abs(x)<limit && abs(y)<1.65f && abs(z)<1.1f) { "check-fit-axis" }
            val p = h + 12*(i+offset)
            dst.putFloat(p,x).putFloat(p+4,y).putFloat(p+8,z)
            var sq = 0f
            for (a in 0..2) {
                val f = src[3].get(8*j+3+abs(axis[a])).toInt()*axis[a].sign /
                    (if (calibrated) 1f else when(a) { 0 -> sx; 1 -> sy; else -> sz })
                normal[a] = f
                sq += f*f
                sums[a] += src[4].byte(j*4+a)
            }
            if (wingSide!=0f) PcAngel.openWing(normal,0,wingSide,false)
            if (tag==4 || tag==10) {
                val s = if (tag==10) 1f else -1f
                val nx=normal[0]
                normal[0]=.6f*nx+.8f*s*normal[1]
                normal[1]=-.8f*s*nx+.6f*normal[1]
            }
            val length = sqrt(sq)
            for (a in 0..2) dst.putFloat(p+12*v+a*4,
                if (length>0f) normal[a]/length else if (a==2) 1f else 0f)
            val q = h+24*v+4*(i+offset)
            dst.putInt(q,if(gameSlots==null) -1 else src[4].getInt(j*4))
            val bind = skin(slot,x,y,tag)
            if (body) {
                if (!calibrated) rig.bind(j,null,bind)
                dst.putInt(q+4*v,rig.ids)
                dst.putInt(q+8*v,rig.bytes)
            } else {
                val w = bind ushr 16
                dst.putInt(q+4*v,bind and 65535)
                dst.putInt(q+8*v,255-w+(w shl 8))
            }
            for (a in 0..1) {
                val coord = if (gameSlots!=null || materials.paths[tile[i]]!=null)
                    WwmiMeshReader.half(src[5].getShort(16*j+2*a)) else .5f
                dst.putFloat(uv+8*i+4*a, if(gameSlots!=null) coord else materials.uv(tile[i],a,coord))
            }
        }
        val indexBase = h+36*v+if (body) 0 else 4*oldCount
        for (copy in 0 until copies) {
            // The supported WWMI outfits wind opposite to the mobile wardrobe's
            // convention. Flip the last two corners, leaving normals and UVs intact.
            for ((k,id) in indices.withIndex()) {
                val corner=if(!calibrated || k%3==0) k else if(k%3==1) k+1 else k-1
                dst.putInt(indexBase+4*(copy*count+corner),id+offset+copy*size)
            }
        }
        if (particles) {
            // Ten independent flower paths in the existing mobile palette.
            for (copy in 9 downTo 0) {
                val angle=copy*2.39996f
                val dx=.78f*cos(angle)
                val dy=.61f-copy*.135f
                val dz=.38f*sin(angle)
                for (i in 0 until size) {
                    val a=offset+i
                    val j=a+copy*size
                    val p=h+12*j
                    val from=h+12*a
                    dst.putFloat(p,dst.getFloat(from)+dx)
                    dst.putFloat(p+4,dst.getFloat(from+4)+dy)
                    dst.putFloat(p+8,dst.getFloat(from+8)+dz)
                    for (k in 0..2) dst.putInt(p+12*v+k*4,dst.getInt(from+12*v+k*4))
                    dst.putInt(h+24*v+4*j,-1)
                    dst.putInt(h+28*v+4*j,8+copy)
                    dst.putInt(h+32*v+4*j,255)
                    dst.putLong(uv+8*(i+copy*size),dst.getLong(uv+8*i))
                }
            }
        }
        val rgb = if (sums.all { it==0 }) 0xffffff else
            ((sums[0]/size) shl 16) or ((sums[1]/size) shl 8) or (sums[2]/size)
        val model=when {
            !body -> null
            gameSlots==null -> dst.array()
            else -> {
                // PBD3 appends (slot, vertex count, index count) per contiguous section.
                val out=buffer(dst.capacity()+12*counts.size)
                out.put(dst.array()).putInt(0,if(wings==null) 0x33444250 else 0x34444250).putInt(16,counts.size)
                gameSlots.distinct().forEachIndexed { i,slot ->
                    out.putInt(slot).putInt(sizes[i]).putInt(counts[i])
                }
                out.array()
            }
        }
        return Result(size,count/3,model,extra.array(),rgb)
    }
}
