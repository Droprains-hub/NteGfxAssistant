package com.yunxi.ntegfx.wuwa

import java.io.File
import java.io.InputStream

internal object PcFrost {
    const val MARKER = "Feixue|Body"
    const val IMPORT_ID = "bf050b1b1f58260623d25052f9a66f3628fe4c5894735fd1a5ab61904ddd99cc"
    val selection = PcSelection("builtin-feixue-feitimengxue", "绯雪-绯提梦雪")

    // Always prepare one body. PcTarget moves it to the second slot when needed.
    fun prepare(stage: File, open: (String) -> InputStream) {
        fun copy(name: String, target: String) {
            open("model-lab/feixue/$name").use { input ->
                stage.resolve(target).outputStream().use { output -> input.copyTo(output) }
            }
        }
        copy("outfit.pbd", PcFiles.BODY)
        copy("atlas.png", PcFiles.BODY_TEX)
        stage.resolve(PcTarget.FILE).writeText(MARKER)
        check(PcFiles.fingerprint(stage) == IMPORT_ID) { "frost-integrity" }
    }
}
