package com.yunxi.ntegfx.silver

internal object SilverFps {
    val options = listOf(0, 91, 120, 144, 165)
    val customRange = 61..240
    private val setting = Regex("""(?m)^[ \t]*fps[ \t]*=[ \t]*([0-9]+)[ \t]*(?=\r?$)""")

    fun current(raw: String): Int {
        val entries = raw.lineSequence().map { it.trim() }
        check(entries.none { it.substringBefore('=').trim() == "cmd" && it.substringAfter('=').trim().startsWith("t.MaxFPS", true) }) {
            "已有自定义帧率命令，已保留"
        }
        val matches = setting.findAll(raw).toList()
        check(matches.size <= 1 && matches.size == raw.lineSequence().count {
            it.substringBefore('=', "").trim() == "fps"
        }) { "帧率设置重复或格式不正确" }
        if (matches.isEmpty()) return 0
        return matches.single().groupValues[1].toInt().also { require(it in 15..240) }
    }

    fun update(raw: String, target: Int): String {
        require(target == 0 || target in customRange)
        val old = current(raw)
        if (old == target) return raw
        if (old == 0) {
            val newline = if ("\r\n" in raw) "\r\n" else "\n"
            val join = if (raw.isEmpty() || raw.endsWith('\n')) "" else newline
            return "$raw${join}fps=$target$newline"
        }
        val entry = setting.find(raw)!!
        if (target != 0) return raw.replaceRange(entry.groups[1]!!.range, target.toString())
        val end = raw.indexOf('\n', entry.range.last + 1)
        return raw.removeRange(entry.range.first, if (end < 0) raw.length else end + 1)
    }
}
