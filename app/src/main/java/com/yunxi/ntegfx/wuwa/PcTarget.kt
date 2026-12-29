package com.yunxi.ntegfx.wuwa

import java.io.File
import java.util.zip.ZipFile

/** One explicit destination. Never infer ownership from a draw index or a texture hash. */
internal object PcTarget {
    const val FILE = "NtePeachBody.enable"
    val parts = listOf("Body","Bangs","Hair","Face","Up","Down","Alpha","Eye","Shoes","Cloth","Weapon")
    private val role = Regex("[A-Za-z][A-Za-z0-9]{1,47}")
    private val known = PcCatalog.names
    fun label(key: String) = known[key]?.first() ?: CharacterNames.display("BP_"+key+"_C")
    fun roles(seen: List<String>) = (known.keys + seen.filter { it.startsWith("BP_") && it.endsWith("_C") }
        .map { it.drop(3).dropLast(2) }.filter { role.matches(it) }
        .filterNot { name -> known.values.any { name.lowercase() in it } }).distinctBy { it.lowercase() }
    fun suggest(name: String, roles: List<String>): String? {
        val words=name.lowercase().split(Regex("[^a-z0-9]+")).toSet()
        val folded=name.lowercase().replace(Regex("""[ _-]+"""),"")
        val rover=when {
            "rover" !in words -> null
            words.any { it=="female" || it=="f" } && words.none { it=="male" || it=="m" } -> "PlayerFemale"
            words.any { it=="male" || it=="m" } && words.none { it=="female" || it=="f" } -> "PlayerMale"
            else -> null
        }
        return roles.singleOrNull { key ->
            key==rover || key.lowercase() in words || known[key].orEmpty().any {
                it in words || (it.first().code>127 && it in name) ||
                    (it in listOf("xiangliyao","rovermale","roverfemale","shorekeeper") && it in folded)
            }
        }
    }
    fun encode(key: String,part: String): String {
        require(role.matches(key) && part in parts)
        return "$key|$part"
    }
    fun encodePair(key:String, first:String, second:String):String {
        require(first!=second && listOf(first,second).all { it in parts && it!="Body" && it!="Weapon" })
        return (encode(key,first)+"+"+second).also { require(it.length<=64) }
    }
    private fun route(text:String):List<String>? {
        val f=text.split('|')
        return f.takeIf { f.size==2 && role.matches(f[0]) &&
            (f[1] in parts && f[1]!="Weapon" || text==PcSea.MARKER) }
    }
    private fun mesh(part:String)=part in listOf("Body","Sea")
    private fun pbd2(file:File)=file.isFile && file.inputStream().use {
        it.read()==80 && it.read()==66 && it.read()==68 && it.read()==50
    }
    fun combine(a:File,b:File,stage:File):Boolean {
        fun flag(dir:File)=dir.resolve(FILE).takeIf { it.isFile && it.length() in 1..64 }?.readText()
        val first=flag(a) ?: return false
        val second=flag(b) ?: return false
        val x=route(first) ?: return false
        val y=route(second) ?: return false
        val marker=if(x[0].equals(y[0],true)) {
            if (x[0]!=y[0] || mesh(x[1]) || mesh(y[1]) || x[1]==y[1]) return false
            encodePair(x[0],x[1],y[1])
        } else "$first;$second"
        if (marker.length>64 || mesh(x[1]) && !pbd2(a.resolve(PcFiles.BODY)) ||
            mesh(y[1]) && !pbd2(b.resolve(PcFiles.BODY))) return false
        if (mesh(x[1])) a.resolve(PcFiles.BODY).copyTo(stage.resolve(PcFiles.BODY))
        if (mesh(y[1])) b.resolve(PcFiles.BODY).copyTo(stage.resolve(PcFiles.EXTRA))
        a.resolve(PcFiles.BODY_TEX).copyTo(stage.resolve(PcFiles.BODY_TEX))
        b.resolve(PcFiles.BODY_TEX).copyTo(stage.resolve(PcFiles.EXTRA_TEX))
        stage.resolve(FILE).writeText(marker)
        return true
    }

    fun files(dir: File): List<String> {
        val flag=dir.resolve(FILE)
        require(flag.length() in 1..64)
        val text=flag.readText()
        if(text==PcSea.MARKER) {
            val body=dir.resolve(PcFiles.BODY)
            require(body.length()==20L+44*18844+12*26726)
            body.inputStream().use {
                require(it.read()==80 && it.read()==66 && it.read()==68 && it.read()==50)
            }
            return listOf(FILE,PcFiles.BODY,PcFiles.BODY_TEX)
        }
        if (';' in text) {
            val routes=text.split(';').map { requireNotNull(route(it)) }
            require(routes.size<=2 && routes.distinctBy { it[0].lowercase() }.size==routes.size)
            return buildList {
                add(FILE)
                routes.forEachIndexed { i,f ->
                    if (mesh(f[1])) {
                        val name=if(i==0) PcFiles.BODY else PcFiles.EXTRA
                        require(pbd2(dir.resolve(name)))
                        add(name)
                    }
                    add(if(i==0) PcFiles.BODY_TEX else PcFiles.EXTRA_TEX)
                }
            }
        }
        val pair=text.split('|')
        require(pair.size==2)
        if ('+' in pair[1]) {
            val sections=pair[1].split('+')
            require(sections.size==2 && text==encodePair(pair[0],sections[0],sections[1]))
            return listOf(FILE,PcFiles.BODY_TEX,PcFiles.EXTRA_TEX)
        }
        require(text==encode(pair[0],pair[1]))
        if (pair[1]!="Body" && pair[1]!="Weapon") return listOf(FILE,PcFiles.BODY_TEX)
        dir.resolve(PcFiles.BODY).inputStream().use {
            require(it.read()==80 && it.read()==66 && it.read()==68)
            val version=it.read()
            require(version==50 || version==51 && text=="Aogusita|Body")
        }
        return listOf(FILE,PcFiles.BODY,PcFiles.BODY_TEX)
    }

    // Only suggest a head/body split when the export has an identifiable
    // face, eye and foot range. Allow manual correction before converting.
    fun outfit(m: WwmiMeshReader.Mesh): Set<Int> {
        if (m.draws.size !in 5..64 || !m.skeleton) return emptySet()
        val ranges=m.draws.map { (length,start) ->
            var lo=Float.POSITIVE_INFINITY
            var hi=Float.NEGATIVE_INFINITY
            for (k in start until start+length) {
                val z=m.buf[1].getFloat(m.buf[0].getInt(4*k)*12+8)
                lo=minOf(lo,z)
                hi=maxOf(hi,z)
            }
            lo to hi
        }
        val top=ranges.maxOf { it.second }
        val groups=m.components.takeIf { it.size==ranges.size && it.all { c -> c>=0 } }
            ?: ranges.indices.toList()
        if (top !in 115f..205f || ranges.minOf { it.first } !in -8f..10f ||
            !(0..2).all { it in groups } ||
            ranges.indices.any { i -> groups[i]==2 && ranges[i].first<top*.75f } ||
            (0..1).any { c -> ranges.indices.none { i -> groups[i]==c && ranges[i].second>=top*.8f } })
            return emptySet()
        val parts=ranges.indices.filter { groups[it]>=3 && ranges[it].first<top*.78f }.toSet()
        if (parts.none { ranges[it].first<10f } || parts.none { ranges[it].second>top*.68f }) return emptySet()
        return parts
    }

    // Use the face, not the crown, weapon or cape, to estimate the source
    // skeleton scale. Only accept complete grounded centimetre exports.
    fun referenceScale(m:WwmiMeshReader.Mesh, draws:Set<Int>):Float {
        if (m.components.size!=m.draws.size || m.components.any { it<0 } ||
            draws.isEmpty() || draws.any { m.components[it]<3 }) return 1f
        var low=Float.POSITIVE_INFINITY
        var high=Float.NEGATIVE_INFINITY
        var foot=Float.POSITIVE_INFINITY
        for ((i,range) in m.draws.withIndex()) {
            val face=m.components[i]==2
            if (!face && i !in draws) continue
            for (k in range[1] until range[1]+range[0]) {
                val z=m.buf[1].getFloat(m.buf[0].getInt(4*k)*12+8)
                if (face) { low=minOf(low,z); high=maxOf(high,z) }
                else foot=minOf(foot,z)
            }
        }
        if (foot !in -8f..10f || low !in 99f..172f || high-low !in 9f..25f) return 1f
        val scale=277.658f/(low+high)
        return if (scale in .8f..1.30f && kotlin.math.abs(scale-1f)>.01f) scale else 1f
    }

    private val section = Regex("""(?im)^[ \t]*\[Resource(index|position|blend|vector|color|texcoord)Buffer][ \t]*(?:;[^\r\n]*)?$""")
    fun models(file: File, index: WwmiIndex): List<String> = ZipFile(file).use { z ->
        index.configs.filter { path ->
            val ini=WwmiMeshReader.read(z,z.getEntry(path),2097152,"ini").array().decodeToString().removePrefix("\uFEFF")
            section.findAll(ini).map { it.groupValues[1].lowercase() }.toSet().size==6
        }.also { require(it.size<=32) { "model-count" } }
    }
}
