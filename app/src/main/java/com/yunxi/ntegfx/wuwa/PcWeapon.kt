package com.yunxi.ntegfx.wuwa

import java.nio.ByteBuffer
import java.nio.ByteOrder.LITTLE_ENDIAN
import kotlin.math.*

/** Rigid right-hand attachment, not a replacement for a game's native weapon.
 * Upper atlas half = base, lower = SFXColorChanger tint. Last 16 vertices form
 * an eight-sample tip ribbon that the renderer updates from hand motion. */
internal object PcWeapon {
    const val RIBBON=16
    fun convert(m: WwmiMeshReader.Mesh, name: String, textured: Boolean): ByteArray {
        require(m.count in 3..90000 && m.triangles in 1..180000)
        val p=m.buf[1]
        fun at(i:Int,k:Int)=p.getFloat(i*12+4*k)
        val lo=FloatArray(3) { k -> (0 until m.count).minOf { at(it,k) } }
        val hi=FloatArray(3) { k -> (0 until m.count).maxOf { at(it,k) } }
        val along=(0..2).maxBy { hi[it]-lo[it] }
        val span=hi[along]-lo[along]
        require(span>1e-5f)
        val compact=name.endsWith("Disc") || name.endsWith("Shield")
        val length=when {
            compact -> .78f
            name.endsWith("Spear") -> 2.16f
            name.endsWith("Wand") -> .92f
            else -> 1.63f
        }
        val v=m.count+RIBBON
        val ic=m.triangles*3+84
        val dst=ByteBuffer.allocate(20+44*v+4*ic).order(LITTLE_ENDIAN)
        dst.putInt(0x32444250).putInt(v).putInt(ic).putInt(16).putInt(0)
        val axis=intArrayOf((along+1)%3,(along+2)%3,along)
        val pivot=floatArrayOf(-.509f,-.048f,.16f)
        val uv=20+36*v+4*ic
        var tip=0
        for (i in 0 until v) {
            val j=if(i<m.count) i else tip
            if (at(j,along)>at(tip,along)) tip=j
            val n=FloatArray(3) { m.buf[3].get(j*8+4+axis[it]).toFloat() }
            val norm=sqrt(n[0]*n[0]+n[1]*n[1]+n[2]*n[2])
            for (k in 0..2) {
                val a=axis[k]
                val t=(at(j,a)-(hi[a]+lo[a])*.5f)/span
                val local=if(k==2 && !compact) t+.33f else t
                dst.putFloat(20+12*i+4*k,pivot[k]+local*length)
                dst.putFloat(20+12*v+12*i+4*k,if(norm>0f) n[k]/norm else if(k==1) 1f else 0f)
            }
            dst.putInt(20+24*v+4*i,-1)
            dst.putInt(20+28*v+4*i,6)
            dst.putInt(20+32*v+4*i,255)
            for(k in 0..1) {
                val raw=if(textured) WwmiMeshReader.half(m.buf[5].getShort(j*16+2*k)) else .5f
                require(raw in -.001f..1.001f) { "weapon-uv" }
                val value=raw.coerceIn(.002f,.998f)
                dst.putFloat(uv+8*i+4*k,if (i>=m.count) .999f else if(k==1) value*.5f else value)
            }
        }
        dst.position(20+36*v)
        for (k in 0 until m.triangles*3) dst.putInt(m.buf[0].getInt(k*4))
        for(i in 0 until 7) {
            val a=m.count+2*i
            for (j in intArrayOf(0,2,1,1,2,3,1,2,0,3,2,1)) dst.putInt(a+j)
        }
        check(dst.position()==uv)
        return dst.array()
    }
}
