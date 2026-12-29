package com.yunxi.ntegfx.core.root

import com.yunxi.ntegfx.core.NteLibrary

/** 只改 app_libs 的两个 Lumen 30 FPS 返回分支，均转到原有 FrameRateLimit 读取路径。 */
internal object LumenFpsPatch {
    const val FAILURE = "应用失败，Lumen补丁不支持"
    class Unavailable(cause: Throwable) : IllegalStateException(FAILURE, cause)
    data class Source(val nativeDir: String, val dataDir: String, val uid: Int) {
        val original get() = "$nativeDir/libUnreal.so"
    }
    internal data class Site(val offset: Int, val original: String, val branch: String) {
        val patched = original.replaceRange(32, 40, branch)
        fun bytes(enabled: Boolean) = if (enabled) patched else original
        fun write(enabled: Boolean) = bytes(enabled).substring(32, 40).chunked(2).joinToString("") { "\\x$it" }
    }

    internal data class Build(val sites: List<Site>)

    private fun build(first: Int, call: String, second: Int, comparison: String = "1f090071") =
        Build(listOf(
            // 跳过 FMOV #30 和 TBNZ，走下方的常规取值分支。
            Site(first, "f70b40f9fd7bc4a8c0035fd6${call}00d0271e20ff0737e00313aaf70b40f9f44f43a9", "02000014"),
            // 在恢复 x19 之前跳到普通返回路径，保留设置对象。
            Site(second, "01010054684640b9${comparison}ad000054f44f41a900d0271efd7bc2a8c0035fd6e00313aa", "04000014"),
        ))

    internal val builds = listOf(
        build(0xae63aa0, "c4000094", 0xae656a8),
        // 12 月 23 日热更新将第二个判断从 CMP #2 改为 CMP #1。
        build(0xae65334, "c4000094", 0xae66f3c, "1f050071"),
        build(0xae59788, "be000094", 0xae5b428),
    )

    private const val READ = """readhex() {
        for byte in ${'$'}(dd if="${'$'}lib" bs=1 skip="${'$'}1" count="${'$'}2" 2>/dev/null | od -An -v -tx1); do printf '%s' "${'$'}byte"; done
    }"""

    private fun Build.check(enabled: Boolean) = sites.joinToString(" && ") {
        """[ "${'$'}(readhex ${it.offset - 16} 36)" = "${it.bytes(enabled)}" ]"""
    }

    private fun Build.write(enabled: Boolean) = sites.joinToString(" && ") {
        """printf '${it.write(enabled)}' | dd of="${'$'}lib" bs=1 seek=${it.offset} count=4 conv=notrunc 2>/dev/null"""
    }

    internal data class State(val build: Build, val enabled: Boolean)

    // 没有热更副本的设备直接加载 APK。只读 app_libs，按两处完整指令上下文配对。
    internal fun probeScript(path: String, variants: List<Build> = builds) = buildString {
        appendLine("lib=${Shell.quote(path)}")
        appendLine(READ)
        appendLine("""[ -f "${'$'}lib" ] && [ ! -L "${'$'}lib" ] || { echo nte:absent; exit 0; }""")
        for (site in variants.flatMap { it.sites }) {
            appendLine("""echo "nte:${site.offset}:${'$'}(readhex ${site.offset - 16} 36)"""")
        }
    }

    internal fun parseProbe(output: String, variants: List<Build> = builds): State? {
        val records = output.lineSequence().map { it.trim() }.filter { it.startsWith("nte:") }.toList()
        if (records == listOf("nte:absent")) return null
        val windows = records.associate { it.substringAfter(':').substringBefore(':') to it.substringAfterLast(':') }
        check(variants.all { b -> b.sites.all { it.offset.toString() in windows } })
        fun Site.matches(on: Boolean) = windows[offset.toString()] == bytes(on)
        val matches = variants.mapNotNull { build ->
            when {
                build.sites.all { it.matches(true) } -> State(build, true)
                build.sites.any { it.matches(true) } -> error("partial")
                build.sites.all { it.matches(false) } -> State(build, false)
                else -> null
            }
        }
        check(matches.size <= 1)
        return matches.singleOrNull()
    }

    internal val fingerprints = builds.flatMap { b -> b.sites.flatMap { listOf(it.original, it.patched) } }.distinct()

    // Regional packages can move both code windows together. Require the original
    // spacing, exact call instruction, matching states and a unique pair.
    internal fun relocated(hits: Map<String, Int>): State? {
        val states = builds.flatMap { b ->
            listOf(false, true).mapNotNull { on ->
                val first = b.sites.first()
                val start = hits[first.bytes(on)] ?: return@mapNotNull null
                val delta = start + 16 - first.offset
                if (start < 0 || delta % 4 != 0 ||
                    !b.sites.all { hits[it.bytes(on)] == it.offset + delta - 16 }) return@mapNotNull null
                State(Build(b.sites.map { it.copy(offset = it.offset + delta) }), on)
            }
        }
        val unique = states.singleOrNull()?.takeIf { hits.size == it.build.sites.size }
        if (unique == null && builds.any { b -> b.sites.any { it.patched in hits } }) error("partial")
        return unique
    }

    private val locations = java.util.concurrent.ConcurrentHashMap<String, Build>()

    private fun inspectPath(path: String): State? {
        val result = Shell.run(probeScript(path))
        check(result.ok)
        parseProbe(result.stdout)?.let { return it }
        if (result.stdout.lineSequence().any { it.trim() == "nte:absent" }) return null
        val identity = Shell.run("stat -c '%s %i %Y' ${Shell.quote(path)}").stdout.trim()
        val size = identity.substringBefore(' ').toLongOrNull() ?: return null
        val key = "$path|$identity"
        val candidate = locations[key] ?: run {
            val hits = checkNotNull(NteWindows(fingerprints).read(path, size))
            relocated(hits)?.build ?: return null
        }
        val variants = listOf(candidate)
        val reread = Shell.run(probeScript(path, variants))
        check(reread.ok)
        val state = checkNotNull(parseProbe(reread.stdout, variants))
        locations[key] = candidate
        return state
    }

    fun active(pkg: String) = runCatching { inspectPath(AnfPatcher.libPath(pkg))?.enabled == true }.getOrDefault(false)

    // 仅在游戏缺少私有副本时使用安装包里的原库。先在临时文件中完成修改，发布时不覆盖已有文件。
    internal fun copyScript(pkg: String, source: Source, build: Build): String = buildString {
        val uid = source.uid
        require(uid in 10000..99999)
        appendLine("src=${Shell.quote(source.original)}")
        appendLine("base=${Shell.quote(source.dataDir)}")
        appendLine("ext=${Shell.quote("/sdcard/Android/data/$pkg/files/HT/So/arm64-v8a/libUnreal.so")}")
        appendLine(READ)
        appendLine("""
            idle() { ! pidof ${Shell.quote(pkg)} >/dev/null 2>&1; }
            idle && [ -f "${'$'}src" ] && [ ! -L "${'$'}src" ] && [ ! -e "${'$'}ext" ] || exit 1
            [ ! -L "${'$'}base" ] && [ "${'$'}(stat -c %u "${'$'}base")" = "$uid" ] || exit 1
            dir="${'$'}base"
            for part in app_libs HT So arm64-v8a; do
                dir="${'$'}dir/${'$'}part"
                [ ! -L "${'$'}dir" ] || exit 1
                if [ ! -d "${'$'}dir" ]; then
                    mkdir -m 700 "${'$'}dir" && chown $uid:$uid "${'$'}dir" && restorecon "${'$'}dir" || exit 1
                fi
                [ "${'$'}(stat -c %u "${'$'}dir")" = "$uid" ] || exit 1
            done
            dst="${'$'}dir/libUnreal.so"
            mark="${'$'}dst${NteLibrary.COPY_MARK}"
            [ ! -e "${'$'}dst" ] && [ ! -L "${'$'}dst" ] && [ ! -e "${'$'}mark" ] && [ ! -L "${'$'}mark" ] || exit 1
            lib=${'$'}(mktemp "${'$'}dir/.ntegfx-XXXXXX") || exit 1
            trap 'rm -f "${'$'}lib"' EXIT
            cat "${'$'}src" > "${'$'}lib" && cmp -s "${'$'}src" "${'$'}lib" || exit 1
            ${build.check(false)} || exit 1
            ${build.write(true)} && ${build.check(true)} || exit 1
            chmod 500 "${'$'}lib" && chown $uid:$uid "${'$'}lib" && restorecon "${'$'}lib" && sync || exit 1
            idle && [ -f "${'$'}src" ] && [ ! -e "${'$'}ext" ] || exit 1
            ln "${'$'}lib" "${'$'}mark" || exit 1
            ln "${'$'}lib" "${'$'}dst" || { rm -f "${'$'}mark"; exit 1; }
        """.trimIndent())
    }

    private fun installCopy(pkg: String, src: Source): Boolean {
        check(src.dataDir == "/data/user/0/$pkg" || src.dataDir == "/data/data/$pkg")
        check(src.nativeDir.startsWith("/data/app/"))
        val original = checkNotNull(inspectPath(src.original))
        check(!original.enabled)
        check(Shell.run(copyScript(pkg, src, original.build), 60_000L).ok)
        return true
    }

    /** 与 ANF 共用库锁。写入失败时把两处指令和原有补丁所需的锁一起恢复。返回是否发生切换。 */
    fun set(pkg: String, enable: Boolean, source: () -> Source): Result<Boolean> = synchronized(AnfPatcher) {
        runCatching {
            if (NteUpdate.pending(pkg)) {
                check(!enable) { NteUpdate.MESSAGE }
                return@runCatching false
            }
            val state = inspectPath(AnfPatcher.libPath(pkg))
            if (state == null) {
                if (!enable) return@runCatching false
                return@runCatching runCatching { installCopy(pkg, source()) }.getOrElse { error ->
                    // 确认没有写入解锁指令后，允许单独提交光照设置。
                    if (inspectPath(AnfPatcher.libPath(pkg)) == null) throw Unavailable(error)
                    throw error
                }
            }
            val lib = Shell.quote(AnfPatcher.libPath(pkg))
            val marker = Shell.quote(AnfPatcher.libPath(pkg) + NteLibrary.COPY_MARK)
            val managed = "[ ! -L $marker ] && [ $lib -ef $marker ]"
            if (state.enabled == enable) {
                if (enable) check(Shell.run("$managed || chattr +i $lib").ok)
                return@runCatching false
            }
            val keepLock = AnfPatcher.status(pkg).state != AnfPatcher.State.PRISTINE
            val build = state.build
            val result = Shell.run(buildString {
                appendLine("lib=$lib")
                appendLine(READ)
                appendLine("pidof ${Shell.quote(pkg)} >/dev/null 2>&1 && exit 1")
                appendLine("""[ -f "${'$'}lib" ] && [ ! -L "${'$'}lib" ] || exit 1""")
                appendLine("${build.check(!enable)} || exit 1")
                appendLine("chattr -i $lib || exit 1")
                appendLine("if ${build.write(enable)} && ${build.check(enable)} && sync && " +
                    (if (enable || keepLock) "chattr +i $lib" else ":") + "; then exit 0; fi")
                appendLine("${build.write(!enable)} && ${build.check(!enable)} && sync || exit 3")
                if (!enable || keepLock) appendLine("chattr +i $lib || exit 3")
                appendLine("exit 2")
            }, 30_000L)
            check(result.ok)
            if (!enable && !keepLock) {
                val apk = Shell.quote(source().original)
                Shell.run("if $managed && cmp -s $lib $apk && ! pidof ${Shell.quote(pkg)} >/dev/null 2>&1; then rm -f $lib $marker; fi", 30_000L)
            }
            true
        }.recoverCatching { throw if (it is Unavailable) it else IllegalStateException(FAILURE, it) }
    }
}
