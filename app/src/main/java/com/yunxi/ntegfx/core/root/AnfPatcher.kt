package com.yunxi.ntegfx.core.root

import com.yunxi.ntegfx.data.GameVersionNotice

/**
 * ANF 二进制补丁。
 *
 * 作用：把游戏真正加载的那份 `libUnreal.so` 里的 `ANFDeviceSupported()` 改成恒返回 1，
 * 使设置界面里出现 `ANF 超分` / `ANF 插帧` 两个开关。
 *
 * 三个必须知道的事实（都经过实测）：
 * 1. 只改 app_libs 中的热更副本。缺失时游戏可回退 APK 自带库，不能修改安装目录。
 * 2. 这份文件每次启动都会被游戏原地重写回原样，所以打完补丁必须 `chattr +i`；
 * 3. 线上存在两份构建，代码整体位移，必须按文件大小挑偏移，并按原字节校验。
 *
 * 仅在函数体特征匹配时替换已核实的 8 字节序言，可直接还原。
 */
object AnfPatcher {

    /** 构建识别：文件大小 -> 函数虚拟地址。偏移 = VA - 0x4000（.text 的 sh_addr - sh_offset）。 */
    private val BUILDS = mapOf(
        262_547_776L to 0x861C8AC, // app_libs 热更新构建（2026-11 线上，真身）
        262_277_952L to 0x860F77C, // APK 构建（游戏不加载，兜底）
        262_496_000L to 0x861D1D0, // 2026-11-26 热更构建（文件偏移 0x86191D0）
        262_500_416L to 0x861D1D0,
        274_261_632L to 0x8329A5C, // 1.6 热更 805fc840
        274_267_072L to 0x87CE374, // 1.6 基包 82bb1fde（仅 app_libs 中的副本）
    )

    /**
     * 特征码：函数**内部 +8** 处开始的 40 字节。以下构建的原始序言完全一致。
     *
     * 为什么不用文件大小白名单就完了：游戏每次更新，`.so` 大小都会变，
     * 白名单过期会让所有用户看到版本不兼容提示。
     *
     * 这几份构建在函数处前 100 字节几乎逐字节一致，只有内部 BL 的相对偏移
     * （总位移导致）不同，所以可以拿它当跨版本指纹，扫到就定位到函数。
     *
     * 从 +8 开始而不是 +0：补丁会改写开头 8 字节（`mov w0,#1; ret`），
     * 从 +8 取指纹，打完补丁之后再检测仍然认得出。
     */
    private val SIGS: List<String> = listOf(
        // 262,547,776 / 262,277,952 构建
        "fdc30091f44f04a954d03bd5881640f9a8831ff8d14e6d97" +
            "080400511f090071630000546affff97",
        // 262,496,000 构建（2026-11-26 热更）：中间 BL 的编码变了，其余一致
        "fdc30091f44f04a954d03bd5881640f9a8831ff8544c6d97" +
            "080400511f090071630000546affff97",
    )

    // 1.6 只匹配完整指纹，保留两条 BL 的精确编码。
    private val signatures16 = mapOf(
        274_261_632L to "fdc30091f44f04a954d03bd5881640f9a8831ff881cd7f97080400511f09007163000054ecfdff97",
        274_267_072L to "fdc30091f44f04a954d03bd5881640f9a8831ff873336d97080400511f090071630000546affff97",
    )

    internal val fingerprints = SIGS + signatures16.values

    private fun matchesSignature(code: String): Boolean {
        val tail = code.drop(HEADER_SIZE * 2)
        return tail in fingerprints
    }

    /** 特征码定位结果缓存：size|mtime|offset，避免每次进配置页都扫一遍 260MB。 */
    private fun cacheFile(path: String): String {
        val pkg = path.removePrefix("/data/data/").substringBefore('/')
        require(pkg.matches(Regex("[A-Za-z0-9._]+")))
        return "/data/local/tmp/ntegfx_anf_offset_$pkg.txt"
    }

    private const val TEXT_DELTA = 0x4000L

    private const val ORIGINAL_HEX = "ff4301d1fd7b03a9"
    private const val PATCH_HEX = "20008052c0035fd6"
    private const val HEADER_SIZE = 8
    private const val SIGNATURE_SIZE = 40

    /** 游戏真正加载的库路径。 */
    fun libPath(pkg: String): String = "/data/data/$pkg/app_libs/HT/So/arm64-v8a/libUnreal.so"

    enum class State {
        /** 库文件不存在（游戏没装或没解包）。 */
        MISSING,

        /** 文件大小不在已知构建表里，无法安全定位。 */
        UNSUPPORTED_BUILD,

        /** 原始状态。 */
        PRISTINE,

        /** 已打补丁。 */
        PATCHED,

        /** 函数头既不是原始值也不是补丁值——被别的工具改过或文件损坏。 */
        UNKNOWN,
    }

    data class Status(
        val state: State,
        val libPath: String,
        val size: Long = -1L,
        val fileOffset: Long = -1L,
        val currentHex: String = "",
        val detail: String? = null,
    ) {
        val usable: Boolean get() = state == State.PRISTINE || state == State.PATCHED
    }

    /** 只读探测，不改任何东西。 */
    fun status(pkg: String): Status {
        val path = libPath(pkg)
        val statRes = Shell.run("stat -c '%s %Y' ${Shell.quote(path)} 2>/dev/null", 8_000L)
        val fields = statRes.stdout.trim().split(' ').filter { it.isNotBlank() }
        val size = fields.getOrNull(0)?.toLongOrNull()
            ?: return Status(State.MISSING, path, detail = statRes.message)
        val mtime = fields.getOrNull(1)?.toLongOrNull() ?: 0L

        val known = BUILDS[size]
        val direct = known?.let { it - TEXT_DELTA }
        val probe = direct?.let { readHex(path, it, HEADER_SIZE + SIGNATURE_SIZE) }
        val matched = probe != null && matchesSignature(probe)
        val off = if (matched) checkNotNull(direct) else locateBySignature(path, size, mtime)
            ?: return Status(
                if (known == null) State.UNSUPPORTED_BUILD else State.UNKNOWN, path, size,
                detail = if (known == null) GameVersionNotice.ZH else "该版本不支持",
            )
        val note = if (matched) null else "按特征码定位（未登记构建 $size）"
        val code = if (matched) checkNotNull(probe) else readHex(path, off, HEADER_SIZE + SIGNATURE_SIZE)
        val hex = code.take(HEADER_SIZE * 2)
        val state = when {
            !matchesSignature(code) -> State.UNKNOWN
            hex == PATCH_HEX -> State.PATCHED
            hex == ORIGINAL_HEX -> State.PRISTINE
            else -> State.UNKNOWN
        }
        return Status(state, path, size, off, hex, note)
    }

    /**
     * 在文件里扫特征码定位函数偏移；命中多次或一次都没命中都返回 null。
     * 结果按 size+mtime 缓存，文件被改写（打补丁/游戏更新）后会自动失效重扫。
     *
     * 多个特征码依次尝试：某个构建的指纹失配时，下一份可能命中。
     */
    private fun locateBySignature(path: String, size: Long, mtime: Long): Long? {
        readCachedOffset(path, size, mtime)?.let {
            if (it in 0..(size - HEADER_SIZE - SIGNATURE_SIZE) && it % 4 == 0L &&
                matchesSignature(readHex(path, it, HEADER_SIZE + SIGNATURE_SIZE))) return it
        }
        val hit = NteWindows(fingerprints).read(path, size)?.values?.singleOrNull() ?: return null
        if (hit < HEADER_SIZE) return null
        val offset = (hit - HEADER_SIZE).toLong()
        writeCachedOffset(path, size, mtime, offset)
        return offset
    }

    private fun readCachedOffset(path: String, size: Long, mtime: Long): Long? {
        val text = Shell.run("cat ${Shell.quote(cacheFile(path))} 2>/dev/null", 5_000L).stdout.trim()
        val parts = text.split('|')
        if (parts.size != 3) return null
        if (parts[0].toLongOrNull() != size) return null
        if (parts[1].toLongOrNull() != mtime) return null
        return parts[2].toLongOrNull()
    }

    private fun writeCachedOffset(path: String, size: Long, mtime: Long, offset: Long) {
        Shell.run("printf '%s' '$size|$mtime|$offset' > ${Shell.quote(cacheFile(path))}", 5_000L)
    }

    /** 上次记录过的库大小；null 表示从未记录（没打过补丁，或缓存被清过）。 */
    fun cachedLibSize(pkg: String): Long? =
        Shell.run("cat ${Shell.quote(cacheFile(libPath(pkg)))} 2>/dev/null", 5_000L)
            .stdout.trim().split('|').getOrNull(0)?.toLongOrNull()

    /**
     * 游戏热更后 `libUnreal.so` 会被整份替换。必须立刻做两件事：
     * 1. 清掉 `chattr +i` —— 锁着的话热更器替换文件会失败，游戏启动即退出（EXIT_SELF，无 tombstone）
     * 2. 丢掉偏移缓存 —— 旧偏移对新库没有意义
     *
     * 由 [cachedLibSize] 与当前文件大小不一致触发。
     */
    fun healAfterUpdate(pkg: String) {
        val path = Shell.quote(libPath(pkg))
        if (!LumenFpsPatch.active(pkg)) Shell.run("chattr -i $path 2>/dev/null", 8_000L)
        Shell.run("rm -f ${Shell.quote(cacheFile(libPath(pkg)))}", 5_000L)
    }

    /** 打补丁会改 mtime，这里刷新一下缓存，免得下次又要重扫 260MB。 */
    private fun refreshCachedMtime(path: String, size: Long, offset: Long) {
        if (BUILDS.containsKey(size)) return
        val now = Shell.run("stat -c %Y ${Shell.quote(path)} 2>/dev/null", 5_000L)
            .stdout.trim().toLongOrNull() ?: return
        writeCachedOffset(path, size, now, offset)
    }

    /** 打补丁。调用前请确保游戏进程已退出。 */
    @Synchronized
    fun apply(pkg: String): Result<String> {
        if (NteUpdate.pending(pkg)) return Result.failure(IllegalStateException(NteUpdate.MESSAGE))
        val st = status(pkg)
        if (st.state == State.MISSING) return Result.failure(IllegalStateException("找不到 app_libs 里的 libUnreal.so"))
        if (st.state == State.UNSUPPORTED_BUILD) return Result.failure(IllegalStateException(GameVersionNotice.ZH))
        if (st.state == State.PATCHED) return Result.success("已经是补丁状态，无需重复操作")
        if (st.state == State.UNKNOWN) {
            return Result.failure(IllegalStateException("异常错误，应用失败"))
        }

        replaceHeader(st, PATCH_HEX).getOrElse { return Result.failure(it) }
        val lock = Shell.run("chattr +i ${Shell.quote(st.libPath)}", 8_000L)
        return Result.success(
            if (lock.ok) "修改成功" else "修改成功，但校验失败，效果请以实际为准",
        )
    }

    /** 还原为原始字节。 */
    @Synchronized
    fun restore(pkg: String): Result<String> {
        if (NteUpdate.pending(pkg)) return Result.failure(IllegalStateException(NteUpdate.MESSAGE))
        val st = status(pkg)
        val keepLock = LumenFpsPatch.active(pkg)
        return when (st.state) {
            State.PRISTINE -> if (keepLock) Result.success("ANF 未启用") else unlock(st.libPath).map { "库已是原始状态" }
            State.PATCHED -> {
                val restored = replaceHeader(st, ORIGINAL_HEX)
                if (keepLock && !Shell.run("chattr +i ${Shell.quote(st.libPath)}").ok) {
                    return Result.failure(IllegalStateException(LumenFpsPatch.FAILURE))
                }
                restored.map { "已还原 ANF 原始字节" }
            }
            State.MISSING -> Result.failure(IllegalStateException("找不到游戏库"))
            State.UNSUPPORTED_BUILD -> Result.failure(IllegalStateException(GameVersionNotice.ZH))
            State.UNKNOWN -> Result.failure(IllegalStateException("ANF 函数特征不匹配，无法还原"))
        }
    }

    private fun unlock(libPath: String): Result<Unit> {
        val result = Shell.run("chattr -i ${Shell.quote(libPath)}", 8_000L)
        return if (result.ok) Result.success(Unit)
        else Result.failure(IllegalStateException("解除失败"))
    }

    private fun replaceHeader(st: Status, hex: String): Result<Unit> {
        val path = Shell.quote(st.libPath)
        val off = st.fileOffset
        val before = readHex(st.libPath, off, HEADER_SIZE + SIGNATURE_SIZE)
        if (before.take(HEADER_SIZE * 2) != st.currentHex || !matchesSignature(before)) {
            return Result.failure(IllegalStateException("游戏库内容已变化，请重新检测后再试"))
        }
        unlock(st.libPath).getOrElse { return Result.failure(it) }
        val bytes = hex.chunked(2).joinToString("") { "\\x$it" }
        val write = Shell.run(
            "printf '$bytes' | dd of=$path bs=1 seek=$off count=$HEADER_SIZE conv=notrunc && sync",
            20_000L,
        )
        if (!write.ok) return Result.failure(IllegalStateException("写入游戏库失败"))
        val after = readHex(st.libPath, off, HEADER_SIZE + SIGNATURE_SIZE)
        if (after != hex + before.drop(HEADER_SIZE * 2)) {
            return Result.failure(IllegalStateException("写入游戏库后复核失败"))
        }
        refreshCachedMtime(st.libPath, st.size, off)
        return Result.success(Unit)
    }

    private fun readHex(path: String, offset: Long, count: Int): String =
        Shell.run("dd if=${Shell.quote(path)} bs=1 skip=$offset count=$count 2>/dev/null | od -An -v -tx1", 10_000L)
            .stdout
            .replace(Regex("\\s+"), "")
            .trim()
}
