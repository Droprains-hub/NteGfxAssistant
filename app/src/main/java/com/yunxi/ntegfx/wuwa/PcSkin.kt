package com.yunxi.ntegfx.wuwa

import kotlin.math.*

/** Rebind named bones, or infer a component-local palette from the Iuno reference pose.
 * Never interpret raw PC vertex group numbers as mobile anchor IDs. */
internal class PcSkin(private val mesh: WwmiMeshReader.Mesh) {
    private val joints = mesh.jointNames.map { name ->
        val raw=name.trim().substringAfterLast(':').lowercase()
            .removePrefix("mixamorig").removePrefix("bip001").removePrefix("bip01")
            .replace(Regex("[ _-]+([lr])$"),".$1").replace(Regex("[ _-]+"),"")
        val key=when {
            raw.startsWith("left") -> "l"+raw.removePrefix("left")
            raw.startsWith("right") -> "r"+raw.removePrefix("right")
            else -> raw
        }
        when(key) {
            "hips","pelvis" -> 1
            "spine","spine01" -> 2
            "chest","spine1","spine2","spine02","spine03","neck","neck01","head" -> 3
            else -> {
                val left=key.endsWith(".l") || key.startsWith("l") && !key.endsWith(".r")
                val part=if (key.endsWith(".l") || key.endsWith(".r")) key.dropLast(2)
                    else if (key.startsWith("l") || key.startsWith("r")) key.drop(1) else ""
                val arm=if (left) 10 else 4
                when(part) {
                    "upperarm","arm" -> arm
                    "forearm","lowerarm" -> arm+1
                    "hand","wrist","handslot" -> arm+2
                    "thigh","upperleg","upleg" -> arm+3
                    "shin","calf","lowerleg","leg" -> arm+4
                    "foot","toes","toe0" -> arm+5
                    else -> -1
                }
            }
        }
    }
    private val weights=IntArray(16)
    private val data=mesh.buf[2]
    private val n=mesh.influences
    private fun id(v: Int,k: Int) = data.get(v*2*n+k).toInt() and 255
    private fun weight(v: Int,k: Int) = data.get(v*2*n+n+k).toInt() and 255

    // Reference centimetres (right, up, forward) and corresponding garment pivots (metres).
    private val rest=floatArrayOf(
        0f,86.252f,-.837f, 0f,86.252f,-.837f, 0f,92.545f,.352f, 0f,111.869f,1.106f,
        -9.655f,124.864f,-6.476f, -20.619f,108.177f,-2.561f, -30.829f,92.178f,5.453f,
        -6.998f,86.252f,-.837f, -7.988f,48.511f,-2.910f, -8.977f,10.824f,-7.224f,
        9.655f,124.864f,-6.476f, 20.619f,108.177f,-2.561f, 30.829f,92.178f,5.453f,
        6.998f,86.252f,-.837f, 7.988f,48.511f,-2.910f, 8.977f,10.824f,-7.224f)
    private val pivots=floatArrayOf(
        0f,0f,0f, 0f,-.08f,0f, 0f,.018f,0f, 0f,.26f,0f,
        -.18f,.419f,0f, -.344f,.198f,.064f, -.509f,-.048f,.16f,
        -.083f,-.089f,0f, -.098f,-.586f,.017f, -.113f,-1.045f,0f,
        .18f,.419f,0f, .344f,.198f,.064f, .509f,-.048f,.16f,
        .083f,-.089f,0f, .098f,-.586f,.017f, .113f,-1.045f,0f)

    private fun region(x: Float,y: Float,z: Float): Int {
        val arm=if (x>0f) 10 else 4
        val r=abs(x)
        if (y>77f && y<132f && r>12f+(123f-y).coerceAtLeast(0f)*.32f && z> -18f) {
            val t=(r-9.65f)*.55f+(124.86f-y)*.84f
            return arm + when { t>37 -> 2; t>19 -> 1; else -> 0 }
        }
        return when {
            y<13 -> arm+5
            y<49 -> arm+4
            y<82 && r<17 -> arm+3
            y<93 -> 1
            y<108 -> 2
            else -> 3
        }
    }

    fun palettes(xyz: FloatArray, indices: IntArray, source: IntArray, counts: List<Int>,
                 rigid: BooleanArray? = null): Array<IntArray> {
        val seen=IntArray(source.size) { -1 }
        var start=0
        return Array(counts.size) { d ->
            val votes=IntArray(256*16)
            repeat(counts[d]) {
                val i=indices[start++]
                if (seen[i]!=d && rigid?.get(i)!=true) {
                    seen[i]=d
                    val anchor=region(xyz[3*i],xyz[3*i+1],xyz[3*i+2])
                    for (k in 0 until n) votes[16*id(source[i],k)+anchor]+=weight(source[i],k)
                }
            }
            IntArray(256) { j ->
                var best=0
                for (a in 1..15) if (votes[16*j+a]>votes[16*j+best]) best=a
                if (best==0) -1 else best
            }
        }
    }

    var ids=0
        private set
    var bytes=0
        private set

    fun rigid(anchor: Int) {
        require(anchor in 1..15)
        ids=anchor
        bytes=255
    }

    // Combine coincident anchors before reducing to the four strongest influences.
    fun bind(v: Int, palette: IntArray?, fallback: Int) {
        weights.fill(0)
        val second=fallback ushr 16
        for (k in 0 until n) {
            val w=weight(v,k)
            if (w==0) continue
            val j=id(v,k)
            val a=joints.getOrNull(j)?.takeIf { it>0 } ?: palette?.get(j) ?: -1
            if (a>0) weights[a]+=w*255
            else {
                weights[fallback and 255]+=w*(255-second)
                weights[(fallback ushr 8) and 255]+=w*second
            }
        }
        ids=0
        bytes=0
        var sum=0
        for (slot in 0..3) {
            var best=0
            for (a in 1..15) if (weights[a]>weights[best]) best=a
            if (weights[best]<=0) break
            sum+=weights[best]
            ids=ids or (best shl (slot*8))
            weights[best]= -weights[best]
        }
        check(sum>0)
        var remaining=255
        for (slot in 0..3) {
            val a=(ids ushr (8*slot)) and 255
            val amount=(-weights[a]).coerceAtLeast(0)
            if (amount==0) continue
            val w=(amount*remaining+sum/2)/sum
            bytes=bytes or (w shl (slot*8))
            remaining-=w
            sum-=amount
        }
    }

    // Invert the weighted translation in PeachBodyMath.BuildHosts at reference pose.
    fun local(cm: Float, axis: Int): Float {
        var result=cm/76f
        for (k in 0..3) {
            val a=((ids ushr (8*k)) and 255)*3+axis
            val w=(bytes ushr (8*k)) and 255
            result+=(pivots[a]-rest[a]/76f)*(w/255f)
        }
        return result
    }
}
