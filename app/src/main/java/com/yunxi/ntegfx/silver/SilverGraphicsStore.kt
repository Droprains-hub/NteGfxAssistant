package com.yunxi.ntegfx.silver

import java.security.MessageDigest

private fun digest(raw: String): String = MessageDigest.getInstance("SHA-256")
    .digest(raw.toByteArray()).joinToString("") { "%02x".format(it) }

internal class SilverGraphicsStore(private val paths: SilverPaths, private val execute: (String, ByteArray?) -> String) {
    private val dir = "${paths.project}/Config"
    private val file = "$dir/UserEngine.ini"
    private val guard = """
        set -eu
        [ -d "${paths.saved}" ] || exit 4
        [ ! -L "$dir" ] && [ ! -L "$file" ] || exit 7
        if [ -e "$file" ]; then
            [ -f "$file" ] && [ -r "$file" ] && [ "$(stat -c %s "$file")" -le 262144 ] || exit 7
        fi
    """.trimIndent()

    fun load(): SilverGraphics {
        val reply = execute(guard + "\n" + """
            if [ -f "$file" ]; then
                stat -c '%u:%a' "$file"
                sha256sum "$file"
                cat "$file"
            else
                printf absent
            fi
        """.trimIndent(), null)
        if (reply == "absent") return SilverGraphics.parse(null)
        val mode = reply.substringBefore('\n').trim()
        val payload = reply.substringAfter('\n', "")
        val body = payload.substringAfter('\n', "")
        check(digest(body) == payload.substringBefore(' ')) { "读取不完整，请重新读取" }
        val parsed = SilverGraphics.parse(body)
        // Older Root saves kept mktemp's private 0600 mode, hiding the file from GameActivity.
        return parsed.copy(needsAccessRepair = parsed.selected.isNotEmpty() && mode in setOf("0:600", "2000:600"))
    }

    fun save(before: SilverGraphics, values: Map<SilverOption, Int>): SilverGraphics {
        val width = if ((values[SilverOption.SCALE] ?: 0) >= 100) {
            checkNotNull(silverDisplayWidth(execute("wm size", null))) { "无法读取屏幕尺寸，已保留原设置" }
        } else null
        val after = SilverGraphics.render(before.original, values, width)
        if (before.raw == after && !before.needsAccessRepair) return before
        check(after == null || after.toByteArray().size <= 262144) { "画质配置过大" }
        val expected = SilverGraphics.parse(after)
        check(expected.selected == values && expected.original == before.original)
        val unchanged = if (before.raw == null) """[ ! -e "$file" ] && [ ! -L "$file" ] || exit 6"""
            else """[ ! -L "$file" ] && [ "$(sha256sum "$file" | cut -d ' ' -f1)" = "${digest(before.raw)}" ] || exit 6"""
        val stopped = """if pidof "${paths.pkg}" >/dev/null; then exit 3; fi"""
        val write = if (after == null) """
            $unchanged
            rm "$file"
        """ else """
            mkdir -p "$dir"
            tmp=$(mktemp "$dir/.nte-graphics.XXXXXX")
            trap 'rm -f "${'$'}tmp"' EXIT
            cat > "${'$'}tmp"
            [ "$(sha256sum "${'$'}tmp" | cut -d ' ' -f1)" = "${digest(after)}" ] || exit 7
            chmod 660 "${'$'}tmp" || exit 7
            if [ "$(id -u)" = 0 ]; then
                owner=$(stat -c '%u:%g' "${paths.saved}")
                chown "${'$'}owner" "${'$'}tmp" || exit 7
                if [ "$(stat -c %u "$dir")" = 0 ]; then
                    chown "${'$'}owner" "$dir" || exit 7
                fi
            fi
            $stopped
            $unchanged
            mv -f "${'$'}tmp" "$file"
        """
        execute("$guard\n$stopped\n$write", after?.toByteArray())
        return load().also { check(it == expected) { "画质配置回读不一致，请重新读取" } }
    }
}
