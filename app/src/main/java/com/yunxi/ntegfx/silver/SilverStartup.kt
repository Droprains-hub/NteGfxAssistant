package com.yunxi.ntegfx.silver

import java.io.File

// The display switch only writes UserDeviceProfiles.ini. It does not create a console cfg.
internal fun silverStartupCommands(folder: File): List<String> {
    fun read(path: String, limit: Long = 262144L): String? = runCatching {
        val file = File(folder, path)
        if (file.isFile && file.length() in 1L..limit) file.readText() else null
    }.getOrNull()

    val displayWidth = read(SILVER_PROFILE, 1024L)?.let(::silverManagedWidth)
        ?.toIntOrNull()?.takeIf { it in 320..16384 }
    var legacyWidth: Int? = null
    val manual = buildList {
        for (line in read(SILVER_CONSOLE_FILE).orEmpty().lineSequence()) {
            val value = line.substringAfter('=', "").trim()
            if (value.isEmpty()) continue
            when (line.substringBefore('=').trim()) {
                "fps" -> value.toIntOrNull()?.takeIf { it in 15..240 }?.let { add("t.MaxFPS $it") }
                "res" -> value.toIntOrNull()?.takeIf { it in 320..4096 }?.let { legacyWidth = it }
                "cmd" -> add(value)
            }
        }
    }
    val graphics = runCatching { SilverGraphics.parse(read(SILVER_ENGINE)) }
        .getOrElse { SilverGraphics.parse(null) }
    return graphics.startupCommands(manual, displayWidth ?: legacyWidth)
}
