package com.yunxi.ntegfx.core.config

import com.yunxi.ntegfx.core.log.Logx
import com.yunxi.ntegfx.core.root.Shell

/**
 * 从游戏日志里读出**游戏实际匹配到的机型档案名**。
 *
 * 为什么需要这一步：`DeviceProfiles.ini` 是一个「按 GPU 匹配、命中哪段执行哪段」的表。
 * 游戏的匹配规则写在它自己打包的 DeviceProfiles.ini 里（`Checking N rules from DeviceProfile
 * ini file`），选择结果只输出到日志：
 *
 *     LogAndroid: Selected Device Profile: [Android_Mali_G9xx]
 *
 * 我们模板里写的是 `Android_Mali_G925` / `Android_Immortalis_G925`，但联发科天玑 9400
 * （GPU 报 `Mali-G925-Immortalis MC12`）在这版游戏里命中的是 `Android_Mali_G9xx` ——
 * 段名对不上，整份档案一条 CVar 都不会执行，表现就是「改了分辨率没反应」。
 *
 * 所以应用配置前先把这个名字读出来，缺哪段补哪段；换机型 / 游戏换规则也能自愈。
 */
object DeviceProfileProbe {
    // 旧模板缺少这一档案，首次启动还没有日志时也需要补上。
    const val FALLBACK_PROFILE = "Android_Mali_G9xx"

    /** 日志原文：`LogAndroid: Selected Device Profile: [Android_Mali_G9xx]`。 */
    private val SELECTED = Regex("""Selected Device Profile:\s*\[([^\]]+)]""")

    /**
     * 档案选择发生在引擎启动阶段，实测日志行号稳定在 1370~1400（样本 6 份，总行数 2500~7300）。
     * 只取前 6000 行，既有 4 倍余量，又避免把整份 1~2 MB 日志拉进内存。
     */
    private const val MAX_LINES = 6_000

    private const val FILE_MARK = "@@F:"
    private val PROFILE_NAME = Regex("[A-Za-z0-9_.-]+")

    /** 从一段（可能是多行）文本里取最后一次选择结果。 */
    fun parse(text: String): String? = SELECTED.findAll(text)
        .mapNotNull { it.groupValues.getOrNull(1)?.trim() }
        .lastOrNull { it.matches(PROFILE_NAME) }

    /** 逐行解密后再解析；日志若本来就是明文，直接按原文兜底。 */
    fun fromEncrypted(raw: String): String? {
        // 明文兜底：正则扫描一次成本可以忽略，也能覆盖未来不加密的日志
        parse(raw)?.let { return it }
        var found: String? = null
        GameIniCipher.decryptEachLine(raw, MAX_LINES) { line ->
            parse(line)?.let { found = it }
            true
        }
        return found
    }

    /** 当前日志尚未写出档案名时，继续尝试最近的备份。 */
    fun probe(logDir: String): String? =
        probeLog(logDir, latestBackup = false) ?: probeLog(logDir, latestBackup = true)

    private fun probeLog(logDir: String, latestBackup: Boolean): String? {
        val script = buildString {
            appendLine("D=${Shell.quote(logDir)}")
            if (latestBackup) {
                appendLine("F=\$(ls -t \"\$D\"/HT-backup-*.log 2>/dev/null | head -1)")
            } else {
                appendLine("F=\"\$D/HT.log\"")
            }
            appendLine("if [ -n \"\$F\" ] && [ -f \"\$F\" ]; then echo \"$FILE_MARK\$F\"; head -n $MAX_LINES \"\$F\"; fi")
        }
        val output = Shell.run(script, 25_000).stdout
        val mark = output.indexOf(FILE_MARK)
        if (mark < 0) return null
        val start = output.indexOf('\n', mark + FILE_MARK.length)
        if (start < 0) return null
        val path = output.substring(mark + FILE_MARK.length, start).trim()
        return fromEncrypted(output.substring(start + 1))?.also {
            Logx.i(Logx.Module.CONFIG, "机型档案", "$it（${path.substringAfterLast('/')}）")
        }
    }
}
