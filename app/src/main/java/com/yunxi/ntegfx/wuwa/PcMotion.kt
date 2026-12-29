package com.yunxi.ntegfx.wuwa

import java.nio.ByteBuffer
import kotlin.math.*

/** Bake a constrained angular spring into the existing three cyclic animation clips.
 * This runs once on import. No runtime collision or skill events are assumed.
 */
internal object PcMotion {
    fun bake(out: ByteBuffer, start: Int, slot: PcSlot) {
        when (slot) {
            PcSlot.SKIRT -> spring(out,start,19,0f,-.17f,0f)
            PcSlot.WINGS -> {
                spring(out,start,0,.58f,.36f,-.27f)
                spring(out,start,2,-.58f,.36f,-.27f)
            }
            else -> Unit
        }
    }

    private fun spring(b: ByteBuffer,start: Int,palette: Int,x: Float,y: Float,z: Float) {
        val joint=b.getInt(start+palette*8+4)
        check(joint in 1..20)
        for (clip in 0..2) {
            val first=start+336+(clip*144*21+joint)*48
            val wing=palette!=19
            val angle=DoubleArray(144) { frame ->
                val offset=first+frame*21*48
                if (wing) atan2(b.getFloat(offset+8),b.getFloat(offset)).toDouble()
                else atan2(b.getFloat(offset+32),b.getFloat(offset+40)).toDouble()
            }
            val dt=(if (clip==1) 2.4 else 4.8)/(144*4)
            val omega=if (wing) 9.0 else 6.0
            var pos=angle.last()
            var velocity=0.0
            // Pre-roll to a periodic state so the seam isn't a second impact.
            repeat(4) { cycle ->
                for (i in angle.indices) {
                    repeat(4) {
                        velocity+=dt*(omega*omega*(angle[i]-pos)-1.4*omega*velocity)
                        pos+=dt*velocity
                    }
                    if (cycle<3) continue
                    val diff=((pos-angle[i])*.65).coerceIn(-.085,.085)
                    val c=cos(diff).toFloat()
                    val s=sin(diff).toFloat()
                    // Postmultiply by a rotation about the seam, preserving the root.
                    for (row in 0..2) {
                        val o=first+i*21*48+row*16
                        val left=if (wing) 0 else 4
                        val a=b.getFloat(o+left)
                        val d=b.getFloat(o+8)
                        val r=if (wing) -s else s
                        val u=c*a+r*d
                        val v=c*d-r*a
                        b.putFloat(o+left,u)
                        b.putFloat(o+8,v)
                        b.putFloat(o+12,b.getFloat(o+12)+(a-u)*(if (wing) x else y)+(d-v)*z)
                    }
                }
            }
        }
    }
}
