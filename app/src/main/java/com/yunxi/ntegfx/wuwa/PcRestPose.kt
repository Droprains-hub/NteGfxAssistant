package com.yunxi.ntegfx.wuwa

import kotlin.math.*

/** Detect a split T-pose from bounds, independently of file, draw and joint names.
 * Only applies to separate torso, arm and leg pairs. Don't rotate a connected coat
 * or decorations merely because their silhouette is wide.
 */
internal object PcRestPose {
    private class Bounds {
        var left=Float.MAX_VALUE
        var right=-Float.MAX_VALUE
        var low=Float.MAX_VALUE
        var high=-Float.MAX_VALUE
        val cx get() = (left+right)*.5f
        val cy get() = (low+high)*.5f
        val width get() = right-left
        val height get() = high-low
        fun include(p: FloatArray,i: Int) {
            left=min(left,p[i]); right=max(right,p[i])
            low=min(low,p[i+1]); high=max(high,p[i+1])
        }
    }

    // Output tags are the target arm/leg root anchor for each vertex, 3 for torso.
    fun align(xyz: FloatArray, indices: IntArray, counts: List<Int>): IntArray? {
        if (counts.size!=5) return null
        val all=Bounds()
        val boxes=List(5) { Bounds() }
        val tags=IntArray(xyz.size/3) { -1 }
        var k=0
        for ((part,length) in counts.withIndex()) {
            repeat(length) {
                val i=indices[k++]
                if (tags[i]!=-1 && tags[i]!=part) return null
                tags[i]=part
                boxes[part].include(xyz,i*3)
                all.include(xyz,i*3)
            }
        }
        val width=all.width
        val height=all.height
        if (width/height !in .9f..2.2f) return null
        val arms=boxes.filter { it.width/width in .23f.. .54f && it.height/height in .03f.. .30f &&
            it.low>all.low+height*.61f && abs(it.cx-all.cx)>width*.17f }
        val legs=boxes.filter { it.height/height in .28f.. .71f && it.low<all.low+height*.06f &&
            it.width/width in .035f.. .24f }
        if (arms.size!=2 || legs.size!=2) return null
        for (pair in listOf(arms,legs)) {
            if ((pair[0].cx-all.cx)*(pair[1].cx-all.cx)>=0f ||
                abs(pair[0].height-pair[1].height)>.08f*height) return null
        }
        val torso=boxes.singleOrNull { it !in arms && it !in legs } ?: return null
        val hip=(legs[0].high+legs[1].high)*.5f
        if (torso.high<all.low+.87f*height || torso.low>hip+.02f*height ||
            torso.width/width !in .12f.. .62f || torso.high-hip<height*.2f) return null
        val scalar=1.08f/width
        for (i in tags.indices) {
            val box=boxes[tags[i]]
            val p=i*3
            val s=if (box.cx>all.cx) 1f else -1f
            val dx=xyz[p]-all.cx
            val y=xyz[p+1]
            val z=xyz[p+2]
            when (box) {
                in arms -> {
                    val u=(dx*s-abs(box.cx-all.cx))/box.width+.5f
                    val v=(y-box.cy)*scalar
                    xyz[p]=s*(.148f+.421f*u+.80f*v)
                    xyz[p+1]=.438f-.582f*u+.60f*v
                    xyz[p+2]=.19f*u+scalar*z
                    tags[i]=if (s>0f) 10 else 4
                }
                in legs -> {
                    val u=((box.high-y)/box.height).coerceIn(0f,1f)
                    xyz[p]=s*(.083f+.030f*u)+(xyz[p]-box.cx)*scalar
                    xyz[p+1]=-.063f-1.045f*u
                    xyz[p+2]=z*scalar+.016f*sin(u*PI.toFloat())
                    tags[i]=if (s>0f) 13 else 7
                }
                else -> {
                    xyz[p]=dx*scalar
                    xyz[p+1]=-.085f+(y-hip)*(.558f/(torso.high-hip))
                    xyz[p+2]=z*scalar
                    tags[i]=3
                }
            }
        }
        return tags
    }
}
