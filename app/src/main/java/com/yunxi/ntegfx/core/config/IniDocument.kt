package com.yunxi.ntegfx.core.config

/**
 * 保真型 INI 编辑器：只改动目标键所在的行，其余内容（注释、空行、顺序、未知键）原样保留。
 * 规格 3.3 要求写入要基于现有完整文件，避免因缺键导致引擎回退默认值。
 */
class IniDocument private constructor(
    private val lines: MutableList<String>,
) {

    private val sectionPattern = Regex("""^\s*\[(.+?)]\s*$""")
    private val entryPattern = Regex("""^\s*([^=;#\[\]]+?)\s*=(.*)$""")

    fun toText(): String {
        val body = lines.joinToString("\n")
        return if (body.endsWith("\n")) body else "$body\n"
    }

    fun hasSection(name: String): Boolean =
        lines.any { line ->
            val m = sectionPattern.matchEntire(line)
            m != null && m.groupValues[1].trim().equals(name, ignoreCase = true)
        }

    /** 返回包含指定键的节名；键不存在时返回 null。 */
    fun sectionContaining(key: String): String? {
        var current: String? = null
        for (line in lines) {
            val sec = sectionPattern.matchEntire(line)
            if (sec != null) {
                current = sec.groupValues[1].trim()
                continue
            }
            val entry = entryPattern.matchEntire(line) ?: continue
            if (entry.groupValues[1].trim().equals(key, ignoreCase = true)) return current
        }
        return null
    }

    fun get(key: String, section: String? = null): String? {
        var current: String? = null
        for (line in lines) {
            val sec = sectionPattern.matchEntire(line)
            if (sec != null) {
                current = sec.groupValues[1].trim()
                continue
            }
            if (section != null && !current.equals(section, ignoreCase = true)) continue
            val entry = entryPattern.matchEntire(line) ?: continue
            if (entry.groupValues[1].trim().equals(key, ignoreCase = true)) {
                return entry.groupValues[2].trim()
            }
        }
        return null
    }

    fun keysIn(section: String? = null): List<String> {        var current: String? = null
        val result = mutableListOf<String>()
        for (line in lines) {
            val sec = sectionPattern.matchEntire(line)
            if (sec != null) {
                current = sec.groupValues[1].trim()
                continue
            }
            if (section != null && !current.equals(section, ignoreCase = true)) continue
            val entry = entryPattern.matchEntire(line) ?: continue
            result += entry.groupValues[1].trim()
        }
        return result
    }

    /** 返回 true 表示命中了已有键并就地替换。 */
    fun set(key: String, value: String, section: String? = null): Boolean {
        var current: String? = null
        var lastSectionHeaderIndex = -1
        var lastEntryInSection = -1
        var sectionFound = section == null

        for (index in lines.indices) {
            val line = lines[index]
            val sec = sectionPattern.matchEntire(line)
            if (sec != null) {
                current = sec.groupValues[1].trim()
                lastSectionHeaderIndex = index
                if (section != null && current.equals(section, ignoreCase = true)) {
                    sectionFound = true
                    lastEntryInSection = index
                }
                continue
            }
            if (section != null && !current.equals(section, ignoreCase = true)) continue
            val entry = entryPattern.matchEntire(line) ?: continue
            if (entry.groupValues[1].trim().equals(key, ignoreCase = true)) {
                lines[index] = "$key=$value"
                return true
            }
            if (section == null || current.equals(section, ignoreCase = true)) {
                lastEntryInSection = index
            }
        }

        if (section == null) {
            lines.add("$key=$value")
            return false
        }

        if (!sectionFound) {
            if (lines.isNotEmpty() && lines.last().isNotBlank()) lines.add("")
            lines.add("[$section]")
            lines.add("$key=$value")
            return false
        }

        val insertAt = if (lastEntryInSection >= 0) lastEntryInSection + 1 else lastSectionHeaderIndex + 1
        lines.add(insertAt, "$key=$value")
        return false
    }

    fun remove(key: String, section: String? = null) {
        var current: String? = null
        val iterator = lines.listIterator()
        while (iterator.hasNext()) {
            val line = iterator.next()
            val sec = sectionPattern.matchEntire(line)
            if (sec != null) {
                current = sec.groupValues[1].trim()
                continue
            }
            if (section != null && !current.equals(section, ignoreCase = true)) continue
            val entry = entryPattern.matchEntire(line) ?: continue
            if (entry.groupValues[1].trim().equals(key, ignoreCase = true)) iterator.remove()
        }
    }

    internal fun hasMarker(section: String, marker: String): Boolean {
        var inside = false
        for (line in lines) {
            val header = sectionPattern.matchEntire(line)
            if (header != null) inside = header.groupValues[1].trim().equals(section, true)
            if (inside && line.trim() == marker) return true
        }
        return false
    }

    /** 预设首次启用时原地注释旧行，切档只替换接管项，关闭时还原原行和缺键状态。 */
    internal fun updateOverrides(
        section: String, marker: String, keys: Set<String>, values: Map<String, String>,
    ) {
        val managed = hasMarker(section, marker)
        if (!managed && values.isEmpty()) return
        val saved = "$marker.Previous "
        val names = keys.mapTo(mutableSetOf()) { it.lowercase() }
        fun matches(line: String) =
            entryPattern.matchEntire(line)?.groupValues?.get(1)?.trim()?.lowercase() in names

        var inside = false
        var insertAt = -1
        val iterator = lines.listIterator()
        while (iterator.hasNext()) {
            val raw = iterator.next()
            val header = sectionPattern.matchEntire(raw)
            if (header != null) {
                inside = header.groupValues[1].trim().equals(section, true)
                if (inside && insertAt < 0) insertAt = iterator.nextIndex()
                continue
            }
            if (!inside) continue
            when {
                raw.trim() == marker -> iterator.remove()
                managed && raw.startsWith(saved) && matches(raw.removePrefix(saved)) -> {
                    if (values.isEmpty()) iterator.set(raw.removePrefix(saved))
                }
                matches(raw) -> if (managed) iterator.remove() else iterator.set(saved + raw)
            }
        }
        if (values.isEmpty()) return
        if (insertAt < 0) {
            lines.add("[$section]")
            insertAt = lines.size
        }
        lines.addAll(insertAt, listOf(marker) + values.map { (key, value) -> "$key=$value" })
    }

    companion object {
        fun parse(text: String): IniDocument {
            val normalized = text.removePrefix("\uFEFF").replace("\r\n", "\n").replace('\r', '\n')
            return IniDocument(normalized.split('\n').toMutableList())
        }

        fun empty(): IniDocument = IniDocument(mutableListOf())
    }
}
