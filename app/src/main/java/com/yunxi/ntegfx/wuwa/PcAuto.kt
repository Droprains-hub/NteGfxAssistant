package com.yunxi.ntegfx.wuwa

import java.util.zip.ZipFile

/** Static WWMI texture references, never commands, scripts or external files. */
internal object PcAuto {
    data class Color(val role:String, val part:String, val path:String)
    private val direct=Regex("""(?i)T_R\d+T\d+([a-z][a-z0-9]{1,47})Md10011(Bangs|Hair|Face|Up|Down|Alpha|Eye|Shoes|Cloth)_D\.dds""")
    private val hex=Regex("[a-f0-9]{8}")

    // Resolve data references only. Never evaluate a command, expression or script.
    private class Binding {
        var hash:String?=null
        var next:String?=null
        var filename:String?=null
        var ambiguous=false
    }

    fun references(text:String, ini:String, textures:List<String>): Map<String,String> {
        val base=ini.replace('\\','/').substringBeforeLast('/',"").let { if (it.isEmpty()) "" else "$it/" }
        val files=textures.associateBy { it.replace('\\','/').lowercase() }
        if (files.size!=textures.size) return emptyMap()
        val nodes=mutableMapOf<String,Binding>()
        var node:Binding?=null
        for (raw in text.removePrefix("\uFEFF").lineSequence()) {
            val line=raw.substringBefore(';').trim().lowercase()
            if (line.startsWith('[')) {
                val section=line.removeSurrounding("[","]").trim()
                node=null
                if (!section.startsWith("textureoverride") && !section.startsWith("resource") &&
                    !section.startsWith("commandlist")) continue
                if (!line.endsWith(']') || section.length>512 || nodes.size>=4096) return emptyMap()
                val fresh=Binding()
                if (nodes.put(section,fresh)!=null) return emptyMap()
                node=fresh
                continue
            }
            val current=node ?: continue
            if (line.isEmpty() || line=="if \$object_detected" || line=="endif") continue
            val key=line.substringBefore('=').trim()
            val value=line.substringAfter('=',"").trim().trim('"')
            when (key) {
                "hash" -> {
                    if (current.hash!=null || !hex.matches(value)) return emptyMap()
                    current.hash=value
                }
                "filename" -> {
                    if (current.filename!=null) current.ambiguous=true
                    current.filename=value
                }
                "this","run" -> {
                    val ref=value.removePrefix("ref ").trimStart()
                    val prefix=if(key=="this") "resource" else "commandlist"
                    if (current.next!=null || !ref.startsWith(prefix) || ref.length>512) current.ambiguous=true
                    current.next=ref
                }
                else -> if (line.startsWith("if ") || line.startsWith("else") ||
                    key.startsWith("post ") || key.startsWith("pre ")) current.ambiguous=true
            }
        }
        val result=mutableMapOf<String,String>()
        val seen=mutableSetOf<String>()
        for ((section,binding) in nodes) {
            if (!section.startsWith("textureoverride")) continue
            val hash=binding.hash ?: continue
            if (binding.next==null && !binding.ambiguous) continue
            if (!seen.add(hash)) return emptyMap()
            var ref=binding
            // Limit path depth and ignore cycles, conditional choices and missing targets.
            for (depth in 0..8) {
                if (ref.ambiguous) break
                val target=ref.next ?: break
                ref=nodes[target] ?: break
                if (target.startsWith("commandlist")) continue
                if (ref.ambiguous || ref.next!=null) break
                val path=ref.filename?.replace('\\','/')?.removePrefix("./") ?: break
                if (path.length>1024 || ':' in path || path.split('/').any { it=="" || it=="." || it==".." }) break
                files[base.lowercase()+path]?.let { result[hash]=it }
                break
            }
        }
        return result
    }

    fun read(source:PcSource, ini:String):Map<String,String> = ZipFile(source.zip).use { z ->
        val bytes=WwmiMeshReader.read(z,z.getEntry(ini),2097152,"ini").array()
        references(bytes.decodeToString(),ini,source.textures)
    }

    fun hints(mesh:WwmiMeshReader.Mesh, profile:PcProfiles.Profile, refs:Map<String,String>,
              textures:List<String>):Map<Int,Int> = buildMap {
        for ((draw,component) in mesh.components.withIndex()) {
            val hash=profile.diffuse.getOrNull(component) ?: continue
            val path=refs[hash] ?: continue
            val index=textures.indexOf(path)
            if (index>=0) put(draw,index+1)
        }
    }

    fun pair(source:PcSource, roles:List<String>):List<Color>? {
        val id=source.identity ?: return null
        if (source.textures.size!=2 || source.models.isNotEmpty() || source.missing ||
            source.customShader || source.pgr!=null || id.conflict || id.asset?.weapon==true) return null
        val refs=read(source,source.ini ?: return null)
        if (refs.size!=2 || refs.values.toSet()!=source.textures.toSet()) return null
        val hint=PcTarget.suggest(source.title,roles)
        val matches=source.textures.map { path ->
            direct.matchEntire(path.replace('\\','/').substringAfterLast('/')) ?: return null
        }
        if (matches.map { it.value.substringBeforeLast(it.groupValues[2]).lowercase() }.distinct().size!=1) return null
        val role=roles.singleOrNull { it.equals(matches.first().groupValues[1],true) } ?: return null
        if (id.role!=null && id.role!=role || hint!=null && hint!=role) return null
        val colors=matches.mapIndexed { i,match ->
            Color(role,PcTarget.parts.single { it.equals(match.groupValues[2],true) },source.textures[i])
        }
        return colors.takeIf { it[0].part!=it[1].part }
    }

    fun single(source:PcSource, roles:List<String>):Color? {
        if (source.models.isNotEmpty() || source.identity?.conflict==true || source.customShader) return null
        val path=source.textures.singleOrNull() ?: return null
        val ini=source.ini ?: return null
        val refs=read(source,ini)
        if (refs.values.singleOrNull()!=path) return null
        val name=path.replace('\\','/').substringAfterLast('/')
        val directMatch=direct.matchEntire(name)
        val identity=source.identity ?: return null
        val fileRole=PcTarget.suggest(source.title,roles)
        if (directMatch!=null) {
            val role=roles.singleOrNull { it.equals(directMatch.groupValues[1],true) } ?: return null
            if (identity.role!=null && identity.role!=role || fileRole!=null && fileRole!=role) return null
            val part=PcTarget.parts.single { it.equals(directMatch.groupValues[2],true) }
            return Color(role,part,path)
        }
        // PC components do not have universal names. Only use verified assignments.
        val role=identity.asset?.key ?: return null
        if (fileRole!=null && fileRole!=role) return null
        if (role!="Shouanren" && role!="Aogusita" && role!="Younuo") return null
        val component=identity.profile?.diffuse?.indexOf(refs.keys.single()) ?: return null
        val part=listOf("Bangs","Hair","Face","Up","Down").getOrNull(component) ?: return null
        return Color(role,part,path)
    }

    fun outfit(source:PcSource):Map<Int,String?>? {
        if (source.pgr!=null || source.identity?.asset?.weapon!=false || source.identity.conflict ||
            source.customShader || source.clothing.isEmpty() || source.choice) return null
        val asset=source.identity.asset
        if (asset.objectName.contains("Skin") || asset.objectName.endsWith("Fleurdelys") ||
            asset.objectName.endsWith("Archive")) return null
        if (source.textures.isEmpty()) return source.clothing.associateWith { null }
        if (!source.suggested.keys.containsAll(source.clothing)) return null
        val selection=mutableMapOf<Int,String?>()
        for (draw in source.clothing) {
            val index=source.suggested.getValue(draw)-1
            selection[draw]=source.textures.getOrNull(index) ?: return null
        }
        return selection.takeIf { it.values.distinct().size<=16 }
    }
}
