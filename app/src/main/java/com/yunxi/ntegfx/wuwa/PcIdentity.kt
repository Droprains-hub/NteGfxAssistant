package com.yunxi.ntegfx.wuwa

import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipFile

/** Read static WWMI metadata only. A GUID can be an index count, so it
 * cannot identify a character without corroboration. */
internal data class PcIdentity(val role: String?, val title: String?, val conflict: Boolean,
                               val face: String? = null, val asset: PcCatalog.Entry? = null,
                               val profile: PcProfiles.Profile? = null) {
    companion object {
        private val signatures=PcCatalog.assets
        private val component=Regex("""textureoverridecomponent[0-9]+""")
        fun parse(text: String, roles: List<String>, archive: String? = null): PcIdentity {
            var section=""
            val ids=mutableSetOf<String>()
            val hashes=mutableSetOf<String>()
            val titles=mutableSetOf<String>()
            val components=mutableSetOf<Int>()
            val hashed=mutableSetOf<String>()
            val starts=mutableMapOf<Int,Int>()
            val counts=mutableMapOf<Int,Int>()
            var duplicate=false
            var current=-1
            for (raw in text.removePrefix("\uFEFF").lineSequence()) {
                val line=raw.substringBefore(';').trim()
                if (line.startsWith('[')) {
                    section=line.removePrefix("[").removeSuffix("]").trim().lowercase()
                    current=if (component.matches(section)) section.removePrefix("textureoverridecomponent").toIntOrNull() ?: -1 else -1
                    if (component.matches(section) && (current !in 0..4095 || !components.add(current))) duplicate=true
                    continue
                }
                if ('=' !in line) continue
                val key=line.substringBefore('=').trim().lowercase()
                val value=line.substringAfter('=').trim().trim('"')
                when {
                    section=="constants" && key=="global \$object_guid" -> ids+=value
                    component.matches(section) && key=="hash" -> {
                        if (!hashed.add(section)) duplicate=true
                        hashes+=value.lowercase()
                    }
                    current>=0 && key=="match_first_index" -> if (starts.put(current,value.toIntOrNull() ?: -1)!=null) duplicate=true
                    current>=0 && key=="match_index_count" -> if (counts.put(current,value.toIntOrNull() ?: -1)!=null) duplicate=true
                    section=="resourcemodname" && key=="data" -> titles+=value.filterNot { it.isISOControl() }.take(80)
                }
            }
            val title=titles.singleOrNull()?.takeIf { it.isNotBlank() }
            val pair=ids.singleOrNull().orEmpty() to hashes.singleOrNull().orEmpty()
            val named=title?.let { PcTarget.suggest(it,roles) }
            val profile=PcProfiles.profiles[pair.second]
            val exact=signatures[pair]
            val collision=signatures.any { (sig,entry) ->
                sig.first==pair.first && (entry.key!=profile?.key || entry.weapon)
            }
            // For a new object require independent name evidence plus repeated
            // matching component hashes. Do not override an established GUID pair.
            val extra=profile?.takeIf { p ->
                named==p.key && !collision && components.size>=2 && hashed.size==components.size && components.all { it in 0..63 } && !duplicate &&
                    signatures.keys.none { it.second==pair.second } &&
                    (ids.isEmpty() || pair.first.toIntOrNull()?.let { it>0 && it%3==0 }==true)
            }?.let { PcCatalog.Entry(it.key,it.name,false) }
            // An unlisted default outfit needs both a named package and a named
            // INI plus a complete, non-overlapping WWMI component layout.
            val packaged=archive?.let { PcTarget.suggest(it,roles) }
            var end=0L
            val complete=components.size in 5..64 && hashed.size==components.size &&
                components.indices.all { i ->
                    val count=counts[i] ?: return@all false
                    if (starts[i]?.toLong()!=end || count<=0 || count%3!=0) return@all false
                    end+=count
                    true
                } && end.toString()==pair.first
            val inferred=if (named!=null && packaged==named && complete && profile==null &&
                !collision && signatures.keys.none { it.second==pair.second } &&
                pair.second.matches(Regex("[0-9a-f]{8}")) && pair.second!="00000000")
                PcCatalog.Entry(named,"InferredOutfit",false) else null
            val asset=exact ?: extra ?: inferred
            val role=asset?.key
            val conflict=duplicate || ids.size>1 || hashes.size>1 || titles.size>1 ||
                (named!=null && (role ?: profile?.key)?.let { it!=named }==true) ||
                (role==null && signatures.keys.any { it.first==pair.first || it.second==pair.second })
            return PcIdentity(if (conflict) null else role ?: named,title,conflict,
                asset=asset.takeUnless { conflict },profile=profile?.takeIf { !conflict && it.key==role })
        }
        private fun digest(bytes: ByteArray)=MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }

        fun inspect(file: File, ini: String, roles: List<String>): PcIdentity = ZipFile(file).use { zip ->
            val bytes=WwmiMeshReader.read(zip,zip.getEntry(ini),2097152,"ini").array()
            val archive=file.nameWithoutExtension.replaceFirst(Regex("^[0-9a-f]{64}_"),"")
            val info=parse(bytes.decodeToString(),roles,archive)
            // Br1ghtEyes default makeup. Never auto-apply a mask/variant by its name alone.
            if (info.role!="Aogusita" || digest(bytes)!="c329c13a56f06de112c0e476a654e17ab4c5c114797957991ab0ecbc83b4f38a")
                return info
            val base=ini.replace('\\','/').substringBeforeLast('/',"")
            val path=(if (base.isBlank()) "" else "$base/")+"Textures/Components-2 t=d5d94019.dds"
            val entry=zip.getEntry(path) ?: return info
            if (entry.size!=5592580L) return info
            val image=WwmiMeshReader.read(zip,entry,5592580,"face").array()
            if (digest(image)=="ab4430eb8efa9c77b028836cbe8b42c0c7d4cf287136118e9c958d17859ea5bf")
                info.copy(face=path) else info
        }
    }
}
