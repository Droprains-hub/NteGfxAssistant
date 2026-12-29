package com.yunxi.ntegfx.core.root

import com.yunxi.ntegfx.core.NteLibrary

/** 只解除旧库锁。由游戏自身校验并安装已下载的热更新。 */
internal object NteUpdate {
    const val MESSAGE = "异环热更新待安装，请先启动游戏完成更新，再重新应用画质"

    fun probe(pkg: String, base: String = "/data/data/$pkg"): String {
        if (!NteLibrary.supportsHotUpdate(pkg)) return "false"
        require(base == "/data/data/$pkg" || base == "/data/user/0/$pkg")
        return """
            pending_update() {
                current=$base/${NteLibrary.RELATIVE}
                incoming=/sdcard/Android/data/$pkg/files/HT/So/arm64-v8a/libUnreal.so
                for file in "${'$'}current" "${'$'}incoming"; do
                    [ -f "${'$'}file" ] && [ ! -L "${'$'}file" ] || return 1
                done
                [ "${'$'}(readlink -f "${'$'}current")" = "${'$'}current" ] || return 1
                note() {
                    od -An -v -tx1 -j776 -N36 "${'$'}1" 2>/dev/null | tr -d '[:space:]'
                }
                old=${'$'}(note "${'$'}current")
                new=${'$'}(note "${'$'}incoming")
                for id in "${'$'}old" "${'$'}new"; do
                    [ "${'$'}{#id}" = 72 ] || return 1
                    case "${'$'}id" in 040000001400000003000000474e5500*) ;; *) return 1 ;; esac
                done
                [ "${'$'}old" != "${'$'}new" ]
            }
            pending_update
        """.trimIndent()
    }

    fun pending(pkg: String) = NteLibrary.supportsHotUpdate(pkg) && Shell.run(probe(pkg)).ok
}
